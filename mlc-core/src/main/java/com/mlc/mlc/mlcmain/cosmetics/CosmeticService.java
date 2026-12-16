package com.mlc.mlc.mlcmain.cosmetics;

import com.mlc.mlc.mlcmain.dialog.ExperienceMode;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRotation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPassengers;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.AuraCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.BackCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.SlotType;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.TrailCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticStore.Profile;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DyedItemColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import static com.mlc.mlc.Mlc.instance;

/**
 * 时装中心渲染服务：
 * - 背饰：通过 PacketEvents 客户端隐形标记盔甲架骑乘玩家 + 头部穿戴；
 * - 光环：原版非粉尘粒子，在玩家附近随机点位生成并自然上升或飘落；
 * - 脚步：原版非粉尘粒子，移动时在脚后生成对应尾迹。
 */
public final class CosmeticService implements Listener {
    // 避开 BalloonVisual 从 -2 递减的实体 ID 范围，避免冲突。
    private static final AtomicInteger IDS = new AtomicInteger(-100_000);

    // Entity / ArmorStand metadata indices (Minecraft 26.3)
    private static final int ENTITY_SHARED_FLAGS = 0;
    private static final byte ENTITY_FLAG_INVISIBLE = 0x20;
    private static final int ARMOR_STAND_CLIENT_FLAGS = 15;
    private static final byte ARMOR_STAND_NO_BASEPLATE_MARKER = 0x08 | 0x10;

    private static final float MIN_YAW_DELTA = 2.0f;
    private static final double PARTICLE_RANGE_SQUARED = 40.0 * 40.0;

    private static final Map<UUID, BackVisual> BACK_VISUALS = new HashMap<>();
    private static final Map<UUID, MotionState> MOTION_STATES = new HashMap<>();
    private static final Map<UUID, Map<Integer, Integer>> MOUNTED = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<Integer, int[]>> PASSENGERS = new ConcurrentHashMap<>();

    private static BukkitTask tickTask;
    private static int tickCounter;

    private static final PacketListenerAbstract PASSENGER_LISTENER = new PacketListenerAbstract() {
        @Override
        public void onPacketSend(PacketSendEvent event) {
            if (event.getPacketType() != PacketType.Play.Server.SET_PASSENGERS) return;
            Player viewer = event.getPlayer();
            if (viewer == null) return;
            UUID viewerId = viewer.getUniqueId();
            WrapperPlayServerSetPassengers packet = new WrapperPlayServerSetPassengers(event);
            Integer standId = MOUNTED.getOrDefault(viewerId, Map.of()).get(packet.getEntityId());
            int[] original = packet.getPassengers();
            if (standId != null) {
                original = Arrays.stream(original).filter(id -> id != standId).toArray();
            }
            PASSENGERS.computeIfAbsent(viewerId, ignored -> new ConcurrentHashMap<>())
                    .put(packet.getEntityId(), original);
            if (standId != null) {
                int[] combined = Arrays.copyOf(original, original.length + 1);
                combined[original.length] = standId;
                packet.setPassengers(combined);
                event.markForReEncode(true);
            }
        }
    };

    private static final class BackVisual {
        final int entityId = IDS.getAndDecrement();
        final UUID entityUuid = UUID.randomUUID();
        final UUID worldId;
        final int ownerId;
        final Set<UUID> viewers = new HashSet<>();
        String backId;
        int colorRgb;
        boolean sneaking;
        float lastYaw = Float.NaN;
        com.github.retrooper.packetevents.protocol.item.ItemStack cachedItem;

        BackVisual(Player owner, BackCosmetic back, int colorRgb, boolean sneaking) {
            this.worldId = owner.getWorld().getUID();
            this.ownerId = owner.getEntityId();
            this.backId = back.id();
            this.colorRgb = colorRgb;
            this.sneaking = sneaking;
            this.cachedItem = buildBackItem(back, sneaking, colorRgb);
        }
    }

    private static final class MotionState {
        UUID worldId;
        double lastX;
        double lastZ;
        boolean initialized;
    }

    private CosmeticService() {
    }

    public static void init() {
        PacketEvents.getAPI().getEventManager().registerListener(PASSENGER_LISTENER);
        Bukkit.getPluginManager().registerEvents(new CosmeticService(), instance);
        for (Player player : Bukkit.getOnlinePlayers()) {
            CosmeticStore.get(player);
        }
        if (tickTask == null) {
            tickTask = Bukkit.getScheduler().runTaskTimer(instance, CosmeticService::tick, 1L, 2L);
        }
    }

