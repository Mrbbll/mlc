package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.boss.BossTelegraph;
import com.mlc.mlc.totalassault.boss.BossVisual;
import com.google.gson.Gson;
import com.mlc.mlc.totalassault.TaText;
import com.mlc.mlc.totalassault.boss.AssaultBossBar;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.weaver.RuinsWeaver.Body;
import com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.FluidCollisionMode;
import org.bukkit.attribute.Attribute;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.*;

/** 每场战斗只有一个主线程任务。锁定点和所有幼蛛均归本次出战所有。 */
final class WeaverSkills implements BossHandle, Listener {
    private static final Gson GSON = new Gson();
    private static final Particle.DustOptions WARNING = new Particle.DustOptions(Color.fromRGB(255, 145, 56), 1.25f);
    private static final List<Skill> ROTATION = List.of(SILK, DASH, BITE, SLAM, SUMMON, PULL, STAB, WALL, BURROW, BLOOM);
    private final List<Skill> rotation;
    private final WeaverTactics tactics;
    private final WeaverArena arena;
    private final WeaverMovement movement;
    private static final class Field {
        final Location center;
        final Skill kind;
        final int expires;
        final Mannequin flower;
        final List<BlockDisplay> parts = new ArrayList<>();

        Field(Location center, Skill kind, int expires, Mannequin flower) {
            this.center = center;
            this.kind = kind;
            this.expires = expires;
            this.flower = flower;
        }

        void remove() {
            parts.forEach(BlockDisplay::remove);
            parts.clear();
            if (flower != null) flower.remove();
        }
    }

    private record Egg(BlockDisplay shell, Location start, Location end, int laid) {}
    private final List<Egg> eggs = new ArrayList<>();
    private final List<Block> pillarBases = new ArrayList<>();
    private WeaverArena.Wall perch;
    private Location camp, bolt, landing;
    private int campSince, nextWallScan, rootUntil, pounceImpact;
    private double jumpHeight;
    private boolean tether, shotDone, waveHit, ragePending;
    private final List<Location> decoys = new ArrayList<>();
    private final List<Field> fields = new ArrayList<>();
    private final List<Block> pillars = new ArrayList<>();
    private int pillarExpiry, venom, venomExpiry;
    private final Body body;
    private final Mannequin boss;
    private final WeaverDifficulty stats;
    private final List<Young> brood = new ArrayList<>();
    private Player player;
    private JavaPlugin plugin;
    private Chunk heldChunk;
    private boolean ownsTicket, visibilityWarning, invalidReported;
    private BukkitTask task;
    private AssaultBossBar bar;
    private Skill skill;
    private Location origin, target, wall;
    private int age, elapsed, wait, cursor, stunned;
    private double stun, charge;
    private boolean enraged, ramHit, removed, scriptedFlight;

    WeaverSkills(Body body, WeaverDifficulty stats) {
        this.body = body;
        this.boss = body.entity;
        this.stats = stats;
        rotation = rotationFor(stats);
        tactics = new WeaverTactics(rotation);
        arena = new WeaverArena(boss.getLocation());
        movement = new WeaverMovement(arena, boss, java.util.concurrent.ThreadLocalRandom.current());
    }

    static List<Skill> rotationFor(WeaverDifficulty stats) {
        return ROTATION.stream().filter(stats.skills()::contains).toList();
    }

    record Progress(double stun, double charge, int cursor, boolean enraged) {
        static Progress read(String text) {
            if (text != null && !text.isBlank()) {
                try {
                    Progress p = GSON.fromJson(text, Progress.class);
                    if (p != null && Double.isFinite(p.stun) && Double.isFinite(p.charge)) {
                        return new Progress(Math.clamp(p.stun, 0, 100), Math.clamp(p.charge, 0, 100),
                                Math.floorMod(p.cursor, ROTATION.size()), p.enraged);
                    }
                } catch (RuntimeException ignored) {
                    // 旧记录或损坏的可选状态不影响已保存的血量。
                }
            }
            return new Progress(0, 0, 0, false);
        }
    }

    @Override public UUID entityId() { return boss.getUniqueId(); }
    @Override public double health() { return boss.getHealth(); }
    @Override public String saveStateJson() { return GSON.toJson(new Progress(stun, charge, cursor, enraged)); }

