package com.mlc.mlc.mlcmain.fish;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.particle.type.ParticleTypes;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMoveAndRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerParticle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import static com.mlc.mlc.Mlc.miniMessage;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** 原版钓鱼的视觉效果：随机假下沉、真实咬钩提示和鱼靠近水花过滤。 */
public final class FishingEffects {
    private static final int FAKE_MIN_TICKS = 40;
    private static final int FAKE_MAX_TICKS = 130;
    private static final int FAKE_ANIMATION_TICKS = 14;
    private static final double FAKE_DEPTH = 0.55;
    private static final double WAKE_RADIUS_SQUARED = 100.0;
    private static final Title.Times BITE_TIMES = Title.Times.times(
            Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(200));

    private final JavaPlugin plugin;
    private final Map<UUID, FloatState> hooks = new HashMap<>();
    // 发包监听器可能运行在网络线程，因此只读取主线程生成的不可变快照。
    private volatile Map<UUID, List<HookPosition>> viewerHooks = Map.of();
    private volatile Map<UUID, Integer> fakeHookIds = Map.of();
    private BukkitTask ticker;
    private final PacketListenerAbstract packetListener = new PacketListenerAbstract() {
        @Override
        public void onPacketSend(PacketSendEvent event) {
            Player viewer = event.getPlayer();
            if (viewer == null) return;
            var packetType = event.getPacketType();
            if (packetType == PacketType.Play.Server.PARTICLE) {
                handleParticleFilter(event, viewer);
                return;
            }
            Integer suppressedEntityId = fakeHookIds.get(viewer.getUniqueId());
            if (suppressedEntityId == null) return;

            int entityId;
            if (packetType == PacketType.Play.Server.ENTITY_POSITION_SYNC) {
                entityId = new WrapperPlayServerEntityPositionSync(event).getId();
            } else if (packetType == PacketType.Play.Server.ENTITY_TELEPORT) {
                entityId = new WrapperPlayServerEntityTeleport(event).getEntityId();
            } else if (packetType == PacketType.Play.Server.ENTITY_RELATIVE_MOVE) {
                entityId = new WrapperPlayServerEntityRelativeMove(event).getEntityId();
            } else if (packetType == PacketType.Play.Server.ENTITY_RELATIVE_MOVE_AND_ROTATION) {
                entityId = new WrapperPlayServerEntityRelativeMoveAndRotation(event).getEntityId();
            } else if (packetType == PacketType.Play.Server.ENTITY_VELOCITY) {
                entityId = new WrapperPlayServerEntityVelocity(event).getEntityId();
            } else {
                return;
            }
            if (entityId == suppressedEntityId) {
                event.setCancelled(true);
            }
        }

        private void handleParticleFilter(PacketSendEvent event, Player viewer) {
            List<HookPosition> positions = viewerHooks.get(viewer.getUniqueId());
            if (positions == null) return;
            WrapperPlayServerParticle packet = new WrapperPlayServerParticle(event);
            // 原版靠近阶段会发 FISHING 水波、单个 BUBBLE，以及少量 SPLASH。
            // 按类型、数量和速度识别；咬钩时的粒子数量和速度不同，继续保留。
            var type = packet.getParticle().getType();
            ApproachType kind = type == ParticleTypes.FISHING ? ApproachType.FISHING
                    : type == ParticleTypes.BUBBLE ? ApproachType.BUBBLE
                    : type == ParticleTypes.SPLASH ? ApproachType.SPLASH : ApproachType.OTHER;
            if (!isApproachParticle(kind, packet.getParticleCount(), packet.getMaxSpeed())) return;
            Vector3d point = packet.getPosition();
            for (HookPosition hook : positions) {
                double dx = point.getX() - hook.x();
                double dy = point.getY() - hook.y();
                double dz = point.getZ() - hook.z();
                if (dx * dx + dy * dy + dz * dz <= WAKE_RADIUS_SQUARED) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    };

    public FishingEffects(JavaPlugin plugin) {
        this.plugin = plugin;
        PacketEvents.getAPI().getEventManager().registerListener(packetListener);
    }

    /** 抛竿事件发生在实体加入世界之前，首次检查留到下一个 tick。 */
    public void cast(Player player, FishHook hook) {
        cast(player, hook, EquipmentSlot.HAND);
    }

    public void cast(Player player, FishHook hook, EquipmentSlot rodHand) {
        hooks.put(player.getUniqueId(), new FloatState(player, hook, rodHand == null ? EquipmentSlot.HAND : rodHand, nextDelay()));
        ensureTicker();
    }

    public boolean isLavaBiting(Player player, FishHook hook) {
        if (player == null) return false;
        FloatState state = hooks.get(player.getUniqueId());
        return state != null
                && state.inLavaMode
                && !state.paused
                && state.lavaBiteTicks > 0
                && (hook == null || state.hook.getUniqueId().equals(hook.getUniqueId()));
    }

    public boolean isLavaHook(Player player, FishHook hook) {
        if (player == null) return false;
        FloatState state = hooks.get(player.getUniqueId());
        return state != null
                && state.inLavaMode
                && (hook == null || state.hook.getUniqueId().equals(hook.getUniqueId()));
    }

    /** 仅响应真正的原版咬钩事件；不会取消事件或修改其战利品。 */
    public void bite(Player player, FishHook hook) {
        FloatState state = hooks.get(player.getUniqueId());
        // 标题直接依据真实事件发送，不依赖视觉效果的追踪状态。
        if (state != null && state.hook.getUniqueId().equals(hook.getUniqueId())) {
            // 原版咬钩窗口为 20～40 tick，避免在这段时间叠加假的下沉。
            if (state.fakeTicks > 0) {
                state.fakeTicks = 0;
                resetVisualPosition(state);
            }
            state.delay = 60 + nextDelay();
        }
        player.showTitle(Title.title(Component.text("鱼咬钩了！", NamedTextColor.GOLD),
                Component.text("右键收竿", NamedTextColor.YELLOW), BITE_TIMES));
    }

    /** 进入小游戏时暂停假下沉并复位鱼漂、清除咬钩标题。 */
    public void pause(Player player) {
        FloatState state = hooks.get(player.getUniqueId());
        if (state != null) {
            state.paused = true;
            state.lavaBiteTicks = 0;
            if (state.inLavaMode && state.hook.isValid()) {
                state.hook.setVelocity(new Vector(0.0, 0.0, 0.0));
            }
            if (state.fakeTicks > 0) {
                state.fakeTicks = 0;
                resetVisualPosition(state);
            }
        }
        player.clearTitle();
        syncFakeHookSnapshot();
    }

    public void remove(Player player) {
        FloatState removed = hooks.remove(player.getUniqueId());
        if (removed != null && removed.fakeTicks > 0 && removed.hook.isValid()) {
            resetVisualPosition(removed);
        }
        if (hooks.isEmpty()) {
            if (!viewerHooks.isEmpty()) viewerHooks = Map.of();
            if (!fakeHookIds.isEmpty()) fakeHookIds = Map.of();
            stopTickerIfIdle();
            return;
        }
        syncFakeHookSnapshot();
    }

    public void shutdown() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        PacketEvents.getAPI().getEventManager().unregisterListener(packetListener);
        hooks.clear();
        viewerHooks = Map.of();
        fakeHookIds = Map.of();
    }

    private void ensureTicker() {
        if (ticker == null) {
            ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    private void stopTickerIfIdle() {
        if (hooks.isEmpty() && ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    private void tick() {
        if (hooks.isEmpty()) {
            if (!viewerHooks.isEmpty()) viewerHooks = Map.of();
            if (!fakeHookIds.isEmpty()) fakeHookIds = Map.of();
            stopTickerIfIdle();
            return;
        }
        Map<UUID, List<HookPosition>> worlds = new HashMap<>();
        hooks.values().removeIf(state -> {
            FishHook hook = state.hook;
            if (!hook.isValid() || hook.isDead()) return true;
            Location location = hook.getLocation();
            if (!state.inLavaMode) {
                worlds.computeIfAbsent(location.getWorld().getUID(), ignored -> new ArrayList<>())
                        .add(new HookPosition(location.getX(), location.getY(), location.getZ()));
            } else if (hook.getFireTicks() > 0) {
                hook.setFireTicks(0);
            }
            if (state.paused) return false;

            if (!state.inLavaMode && isHookInLava(location)) {
                ItemStack rod = state.player.getInventory().getItem(state.rodHand);
                EquipmentSlot baitHand = state.rodHand == EquipmentSlot.HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
                FishBait bait = FishBait.fromItem(state.player.getInventory().getItem(baitHand));
                if (!FishItemFactory.isNetheriteRod(rod) || bait != FishBait.HEATPROOF) {
                    if (!state.warnedMissingGear) {
                        state.warnedMissingGear = true;
                        state.player.sendActionBar(miniMessage.deserialize(
                                "<#ff7b39>岩浆太烫了！需手持 <#ffd166>下界合金钓竿 <#ff7b39>并副手携带 <#ffd166>耐高温鱼饵"));
                    }
                    return false;
                }
                state.inLavaMode = true;
                state.lavaSurfaceY = findLavaSurfaceY(location);
                state.lavaWaitTicks = rollLavaWaitTicks(rod);
                state.lavaBiteTicks = 0;
                state.lavaTickAge = 0;
                hook.setInvulnerable(true);
                hook.setVisualFire(TriState.FALSE);
                hook.setFireTicks(0);
                hook.setGravity(false);
                hook.setVelocity(new Vector(0.0, 0.0, 0.0));
                Location surfLoc = location.clone();
                surfLoc.setY(state.lavaSurfaceY);
                hook.teleport(surfLoc);
                return false;
            }

            if (state.inLavaMode) {
                return tickLavaHook(state, hook, location);
            }

            if (state.fakeTicks > 0) {
                int elapsed = FAKE_ANIMATION_TICKS - state.fakeTicks + 1;
                double offset = fakeOffset(elapsed);
                double prevOffset = elapsed == 1 ? 0.0 : fakeOffset(elapsed - 1);
                sendVisualMotion(state, offset, offset - prevOffset);
                state.fakeTicks--;
                if (state.fakeTicks == 0) {
                    resetVisualPosition(state);
                }
            } else if (hook.getState() == FishHook.HookState.BOBBING && --state.delay <= 0) {
                state.fakeTicks = FAKE_ANIMATION_TICKS;
                state.delay = nextDelay();
                // 首帧立刻同步到当前tick，避免延迟感
                double firstOffset = fakeOffset(1);
                sendVisualMotion(state, firstOffset, -0.35);
                playFakeEffects(state, location);
                state.fakeTicks--;
            }
            return false;
        });
        if (hooks.isEmpty()) {
            if (!viewerHooks.isEmpty()) viewerHooks = Map.of();
            if (!fakeHookIds.isEmpty()) fakeHookIds = Map.of();
            stopTickerIfIdle();
            return;
        }
        Map<UUID, List<HookPosition>> snapshot = new HashMap<>();
        if (!worlds.isEmpty()) {
            for (Player viewer : Bukkit.getOnlinePlayers()) {
                List<HookPosition> positions = worlds.get(viewer.getWorld().getUID());
                if (positions != null) snapshot.put(viewer.getUniqueId(), List.copyOf(positions));
            }
        }
        viewerHooks = snapshot.isEmpty() ? Map.of() : Map.copyOf(snapshot);
        syncFakeHookSnapshot();
    }

    private void syncFakeHookSnapshot() {
        if (hooks.isEmpty()) {
            if (!fakeHookIds.isEmpty()) fakeHookIds = Map.of();
            return;
        }
        Map<UUID, Integer> active = null;
        for (var entry : hooks.entrySet()) {
            FloatState state = entry.getValue();
            if (state.fakeTicks > 0 && state.hook.isValid()) {
                if (active == null) active = new HashMap<>();
                active.put(entry.getKey(), state.hook.getEntityId());
            }
        }
        fakeHookIds = active == null ? Map.of() : Map.copyOf(active);
    }

    private static void playFakeEffects(FloatState state, Location location) {
        state.player.spawnParticle(Particle.SPLASH, location.getX(), location.getY() + 0.08, location.getZ(),
                8, 0.18, 0.05, 0.18, 0.04);
        state.player.spawnParticle(Particle.BUBBLE, location.getX(), location.getY() - 0.1, location.getZ(),
                4, 0.12, 0.05, 0.12, 0.02);
        state.player.playSound(location, Sound.ENTITY_FISHING_BOBBER_SPLASH, 0.35f, 1.25f);
    }

    /** 给客户端发送临时位置与下沉速度；不触发自身监听器。 */
    private static void sendVisualMotion(FloatState state, double yOffset, double yVelocity) {
        Location location = state.hook.getLocation();
        int entityId = state.hook.getEntityId();
        var pm = PacketEvents.getAPI().getPlayerManager();
        pm.sendPacketSilently(state.player,
                new WrapperPlayServerEntityTeleport(entityId,
                        new Vector3d(location.getX(), location.getY() + yOffset, location.getZ()),
                        location.getYaw(), location.getPitch(), false));
        pm.sendPacketSilently(state.player,
                new WrapperPlayServerEntityVelocity(entityId, new Vector3d(0.0, yVelocity, 0.0)));
    }

    /** 恢复客户端鱼漂真实坐标与零速度。 */
    private static void resetVisualPosition(FloatState state) {
        if (!state.player.isOnline() || !state.hook.isValid()) return;
        Location location = state.hook.getLocation();
        int entityId = state.hook.getEntityId();
        var pm = PacketEvents.getAPI().getPlayerManager();
        pm.sendPacketSilently(state.player,
                new WrapperPlayServerEntityTeleport(entityId,
                        new Vector3d(location.getX(), location.getY(), location.getZ()),
                        location.getYaw(), location.getPitch(), state.hook.isOnGround()));
        pm.sendPacketSilently(state.player,
                new WrapperPlayServerEntityVelocity(entityId, new Vector3d(0.0, 0.0, 0.0)));
    }

    /** 下沉后上浮，最后一帧回到服务端的真实位置。 */
    static double fakeOffset(int elapsed) {
        return -FAKE_DEPTH * Math.sin(Math.PI * elapsed / FAKE_ANIMATION_TICKS);
    }

    /** 识别原版鱼靠近阶段的三种粒子，避免误过滤咬钩时的水花。 */
    enum ApproachType { FISHING, BUBBLE, SPLASH, OTHER }

    static boolean isApproachParticle(ApproachType type, int count, float speed) {
        return (type == ApproachType.FISHING && count == 0)
                || (type == ApproachType.BUBBLE && count == 1 && speed == 0.0f)
                || (type == ApproachType.SPLASH && (count == 2 || count == 3) && speed == 0.0f);
    }

    private boolean tickLavaHook(FloatState state, FishHook hook, Location location) {
        Player player = state.player;
        if (!player.isOnline() || player.isDead() || !player.getWorld().equals(location.getWorld())
                || player.getLocation().distanceSquared(location) > 36.0 * 36.0) {
            hook.remove();
            return true;
        }
        ItemStack rod = player.getInventory().getItem(state.rodHand);
        EquipmentSlot baitHand = state.rodHand == EquipmentSlot.HAND ? EquipmentSlot.OFF_HAND : EquipmentSlot.HAND;
        if (!FishItemFactory.isNetheriteRod(rod)
                || FishBait.fromItem(player.getInventory().getItem(baitHand)) != FishBait.HEATPROOF
                || !isHookNearLava(location, state.lavaSurfaceY)) {
            exitLavaMode(state, hook);
            return false;
        }

        state.lavaTickAge++;
        World world = location.getWorld();

        if (state.lavaBiteTicks > 0) {
            state.lavaBiteTicks--;
            double targetY = state.lavaSurfaceY - 0.28 + 0.08 * Math.sin(state.lavaTickAge * 0.8);
            hook.setVelocity(new Vector(0.0, (targetY - location.getY()) * 0.45, 0.0));
            if (state.lavaTickAge % 3 == 0) {
                world.spawnParticle(Particle.LAVA, location.getX(), state.lavaSurfaceY + 0.05, location.getZ(),
                        2, 0.15, 0.05, 0.15, 0.02);
                world.spawnParticle(Particle.FLAME, location.getX(), state.lavaSurfaceY + 0.1, location.getZ(),
                        3, 0.16, 0.05, 0.16, 0.02);
            }
            if (state.lavaBiteTicks == 0) {
                state.lavaWaitTicks = rollLavaWaitTicks(rod);
                player.sendActionBar(miniMessage.deserialize("<#aab8b0>岩浆中的鱼松口游走了……"));
            }
            return false;
        }

        if (state.fakeTicks > 0) {
            int elapsed = FAKE_ANIMATION_TICKS - state.fakeTicks + 1;
            double offset = fakeOffset(elapsed);
            double prevOffset = elapsed == 1 ? 0.0 : fakeOffset(elapsed - 1);
            sendVisualMotion(state, offset, offset - prevOffset);
            state.fakeTicks--;
            if (state.fakeTicks == 0) {
                resetVisualPosition(state);
            }
        } else if (state.lavaWaitTicks > 60 && --state.delay <= 0) {
            state.fakeTicks = FAKE_ANIMATION_TICKS;
            state.delay = nextDelay();
            double firstOffset = fakeOffset(1);
            sendVisualMotion(state, firstOffset, -0.35);
            player.spawnParticle(Particle.LAVA, location.getX(), state.lavaSurfaceY + 0.06, location.getZ(),
                    3, 0.14, 0.04, 0.14, 0.02);
            player.playSound(location, Sound.BLOCK_LAVA_POP, 0.35f, 1.2f);
            state.fakeTicks--;
        }

        if (state.fakeTicks == 0) {
            double targetY = state.lavaSurfaceY + 0.04 * Math.sin(state.lavaTickAge * 0.16);
            hook.setVelocity(new Vector(0.0, (targetY - location.getY()) * 0.35, 0.0));
        }
        if (state.lavaTickAge % 8 == 0) {
            world.spawnParticle(Particle.SMOKE, location.getX(), state.lavaSurfaceY + 0.08, location.getZ(),
                    1, 0.08, 0.03, 0.08, 0.01);
        }

        state.lavaWaitTicks--;
        if (state.lavaWaitTicks <= 0) {
            if (state.fakeTicks > 0) {
                state.fakeTicks = 0;
                resetVisualPosition(state);
            }
            state.delay = 60 + nextDelay();
            state.lavaBiteTicks = 45;
            player.playSound(location, Sound.BLOCK_LAVA_POP, 1.0f, 0.8f);
            player.playSound(location, Sound.ENTITY_FISHING_BOBBER_SPLASH, 0.7f, 0.7f);
            world.spawnParticle(Particle.LAVA, location.getX(), state.lavaSurfaceY + 0.1, location.getZ(),
                    8, 0.2, 0.05, 0.2, 0.05);
            world.spawnParticle(Particle.FLAME, location.getX(), state.lavaSurfaceY + 0.12, location.getZ(),
                    12, 0.22, 0.06, 0.22, 0.04);
            player.showTitle(Title.title(miniMessage.deserialize("<#ff7b39>岩浆中有鱼咬钩！"),
                    Component.text("右键收竿", NamedTextColor.YELLOW), BITE_TIMES));
        }
        return false;
    }

    private static void exitLavaMode(FloatState state, FishHook hook) {
        if (state.fakeTicks > 0) {
            state.fakeTicks = 0;
            resetVisualPosition(state);
        }
        hook.setGravity(true);
        hook.setInvulnerable(false);
        hook.setVisualFire(TriState.NOT_SET);
        state.inLavaMode = false;
        state.lavaBiteTicks = 0;
    }

    private static boolean isHookInLava(Location loc) {
        World world = loc.getWorld();
        if (world == null) return false;
        int bx = loc.getBlockX();
        int bz = loc.getBlockZ();
        int by = loc.getBlockY();
        if (world.getBlockAt(bx, by, bz).getType() == Material.LAVA) return true;
        int aboveY = (int) Math.floor(loc.getY() + 0.35);
        if (aboveY != by && world.getBlockAt(bx, aboveY, bz).getType() == Material.LAVA) return true;
        int belowY = (int) Math.floor(loc.getY() - 0.25);
        return belowY != by && world.getBlockAt(bx, belowY, bz).getType() == Material.LAVA;
    }

    private static boolean isHookNearLava(Location loc, double surfaceY) {
        if (loc.getWorld() == null) return false;
        if (Math.abs(loc.getY() - surfaceY) > 2.0) return false;
        int bx = loc.getBlockX();
        int bz = loc.getBlockZ();
        int by = (int) Math.floor(surfaceY - 0.1);
        World world = loc.getWorld();
        return world.getBlockAt(bx, by, bz).getType() == Material.LAVA
                || world.getBlockAt(bx, by - 1, bz).getType() == Material.LAVA;
    }

    private static double findLavaSurfaceY(Location loc) {
        World world = loc.getWorld();
        int x = loc.getBlockX();
        int z = loc.getBlockZ();
        int y = loc.getBlockY();
        if (world.getBlockAt(x, y, z).getType() != Material.LAVA && world.getBlockAt(x, y - 1, z).getType() == Material.LAVA) {
            y = y - 1;
        }
        for (int i = 0; i < 5; i++) {
            if (world.getBlockAt(x, y + 1, z).getType() == Material.LAVA) {
                y++;
            } else {
                break;
            }
        }
        return y + 0.88;
    }

    private static int rollLavaWaitTicks(ItemStack rod) {
        int lure = rod != null ? rod.getEnchantmentLevel(Enchantment.LURE) : 0;
        int base = ThreadLocalRandom.current().nextInt(100, 321);
        return Math.max(40, base - lure * 45);
    }

    private static int nextDelay() {
        return ThreadLocalRandom.current().nextInt(FAKE_MIN_TICKS, FAKE_MAX_TICKS + 1);
    }

    private static final class FloatState {
        private final Player player;
        private final FishHook hook;
        private final EquipmentSlot rodHand;
        private int delay;
        private int fakeTicks;
        private boolean paused;
        private boolean inLavaMode;
        private boolean warnedMissingGear;
        private double lavaSurfaceY;
        private int lavaWaitTicks;
        private int lavaBiteTicks;
        private int lavaTickAge;

        private FloatState(Player player, FishHook hook, EquipmentSlot rodHand, int delay) {
            this.player = player;
            this.hook = hook;
            this.rodHand = rodHand;
            this.delay = delay;
        }
    }

    private record HookPosition(double x, double y, double z) {}
}
