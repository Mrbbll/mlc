package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.management.pvp.BotSession;
import com.mlc.mlcbot.management.pvp.BotTargets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.SplashPotion;
import org.bukkit.entity.ThrownExpBottle;
import org.bukkit.entity.WindCharge;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/** Owns the world effects and delayed work of one original combat controller. Main thread only. */
public final class CombatRuntime implements AutoCloseable {
    private static final Map<UUID, CombatRuntime> RUNTIMES = new HashMap<>();
    private static CombatRuntime current;
    private final BotSession session;
    private final Set<BukkitTask> tasks = new HashSet<>();
    private final Map<Block, Change> blocks = new HashMap<>();
    private final Map<UUID, Entity> entities = new HashMap<>();
    private final Set<UUID> crystals = new HashSet<>();
    private boolean closed;

    public CombatRuntime(BotSession session) {
        this.session = session;
        RUNTIMES.put(session.handle.getUUID(), this);
    }

    public void run(Runnable action) {
        if (closed) return;
        CombatRuntime previous = current;
        current = this;
        try { action.run(); } finally { current = previous; }
    }

    /** Includes recursively scheduled actions; closing a bot cancels the entire action chain. */
    public static BukkitTask runTaskLater(Plugin plugin, Runnable action, long delay) {
        CombatRuntime runtime = current;
        if (runtime == null) throw new IllegalStateException("Combat action scheduled outside its bot session");
        BukkitTask[] task = new BukkitTask[1];
        UUID scheduledTarget = runtime.session.target;
        task[0] = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            runtime.tasks.remove(task[0]);
            runtime.run(() -> {
                if (scheduledTarget == null || !scheduledTarget.equals(runtime.session.target)) return;
                Player target = Bukkit.getPlayer(scheduledTarget);
                Player bot = runtime.session.handle.getBukkitEntity();
                if (!bot.isValid() || bot.isDead() || !BotTargets.isEligible(bot, target)) return;
                try { action.run(); }
                catch (RuntimeException failure) {
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "mlc-bot 延迟策略失败，已停止该机器人", failure);
                    runtime.close();
                }
            });
        }, delay);
        runtime.tasks.add(task[0]);
        return task[0];
    }

    public boolean isClosed() { return closed; }
    public boolean ownsCrystal(UUID id) { return crystals.contains(id); }

    public static boolean place(Player bot, Block block, Material material) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || !loaded(block) || !block.getWorld().getWorldBorder().isInside(block.getLocation())
                || runtime.blocks.size() >= 256 && !runtime.blocks.containsKey(block)) return false;
        HeldItem held = held(bot, material);
        if (held == null) return false;
        BlockState old = block.getState();
        block.setType(material, false);
        ItemStack handItem = held.item().clone();
        BlockPlaceEvent event = new BlockPlaceEvent(block, old, block.getRelative(BlockFace.DOWN),
                handItem, bot, true, EquipmentSlot.HAND);
        try { Bukkit.getPluginManager().callEvent(event); }
        catch (RuntimeException | LinkageError failure) {
            if (block.getType() == material) old.update(true, false);
            throw failure;
        }
        if (event.isCancelled() || !event.canBuild() || block.getType() != material
                || !held.item().equals(event.getItemInHand())
                || !consume(bot, held)) {
            if (block.getType() == material) old.update(true, false);
            return false;
        }
        runtime.record(block, old);
        return true;
    }

    public static EnderCrystal spawnCrystal(Player bot, Location at) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime != null) runtime.pruneEntities();
        if (runtime == null || runtime.closed || runtime.entities.size() >= 128) return null;
        HeldItem held = held(bot, Material.END_CRYSTAL);
        if (held == null) return null;
        Block base = at.clone().add(0, -1, 0).getBlock();
        if (!loaded(base) || !interact(bot, base, Material.END_CRYSTAL)) return null;
        EnderCrystal crystal = at.getWorld().spawn(at, EnderCrystal.class, entity -> {
            entity.setShowingBottom(false);
            entity.setPersistent(false);
        });
        if (!crystal.isValid() || !consume(bot, held)) { crystal.remove(); return null; }
        runtime.track(crystal);
        runtime.crystals.add(crystal.getUniqueId());
        return crystal;
    }

    public static EnderPearl launchPearl(Player bot, Vector velocity) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed) return null;
        HeldItem held = held(bot, Material.ENDER_PEARL);
        if (held == null) return null;
        EnderPearl pearl = bot.launchProjectile(EnderPearl.class, velocity);
        if (pearl == null || !pearl.isValid()) return null;
        if (!consume(bot, held)) { pearl.remove(); return null; }
        return pearl;
    }

    public static WindCharge launchWindCharge(Player bot, Vector velocity) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed) return null;
        HeldItem held = held(bot, Material.WIND_CHARGE);
        if (held == null) return null;
        WindCharge charge = bot.launchProjectile(WindCharge.class, velocity);
        if (charge == null || !charge.isValid()) return null;
        if (!consume(bot, held)) { charge.remove(); return null; }
        return charge;
    }

    public static SplashPotion launchSplashPotion(Player bot, int slot, ItemStack potionTemplate, Vector velocity) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || potionTemplate == null) return null;
        ItemStack current = bot.getInventory().getItem(slot);
        if (current == null || current.getType() != Material.SPLASH_POTION || current.getAmount() < 1) return null;
        SplashPotion thrown = bot.launchProjectile(SplashPotion.class, velocity);
        if (thrown == null || !thrown.isValid()) return null;
        ItemStack thrownItem = potionTemplate.clone();
        thrownItem.setAmount(1);
        thrown.setItem(thrownItem);
        if (current.getAmount() <= 1) bot.getInventory().setItem(slot, null);
        else current.setAmount(current.getAmount() - 1);
        return thrown;
    }

    public static ThrownExpBottle launchExpBottle(Player bot, Vector velocity) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed) return null;
        HeldItem held = held(bot, Material.EXPERIENCE_BOTTLE);
        if (held == null) return null;
        ThrownExpBottle bottle = bot.launchProjectile(ThrownExpBottle.class, velocity);
        if (bottle == null || !bottle.isValid()) return null;
        if (!consume(bot, held)) { bottle.remove(); return null; }
        return bottle;
    }

    public static boolean placeWater(Player bot, Block block) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || !loaded(block)
                || !block.getWorld().getWorldBorder().isInside(block.getLocation())
                || (runtime.blocks.size() >= 256 && !runtime.blocks.containsKey(block))) return false;
        int bucketSlot = AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.WATER_BUCKET);
        if (bucketSlot < 0) return false;
        BlockState old = block.getState();
        block.setType(Material.WATER, true);
        BlockPlaceEvent event = new BlockPlaceEvent(block, old, block.getRelative(BlockFace.DOWN),
                new ItemStack(Material.WATER_BUCKET), bot, true, EquipmentSlot.HAND);
        try { Bukkit.getPluginManager().callEvent(event); }
        catch (RuntimeException | LinkageError failure) {
            if (block.getType() == Material.WATER) old.update(true, false);
            throw failure;
        }
        if (event.isCancelled() || !event.canBuild() || block.getType() != Material.WATER) {
            if (block.getType() == Material.WATER) old.update(true, false);
            return false;
        }
        bot.getInventory().setItem(bucketSlot, new ItemStack(Material.BUCKET));
        runtime.record(block, old);
        return true;
    }

    public static boolean pickupWater(Player bot, Block block) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || !loaded(block)) return false;
        if (block.getType() != Material.WATER) return false;
        if (!interact(bot, block, Material.BUCKET)) return false;
        BlockState old = block.getState();
        block.setType(Material.AIR, true);
        int empty = AimSteeringHelper.findInventorySlot(bot.getInventory(), Material.BUCKET);
        if (empty >= 0) bot.getInventory().setItem(empty, new ItemStack(Material.WATER_BUCKET));
        runtime.record(block, old);
        return true;
    }

    public static ExplosiveMinecart spawnTntMinecart(Player bot, Block railBlock) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime != null) runtime.pruneEntities();
        if (runtime == null || runtime.closed || runtime.entities.size() >= 128 || !loaded(railBlock)) return null;
        HeldItem held = held(bot, Material.TNT_MINECART);
        if (held == null) return null;
        if (!interact(bot, railBlock, Material.TNT_MINECART)) return null;
        Location spawnAt = railBlock.getLocation().add(0.5, 0.15, 0.5);
        ExplosiveMinecart cart = railBlock.getWorld().spawn(spawnAt, ExplosiveMinecart.class, entity -> entity.setPersistent(false));
        if (!cart.isValid() || !consume(bot, held)) {
            cart.remove();
            return null;
        }
        runtime.track(cart);
        return cart;
    }

    public static boolean boostElytraFirework(Player bot) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || !bot.isGliding()) return false;
        HeldItem held = held(bot, Material.FIREWORK_ROCKET);
        if (held == null) return false;
        Vector look = bot.getEyeLocation().getDirection();
        if (look.lengthSquared() < 1e-4) look = new Vector(0, 0.2, 1);
        look.normalize();
        Vector current = bot.getVelocity();
        Vector boosted = current.multiply(0.5).add(look.multiply(1.45));
        bot.setVelocity(boosted);
        Firework fw = bot.getWorld().spawn(bot.getLocation(), Firework.class, entity -> {
            entity.setPersistent(false);
            entity.setAttachedTo(bot);
            entity.setTicksToDetonate(18);
        });
        runtime.track(fw);
        if (!consume(bot, held)) {
            fw.remove();
            return false;
        }
        return true;
    }

    public static void trackProjectile(Projectile entity) {
        if (entity.getShooter() instanceof Player player) {
            CombatRuntime runtime = RUNTIMES.get(player.getUniqueId());
            if (runtime != null) runtime.track(entity);
        }
    }

    private void track(Entity entity) {
        pruneEntities();
        entity.setPersistent(false);
        entities.put(entity.getUniqueId(), entity);
    }

    private void pruneEntities() {
        entities.values().removeIf(item -> !item.isValid());
        crystals.retainAll(entities.keySet());
    }

    public static boolean charge(Player bot, Block block) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || !loaded(block)
                || runtime.blocks.size() >= 256 && !runtime.blocks.containsKey(block)
                || !(block.getBlockData() instanceof RespawnAnchor anchor)) return false;
        HeldItem held = held(bot, Material.GLOWSTONE);
        if (held == null) return false;
        BlockData before = block.getBlockData().clone();
        if (!interact(bot, block, Material.GLOWSTONE)) return false;
        if (!before.equals(block.getBlockData())) return false;
        BlockState old = block.getState();
        if (anchor.getCharges() < 1 && !consume(bot, held)) return false;
        anchor.setCharges(Math.max(1, anchor.getCharges()));
        block.setBlockData(anchor, false);
        runtime.record(block, old);
        return true;
    }

    public static boolean breakBlock(Player bot, Block block) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || !loaded(block)
                || runtime.blocks.size() >= 256 && !runtime.blocks.containsKey(block)) return false;
        BlockState old = block.getState();
        if (!bot.breakBlock(block)) return false;
        runtime.record(block, old);
        return true;
    }

    public static boolean explodeAnchor(Player bot, Block anchor, Location center) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        if (runtime == null || runtime.closed || !loaded(anchor) || !interact(bot, anchor, Material.NETHERITE_SWORD)) return false;
        BlockState old = anchor.getState();
        anchor.setType(Material.AIR, false);
        // Keep native explosion damage/knockback and protection events, with an identifiable bot source.
        boolean exploded = center.getWorld().createExplosion(center, 5.0F, false, true, bot);
        if (!exploded && anchor.getType().isAir()) old.update(true, false);
        runtime.record(anchor, old);
        return exploded;
    }

    private static boolean interact(Player bot, Block block, Material item) {
        CombatRuntime runtime = RUNTIMES.get(bot.getUniqueId());
        ItemStack used = runtime != null && runtime.session.finiteSupplies
                ? bot.getInventory().getItemInMainHand().clone() : new ItemStack(item);
        // Use OFF_HAND so FAWE's WorldEditListener skips Vault/LuckPerms lookups for embedded bots while region protection still runs.
        PlayerInteractEvent event = new PlayerInteractEvent(bot, Action.RIGHT_CLICK_BLOCK,
                used, block, BlockFace.UP, EquipmentSlot.OFF_HAND);
        Bukkit.getPluginManager().callEvent(event);
        return event.useInteractedBlock() != Event.Result.DENY && event.useItemInHand() != Event.Result.DENY;
    }

    private void record(Block block, BlockState old) {
        if (session.finiteSupplies) return;
        Change previous = blocks.get(block);
        BlockState original = previous == null ? old : previous.original();
        if (original.getBlockData().equals(block.getBlockData())) blocks.remove(block);
        else blocks.put(block, new Change(original, block.getBlockData().clone()));
    }

    private static boolean loaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private record HeldItem(int slot, ItemStack item) { }

    private static HeldItem held(Player bot, Material material) {
        int slot = bot.getInventory().getHeldItemSlot();
        ItemStack item = bot.getInventory().getItem(slot);
        if (item == null || item.getType() != material || item.getAmount() < 1) {
            int found = -1;
            ItemStack[] contents = bot.getInventory().getStorageContents();
            for (int i = 0; i < contents.length; i++) {
                if (contents[i] != null && contents[i].getType() == material && contents[i].getAmount() > 0) { found = i; break; }
            }
            if (found < 0) return null;
            if (found < 9) {
                slot = found;
                bot.getInventory().setHeldItemSlot(slot);
            } else {
                ItemStack selected = bot.getInventory().getItem(slot);
                bot.getInventory().setItem(slot, bot.getInventory().getItem(found));
                bot.getInventory().setItem(found, selected);
            }
            item = bot.getInventory().getItem(slot);
        }
        return new HeldItem(slot, item.clone());
    }

    private static boolean consume(Player bot, HeldItem held) {
        ItemStack current = bot.getInventory().getItem(held.slot());
        if (bot.getInventory().getHeldItemSlot() != held.slot() || current == null || !current.equals(held.item())) return false;
        if (current.getAmount() == 1) bot.getInventory().setItem(held.slot(), null);
        else current.setAmount(current.getAmount() - 1);
        return true;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        RUNTIMES.remove(session.handle.getUUID());
        cancelActions();
        for (Entity entity : entities.values()) if (entity.isValid()) entity.remove();
        entities.clear();
        for (var entry : blocks.entrySet()) {
            Block block = entry.getKey();
            Change change = entry.getValue();
            if (loaded(block) && block.getBlockData().equals(change.expected())) change.original().update(true, false);
        }
        blocks.clear();
        crystals.clear();
    }

    public void cancelActions() {
        for (BukkitTask task : new ArrayList<>(tasks)) task.cancel();
        tasks.clear();
    }

    private record Change(BlockState original, BlockData expected) {}
}