    @Override public void start(JavaPlugin plugin, Player player, String savedStateJson) {
        if (task != null || removed) throw new IllegalStateException("蛛王控制器已启动或关闭");
        this.player = player;
        this.plugin = plugin;
        retainChunk(boss.getLocation());
        plugin.getLogger().info("ruins_weaver spawned " + entityId() + " at " + boss.getLocation());
        Progress p = Progress.read(savedStateJson);
        stun = p.stun;
        charge = p.charge;
        cursor = p.cursor % rotation.size();
        enraged = p.enraged && stats.skills().contains(RAGE);
        if (enraged) body.enrage();
        bar = new AssaultBossBar(player, RuinsWeaver.NAME, health(), stats.health(), stun, charge);
        player.sendMessage(TaText.line("<#ebc35a>远古遗迹蛛王 <#aab8b0>» 别惊醒沉睡的神殿。"));
        wait = 60;
        camp = player.getLocation();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    @Override public void onCritical() {
        // BattleManager 只转发实际造成伤害的暴击。
        if (!removed && task != null && stunned == 0) stun = Math.min(100, stun + 10);
    }

    private void retainChunk(Location at) {
        if (heldChunk != null && heldChunk.getX() == (at.getBlockX() >> 4)
                && heldChunk.getZ() == (at.getBlockZ() >> 4)) return;
        Chunk next = at.getChunk();
        boolean acquired = next.addPluginChunkTicket(plugin);
        if (ownsTicket) heldChunk.removePluginChunkTicket(plugin);
        heldChunk = next;
        ownsTicket = acquired;
    }

    @EventHandler
    public void onBossRemoved(EntityRemoveEvent event) {
        if (!removed && event.getEntity().equals(boss) && event.getCause() != EntityRemoveEvent.Cause.DEATH) {
            reportInvalid(event.getCause().name());
        }
    }

    private void reportInvalid(String cause) {
        if (invalidReported || plugin == null) return;
        invalidReported = true;
        plugin.getLogger().warning("ruins_weaver lost " + entityId() + " cause=" + cause + " at " + boss.getLocation());
    }

    private void checkVisibility() {
        boolean tracked = boss.isTrackedBy(player);
        try {
            if (tracked && body.ensureVisible(player)) {
                visibilityWarning = false;
                return;
            }
        } catch (RuntimeException ex) {
            if (!visibilityWarning) plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "ruins_weaver model sync failed " + entityId(), ex);
            visibilityWarning = true;
            return;
        }
        if (!visibilityWarning && age >= 100) {
            visibilityWarning = true;
            plugin.getLogger().warning("ruins_weaver " + entityId() + " tracked=" + tracked
                    + " distance=" + Math.round(boss.getLocation().distance(player.getLocation()))
                    + " at " + boss.getLocation());
        }
    }

    private void tick() {
        if (removed) return;
        if (!boss.isValid()) {
            reportInvalid("INVALID");
            return;
        }
        if (!player.isOnline() || player.isDead()
                || !boss.getWorld().equals(player.getWorld())) return;
        age++;
        if (plugin != null) {
            retainChunk(boss.getLocation());
            if (age % 20 == 0) checkVisibility();
        }
        if (camp.distanceSquared(player.getLocation()) > 9) {
            camp = player.getLocation();
            campSince = age;
        }
        // 强化在过线时立即生效，已有眩晕仍完整保留，醒来再播放狂怒动作。
        if (!enraged && stats.skills().contains(RAGE) && health() <= stats.health() * .4) {
            enraged = ragePending = true;
            body.enrage();
        }
        if (enraged && age % 5 == 0 && skill != BURROW) rageAura();
        bar.update(health(), stats.health(), stun, charge);
        tickFields();
        if (removed) return;
        tickBrood();
        if (removed) return;
        // 落地前不再用寻路或固定高度的技能传送覆盖原生下落。
        if (!scriptedFlight && !WeaverArena.grounded(boss)) {
            if (skill != null) interrupt();
            if (stunned == 0) body.play("idle");
            return;
        }
        if (stunned > 0) {
            if (--stunned == 0) body.play("idle");
            return;
        }
        if (stun >= 100) {
            interrupt();
            stunned = 100;
            stun = charge = 0;
            body.play("stunned");
            return;
        }
        if (ragePending && !(skill == WALL && elapsed >= pounceImpact)) {
            ragePending = false;
            interrupt();
            begin(RAGE);
            return;
        }
        if (stats.skills().contains(AWAKEN) && skill != AWAKEN) charge = Math.min(100, charge + (enraged ? .16 : .1));
        if (skill != null) {
            advance(++elapsed);
            return;
        }
        face(boss, player.getLocation());
        if (wait > 0) {
            wait--;
            boolean moving = age > 60 && wait > 4 && movement.step(player, enraged, age);
            body.play(moving ? "walk" : "idle");
            return;
        }
        if (stats.skills().contains(AWAKEN) && charge >= 100) {
            charge = 0;
            begin(AWAKEN);
            return;
        }
        Location from = boss.getLocation(), here = player.getLocation();
        double distance = from.distance(here);
        boolean sight = boss.hasLineOfSight(player);
        boolean climb = stats.skills().contains(WALL) && age >= nextWallScan;
        here.setY(from.getY());
        landing = arena.path(from, here, 10);
        boolean jump = sight && landing.distanceSquared(here) <= SLAM.radius * SLAM.radius;
        while (true) {
            Skill next = tactics.select(cursor, distance, !brood.isEmpty(), age - campSince >= 60, climb, sight, jump);
            if (next == null) {
                // 暂无合适技能时继续走位，沿用原有的选招重试间隔。
                body.play(movement.step(player, enraged, age) ? "walk" : "idle");
                wait = 9;
                return;
            }
            if (next == WALL && (perch = arena.findWall(from)) == null) {
                nextWallScan = age + 120;
                climb = false;
                continue;
            }
            if (next == SLAM && (jumpHeight = arena.jumpHeight(from, landing)) == 0) {
                jump = false;
                continue;
            }
            cursor = (rotation.indexOf(next) + 1) % rotation.size();
            tactics.used(next);
            begin(next);
            return;
        }
    }