    public static void shutdown() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        for (UUID owner : Set.copyOf(BACK_VISUALS.keySet())) removeBackVisual(owner);
        PacketEvents.getAPI().getEventManager().unregisterListener(PASSENGER_LISTENER);
        BACK_VISUALS.clear();
        MOTION_STATES.clear();
        MOUNTED.clear();
        PASSENGERS.clear();
        CosmeticStore.clearAllCache();
    }

    public static void refreshPlayer(Player player) {
        if (player == null || !player.isOnline()) return;
        Profile profile = CosmeticStore.get(player);
        if (!shouldShowCosmetics(player)) {
            removeBackVisual(player.getUniqueId());
            MOTION_STATES.remove(player.getUniqueId());
            return;
        }

        BackCosmetic back = CosmeticCatalog.findBack(profile.backId());
        if (back != null && !CosmeticStore.isUnlocked(player, SlotType.BACK, back.id())) {
            CosmeticStore.setBack(player, null);
            back = null;
        }
        if (back == null) {
            removeBackVisual(player.getUniqueId());
            return;
        }

        int colorRgb = profile.effectiveBackColor().asRGB();
        boolean sneaking = player.isSneaking();
        BackVisual current = BACK_VISUALS.get(player.getUniqueId());
        if (current == null
                || !current.worldId.equals(player.getWorld().getUID())
                || current.ownerId != player.getEntityId()) {
            removeBackVisual(player.getUniqueId());
            BACK_VISUALS.put(player.getUniqueId(), new BackVisual(player, back, colorRgb, sneaking));
        } else if (!current.backId.equals(back.id()) || current.colorRgb != colorRgb || current.sneaking != sneaking) {
            current.backId = back.id();
            current.colorRgb = colorRgb;
            current.sneaking = sneaking;
            current.cachedItem = buildBackItem(back, sneaking, colorRgb);
            var equip = new WrapperPlayServerEntityEquipment(current.entityId,
                    List.of(new Equipment(EquipmentSlot.HELMET, current.cachedItem)));
            for (UUID viewerId : List.copyOf(current.viewers)) {
                Player viewer = Bukkit.getPlayer(viewerId);
                if (viewer != null && viewer.isOnline()) {
                    PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, equip);
                }
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        CosmeticStore.get(player);
        Bukkit.getScheduler().runTaskLater(instance, () -> {
            if (player.isOnline()) refreshPlayer(player);
        }, 5L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        removeBackVisual(id);
        for (BackVisual visual : BACK_VISUALS.values()) visual.viewers.remove(id);
        MOTION_STATES.remove(id);
        MOUNTED.remove(id);
        PASSENGERS.remove(id);
        CosmeticStore.unload(id);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        resetViewerAndRefresh(event.getPlayer());
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.isCancelled()) return;
        Bukkit.getScheduler().runTask(instance, () -> {
            if (event.getPlayer().isOnline()) resetViewerAndRefresh(event.getPlayer());
        });
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Bukkit.getScheduler().runTask(instance, () -> {
            if (event.getPlayer().isOnline()) resetViewerAndRefresh(event.getPlayer());
        });
    }

    @EventHandler
    public void onGameMode(PlayerGameModeChangeEvent event) {
        if (event.isCancelled()) return;
        Bukkit.getScheduler().runTask(instance, () -> {
            if (event.getPlayer().isOnline()) refreshPlayer(event.getPlayer());
        });
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent event) {
        if (event.isCancelled()) return;
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(instance, () -> {
            if (player.isOnline()) refreshPlayer(player);
        });
    }

    private static void resetViewerAndRefresh(Player player) {
        UUID id = player.getUniqueId();
        removeBackVisual(id);
        for (BackVisual visual : BACK_VISUALS.values()) {
            if (visual.viewers.remove(id)) destroyEntityIds(player, visual.entityId);
        }
        MOUNTED.remove(id);
        PASSENGERS.remove(id);
        refreshPlayer(player);
    }

    private static void tick() {
        tickCounter++;
        for (Player owner : Bukkit.getOnlinePlayers()) {
            Profile profile = CosmeticStore.get(owner);
            if (!shouldShowCosmetics(owner)) {
                removeBackVisual(owner.getUniqueId());
                MOTION_STATES.remove(owner.getUniqueId());
                continue;
            }
            tickBack(owner, profile);
            tickAuraAndTrail(owner, profile);
        }
    }

    // ============================================================
    // 背饰（隐形盔甲架骑乘 + 头部穿戴）
    // ============================================================

    private static void tickBack(Player owner, Profile profile) {
        BackCosmetic back = CosmeticCatalog.findBack(profile.backId());
        if (back == null) {
            removeBackVisual(owner.getUniqueId());
            return;
        }
        refreshPlayer(owner);
        BackVisual visual = BACK_VISUALS.get(owner.getUniqueId());
        if (visual == null) return;

        float bodyYaw = owner.getBodyYaw();
        boolean yawChanged = Float.isNaN(visual.lastYaw) || yawDelta(visual.lastYaw, bodyYaw) >= MIN_YAW_DELTA;

        Set<UUID> wanted = new HashSet<>();
        if (profile.selfBackVisible()) {
            processBackViewer(owner, owner, visual, bodyYaw, yawChanged, wanted);
        }
        for (Player viewer : owner.getTrackedBy()) {
            if (!viewer.equals(owner)) {
                processBackViewer(viewer, owner, visual, bodyYaw, yawChanged, wanted);
            }
        }
        if (yawChanged) visual.lastYaw = bodyYaw;

        Iterator<UUID> stale = visual.viewers.iterator();
        while (stale.hasNext()) {
            UUID viewerId = stale.next();
            if (wanted.contains(viewerId)) continue;
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null && viewer.isOnline()) destroyBack(viewer, visual);
            else MOUNTED.remove(viewerId);
            stale.remove();
        }
    }

    private static void processBackViewer(Player viewer, Player owner, BackVisual visual,
                                          float bodyYaw, boolean yawChanged, Set<UUID> wanted) {
        if (!viewer.isOnline() || !viewer.getWorld().equals(owner.getWorld()) || !viewer.canSee(owner)) return;
        UUID viewerId = viewer.getUniqueId();
        wanted.add(viewerId);
        if (visual.viewers.add(viewerId)) {
            spawnBack(viewer, owner, visual, bodyYaw);
        } else if (yawChanged) {
            var packets = PacketEvents.getAPI().getPlayerManager();
            packets.sendPacket(viewer, new WrapperPlayServerEntityRotation(visual.entityId, bodyYaw, 0f, false));
            packets.sendPacket(viewer, new WrapperPlayServerEntityHeadLook(visual.entityId, bodyYaw));
        }
    }

    private static void spawnBack(Player viewer, Player owner, BackVisual visual, float bodyYaw) {
        Location loc = owner.getLocation();
        Vector3d pos = new Vector3d(loc.getX(), loc.getY(), loc.getZ());
        var packets = PacketEvents.getAPI().getPlayerManager();

        packets.sendPacket(viewer, new WrapperPlayServerSpawnEntity(
                visual.entityId, Optional.of(visual.entityUuid),
                EntityTypes.ARMOR_STAND, pos, 0f, bodyYaw, bodyYaw, 0, Optional.empty()));
        packets.sendPacket(viewer, new WrapperPlayServerEntityMetadata(visual.entityId, List.of(
                new EntityData<>(ENTITY_SHARED_FLAGS, EntityDataTypes.BYTE, ENTITY_FLAG_INVISIBLE),
                new EntityData<>(ARMOR_STAND_CLIENT_FLAGS, EntityDataTypes.BYTE, ARMOR_STAND_NO_BASEPLATE_MARKER))));
        packets.sendPacket(viewer, new WrapperPlayServerEntityEquipment(
                visual.entityId, List.of(new Equipment(EquipmentSlot.HELMET, visual.cachedItem))));
        packets.sendPacket(viewer, new WrapperPlayServerEntityHeadLook(visual.entityId, bodyYaw));

        int[] existing = PASSENGERS.getOrDefault(viewer.getUniqueId(), Map.of()).get(visual.ownerId);
        if (existing == null) {
            existing = owner.getPassengers().stream().mapToInt(e -> e.getEntityId()).toArray();
        }
        MOUNTED.computeIfAbsent(viewer.getUniqueId(), ignored -> new ConcurrentHashMap<>())
                .put(visual.ownerId, visual.entityId);
        int[] combined = Arrays.copyOf(existing, existing.length + 1);
        combined[existing.length] = visual.entityId;
        packets.sendPacket(viewer, new WrapperPlayServerSetPassengers(visual.ownerId, combined));
    }

    private static void removeBackVisual(UUID ownerId) {
        BackVisual visual = BACK_VISUALS.remove(ownerId);
        if (visual == null) return;
        for (UUID viewerId : visual.viewers) {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null && viewer.isOnline()) destroyBack(viewer, visual);
        }
    }

    private static void destroyBack(Player viewer, BackVisual visual) {
        Map<Integer, Integer> viewerMounts = MOUNTED.get(viewer.getUniqueId());
        if (viewerMounts != null) viewerMounts.remove(visual.ownerId, visual.entityId);
        destroyEntityIds(viewer, visual.entityId);
    }

    private static com.github.retrooper.packetevents.protocol.item.ItemStack buildBackItem(
            BackCosmetic back, boolean sneaking, int colorRgb) {
        ItemStack item = new ItemStack(Material.LEATHER_HORSE_ARMOR);
        item.setData(DataComponentTypes.ITEM_MODEL, back.modelKey(sneaking));
        if (back.dyeable()) {
            item.setData(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(Color.fromRGB(colorRgb & 0xFFFFFF)));
        }
        return SpigotConversionUtil.fromBukkitItemStack(item);
    }

    private static void destroyEntityIds(Player viewer, int... ids) {
        PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, new WrapperPlayServerDestroyEntities(ids));
    }

    // ============================================================
    // 光环 & 脚步（纯原版非粉尘粒子）
    // ============================================================

    private static void tickAuraAndTrail(Player owner, Profile profile) {
        Location loc = owner.getLocation();
        World world = loc.getWorld();
        if (world == null) return;
        List<Player> receivers = collectReceivers(owner, loc);
        if (receivers.isEmpty()) return;

        AuraCosmetic aura = CosmeticCatalog.findAura(profile.auraId());
        if (aura != null && !CosmeticStore.isUnlocked(owner, SlotType.AURA, aura.id())) {
            CosmeticStore.setAura(owner, null);
            aura = null;
        }
        if (aura != null) {
            emitAuraParticles(loc, world, receivers, aura);
        }

        TrailCosmetic trail = CosmeticCatalog.findTrail(profile.trailId());
        if (trail != null && !CosmeticStore.isUnlocked(owner, SlotType.TRAIL, trail.id())) {
            CosmeticStore.setTrail(owner, null);
            trail = null;
        }
        if (trail != null) {
            tickTrail(owner, loc, world, receivers, trail);
        } else {
            MOTION_STATES.remove(owner.getUniqueId());
        }
    }

    private static void emitAuraParticles(Location loc, World world, List<Player> receivers, AuraCosmetic aura) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double baseX = loc.getX();
        double baseY = loc.getY();
        double baseZ = loc.getZ();

        int spawns = aura.rising() ? 2 : 1;
        for (int i = 0; i < spawns; i++) {
            double theta = rng.nextDouble(Math.PI * 2.0);
            double radius = rng.nextDouble(0.35, 1.25);
            double px = baseX + Math.cos(theta) * radius;
            double pz = baseZ + Math.sin(theta) * radius;
            double vx = rng.nextDouble(-0.012, 0.012);
            double vz = rng.nextDouble(-0.012, 0.012);

            if (aura.rising()) {
                double py = baseY + rng.nextDouble(0.05, 0.85);
                double vy = rng.nextDouble(0.045, 0.085);
                switch (aura.style()) {
                    case RISING_EMBER -> {
                        spawnDirectional(i == 0 ? Particle.FLAME : Particle.SMALL_FLAME, world, receivers, px, py, pz, vx, vy, vz);
                    }
                    case SOUL_ASCEND -> {
                        Particle p = (i == 0 || tickCounter % 3 != 0) ? Particle.SOUL_FIRE_FLAME : Particle.SCULK_SOUL;
                        spawnDirectional(p, world, receivers, px, py, pz, vx, vy, vz);
                    }
                    case COPPER_BLAZE -> {
                        Particle p = i == 0 ? Particle.COPPER_FIRE_FLAME : Particle.TRIAL_SPAWNER_DETECTION_OMINOUS;
                        spawnDirectional(p, world, receivers, px, py, pz, vx, vy, vz);
                    }
                    case STARLIGHT_RISE -> {
                        spawnDirectional(i == 0 ? Particle.END_ROD : Particle.FIREWORK, world, receivers, px, py, pz, vx, vy, vz);
                    }
                    case ARCANE_ENCHANT -> {
                        if (i == 0) {
                            spawnSimple(Particle.ENCHANT, world, receivers, px, py + 0.7, pz, 1, 0.18, 0.25, 0.18, 0.2);
                        } else {
                            spawnDirectional(Particle.WITCH, world, receivers, px, py, pz, vx, vy, vz);
                        }
                    }
                    case TRIAL_SPARK -> {
                        Particle p = i == 0 ? Particle.TRIAL_SPAWNER_DETECTION : Particle.ELECTRIC_SPARK;
                        spawnDirectional(p, world, receivers, px, py, pz, vx, vy, vz);
                    }
                    default -> {
                    }
                }
            } else {
                double py = baseY + rng.nextDouble(1.85, 2.75);
                double vy = -rng.nextDouble(0.035, 0.065);
                switch (aura.style()) {
                    case CHERRY_RAIN -> {
                        spawnSimple(Particle.CHERRY_LEAVES, world, receivers, px, py, pz, 1, 0, 0, 0, 0);
                        if (tickCounter % 3 == 0) {
                            spawnSimple(Particle.FALLING_SPORE_BLOSSOM, world, receivers, px, py, pz, 1, 0, 0, 0, 0);
                        }
                    }
                    case PALE_PETALS -> {
                        spawnSimple(Particle.PALE_OAK_LEAVES, world, receivers, px, py, pz, 1, 0, 0, 0, 0);
                        if (tickCounter % 3 == 0) {
                            spawnDirectional(Particle.END_ROD, world, receivers, px, py, pz, vx, vy, vz);
                        }
                    }
                    case FROST_SNOW -> spawnDirectional(Particle.SNOWFLAKE, world, receivers, px, py, pz, vx, vy, vz);
                    case SPORE_RAIN -> {
                        spawnSimple(Particle.FALLING_SPORE_BLOSSOM, world, receivers, px, py, pz, 1, 0, 0, 0, 0);
                        if (tickCounter % 3 == 0) {
                            spawnSimple(Particle.HAPPY_VILLAGER, world, receivers, px, py - 0.5, pz, 1, 0.15, 0.15, 0.15, 0);
                        }
                    }
                    case OBSIDIAN_TEARS -> {
                        spawnSimple(Particle.FALLING_OBSIDIAN_TEAR, world, receivers, px, py, pz, 1, 0, 0, 0, 0);
                        if (tickCounter % 2 == 0) {
                            spawnDirectional(Particle.REVERSE_PORTAL, world, receivers, px, py, pz, vx, vy, vz);
                        }
                    }
                    case HONEY_DEW -> {
                        spawnSimple(Particle.FALLING_NECTAR, world, receivers, px, py, pz, 1, 0, 0, 0, 0);
                        if (tickCounter % 3 == 0) {
                            spawnDirectional(Particle.WAX_ON, world, receivers, px, py, pz, vx, vy, vz);
                        }
                    }
                    default -> {
                    }
                }
            }
        }
    }

    private static void tickTrail(Player owner, Location loc, World world, List<Player> receivers, TrailCosmetic trail) {
        MotionState state = MOTION_STATES.computeIfAbsent(owner.getUniqueId(), ignored -> new MotionState());
        UUID worldId = world.getUID();
        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        if (!state.initialized || !worldId.equals(state.worldId)) {
            state.worldId = worldId;
            state.lastX = x;
            state.lastZ = z;
            state.initialized = true;
            return;
        }

        double dx = x - state.lastX;
        double dz = z - state.lastZ;
        double distSq = dx * dx + dz * dz;
        state.lastX = x;
        state.lastZ = z;
        if (distSq < 0.0025) return;

        double len = Math.sqrt(distSq);
        double bx = x - (dx / len) * 0.25;
        double bz = z - (dz / len) * 0.25;

        switch (trail.style()) {
            case FLAME_STEP -> {
                spawnSimple(Particle.FLAME, world, receivers, bx, y + 0.12, bz, 1, 0.12, 0.05, 0.12, 0.02);
                spawnSimple(Particle.SMALL_FLAME, world, receivers, bx, y + 0.18, bz, 1, 0.1, 0.05, 0.1, 0.01);
            }
            case SOUL_STEP -> {
                spawnSimple(Particle.SOUL_FIRE_FLAME, world, receivers, bx, y + 0.12, bz, 1, 0.12, 0.06, 0.12, 0.02);
                if (tickCounter % 3 == 0) {
                    spawnSimple(Particle.SCULK_SOUL, world, receivers, bx, y + 0.2, bz, 1, 0.1, 0.05, 0.1, 0.01);
                }
            }
            case COPPER_STEP -> {
                spawnSimple(Particle.COPPER_FIRE_FLAME, world, receivers, bx, y + 0.12, bz, 1, 0.12, 0.05, 0.12, 0.02);
                if (tickCounter % 2 == 0) {
                    spawnSimple(Particle.TRIAL_SPAWNER_DETECTION_OMINOUS, world, receivers, bx, y + 0.18, bz, 1, 0.14, 0.08, 0.14, 0.01);
                }
            }
            case FROST_STEP -> {
                spawnSimple(Particle.SNOWFLAKE, world, receivers, bx, y + 0.16, bz, 2, 0.15, 0.08, 0.15, 0.01);
            }
            case CHERRY_STEP -> {
                spawnSimple(Particle.CHERRY_LEAVES, world, receivers, bx, y + 0.35, bz, 1, 0.18, 0.12, 0.18, 0);
                if (tickCounter % 2 == 0) {
                    spawnSimple(Particle.FALLING_SPORE_BLOSSOM, world, receivers, bx, y + 0.28, bz, 1, 0.15, 0.1, 0.15, 0);
                }
            }
            case STAR_STEP -> {
                spawnSimple(Particle.END_ROD, world, receivers, bx, y + 0.22, bz, 1, 0.14, 0.1, 0.14, 0.01);
                if (tickCounter % 2 == 0) {
                    spawnSimple(Particle.FIREWORK, world, receivers, bx, y + 0.2, bz, 1, 0.12, 0.08, 0.12, 0.02);
                }
            }
            case MAGIC_STEP -> {
                spawnSimple(Particle.WITCH, world, receivers, bx, y + 0.25, bz, 2, 0.15, 0.1, 0.15, 0.02);
                if (tickCounter % 2 == 0) {
                    Particle.DRAGON_BREATH.builder()
                            .location(world, bx, y + 0.16, bz)
                            .receivers(receivers)
                            .count(1)
                            .offset(0.12, 0.06, 0.12)
                            .speed(0.01)
                            .data(1.0f)
                            .spawn();
                }
            }
            case SPARK_STEP -> {
                spawnSimple(Particle.ELECTRIC_SPARK, world, receivers, bx, y + 0.22, bz, 2, 0.16, 0.1, 0.16, 0.02);
            }
            case HEART_STEP -> {
                if (tickCounter % 2 == 0) {
                    spawnSimple(Particle.HEART, world, receivers, bx, y + 0.35, bz, 1, 0.16, 0.1, 0.16, 0);
                }
            }
            case NOTE_STEP -> {
                if (tickCounter % 2 == 0) {
                    double noteColor = (tickCounter % 24) / 24.0;
                    spawnDirectional(Particle.NOTE, world, receivers, bx, y + 0.45, bz, noteColor, 0.0, 0.0);
                }
            }
        }
    }

    private static List<Player> collectReceivers(Player owner, Location loc) {
        List<Player> receivers = new ArrayList<>();
        World world = loc.getWorld();
        for (Player viewer : world.getPlayers()) {
            if (!viewer.isOnline() || !viewer.canSee(owner)) continue;
            if (viewer.getLocation().distanceSquared(loc) <= PARTICLE_RANGE_SQUARED) {
                receivers.add(viewer);
            }
        }
        return receivers;
    }

    private static void spawnDirectional(Particle particle, World world, List<Player> receivers,
                                         double x, double y, double z,
                                         double vx, double vy, double vz) {
        particle.builder()
                .location(world, x, y, z)
                .receivers(receivers)
                .count(0)
                .offset(vx, vy, vz)
                .speed(1.0)
                .spawn();
    }

    private static void spawnSimple(Particle particle, World world, List<Player> receivers,
                                    double x, double y, double z, int count,
                                    double ox, double oy, double oz, double speed) {
        particle.builder()
                .location(world, x, y, z)
                .receivers(receivers)
                .count(count)
                .offset(ox, oy, oz)
                .speed(speed)
                .spawn();
    }

    private static boolean shouldShowCosmetics(Player player) {
        return player.isOnline()
                && ExperienceMode.allowsPersonalEffects(player.getUniqueId())
                && !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.isInvisible();
    }

    private static float yawDelta(float a, float b) {
        float diff = Math.abs((a - b) % 360.0f);
        return diff > 180.0f ? 360.0f - diff : diff;
    }
}
