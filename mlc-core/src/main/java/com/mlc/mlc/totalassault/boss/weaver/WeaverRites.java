package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.boss.BossArea;
import com.mlc.mlc.totalassault.boss.BossTelegraph;
import com.mlc.mlc.totalassault.boss.BossVisual;
import com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill;
import com.mlc.mlc.totalassault.boss.weaver.WeaverSkills.Arena;

import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.*;

/** 石柱与落丝各自跨越施法结束时刻，由本场战斗统一推进和回收。 */
final class WeaverRites implements Listener {
    private final Mannequin boss;
    private final WeaverDifficulty stats;
    private final List<Field> fields = new ArrayList<>();
    private Player player;
    private int age, rootFrom, rootUntil, venom, venomExpiry;

    private final Arena arena;
    private final TemplePillars pillars = new TemplePillars();
    private final List<Block> pillarBases = new ArrayList<>();
    private Arena.Temple templePlan;
    private int pillarExpiry;
    final SilkRain rain = new SilkRain();

    WeaverRites(Arena arena, Mannequin boss, WeaverDifficulty stats) {
        this.arena = arena;
        this.boss = boss;
        this.stats = stats;
    }

    void start(JavaPlugin plugin, Player player) {
        this.player = player;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    Location flowerPosition() {
        for (Field field : fields) if (field.kind == BLOOM && field.flower.isValid()) return field.center.clone();
        return null;
    }
    boolean flowerAlive() { return fields.stream().anyMatch(field -> field.kind == BLOOM); }
    void leaveWeb(Location at) { fields.add(new Field(at, WALL, age, null)); }
    boolean rootedOrPending() { return age < rootUntil; }

    void root() {
        rootFrom = age + 6;
        rootUntil = rootFrom + WeaverDifficulty.ROOT_TICKS;
    }

    void refreshRoot() { rootUntil = Math.max(rootUntil, age + WeaverDifficulty.ROOT_TICKS); }

    boolean pillarsActive() { return !pillarBases.isEmpty(); }

    Location prepareTemple(Location origin) {
        templePlan = arena.temple(origin, AWAKEN.radius);
        return templePlan.center();
    }

    List<Block> sites() { return templePlan.bases(); }

    void tick(int age, Location protectedOrigin) {
        this.age = age;
        rain.tick(player, age);
        if (!pillarBases.isEmpty()) {
            if (age >= pillarExpiry) {
                player.playSound(templePlan.center(), "minecraft:block.deepslate_bricks.break", 1.5f, .7f);
                for (Block base : pillarBases) WeaverLightShow.debris(player, base.getLocation().add(.5, 1, .5), Material.MOSSY_STONE_BRICKS, 8);
                clearPillars();
            } else pillars.solidify(protectedOrigin);
        }
        if (age % 12 == 0) {
            for (Block base : pillarBases) WeaverLightShow.rune(player, base, age);
        }
        tickFields();
    }

    boolean ownsFlower(java.util.UUID entityId) {
        for (Field field : fields) {
            if (field.flower != null && field.flower.getUniqueId().equals(entityId)) return true;
        }
        return false;
    }

    void pushAside(Player player) { TemplePillars.pushAside(player, templePlan); }

    void clear() {
        HandlerList.unregisterAll(this);
        fields.forEach(Field::remove);
        fields.clear();
        rain.clear();
        clearPillars();
    }

    void raisePillars(Player player, int age, int layer) {
        arena.invalidate();
        if (layer == 0) {
            pillarBases.addAll(templePlan.bases());
            pillarExpiry = age + WeaverDifficulty.PILLAR_TICKS;
        }
        for (Block base : pillarBases) {
            pillars.raise(base, layer);
            if (layer > 0) {
                WeaverLightShow.debris(player, base.getLocation().add(.5, layer + 1, .5), Material.MOSSY_STONE_BRICKS, 5);
                continue;
            }
            Location foot = base.getLocation().add(.5, .1, .5);
            player.spawnParticle(Particle.DUST_PLUME, foot, 6, .5, .08, .5, .04);
            player.spawnParticle(Particle.SMALL_GUST, foot, 3, .52, .05, .52, .04);
        }
        player.playSound(templePlan.center(), "minecraft:block.stone.place", 1.6f, .6f + .16f * layer);
        if (layer == 0) player.playSound(templePlan.center(), "minecraft:block.heavy_core.fall", 2f, .65f);
    }

    void clearPillars() {
        pillars.clear();
        pillarBases.clear();
        templePlan = null;
        arena.invalidate();
    }

    /** 神殿觉醒的临时地形。占位时先显示石柱，实体离开后再补碰撞。 */
    static final class TemplePillars {
        private static final Material STONE = Material.MOSSY_STONE_BRICKS;
        private record Change(Block block, BlockData original) {}
        private record Pending(Block block, BlockDisplay display) {}
        private final List<Change> changes = new ArrayList<>();
        private final List<Pending> pending = new ArrayList<>();
        private final List<BlockDisplay> overlays = new ArrayList<>();

        static BoundingBox bounds(Block base) {
            return new BoundingBox(base.getX(), base.getY(), base.getZ(),
                    base.getX() + 1, base.getY() + 3, base.getZ() + 1);
        }

        static void pushAside(Player player, Arena.Temple plan) {
            for (Block base : plan.bases()) {
                if (!bounds(base).overlaps(player.getBoundingBox())) continue;
                Vector middle = base.getLocation().add(.5, 0, .5).toVector();
                Vector away = player.getLocation().toVector().subtract(middle).setY(0);
                if (away.lengthSquared() < .01) away = plan.center().toVector().subtract(middle).setY(0);
                player.setVelocity(away.normalize().multiply(.85).setY(.35));
                return;
            }
        }

        void raise(Block base, int layer) {
            if (layer == 0) {
                int bottom = base.getWorld().getMinHeight();
                for (int y = base.getY() - 1; y >= bottom; y--) {
                    Block below = base.getRelative(BlockFace.DOWN, base.getY() - y);
                    if (below.isSolid()) break;
                    place(below);
                }
            }
            place(layer == 0 ? base : base.getRelative(BlockFace.UP, layer));
        }

        private static boolean occupied(Block block) {
            return !block.getWorld().getNearbyEntities(BoundingBox.of(block), LivingEntity.class::isInstance).isEmpty();
        }

        private static boolean protectedBlock(Block block) {
            return block.getType() == Material.BEDROCK || block.getState() instanceof TileState;
        }

        private void place(Block block) {
            if (block.getType() == STONE) return;
            boolean preserve = protectedBlock(block);
            if (!preserve && !occupied(block)) {
                replace(block);
                return;
            }
            BlockDisplay display = BossVisual.block(block.getLocation().add(.5, 0, .5), STONE, 1, 1, 1);
            if (preserve) overlays.add(display);
            else pending.add(new Pending(block, display));
        }

        private void replace(Block block) {
            changes.add(new Change(block, block.getBlockData()));
            block.setType(STONE, false);
        }

        void solidify(Location protectedOrigin) {
            pending.removeIf(entry -> {
                if (occupied(entry.block())) return false;
                if (protectedOrigin != null
                        && entry.block().getWorld().equals(protectedOrigin.getWorld())
                        && entry.block().getX() == protectedOrigin.getBlockX()
                        && entry.block().getZ() == protectedOrigin.getBlockZ()
                        && entry.block().getY() >= protectedOrigin.getBlockY()
                        && entry.block().getY() <= protectedOrigin.getBlockY() + 2) {
                    return false;
                }
                if (protectedBlock(entry.block())) overlays.add(entry.display());
                else {
                    replace(entry.block());
                    entry.display().remove();
                }
                return true;
            });
        }

        void clear() {
            for (Change change : changes.reversed()) {
                if (change.block().getType() == STONE) change.block().setBlockData(change.original(), false);
            }
            changes.clear();
            for (Pending entry : pending) entry.display().remove();
            pending.clear();
            overlays.forEach(BlockDisplay::remove);
            overlays.clear();
        }
    }

    /** 一次出战独有的落丝和束缚。只移动展示实体，玩家下坠使用速度。 */
    static final class SilkRain {
        private static final int INTERVAL = 20, WARNING = 12, FALL = 16;
        private static final double HALF = .75;
        private static final Vector DOWN = new Vector(0, -1, 0);
        private record Drop(Location top, Location bottom, BlockDisplay model, int born) {}
        private final List<Drop> drops = new ArrayList<>();
        private BlockDisplay cocoon;
        private int tick, caughtAt, releaseAt;

        static boolean waveAt(int offset) {
            return offset >= 0 && offset < WeaverDifficulty.RAIN_WAVES * INTERVAL && offset % INTERVAL == 0;
        }

        boolean falling() { return cocoon != null && releaseAt == 0; }
        boolean rooted(int age) { return cocoon != null && age < releaseAt; }
        boolean bound(int age) { return falling() || rooted(age); }

        void wave(Player player, Location boss, double radius) {
            var random = ThreadLocalRandom.current();
            Location feet = player.getLocation();
            double rotation = random.nextDouble(Math.PI * 2);
            player.playSound(feet, "minecraft:entity.breeze.shoot", 1f, .65f);
            for (int i = 0; i < WeaverDifficulty.RAIN_COUNT; i++) {
                // 一束靠近锁定点，其余分散在周围扇区，预警后不再追踪。
                double angle = rotation + (i + random.nextDouble()) * Math.PI * 2 / WeaverDifficulty.RAIN_COUNT;
                double r = i == 0 ? random.nextDouble(.9) : random.nextDouble(1.7, radius);
                Location probe = feet.clone().add(r * Math.cos(angle), .5, r * Math.sin(angle));
                var world = probe.getWorld();
                var ground = world.rayTraceBlocks(probe, DOWN, 32, FluidCollisionMode.NEVER, true);
                if (ground == null) continue;
                Location bottom = ground.getHitPosition().toLocation(world);
                var ceiling = world.rayTraceBlocks(probe, new Vector(0, 1, 0), 8, FluidCollisionMode.NEVER, true);
                double height = ceiling == null ? 8 : ceiling.getHitPosition().getY() - probe.getY() - .8;
                if (height <= 0) continue;
                Location top = probe.clone().add(0, height, 0);
                BlockDisplay model = BossVisual.block(top, Material.COBWEB, 1.5f, .8f, 1.5f);
                drops.add(new Drop(top, bottom, model, tick));
                player.spawnParticle(Particle.TRAIL, boss.clone().add(0, 1, 0), 1, 0, 0, 0, 0,
                        new Particle.Trail(top, Color.fromRGB(185, 235, 255), 6));
                BossTelegraph.ring(player, bottom, HALF, BossTelegraph.WEB);
            }
        }

        static boolean touches(Location from, Location to, BoundingBox player) {
            return player.overlaps(new BoundingBox(to.getX() - HALF, to.getY(), to.getZ() - HALF,
                    to.getX() + HALF, from.getY() + .8, to.getZ() + HALF));
        }

        void tick(Player player, int age) {
            tick = age;
            if (cocoon != null && releaseAt != 0 && age >= releaseAt) {
                player.playSound(player.getLocation(), "minecraft:block.cobweb.break", 1f, 1.25f);
                release();
            }
            for (var it = drops.iterator(); it.hasNext();) {
                Drop drop = it.next();
                int step = age - drop.born - WARNING;
                if (step <= 0) {
                    if (step % 4 == 0) BossTelegraph.ring(player, drop.bottom, HALF, BossTelegraph.WEB);
                    continue;
                }
                Location from = WeaverSkills.between(drop.top, drop.bottom, (step - 1.0) / FALL);
                Location to = WeaverSkills.between(drop.top, drop.bottom, step / (double) FALL);
                drop.model.teleport(to);
                if (step % 2 == 0) player.spawnParticle(Particle.SNOWFLAKE, to, 2, .3, .15, .3, 0);
                if (cocoon == null && touches(from, to, player.getBoundingBox())) {
                    it.remove();
                    cocoon = drop.model;
                    caughtAt = age;
                    BossVisual.shape(cocoon, 0, 0, 0, 1.35f, 1.2f, 1.35f, 2);
                    player.playSound(player.getLocation(), "minecraft:block.cobweb.place", 1.3f, .65f);
                } else if (step >= FALL) {
                    it.remove();
                    drop.model.remove();
                    player.spawnParticle(Particle.SNOWFLAKE, to, 7, .4, .1, .4, .03);
                }
            }
            if (cocoon == null) return;
            Location feet = player.getLocation();
            feet.setYaw(0);
            feet.setPitch(0);
            // 无论下坠还是禁锢期都同步蛛网位置，避免玩家用末影珍珠位移后视觉与禁锢脱节。
            cocoon.teleport(feet);
            if (falling()) {
                if (player.collidesAt(feet.clone().subtract(0, .04, 0))) {
                    releaseAt = age + WeaverDifficulty.RAIN_ROOT_TICKS;
                    player.playSound(feet, "minecraft:block.slime_block.fall", 1f, .6f);
                } else if (age - caughtAt >= 100) {
                    // 虚空或长期无法落地时不永久锁住玩家。
                    release();
                    return;
                }
            }
            player.setFallDistance(0);
            if (falling()) player.setVelocity(new Vector(0, -.65, 0));
            else if (player.getVelocity().getY() > 0) player.setVelocity(new Vector());
            if (age % 5 == 0) player.spawnParticle(Particle.SNOWFLAKE, feet.clone().add(0, .4, 0), 5, .32, .25, .32, 0);
        }

        void clearDrops() {
            for (Drop drop : drops) drop.model.remove();
            drops.clear();
        }

        private void release() {
            if (cocoon != null) cocoon.remove();
            cocoon = null;
            releaseAt = 0;
        }

        void clear() {
            clearDrops();
            release();
        }
    }

    private static final class Field {
        final Location center;
        final Skill kind;
        final int born;
        final Mannequin flower;
        final BossArea area = new BossArea();
        final List<BlockDisplay> parts = new ArrayList<>();

        Field(Location center, Skill kind, int born, Mannequin flower) {
            this.center = center;
            this.kind = kind;
            this.born = born;
            this.flower = flower;
        }

        void remove() {
            area.clear();
            parts.forEach(BlockDisplay::remove);
            parts.clear();
            if (flower != null) flower.remove();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRootedMove(PlayerMoveEvent event) {
        if (!event.getPlayer().equals(player)
                || event instanceof org.bukkit.event.player.PlayerTeleportEvent || !event.hasChangedPosition()) return;
        // Purpur 会将改写移动终点转换为 PLUGIN 传送，导致总力战回退。
        Location from = event.getFrom(), to = event.getTo();
        if (rain.rooted(age)) {
            if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY())
                event.setCancelled(true);
        } else if (!rain.falling() && age >= rootFrom && age < rootUntil
                && (from.getX() != to.getX() || from.getZ() != to.getZ())) event.setCancelled(true);
    }

    void poison() {
        venom = Math.min(3, venom + 1);
        venomExpiry = age + 200;
    }

    void bloom(Location target) {
        double hp = stats.flowerHealth();
        Mannequin flower = target.getWorld().spawn(target, Mannequin.class, mob -> {
            java.util.Objects.requireNonNull(mob.getAttribute(Attribute.MAX_HEALTH)).setBaseValue(hp);
            mob.setHealth(hp);
            mob.setGravity(false);
            mob.setImmovable(true);
            mob.setPersistent(false);
            mob.setInvulnerable(false);
            mob.setInvisible(true);
            mob.customName(TaText.line("<#dc91ff>寄生花"));
            mob.setCustomNameVisible(true);
        });
        Field field = new Field(target, BLOOM, age, flower);
        fields.add(field);
        WeaverLightShow.bud(target, field.parts);
        player.playSound(boss.getLocation(), "minecraft:block.azalea_leaves.place", 1f, .75f);
    }

    private void healFromFlower(Location center) {
        double current = boss.getHealth();
        if (current <= 0 || current >= stats.health() || boss.isDead()) return;
        boss.setHealth(Math.min(stats.health(), current + stats.flowerHealing()));
        Location bud = center.clone().add(0, 1.6, 0);
        Location end = boss.getLocation().add(0, 1.2, 0);
        for (int i = 0; i < 3; i++) {
            Location start = WeaverSkills.radial(bud, .35, i * Math.PI * 2 / 3);
            player.spawnParticle(Particle.TRAIL, start, 1, 0, 0, 0, 0,
                    new Particle.Trail(end, Color.fromRGB(135, 246, 105), 10 + i * 2));
        }
        player.spawnParticle(Particle.HAPPY_VILLAGER, end, 5, .55, .35, .55, 0);
    }

    private void tickFields() {
        if (age >= rootFrom && age < rootUntil && age % 4 == 0) {
            player.spawnParticle(Particle.SNOWFLAKE, player.getLocation().add(0, .3, 0), 9, .24, .2, .24, .01);
        }
        fields.removeIf(field -> {
            if (field.kind == WALL) {
                if (age - field.born < 140) return false;
                field.remove();
                return true;
            }
            if (field.flower.isDead() || !field.flower.isValid()) {
                player.spawnParticle(Particle.CHERRY_LEAVES, field.center.clone().add(0, 1, 0), 12, .4, .3, .4, 0);
                field.remove();
                return true;
            }
            return false;
        });
        boolean spores = false;
        for (Field field : fields) {
            boolean web = field.kind == WALL;
            if (!web) {
                int life = age - field.born;
                WeaverLightShow.grow(field.parts, life);
                if (life > 0 && life % 20 == 0) healFromFlower(field.center);
            }
            if (age % 5 == 0) {
                if (!field.area.circle(field.center, field.kind.radius, web ? BossArea.Circle.WEB : BossArea.Circle.SPORES))
                    BossTelegraph.ring(player, field.center, field.kind.radius,
                            web ? BossTelegraph.WEB : BossTelegraph.SPORES);
                player.spawnParticle(web ? Particle.WHITE_ASH : Particle.SPORE_BLOSSOM_AIR,
                        field.center.clone().add(0, .65, 0), 15, 1.4, .4, 1.4, 0);
                if (!web) {
                    Location bud = field.center.clone().add(0, 1.8, 0);
                    player.spawnParticle(Particle.CHERRY_LEAVES, bud, 5, .45, .1, .45, 0);
                    for (int i = 0; i < 5; i++) {
                        Location petal = WeaverSkills.radial(bud, .8, age * .04 + i * Math.PI * .4);
                        player.spawnParticle(Particle.TRAIL, bud, 1, 0, 0, 0, 0,
                                new Particle.Trail(petal, Color.fromRGB(218, 105, 255), 6));
                    }
                }
            }
            if (player.getLocation().distanceSquared(field.center) > field.kind.radius * field.kind.radius
                    || WeaverSkills.blocked(field.center.clone().add(0, .85, 0), player.getLocation().add(0, .85, 0))) continue;
            if (web && age % 5 == 0) player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 2));
            if (!web) spores = true;
        }
        if (age >= venomExpiry) venom = 0;
        if (age % 20 == 0 && (spores || venom > 0)) {
            if (spores) poison();
            // 毒素由本场战斗结算，不在退场后继续扣血。
            player.spawnParticle(Particle.SNEEZE, player.getLocation().add(0, 1, 0), 8, .25, .3, .25, 0);
            player.damage(stats.damage() * ((spores ? BLOOM.multiplier : 0) + .1 * venom), boss);
        }
    }
}
