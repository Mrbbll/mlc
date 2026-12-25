package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.fish.FishSpecies.FishRarity;
import com.mlc.mlc.mlcmain.fish.FishSpecies.Habitat;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 钓鱼卡点指针小游戏与收获发放服务。
 */
public final class FishingService {

    private static final int TRACK_LENGTH = 25;
    private static final int ROUND_TIMEOUT_TICKS = 110;
    private static final long STRIKE_DEBOUNCE_MS = 150L;
    private static final double MAX_HOOK_DISTANCE_SQ = 36.0 * 36.0;

    private final JavaPlugin plugin;
    private final FishingEffects effects;
    private final FishDatabase database;
    private final Map<UUID, MinigameSession> sessions = new HashMap<>();
    private BukkitTask ticker;

    public FishingService(JavaPlugin plugin, FishingEffects effects, FishDatabase database) {
        this.plugin = plugin;
        this.effects = effects;
        this.database = database;
    }

    public boolean isInMinigame(Player player) {
        return player != null && sessions.containsKey(player.getUniqueId());
    }

    public void startMinigame(Player player, FishHook hook, EquipmentSlot rodHand, ItemStack bonusTreasure) {
        startMinigame(player, hook, rodHand, bonusTreasure, false);
    }

    public void startMinigame(Player player, FishHook hook, EquipmentSlot rodHand,
                              ItemStack bonusTreasure, boolean lavaFishing) {
        if (player == null || hook == null || !hook.isValid() || rodHand == null) return;
        UUID uid = player.getUniqueId();
        if (sessions.containsKey(uid)) return;

        ItemStack rod = player.getInventory().getItem(rodHand);
        if (rod.getType() != Material.FISHING_ROD) return;

        EquipmentSlot baitHand = (rodHand == EquipmentSlot.HAND) ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        ItemStack baitStack = player.getInventory().getItem(baitHand);
        FishBait activeBait = FishBait.fromItem(baitStack);
        boolean netheriteRod = FishItemFactory.isNetheriteRod(rod);
        if (lavaFishing && (!netheriteRod || activeBait != FishBait.HEATPROOF)) {
            effects.remove(player);
            if (hook.isValid()) hook.remove();
            player.sendActionBar(miniMessage.deserialize(
                    "<#ff7b39>缺少下界合金钓竿或耐高温鱼饵，岩浆中的鱼挣脱了！"));
            return;
        }
        if (activeBait != null) {
            consumeOne(player, baitHand, baitStack);
            player.sendMessage(miniMessage.deserialize(
                    "<!i><#b8ffde>[鱼饵] <#d8e3dc>已消耗 1 个 " + activeBait.colorTag() + activeBait.displayName()
            ));
        }

        int luck = rod.getEnchantmentLevel(Enchantment.LUCK_OF_THE_SEA) + (netheriteRod ? 1 : 0);
        Location hookLoc = hook.getLocation();
        Habitat effectiveHabitat = FishSpecies.resolveHabitat(hookLoc, lavaFishing);
        FishSpecies species = FishSpecies.rollSpecies(hookLoc, effectiveHabitat, luck, activeBait, lavaFishing);

        effects.pause(player);

        MinigameSession session = new MinigameSession(
                player, hook, rodHand, luck, activeBait, species, effectiveHabitat.displayName(), bonusTreasure, lavaFishing
        );
        setupRound(session);
        sessions.put(uid, session);
        ensureTicker();

        player.playSound(player.getLocation(),
                lavaFishing ? Sound.BLOCK_LAVA_POP : Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 0.7f, 1.3f);
        renderActionBar(session);
    }