    private void flight(boolean active) {
        if (scriptedFlight == active) return;
        scriptedFlight = active;
        boss.setVelocity(new Vector());
        boss.setFallDistance(0);
        boss.setGravity(!active);
    }

    private void interrupt() {
        clearEggs();
        flight(false);
        boss.setInvulnerable(false);
        skill = null;
        wait = 0;
        movement.reset();
    }

    @EventHandler(ignoreCancelled = true)
    public void onRootedMove(PlayerMoveEvent event) {
        if (removed || age >= rootUntil || !event.getPlayer().equals(player)
                || event instanceof org.bukkit.event.player.PlayerTeleportEvent || !event.hasChangedPosition()) return;
        // Purpur 会将改写移动终点转换为 PLUGIN 传送，导致总力战回退。
        // 只取消包含水平移动的事件，纯转向和垂直移动仍然允许。
        Location from = event.getFrom(), to = event.getTo();
        if (from.getX() != to.getX() || from.getZ() != to.getZ()) event.setCancelled(true);
    }

    private void begin(Skill next) {
        skill = next;
        BossTelegraph.cast(player, RuinsWeaver.NAME, next.title);
        movement.reset();
        tether = shotDone = waveHit = false;
        bolt = null;
        elapsed = 0;
        ramHit = false;
        origin = boss.getLocation();
        target = player.getLocation().clone();
        target.setY(origin.getY());
        if (next == SLAM) target = landing;
        if (next == DASH) target = arena.path(origin, target, 13);
        if (next == BLOOM || next == BURROW) target = arena.groundTarget(player.getLocation(), origin.clone());
        if (next == WALL) {
            pounceImpact = WALL.impact - (enraged ? 8 : 0);
            wall = perch.base();
            face(boss, wall);
            body.play("walk");
        } else body.play(next.animation);
        sound("minecraft:entity.spider.ambient", .85f);
    }

    private void advance(int t) {
        if (skill == WALL) {
            climb(t);
            return;
        }
        if (skill == BURROW) {
            burrow(t);
            return;
        }
        if (skill == AWAKEN) {
            if (t < skill.impact && t % 3 == 0) ring(origin, skill.radius);
            int rise = t - skill.impact;
            if (rise >= 0 && rise <= 8 && rise % 4 == 0) raisePillars(rise / 4);
        } else if (skill == RAGE) {
            if (t == skill.impact) sound("minecraft:entity.ravager.roar", .85f);
        } else if (skill == BLOOM) {
            if (t < skill.impact && t % 3 == 0) ring(target, skill.radius);
            if (t == skill.impact) bloom();
        } else if (skill == SUMMON) {
            if (t == 1 || t == 10) layEggs(t, t == 1 ? (stats.broodSize() + 1) / 2 : stats.broodSize() / 2);
            tickEggs(t);
        } else if (skill == DASH) {
            if (t <= 8 && t % 2 == 1) lane();
            if (t == 8) sound("minecraft:entity.ravager.step", .7f);
            if (t >= 8 && t <= 14) {
                Location previous = boss.getLocation();
                Location step = between(origin, target, (t - 7) / 7.0);
                if (!boss.teleport(step)) { finish(); return; }
                debris(step, Material.STONE, 5);
                WeaverEffects.slipstream(player, previous, step, false);
                if (t == 14) WeaverEffects.impact(player, step);
                if (!ramHit && segmentDistance(previous, step, player.getLocation()) <= skill.radius && visible(step)) {
                    ramHit = true;
                    hurt(skill);
                }
            }
        } else if (skill == SILK || skill == PULL) {
            silk(t);
        } else if (skill == SLAM) {
            slam(t);
        } else {
            if (skill == EMERGE && t == 8) boss.setInvulnerable(false);
            Location center = skill == EMERGE ? target : origin;
            int last = skill.impact + (skill == STAB ? 21 : 0);
            if (t <= last && t % 3 == 0) ring(center, skill.radius);
            if (t >= skill.impact && t <= last && (t - skill.impact) % 7 == 0) {
                strikeEffect(center);
                if (near(center, skill.radius) && visible(center) && (skill != BITE || facingPlayer())) {
                    if (skill == BITE) poison();
                    if (skill == EMERGE) player.setVelocity(player.getVelocity().setY(.95));
                    hurt(skill);
                }
            }
        }
        // damage 可能同步结束出战，不能再访问已经释放的模型。
        if (!removed && skill != null && t >= skill.duration) finish();
    }

    private void finish() {
        clearEggs();
        flight(false);
        boss.setInvulnerable(false);
        body.play("idle");
        skill = null;
        wait = enraged ? stats.recovery() / 2 : stats.recovery();
    }

    static Location between(Location from, Location to, double fraction) {
        return from.clone().add(to.toVector().subtract(from.toVector()).multiply(fraction));
    }

    static Location jump(Location start, Location end, double fraction, double height) {
        return between(start, end, fraction).add(0, 4 * height * fraction * (1 - fraction), 0);
    }