    public boolean handleStrike(Player player, EquipmentSlot hand) {
        if (player == null) return false;
        MinigameSession session = sessions.get(player.getUniqueId());
        if (session == null) return false;
        if (hand != null && hand != session.rodHand) return true;

        long now = System.currentTimeMillis();
        if (now - session.lastStrikeMillis < STRIKE_DEBOUNCE_MS) {
            return true;
        }
        session.lastStrikeMillis = now;

        int pos = (int) Math.round(session.cursor);
        pos = Math.max(0, Math.min(TRACK_LENGTH - 1, pos));

        int distance = Math.abs(pos - session.zoneCenter);
        if (distance <= session.zoneHalfWidth) {
            boolean isCrit = distance == 0;
            if (isCrit) {
                session.perfectHits++;
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.65f);
            } else {
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.35f);
            }
            spawnHookSplash(session.hook, session.lavaFishing);

            if (session.currentRound >= session.totalRounds) {
                sessions.remove(player.getUniqueId());
                stopTickerIfIdle();
                completeCatch(session);
                return true;
            }

            session.currentRound++;
            setupRound(session);
            renderActionBar(session);
            return true;
        }

        // 未命中绿区
        session.misses++;
        if (session.misses <= session.maxMisses) {
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.75f, 0.7f);
            player.sendActionBar(miniMessage.deserialize(
                    "<#ff8a80>鱼线紧绷！注意卡点 <#71877a>(剩余容错: " + (session.maxMisses - session.misses + 1) + ")"));
            return true;
        }

        cancel(player, "<#ff8a80>失手脱钩了，鱼儿游走了……");
        return true;
    }

    public void cancel(Player player, String reason) {
        if (player == null) return;
        MinigameSession removed = sessions.remove(player.getUniqueId());
        if (removed == null) return;
        stopTickerIfIdle();
        cleanupHook(player, removed.hook);
        if (reason != null && !reason.isEmpty()) {
            player.sendActionBar(miniMessage.deserialize(reason));
        } else {
            player.sendActionBar(Component.empty());
        }
        player.playSound(player.getLocation(), Sound.ENTITY_FISHING_BOBBER_SPLASH, 0.5f, 0.6f);
    }

    public void shutdown() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        for (MinigameSession session : sessions.values()) {
            if (session.hook.isValid()) {
                session.hook.remove();
            }
            if (session.player.isOnline()) {
                session.player.sendActionBar(Component.empty());
            }
        }
        sessions.clear();
    }

    private void ensureTicker() {
        if (ticker == null) {
            ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    private void stopTickerIfIdle() {
        if (sessions.isEmpty() && ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    private void tick() {
        if (sessions.isEmpty()) {
            stopTickerIfIdle();
            return;
        }

        Iterator<Map.Entry<UUID, MinigameSession>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, MinigameSession> mapEntry = it.next();
            MinigameSession session = mapEntry.getValue();
            Player player = session.player;
            FishHook hook = session.hook;

            if (!player.isOnline() || player.isDead() || !hook.isValid() || hook.isDead()
                    || !player.getWorld().equals(hook.getWorld())
                    || player.getLocation().distanceSquared(hook.getLocation()) > MAX_HOOK_DISTANCE_SQ) {
                it.remove();
                cleanupHook(player, hook);
                if (player.isOnline()) {
                    player.sendActionBar(miniMessage.deserialize("<#ff8a80>钓鱼中断"));
                }
                continue;
            }

            if (player.getInventory().getItem(session.rodHand).getType() != Material.FISHING_ROD) {
                it.remove();
                cleanupHook(player, hook);
                player.sendActionBar(miniMessage.deserialize("<#ff8a80>收起鱼竿，鱼儿脱钩了"));
                continue;
            }

            session.roundTicksLeft--;
            if (session.roundTicksLeft <= 0) {
                it.remove();
                cleanupHook(player, hook);
                player.sendActionBar(miniMessage.deserialize("<#ff8a80>拉竿超时，鱼儿挣脱了！"));
                player.playSound(player.getLocation(), Sound.ENTITY_FISHING_BOBBER_SPLASH, 0.5f, 0.6f);
                continue;
            }

            session.cursor += session.direction * session.speed;
            if (session.cursor >= TRACK_LENGTH - 1) {
                session.cursor = TRACK_LENGTH - 1;
                session.direction = -1;
            } else if (session.cursor <= 0) {
                session.cursor = 0;
                session.direction = 1;
            }

            renderActionBar(session);
        }
        stopTickerIfIdle();
    }

    private void setupRound(MinigameSession session) {
        int half = session.zoneHalfWidth;
        int minCenter = half + 2;
        int maxCenter = TRACK_LENGTH - 1 - half - 2;
        session.zoneCenter = ThreadLocalRandom.current().nextInt(minCenter, maxCenter + 1);
        boolean startLeft = ThreadLocalRandom.current().nextBoolean();
        session.cursor = startLeft ? 0.0 : (TRACK_LENGTH - 1);
        session.direction = startLeft ? 1 : -1;
        session.roundTicksLeft = ROUND_TIMEOUT_TICKS;
    }

    private void renderActionBar(MinigameSession session) {
        int cursorPos = Math.max(0, Math.min(TRACK_LENGTH - 1, (int) Math.round(session.cursor)));
        StringBuilder sb = new StringBuilder(256);
        FishRarity rarity = session.species.rarity();
        sb.append("<#6ee7ff>拉竿 <white>[").append(session.currentRound).append("/").append(session.totalRounds).append("] <#71877a>[");

        for (int i = 0; i < TRACK_LENGTH; i++) {
            if (i == cursorPos) {
                sb.append("<#ffffff>█");
            } else if (i == session.zoneCenter) {
                sb.append("<#ffd166>█");
            } else if (Math.abs(i - session.zoneCenter) <= session.zoneHalfWidth) {
                sb.append("<#7CFF4D>█");
            } else {
                sb.append("<#404844>█");
            }
        }

        sb.append("<#71877a>] ").append(rarity.colorTag()).append("右键卡点");
        session.player.sendActionBar(miniMessage.deserialize(sb.toString()));
    }

    private void completeCatch(MinigameSession session) {
        Player player = session.player;
        Location hookLoc = session.hook.isValid() ? session.hook.getLocation() : player.getLocation();
        cleanupHook(player, session.hook);

        damageRod(player, session.rodHand);
        player.giveExp(ThreadLocalRandom.current().nextInt(1, 7));

        FishSpecies species = session.species;
        double sizeCm = FishItemFactory.rollSizeCm(species, session.perfectHits, session.totalRounds, session.activeBait);
        ItemStack fishItem = FishItemFactory.createFish(
                species, sizeCm, session.perfectHits, session.totalRounds,
                player.getName(), session.habitatName
        );

        giveOrDrop(player, fishItem);
        if (session.bonusTreasure != null && !session.bonusTreasure.getType().isAir()) {
            giveOrDrop(player, session.bonusTreasure);
            player.sendMessage(miniMessage.deserialize("<!i><#ffd166>★ 额外打捞到战利品！"));
        }

        FishRarity rarity = species.rarity();
        String sizeText = String.format(java.util.Locale.ROOT, "%.1f cm", sizeCm);
        boolean fullCrit = session.perfectHits == session.totalRounds;
        player.sendActionBar(miniMessage.deserialize(
                "<#7CFF4D>成功起竿！ " + rarity.colorTag() + species.displayName() + " <#ffd166>(" + sizeText + ")"
        ));
        player.sendMessage(miniMessage.deserialize(
                "<!i><#b8ffde>[钓鱼] <#d8e3dc>你钓到了 [" + rarity.colorTag() + rarity.label()
                        + "<#d8e3dc>] " + rarity.colorTag() + species.displayName()
                        + " <#ffd166>(" + sizeText + ")"
                        + (fullCrit ? " <#ffd166>★完美收竿" : "")
        ));

        if (database != null) {
            FishDatabase.CatchRecordResult rec = database.recordCatch(
                    player.getUniqueId(), player.getName(), species.id(), sizeCm
            );
            if (rec.firstUnlock()) {
                int unlocked = database.getPlayerCodex(player.getUniqueId()).size();
                player.sendMessage(miniMessage.deserialize(
                        "<!i><#7CFF4D>★ [图鉴解锁] <#d8e3dc>首次收录 "
                                + rarity.colorTag() + species.displayName()
                                + " <#aab8b0>(当前进度 " + unlocked + "/" + FishSpecies.all().size() + ")"
                ));
            } else if (rec.newPersonalRecord()) {
                player.sendMessage(miniMessage.deserialize(
                        "<!i><#6ee7ff>✦ [个人纪录] <#d8e3dc>刷新了 " + rarity.colorTag() + species.displayName()
                                + " <#d8e3dc>最大体长：<#ffd166>" + sizeText
                                + " <#71877a>(原 " + String.format(java.util.Locale.ROOT, "%.1f cm", rec.previousPersonalMax()) + ")"
                ));
            }

            if (rec.serverRecordCreated()) {
                double bonus = FishTreasureConfig.recordBonus().firstServerRecord();
                FishTreasureConfig.depositMoney(player.getUniqueId(), bonus);
                Bukkit.broadcast(miniMessage.deserialize(
                        "<#ffd166>★ [全服纪录] <#b8ffde>" + player.getName()
                                + " <#d8e3dc>首个钓起 " + rarity.colorTag() + species.displayName()
                                + "<#d8e3dc>，创立全服体长纪录 <#ffd166>" + sizeText
                                + (bonus > 0 ? " <#7CFF4D>(+" + FishItemFactory.formatPrice(bonus)
                                        + " " + FishItemFactory.MONEY_SPRITE + "<#7CFF4D>)" : "")
                ));
            } else if (rec.serverRecordBroken()) {
                double bonus = FishTreasureConfig.recordBonus().breakServerRecord();
                FishTreasureConfig.depositMoney(player.getUniqueId(), bonus);
                Bukkit.broadcast(miniMessage.deserialize(
                        "<#ffd166>★ [破纪录！] <#b8ffde>" + player.getName()
                                + " <#d8e3dc>钓起 <#ffd166>" + sizeText + " <#d8e3dc>的 "
                                + rarity.colorTag() + species.displayName()
                                + "<#d8e3dc>，打破了 <#aab8b0>" + rec.previousHolderName()
                                + " <#d8e3dc>保持的 <#71877a>"
                                + String.format(java.util.Locale.ROOT, "%.1f cm", rec.previousServerMax())
                                + " <#d8e3dc>全服纪录！"
                                + (bonus > 0 ? " <#7CFF4D>(+" + FishItemFactory.formatPrice(bonus)
                                        + " " + FishItemFactory.MONEY_SPRITE + "<#7CFF4D>)" : "")
                ));
            }
        }

        if (FishTreasureConfig.rollTreasureDrop(session.luck, fullCrit, session.activeBait)) {
            giveOrDrop(player, FishTreasureConfig.createTreasureChest(1));
            player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.3f);
            player.sendMessage(miniMessage.deserialize(
                    "<!i><#ffd166>★ [沉船宝箱] <#d8e3dc>起竿时顺带钩起了一个 <#ffd166>沉船宝箱<#d8e3dc>！（已放入背包，右键开启）"
            ));
        }

        if (rarity == FishRarity.LEGENDARY) {
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.15f);
            Bukkit.broadcast(miniMessage.deserialize(
                    "<#ffd166>★ [渔讯] <#b8ffde>" + player.getName()
                            + " <#d8e3dc>在 <#b8ffde>" + session.habitatName
                            + " <#d8e3dc>成功拉起了传说鱼王 <#ffd166>" + species.displayName()
                            + " (" + sizeText + ")<#d8e3dc>！"
            ));
        } else if (rarity == FishRarity.EPIC) {
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
        } else {
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7f, 1.25f);
        }

        if (hookLoc.getWorld() != null) {
            if (session.lavaFishing) {
                hookLoc.getWorld().spawnParticle(Particle.LAVA, hookLoc, 8, 0.25, 0.15, 0.25, 0.05);
                hookLoc.getWorld().spawnParticle(Particle.FLAME, hookLoc, 14, 0.25, 0.15, 0.25, 0.05);
            } else {
                hookLoc.getWorld().spawnParticle(Particle.SPLASH, hookLoc, 16, 0.25, 0.15, 0.25, 0.08);
            }
        }
    }

    private void cleanupHook(Player player, FishHook hook) {
        if (hook != null && hook.isValid()) {
            hook.remove();
        }
        effects.remove(player);
    }

    private static void spawnHookSplash(FishHook hook, boolean lavaFishing) {
        if (hook != null && hook.isValid()) {
            Location loc = hook.getLocation();
            if (lavaFishing) {
                loc.getWorld().spawnParticle(Particle.FLAME, loc, 8, 0.2, 0.1, 0.2, 0.04);
                loc.getWorld().spawnParticle(Particle.LAVA, loc, 3, 0.15, 0.08, 0.15, 0.02);
            } else {
                loc.getWorld().spawnParticle(Particle.SPLASH, loc, 10, 0.2, 0.1, 0.2, 0.05);
            }
        }
    }

    private static void consumeOne(Player player, EquipmentSlot slot, ItemStack stack) {
        if (stack.getAmount() <= 1) {
            player.getInventory().setItem(slot, null);
        } else {
            stack.setAmount(stack.getAmount() - 1);
        }
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
        if (!leftover.isEmpty()) {
            Location dropLoc = player.getLocation();
            for (ItemStack rest : leftover.values()) {
                player.getWorld().dropItemNaturally(dropLoc, rest);
            }
        }
    }

    private static void damageRod(Player player, EquipmentSlot rodHand) {
        if (player.getGameMode() == GameMode.CREATIVE) return;
        ItemStack rod = player.getInventory().getItem(rodHand);
        if (rod.getType() != Material.FISHING_ROD) return;
        ItemMeta meta = rod.getItemMeta();
        if (!(meta instanceof Damageable damageable) || meta.isUnbreakable()) return;

        int unbreaking = rod.getEnchantmentLevel(Enchantment.UNBREAKING);
        if (unbreaking > 0 && ThreadLocalRandom.current().nextInt(unbreaking + 1) != 0) {
            return;
        }
        int maxDurability = damageable.hasMaxDamage()
                ? damageable.getMaxDamage()
                : rod.getType().getMaxDurability();
        int nextDamage = damageable.getDamage() + 1;
        if (nextDamage >= maxDurability) {
            player.getInventory().setItem(rodHand, null);
            player.playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.9f, 1.0f);
        } else {
            damageable.setDamage(nextDamage);
            rod.setItemMeta(meta);
        }
    }

    private static final class MinigameSession {
        private final Player player;
        private final FishHook hook;
        private final EquipmentSlot rodHand;
        private final int luck;
        private final FishBait activeBait;
        private final FishSpecies species;
        private final String habitatName;
        private final ItemStack bonusTreasure;
        private final boolean lavaFishing;
        private final int totalRounds;
        private final int zoneHalfWidth;
        private final double speed;
        private final int maxMisses;

        private int currentRound = 1;
        private int zoneCenter;
        private double cursor;
        private int direction = 1;
        private int roundTicksLeft = ROUND_TIMEOUT_TICKS;
        private int perfectHits = 0;
        private int misses = 0;
        private long lastStrikeMillis = 0L;

        private MinigameSession(Player player, FishHook hook, EquipmentSlot rodHand, int luck,
                                FishBait activeBait, FishSpecies species, String habitatName,
                                ItemStack bonusTreasure, boolean lavaFishing) {
            this.player = player;
            this.hook = hook;
            this.rodHand = rodHand;
            this.luck = luck;
            this.activeBait = activeBait;
            this.species = species;
            this.habitatName = habitatName;
            this.bonusTreasure = bonusTreasure;
            this.lavaFishing = lavaFishing;
            FishRarity rarity = species.rarity();
            this.totalRounds = rarity.rounds();
            this.zoneHalfWidth = rarity.zoneHalfWidth();
            this.speed = activeBait == FishBait.SWIFT ? rarity.cursorSpeed() * 0.90 : rarity.cursorSpeed();
            this.maxMisses = rarity.maxMisses();
        }
    }
}