    static double segmentDistance(Location from, Location to, Location at) {
        Vector direction = to.toVector().subtract(from.toVector());
        if (direction.lengthSquared() < .0001) return from.distance(at);
        double along = at.toVector().subtract(from.toVector()).dot(direction) / direction.lengthSquared();
        return between(from, to, Math.clamp(along, 0, 1)).distance(at);
    }

    private static boolean blocked(Location from, Location to) {
        Vector delta = to.toVector().subtract(from.toVector());
        return delta.lengthSquared() > .001 && from.getWorld().rayTraceBlocks(from, delta, delta.length(),
                FluidCollisionMode.NEVER, true) != null;
    }

    private boolean visible(Location source) {
        return !blocked(source.clone().add(0, .85, 0), player.getLocation().add(0, .85, 0));
    }

    private void silk(int t) {
        if (t < skill.impact && t % 3 == 0) lane();
        Location start = origin.clone().add(0, .85, 0);
        Location chest = player.getLocation().add(0, .85, 0);
        if (skill == SILK) {
            if (t < skill.impact || shotDone) return;
            Vector dir = target.toVector().subtract(origin.toVector());
            if (dir.lengthSquared() < .001) dir = origin.getDirection().setY(0);
            if (dir.lengthSquared() < .001) dir = new Vector(0, 0, 1);
            if (bolt == null) {
                bolt = start;
                sound("minecraft:entity.breeze.shoot", 1.4f);
            }
            double distance = Math.min(24, (t - skill.impact + 1) * 1.5);
            Location end = start.clone().add(dir.normalize().multiply(distance));
            var obstacle = bolt.getWorld().rayTraceBlocks(bolt, dir, bolt.distance(end), FluidCollisionMode.NEVER, true);
            if (obstacle != null) end = obstacle.getHitPosition().toLocation(bolt.getWorld());
            strand(bolt, end);
            player.spawnParticle(Particle.SNOWFLAKE, end, 8, .18, .18, .18, .02);
            if (segmentDistance(bolt, end, chest) <= SILK.radius && !blocked(bolt, chest)) {
                shotDone = true;
                rootUntil = age + 20;
                sound("minecraft:block.cobweb.place", .9f);
                hurt(SILK);
                return;
            }
            bolt = end;
            shotDone = obstacle != null || distance >= 24;
            return;
        }
        if (t == PULL.impact) {
            tether = inLane(origin, target, player.getLocation(), PULL.radius) && !blocked(start, chest);
            if (tether) hurt(PULL);
            if (removed) return;
        }
        if (!tether) return;
        Vector delta = start.toVector().subtract(chest.toVector());
        if (blocked(start, chest) || delta.lengthSquared() < 4 || delta.lengthSquared() > 28 * 28) {
            tether = false;
            sound("minecraft:entity.leash_knot.break", 1.3f);
            return;
        }
        if (t % 2 == 0) WeaverEffects.tether(player, start, chest, t);
        if (t % 3 == 0) player.setVelocity(delta.normalize().multiply(.5).setY(.09));
    }

    private void slam(int t) {
        if (t < SLAM.impact && t % 3 == 0) ring(target, SLAM.radius);
        if (t >= 7 && t <= SLAM.impact) {
            if (t == 7) flight(true);
            Location at = jump(origin, target, (t - 6) / 16.0, jumpHeight);
            if (!boss.teleport(at)) {
                finish();
                return;
            }
            if (t == 7) sound("minecraft:entity.breeze.jump", .7f);
        }
        if (t < SLAM.impact) return;
        if (t == SLAM.impact) {
            flight(false);
            sound("minecraft:entity.generic.explode", .75f);
            debris(target, Material.STONE, 35);
        }
        double radius = SLAM.radius * (t - SLAM.impact + 1) / (SLAM.duration - SLAM.impact + 1);
        int count = (int) Math.ceil(6 * radius);
        for (int i = 0; i < count; i++) {
            Location point = radial(target, radius, 2 * Math.PI * i / count);
            if (!blocked(target.clone().add(0, .3, 0), point.clone().add(0, .3, 0)))
                player.spawnParticle(Particle.SMALL_GUST, point.add(0, .18, 0), 1, 0, 0, 0, 0);
        }
        Location here = player.getLocation();
        double distance = Math.hypot(here.getX() - target.getX(), here.getZ() - target.getZ());
        if (!waveHit && distance <= SLAM.radius && Math.abs(distance - radius) <= .55
                && Math.abs(here.getY() - target.getY()) <= .85 && visible(target)) {
            waveHit = true;
            hurt(SLAM);
        }
    }

    private static Location radial(Location at, double r, double angle) {
        return at.clone().add(r * Math.cos(angle), 0, r * Math.sin(angle));
    }

    private void burrow(int t) {
        if (t == 12) {
            boss.setInvulnerable(true);
            decoys.clear();
            sound("minecraft:block.gravel.break", .65f);
        }
        if (t <= 18) {
            target = arena.groundTarget(player.getLocation(), target);
        }
        if (t == 18) {
            double angle = java.util.concurrent.ThreadLocalRandom.current().nextDouble(2 * Math.PI);
            for (int i = 0; i < 6 && decoys.size() < 2; i++) {
                Location fake = radial(target, 6, angle + i * 2.4);
                if (arena.safe(fake) && decoys.stream().noneMatch(existing -> existing.distanceSquared(fake) < 16))
                    decoys.add(fake);
            }
        }
        if (t >= 12) debris(between(origin, target, (t - 12) / 21.0), Material.DIRT, 6);
        if (t >= 18 && t % 3 == 0) {
            ring(target, BURROW.radius);
            if (t < 30) for (Location fake : decoys) {
                ring(fake, BURROW.radius);
                debris(fake, Material.DIRT, 6);
            }
        }
        if (t == 30) {
            debris(target, Material.COARSE_DIRT, 24);
            sound("minecraft:block.rooted_dirt.break", .8f);
        }
        if (t == BURROW.duration) {
            if (boss.collidesAt(target) || !boss.teleport(target)) { finish(); return; }
            skill = EMERGE;
            elapsed = 0;
            body.play(skill.animation);
        }
    }

    private static void face(Mannequin mob, Location point) {
        Vector delta = point.toVector().subtract(mob.getLocation().toVector()).setY(0);
        if (delta.lengthSquared() > .001) mob.setRotation((float) Math.toDegrees(Math.atan2(-delta.getX(), delta.getZ())), 0);
    }

    private boolean facingPlayer() {
        return origin.getDirection().dot(player.getLocation().toVector().subtract(origin.toVector()).setY(0)) >= 0;
    }

    private boolean near(Location at, double radius) {
        return player.getLocation().distanceSquared(at) <= radius * radius;
    }

    static boolean inLane(Location from, Location to, Location player, double width) {
        Vector delta = player.toVector().subtract(from.toVector());
        Vector direction = to.toVector().subtract(from.toVector()).setY(0);
        if (direction.lengthSquared() < .001) return delta.lengthSquared() <= width * width;
        double along = delta.dot(direction.normalize());
        return along >= 0 && along <= 24 && delta.subtract(direction.multiply(along)).lengthSquared() <= width * width;
    }

    private void lane() {
        Vector delta = target.toVector().subtract(origin.toVector()).setY(0);
        if (delta.lengthSquared() < .001) {
            BossTelegraph.ring(player, origin, skill.radius, BossTelegraph.DANGER);
            return;
        }
        double length = skill == DASH ? delta.length() : 24;
        Vector forward = delta.normalize();
        if (skill != DASH) {
            Location muzzle = origin.clone().add(0, .85, 0);
            var obstacle = origin.getWorld().rayTraceBlocks(muzzle, forward, length, FluidCollisionMode.NEVER, true);
            if (obstacle != null) length = muzzle.toVector().distance(obstacle.getHitPosition());
        }
        Vector edge = new Vector(-forward.getZ(), 0, forward.getX()).multiply(skill.radius);
        Location end = origin.clone().add(forward.clone().multiply(length));
        Location start = origin;
        if (skill == DASH) {
            // 第一次碰撞检测在冲刺路径的 1/7 处。
            start = between(origin, end, 1.0 / 7);
            double angle = Math.atan2(forward.getZ(), forward.getX());
            BossTelegraph.arc(player, start, skill.radius, angle + Math.PI / 2, Math.PI, BossTelegraph.DANGER);
            BossTelegraph.arc(player, end, skill.radius, angle - Math.PI / 2, Math.PI, BossTelegraph.DANGER);
        } else {
            for (Location point : List.of(origin, end)) {
                BossTelegraph.line(player, point.clone().subtract(edge), point.clone().add(edge), BossTelegraph.DANGER);
            }
        }
        for (int sign : new int[]{-1, 1}) {
            Vector offset = edge.clone().multiply(sign);
            BossTelegraph.line(player, start.clone().add(offset), end.clone().add(offset), BossTelegraph.DANGER);
        }
    }

    private void ring(Location at, double radius) {
        if (skill == BITE) {
            Vector forward = origin.getDirection().setY(0);
            double start = Math.atan2(forward.getZ(), forward.getX()) - Math.PI / 2;
            Vector side = new Vector(Math.cos(start), 0, Math.sin(start)).multiply(radius);
            BossTelegraph.arc(player, at, radius, start, Math.PI, BossTelegraph.DANGER);
            BossTelegraph.line(player, at.clone().subtract(side), at.clone().add(side), BossTelegraph.DANGER);
        } else if (skill == AWAKEN) {
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4;
                Location base = at.clone().add(radius * Math.cos(a), 0, radius * Math.sin(a));
                BossTelegraph.ring(player, base.getBlock().getLocation().add(.5, 0, .5), .65, WARNING);
            }
        } else {
            BossTelegraph.ring(player, at, radius, BossTelegraph.DANGER);
        }
    }

    private void sound(String key, float pitch) {
        player.playSound(boss.getLocation(), key, 1f, pitch);
    }

    private void debris(Location at, Material material, int count) {
        player.spawnParticle(Particle.BLOCK, at.clone().add(0, .22, 0), count, .55, .15, .55, .08,
                material.createBlockData());
    }

    private void strand(Location from, Location to) {
        int n = Math.max(2, (int) Math.ceil(from.distance(to) * 1.4));
        for (int i = 0; i < n; i++) {
            Location at = between(from, to, (double) i / n);
            player.spawnParticle(Particle.SNOWFLAKE, at, 1, 0, 0, 0, 0);
        }
    }

    private void strikeEffect(Location at) {
        if (skill == BITE) {
            Location jaw = at.clone().add(at.getDirection().multiply(1.6)).add(0, .7, 0);
            player.spawnParticle(Particle.ITEM_SLIME, jaw, 14, .45, .22, .45, .1);
            player.spawnParticle(Particle.SNEEZE, jaw, 8, .25, .25, .25, .04);
            sound("minecraft:entity.spider.hurt", 1.35f);
        } else if (skill == STAB) {
            for (int i = 0; i < 8; i++) {
                String foot = (i < 4 ? "left" : "right") + (i % 4 + 1) + "_foot";
                Location start = body.bonePoint(foot, radial(at, 1.5, i * Math.PI / 4).add(0, 1.35, 0));
                double angle = Math.atan2(start.getZ() - at.getZ(), start.getX() - at.getX());
                Location tip = radial(at, STAB.radius, angle).add(0, .12, 0);
                player.spawnParticle(Particle.TRAIL, start, 1, 0, 0, 0, 0,
                        new Particle.Trail(tip, Color.fromRGB(251, 199, 85), 3));
                player.spawnParticle(Particle.CRIT, tip, 3, .1, .12, .1, .05);
            }
            sound("minecraft:block.pointed_dripstone.land", 1.1f);
        } else {
            debris(at, Material.COARSE_DIRT, 42);
            player.spawnParticle(Particle.DUST_PLUME, at, 12, .9, .2, .9, .05);
            sound("minecraft:block.deepslate.break", .7f);
        }
    }

    private void rageAura() {
        Location at = boss.getLocation();
        Location abdomen = body.bonePoint("corolla", at.clone().subtract(at.getDirection().multiply(.4)).add(0, 2.5, 0));
        player.spawnParticle(Particle.FLAME, abdomen, 5, .38, .23, .38, .01);
        for (int i = 0; i < 3; i++) {
            double a = age * .09 + 2 * Math.PI * i / 3;
            Location from = radial(at, 1.7, a).add(0, .2, 0);
            player.spawnParticle(Particle.TRAIL, from, 1, 0, 0, 0, 0,
                    new Particle.Trail(abdomen, Color.fromRGB(255, 104, 35), 8));
        }
    }

    private void hurt(Skill action) {
        player.damage(stats.damage() * action.multiplier, boss);
    }

    private static final int WALL_LOCK = 81; // 贴墙待机 30 刻后锁定。
    private static final int POUNCE_TICKS = 16;

    private void climb(int t) {
        int impact = pounceImpact;
        int launch = impact - POUNCE_TICKS;
        if (t <= 20) {
            Location at = between(origin, wall, t / 20.0);
            at.setYaw(wall.getYaw());
            if (!boss.teleport(at)) { finish(); return; }
        }
        if (t >= 21 && t <= launch && !perch.supported(boss.getLocation())) {
            finish();
            return;
        }
        if (t == 21) {
            flight(true);
            body.play("wall_climb");
        }
        if (t >= 21 && t <= 44 && !boss.teleport(wall.clone().add(0, (t - 20) * perch.height() / 24.0, 0))) {
            finish();
            return;
        }
        if (t == 45) body.play("wall_stop");
        if (t == 51) body.play("wall_idle");
        if (t == WALL_LOCK) {
            target = arena.groundTarget(player.getLocation(), null);
            if (target == null || boss.collidesAt(target)) { finish(); return; }
            sound("minecraft:entity.spider.hurt", .75f);
        }
        if (t < WALL_LOCK) return;
        if (t <= impact && (t - WALL_LOCK) % 3 == 0) ring(target, WALL.radius);
        if (t == launch - 6) body.play(SLAM.animation);
        if (t == launch) {
            origin = boss.getLocation();
            Vector direction = target.toVector().subtract(origin.toVector()).setY(0);
            if (direction.lengthSquared() > .001) origin.setDirection(direction);
            boss.setRotation(origin.getYaw(), 0);
            Location contact = origin.clone().add(perch.face().getDirection().multiply(.48)).add(0, .6, 0);
            player.spawnParticle(Particle.BLOCK, contact, 24, .35, .5, .35, .14,
                    origin.getBlock().getRelative(perch.face()).getBlockData());
            player.spawnParticle(Particle.DUST_PLUME, contact, 5, .25, .35, .25, .03);
            sound("minecraft:entity.breeze.jump", .7f);
        }
        if (t > launch && t <= impact) {
            Location next = jump(origin, target, (t - launch) / (double) POUNCE_TICKS, 1.5);
            // 远距离飞扑每刻可能跨越多个方块，沿途也要检查碰撞。
            Location from = boss.getLocation();
            int steps = Math.max(1, (int) Math.ceil(from.distance(next) * 4));
            for (int i = 1; i <= steps; i++) {
                if (boss.collidesAt(between(from, next, i / (double) steps))) { finish(); return; }
            }
            if (!boss.teleport(next)) { finish(); return; }
            WeaverEffects.slipstream(player, from, next, true);
            if (t == impact) pounceLand();
        }
        if (t >= impact + WALL.duration - WALL.impact) {
            finish();
            wait = 0;
        }
    }

    private void pounceLand() {
        flight(false);
        Location ground = arena.groundTarget(target, null);
        if (ground == null || Math.abs(ground.getY() - target.getY()) > .05) { finish(); return; }
        body.play("stunned");
        sound("minecraft:entity.generic.explode", .8f);
        Location center = target.clone().add(0, .25, 0);
        for (int i = 0; i < 8; i++) {
            Location edge = radial(center, WALL.radius, i * Math.PI / 4);
            if (!blocked(center, edge)) strand(center, edge);
        }
        fields.add(new Field(target, WALL, age + 100, null));
        if (!near(target, WALL.radius) || !visible(target)) return;
        Vector away = player.getLocation().toVector().subtract(target.toVector()).setY(0);
        if (away.lengthSquared() < .001) away = origin.getDirection().setY(0);
        hurt(WALL);
        if (!removed && !player.isDead()) player.setVelocity(away.normalize().multiply(1.1).setY(.42));
    }

    private void poison() {
        venom = Math.min(3, venom + 1);
        venomExpiry = age + 200;
    }

    private void bloom() {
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
        Field field = new Field(target, BLOOM, age + 160, flower);
        fields.add(field);
        WeaverEffects.bud(target, field.parts);
        sound("minecraft:block.azalea_leaves.place", .75f);
    }

    private void tickFields() {
        if (age >= pillarExpiry && !pillars.isEmpty()) clearPillars();
        if (age % 12 == 0) {
            for (Block base : pillarBases) WeaverEffects.rune(player, base, age);
        }
        if (age < rootUntil && age % 4 == 0) {
            player.spawnParticle(Particle.SNOWFLAKE, player.getLocation().add(0, .3, 0), 9, .24, .2, .24, .01);
        }
        fields.removeIf(field -> {
            if (field.flower != null && (age >= field.expires || field.flower.isDead() || !field.flower.isValid())) {
                player.spawnParticle(Particle.CHERRY_LEAVES, field.center.clone().add(0, 1, 0), 12, .4, .3, .4, 0);
                field.remove();
                return true;
            }
            return age >= field.expires;
        });
        boolean spores = false;
        for (Field field : fields) {
            boolean web = field.kind == WALL;
            if (!web) WeaverEffects.grow(field.parts, age - (field.expires - 160));
            if (age % 5 == 0) {
                BossTelegraph.ring(player, field.center, field.kind.radius,
                        web ? BossTelegraph.WEB : BossTelegraph.SPORES);
                player.spawnParticle(web ? Particle.WHITE_ASH : Particle.SPORE_BLOSSOM_AIR,
                        field.center.clone().add(0, .65, 0), 15, 1.4, .4, 1.4, 0);
                if (!web) {
                    Location bud = field.center.clone().add(0, 1.8, 0);
                    player.spawnParticle(Particle.CHERRY_LEAVES, bud, 5, .45, .1, .45, 0);
                    for (int i = 0; i < 5; i++) {
                        Location petal = radial(bud, .8, age * .04 + i * Math.PI * .4);
                        player.spawnParticle(Particle.TRAIL, bud, 1, 0, 0, 0, 0,
                                new Particle.Trail(petal, Color.fromRGB(218, 105, 255), 6));
                    }
                }
            }
            if (!near(field.center, field.kind.radius) || !visible(field.center)) continue;
            if (web && age % 5 == 0) player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 2));
            if (!web) spores = true;
        }
        if (age >= venomExpiry) venom = 0;
        if (age % 20 == 0 && (spores || venom > 0)) {
            // 毒素由本场战斗结算，不在退场后继续扣血。
            player.spawnParticle(Particle.SNEEZE, player.getLocation().add(0, 1, 0), 8, .25, .3, .25, 0);
            player.damage(stats.damage() * ((spores ? BLOOM.multiplier : 0) + .1 * venom), boss);
        }
    }

    private void raisePillars(int layer) {
        arena.invalidate();
        if (layer > 0) {
            for (Block previous : List.copyOf(pillars)) {
                if (previous.getY() != origin.getBlockY() + layer - 1
                        || previous.getType() != Material.MOSSY_STONE_BRICKS) continue;
                Block next = previous.getRelative(BlockFace.UP);
                if (next.getType() != Material.AIR || !next.getWorld().getNearbyEntities(
                        next.getLocation().add(.5, .5, .5), .6, .6, .6).isEmpty()) continue;
                next.setType(Material.MOSSY_STONE_BRICKS, false);
                pillars.add(next);
                debris(next.getLocation().add(.5, 1, .5), Material.MOSSY_STONE_BRICKS, 5);
            }
            return;
        }
        clearPillars();
        pillarExpiry = age + 240;
        for (int i = 0; i < 8; i++) {
            double angle = i * Math.PI / 4;
            Location at = origin.clone().add(AWAKEN.radius * Math.cos(angle), 0, AWAKEN.radius * Math.sin(angle));
            if (!arena.safe(at)) continue;
            Block base = at.getBlock();
            if (!base.getWorld().getNearbyEntities(base.getLocation().add(.5, 1.5, .5), .6, 1.5, .6).isEmpty()) continue;
            List<Block> column = List.of(base, base.getRelative(BlockFace.UP), base.getRelative(BlockFace.UP, 2));
            if (column.stream().anyMatch(block -> block.getType() != Material.AIR)) continue;
            base.setType(Material.MOSSY_STONE_BRICKS, false);
            pillars.add(base);
            pillarBases.add(base);
            Location foot = base.getLocation().add(.5, .1, .5);
            player.spawnParticle(Particle.DUST_PLUME, foot, 6, .5, .08, .5, .04);
            player.spawnParticle(Particle.SMALL_GUST, foot, 3, .52, .05, .52, .04);
        }
        sound("minecraft:block.stone.place", .6f);
    }

    private void clearPillars() {
        for (Block block : pillars) {
            if (block.getType() == Material.MOSSY_STONE_BRICKS) block.setType(Material.AIR, false);
        }
        pillarBases.clear();
        pillars.clear();
        arena.invalidate();
    }

    private record Young(Body model, int born) {}

    private void layEggs(int t, int count) {
        Location start = body.bonePoint("silk", origin.clone().subtract(origin.getDirection().multiply(1.4)).add(0, 1, 0));
        for (int i = 0; i < count && brood.size() + eggs.size() < stats.broodSize(); i++) {
            double angle = 2 * Math.PI * (brood.size() + eggs.size()) / stats.broodSize();
            Location end = radial(origin, 1.6, angle);
            if (!arena.safe(end)) end = origin.clone();
            BlockDisplay shell = BossVisual.block(start, Material.TURTLE_EGG, 1.35f, 1.35f, 1.35f);
            eggs.add(new Egg(shell, start, end, t));
        }
    }

    private void tickEggs(int t) {
        for (var it = eggs.iterator(); it.hasNext();) {
            Egg egg = it.next();
            int life = t - egg.laid;
            if (life <= 8) {
                Location point = jump(egg.start, egg.end, life / 8.0, 1.2);
                point.setPitch(0);
                point.setYaw(0);
                egg.shell.teleport(point);
            } else if (life == 9 || life == 12 || life == 15) {
                float size = life == 12 ? 1.45f : 1.95f;
                BossVisual.shape(egg.shell, 0, 0, 0, size, size, size, 3);
            } else if (life >= 18) {
                it.remove();
                egg.shell.remove();
                Location at = arena.safe(egg.end) ? egg.end : origin;
                debris(at, Material.TURTLE_EGG, 14);
                player.spawnParticle(Particle.TRIAL_SPAWNER_DETECTION, at.clone().add(0, .4, 0), 8, .25, .25, .25, .02);
                player.playSound(at, "minecraft:entity.turtle.egg_hatch", .8f, 1.25f);
                if (brood.size() >= stats.broodSize()) continue;
                double hp = Math.max(2, stats.health() * .025);
                try {
                    brood.add(new Young(new Body(at, hp, hp, true), age));
                } catch (RuntimeException | LinkageError ex) {
                    boss.getServer().getLogger().log(Level.WARNING, "遗迹幼蛛生成失败", ex);
                }
            }
        }
    }

    private void clearEggs() {
        for (Egg egg : eggs) egg.shell.remove();
        eggs.clear();
    }

    private void tickBrood() {
        for (var it = brood.iterator(); it.hasNext();) {
            Young young = it.next();
            Mannequin mob = young.model.entity;
            int life = age - young.born;
            if (!mob.isValid() || mob.isDead() || life >= 300) {
                it.remove();
                arena.forget(mob);
                young.model.close();
                continue;
            }
            if (life < 9 || !WeaverArena.grounded(mob)) continue;
            face(mob, player.getLocation());
            boolean close = near(mob.getLocation(), SUMMON.radius) && mob.hasLineOfSight(player);
            young.model.play(!close && arena.step(mob, player.getLocation(), enraged ? .23 : .17, age) ? "walk" : "idle");
            if (close && life % (enraged ? 20 : 30) == 0) {
                // 使用母蛛作为伤害来源，沿用总力战属性克制及死亡判定。
                poison();
                hurt(SUMMON);
                if (removed) return;
            }
        }
    }

    @Override public void remove() {
        if (removed) return;
        removed = true;
        HandlerList.unregisterAll(this);
        if (task != null) task.cancel();
        if (bar != null) bar.remove();
        try {
            clearPillars();
            clearEggs();
            fields.forEach(Field::remove);
            fields.clear();
            for (Young young : brood) young.model.close();
            brood.clear();
        } finally {
            try { body.close(); }
            finally { if (ownsTicket) heldChunk.removePluginChunkTicket(plugin); }
        }
    }
}
