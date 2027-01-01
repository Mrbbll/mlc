package com.mlc.mlc.totalassault.boss.weaver;

import com.google.gson.Gson;
import com.mlc.mlc.totalassault.boss.AssaultBossBar;
import com.mlc.mlc.totalassault.boss.BossArea;
import com.mlc.mlc.totalassault.boss.BossTactics;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.BossTelegraph;
import com.mlc.mlc.totalassault.boss.weaver.RuinsWeaver.Model;
import com.mlc.mlc.totalassault.boss.weaver.RuinsWeaver.Progress;
import com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill;

import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.random.RandomGenerator;

import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.SILK_COUNT;
import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.SILK_INTERVAL;
import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.*;

/** 每场战斗只有一个主线程任务。锁定点和所有幼蛛均归本次出战所有。 */
final class WeaverSkills implements BossHandle, Listener {
    private static final Gson GSON = new Gson();

    private static final Particle.DustOptions WARNING = new Particle.DustOptions(Color.fromRGB(255, 145, 56), 1.25f);
    private static final List<Skill> ROTATION = List.of(SILK, DASH, BITE, SLAM, SUMMON, PULL, STAB, WALL, BURROW, BLOOM, AWAKEN);
    private final List<Skill> rotation;
    private final Tactics tactics;
    private final BossTactics<Skill> memory = new BossTactics<>(Skill.class);
    private boolean falling;
    private final Arena arena;
    private final Arena.Movement movement;
    private final WeaverRites rites;
    private Arena.Wall perch;
    private record WebShot(Location start, Vector direction, int fired) {}
    private final List<WebShot> shots = new ArrayList<>(SILK_COUNT);
    private Location camp, landing;
    private int campSince, nextWallScan, pounceImpact;
    private double jumpHeight;
    private boolean tether, volleyHit, waveHit, ragePending;
    private final List<Location> decoys = new ArrayList<>();
    private final BossArea warning = new BossArea();
    private final List<BossArea> extraWarnings = new ArrayList<>();
    private final Model body;
    private final Mannequin boss;
    private final WeaverDifficulty stats;
    private final WeaverBrood brood;
    private Player player;
    private JavaPlugin plugin;
    private Chunk heldChunk;
    private boolean ownsTicket, visibilityWarning, invalidReported;
    private BukkitTask task;
    private RuinsWeaver.Intro intro;
    private AssaultBossBar bar;
    private Skill skill;
    private Location origin, target, wall;
    private int age, elapsed, wait, cursor, stunned;
    private double stun, charge;
    private boolean enraged, ramHit, removed, scriptedFlight;

    WeaverSkills(Model body, WeaverDifficulty stats) {
        this.body = body;
        this.boss = body.entity;
        this.stats = stats;
        rotation = rotationFor(stats);
        tactics = new Tactics(rotation);
        arena = new Arena(boss.getLocation());
        brood = new WeaverBrood(body, stats, arena);
        rites = new WeaverRites(arena, boss, stats);
        movement = new Arena.Movement(arena, boss, java.util.concurrent.ThreadLocalRandom.current());
    }

    void beginIntro() {
        intro = new RuinsWeaver.Intro(body);
        intro.begin();
    }

    private void stopIntro() {
        if (intro == null) return;
        intro.cancel();
        intro = null;
    }

    static List<Skill> rotationFor(WeaverDifficulty stats) {
        return ROTATION.stream().filter(stats.skills()::contains).toList();
    }

    static Progress parseProgress(String text) {
        if (text != null && !text.isBlank()) {
            try {
                Progress p = GSON.fromJson(text, Progress.class);
                if (p != null && Double.isFinite(p.stun()) && Double.isFinite(p.charge())) {
                    return new Progress(Math.clamp(p.stun(), 0, 100), Math.clamp(p.charge(), 0, 100),
                            Math.floorMod(p.cursor(), ROTATION.size()), p.enraged());
                }
            } catch (RuntimeException ignored) {
                // 旧记录或损坏的可选状态不影响已保存的血量。
            }
        }
        return new Progress(0, 0, 0, false);
    }

    @Override public UUID entityId() { return boss.getUniqueId(); }
    @Override public boolean isCombatTarget(UUID entityId) {
        return boss.getUniqueId().equals(entityId) || brood.contains(entityId) || rites.ownsFlower(entityId);
    }
    @Override public double health() { return boss.getHealth(); }
    @Override public String saveStateJson() { return GSON.toJson(new Progress(stun, charge, cursor, enraged)); }

    @Override public void start(JavaPlugin plugin, Player player, String savedStateJson) {
        if (task != null || removed) throw new IllegalStateException("蛛王控制器已启动或关闭");
        this.player = player;
        this.plugin = plugin;
        memory.start(plugin,player);
        lastHealth = health();
        retainChunk(boss.getLocation());
        plugin.getLogger().info("ruins_weaver spawned " + entityId() + " at " + boss.getLocation());
        Progress p = parseProgress(savedStateJson);
        stun = p.stun();
        charge = p.charge();
        cursor = p.cursor() % rotation.size();
        enraged = p.enraged() && stats.skills().contains(RAGE);
        if (enraged) body.enrage();
        bar = new AssaultBossBar(player, RuinsWeaver.NAME, health(), stats.health(), stun, charge);
        stopIntro();
        body.play("idle");
        body.face(player.getLocation());
        wait = WeaverDifficulty.ACTIVATION_DELAY_TICKS;
        camp = player.getLocation();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        rites.start(plugin, player);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    @Override public void onCritical() {
        onCritical(1.0);
    }

    @Override public void onCritical(double stunMultiplier) {
        // BattleManager 只转发实际造成伤害的暴击。
        if (!removed && task != null && stunned == 0) {
            stun = Math.min(100, stun + WeaverDifficulty.STUN_PER_CRITICAL * Math.max(0.0, stunMultiplier));
        }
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
        memory.sample(player.getLocation(),boss.getLocation().distance(player.getLocation()),boss.hasLineOfSight(player));
        if (stats.skills().contains(WALL) && age > WeaverDifficulty.ACTIVATION_DELAY_TICKS && stunned == 0) {
            eligibleTicks++;
            if (skill == WALL && elapsed >= 21 && elapsed < pounceImpact-POUNCE_TICKS) wallTicks++;
        }
        if (health() < lastHealth && skill == null && !scriptedFlight && stunned == 0 && wait > 13 && age >= hurtUntil) {
            hurtUntil = age+7;
            body.play("hurt");
        }
        lastHealth = health();
        if (plugin != null) {
            retainChunk(boss.getLocation());
            if (age % 20 == 0) checkVisibility();
        }
        if (camp.distanceSquared(player.getLocation()) > 9) {
            camp = player.getLocation();
            campSince = age;
        }
        // 强化在过线时立即生效，已有眩晕仍完整保留，醒来再播放狂怒动作。
        if (!enraged && stats.skills().contains(RAGE) && health() <= stats.health() * WeaverDifficulty.RAGE_THRESHOLD) {
            enraged = ragePending = true;
            body.enrage();
        }
        if (enraged && age % 5 == 0 && skill != BURROW) rageAura();
        bar.update(health(), stats.health(), stun, charge);
        rites.tick(age, skill == ULTIMATE ? origin : null);
        if (removed) return;
        brood.tick(player, age, enraged, source -> {
            rites.poison();
            strike(SUMMON, source, .65, .24);
            return !removed;
        });
        if (removed) return;
        // 落地前不再用寻路或固定高度的技能传送覆盖原生下落。
        if (!scriptedFlight && !Arena.grounded(boss)) {
            if (skill != null) interrupt();
            if (stunned == 0 && !falling) body.play("idle");
            return;
        }
        if (falling) {
            falling = false;
            heavyImpact(boss.getLocation());
            body.play("stunned");
        }
        if (stunned > 0) {
            if (--stunned == 0) body.play("idle");
            return;
        }
        if (stun >= 100) {
            falling = scriptedFlight && skill == WALL;
            interrupt();
            stunned = WeaverDifficulty.STUN_TICKS;
            stun = charge = 0;
            body.play(falling ? "wall_fall" : "stunned");
            return;
        }
        if (leapFrom != null) { leap(); return; }
        if (ragePending && skill != WALL) {
            ragePending = false;
            interrupt();
            begin(RAGE);
            return;
        }
        if (stats.skills().contains(ULTIMATE) && skill != ULTIMATE) charge = Math.min(100, charge + stats.chargePerTick(enraged));
        if (skill != null) {
            advance(++elapsed);
            return;
        }
        if (wait > 0) {
            wait--;
            reposition(age > WeaverDifficulty.ACTIVATION_DELAY_TICKS && wait > 4);
            return;
        }
        if (stats.skills().contains(ULTIMATE) && charge >= 100) {
            charge = 0;
            begin(ULTIMATE);
            return;
        }
        Location from = boss.getLocation(), here = player.getLocation();
        double distance = from.distance(here);
        boolean sight = boss.hasLineOfSight(player);
        boolean climb = stats.skills().contains(WALL) && age >= nextWallScan;
        here = memory.predict(here,SLAM.impact);
        here.setY(from.getY());
        landing = arena.groundTarget(arena.path(from, here, 10), from);
        boolean jump = sight && landing.distanceSquared(here) <= SLAM.radius * SLAM.radius;
        boolean flowerAlive = rites.flowerAlive();
        if (wallTicks > eligibleTicks*.35) climb = false;
        while (true) {
            Skill next = tactics.select(cursor, distance, brood.active(), flowerAlive,
                    age - campSince >= 60, climb, sight, jump, rites.pillarsActive());
            if (next == null) {
                // 暂无合适技能时继续走位，沿用原有的选招重试间隔。
                reposition(true);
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

    private int dodgeUntil, nextLeap, leapTick, stuckTicks, hurtUntil, defendUntil, huntUntil, controlUntil;
    private Location leapFrom, leapTo;
    private double stride, lastHealth;
    private int side = 1;

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
    public void onTargetHit(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        if (removed || player == null) return;
        var source = event.getDamager();
        if (!source.equals(player) && !(source instanceof org.bukkit.entity.Projectile shot && player.equals(shot.getShooter()))) return;
        var id = event.getEntity().getUniqueId();
        if (rites.ownsFlower(id)) defendUntil = age+85;
        else if (brood.contains(id)) huntUntil = age+70;
    }

    private void leap() {
        Location next = jump(leapFrom,leapTo,++leapTick/12.0,1.05);
        if (boss.collidesAt(next) || !boss.teleport(next) || leapTick >= 12) {
            leapFrom = null;
            flight(false);
            body.play("idle");
        }
    }

    private void reposition(boolean canWalk) {
        Location from = boss.getLocation(), target = player.getLocation();
        if (age < hurtUntil && wait > 6) return;
        if (!canWalk) {
            body.face(target);
            body.play("idle");
            stride = 0;
            return;
        }
        Vector forward = target.toVector().subtract(from.toVector()).setY(0);
        if (forward.lengthSquared()<.001) forward = new Vector(0,0,1);
        forward.normalize();
        if (memory.pressed() && age >= nextLeap && !rites.rootedOrPending() && wait >= 13) {
            nextLeap = age+105;
            Location end = arena.path(from,from.clone().subtract(forward.clone().multiply(3.8)),3.8);
            if (end.distanceSquared(from)>4 && arena.jumpHeight(from,end)>=1.05) {
                leapFrom = from;
                leapTo = end;
                leapTick = 0;
                flight(true);
                body.face(target);
                body.play("back_jump");
                sound("minecraft:entity.breeze.jump",1.2f);
                return;
            }
        }
        if (memory.dodgeReady()) {
            memory.dodged();
            dodgeUntil = age+12;
            side *= -1;
            movement.reset();
        }
        boolean evade = age < dodgeUntil;
        boolean chase = memory.kiting() || huntUntil > age || rites.rootedOrPending();
        double desired = evade ? .31 : chase ? .27 : enraged ? .21 : .135;
        stride += Math.clamp(desired-stride,-.05,.035);
        Location flower = defendUntil > age ? rites.flowerPosition() : null;
        boolean moving;
        if (evade) {
            Vector across = new Vector(-forward.getZ(),0,forward.getX()).multiply(side);
            moving = arena.localStep(boss,from.clone().add(across),stride);
            if (!moving) side *= -1;
        } else if (flower != null && from.distanceSquared(flower)>6) {
            moving = arena.step(boss,flower,stride,age);
        } else if (chase && from.distanceSquared(target)>5) {
            moving = arena.step(boss,target,stride,age);
        } else {
            moving = movement.step(player,enraged,age,stride);
        }
        if (!moving && from.distanceSquared(target)>16 && ++stuckTicks>=5) {
            movement.reset();
            side *= -1;
            stuckTicks = 0;
            moving = arena.step(boss,target,stride,age);
        }
        if (!moving) {
            body.face(target);
            body.play("stalk");
            stride *= .65;
            return;
        }
        stuckTicks = 0;
        Vector delta = boss.getLocation().toVector().subtract(from.toVector()).setY(0);
        double lateral = delta.getZ()*forward.getX()-delta.getX()*forward.getZ();
        float goal = from.clone().setDirection(forward).getYaw();
        float turn = (float)Math.IEEEremainder(goal-from.getYaw(),360);
        body.turn(from.getYaw()+Math.clamp(turn,-18f,18f));
        body.watch(target);
        boolean strafe = Math.abs(lateral) > delta.length()*.62;
        boolean sprint = delta.length() > .18;
        body.stride(delta.length()/(strafe ? .16 : sprint ? .23 : .135));
        body.play(strafe ? (lateral > 0 ? "strafe_right" : "strafe_left") : sprint ? "sprint" : "walk");
    }

    private void flight(boolean active) {
        if (scriptedFlight == active) return;
        scriptedFlight = active;
        boss.setVelocity(new Vector());
        boss.setFallDistance(0);
        boss.setGravity(!active);
    }

    private BossArea extra(int index) {
        while (extraWarnings.size() <= index) extraWarnings.add(new BossArea());
        return extraWarnings.get(index);
    }

    private void clearWarnings() {
        warning.clear();
        extraWarnings.forEach(BossArea::clear);
    }

    private void interrupt() {
        memory.interrupt(skill);
        memory.interrupt(perchAction);
        leapFrom = null;
        perchAction = null;
        if (skill == ULTIMATE) rites.rain.clearDrops();
        if (skill == AWAKEN) rites.clearPillars();
        clearWarnings();
        shots.clear();
        brood.clearEggs();
        flight(false);
        boss.setInvulnerable(false);
        skill = null;
        wait = 0;
        movement.reset();
    }

    private void begin(Skill next) {
        skill = next;
        memory.cast(next,next.multiplier > 0 && next != SUMMON && next != BLOOM);
        BossTelegraph.cast(player, RuinsWeaver.NAME, next.title);
        movement.reset();
        tether = volleyHit = waveHit = false;
        clearWarnings();
        shots.clear();
        elapsed = 0;
        ramHit = false;
        body.face(next == WALL ? perch.base() : player.getLocation());
        origin = boss.getLocation();
        target = memory.predict(player.getLocation(),next.impact);
        target.setY(origin.getY());
        if (next == AWAKEN) {
            target = rites.prepareTemple(origin);
            body.face(target);
        }
        if (next == SLAM) target = landing;
        if (next == DASH) target = arena.groundTarget(arena.path(origin, target, 13), origin);
        if (next == SLAM || next == DASH || next == PULL || next == SILK) body.face(target);
        if (next == BLOOM || next == BURROW) target = arena.groundTarget(player.getLocation(), origin.clone());
        if (next == WALL) {
            startPatrol();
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
            temple(t);
        } else if (skill == ULTIMATE) {
            funeral(t);
        } else if (skill == RAGE) {
            if (t == skill.impact) sound("minecraft:entity.ravager.roar", .85f);
        } else if (skill == BLOOM) {
            if (t < skill.impact && t % 3 == 0) ring(target, skill.radius);
            if (t == skill.impact) { warning.clear(); rites.bloom(target); }
        } else if (skill == SUMMON) {
            brood.advance(player, origin, age, t);
        } else if (skill == DASH) {
            if (t <= 8 && t % 2 == 1) lane();
            if (t == 8) sound("minecraft:entity.ravager.step", .7f);
            if (t == 14) clearWarnings();
            if (t >= 8 && t <= 14) {
                Location previous = boss.getLocation();
                Location step = arena.groundTarget(between(origin, target, (t - 7) / 7.0), previous);
                if (!boss.teleport(step)) { finish(); return; }
                WeaverLightShow.debris(player, step, Material.STONE, 5);
                WeaverLightShow.slipstream(player, previous, step, false);
                if (t == 14) WeaverLightShow.impact(player, step);
                if (!ramHit && segmentDistance(previous, step, player.getLocation()) <= skill.radius && visible(step)) {
                    ramHit = true;
                    strike(DASH, origin, 1.95, .5);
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
                if (t == last) warning.clear();
                strikeEffect(center);
                if (near(center, skill.radius) && visible(center) && (skill != BITE || facingPlayer())) {
                    if (skill == BITE) rites.poison();
                    switch (skill) {
                        case BITE -> strike(BITE, center, 1.15, .35);
                        case STAB -> strike(STAB, center, t == last ? 1.5 : .75, t == last ? .48 : .22);
                        case EMERGE -> strike(EMERGE, center, 1.25, .95);
                        default -> hurt(skill);
                    }
                }
            }
        }
        // damage 可能同步结束出战，不能再访问已经释放的模型。
        if (!removed && skill != null && t >= skill.duration) finish();
    }

    private void finish() {
        if (skill == ULTIMATE) rites.rain.clearDrops();
        clearWarnings();
        shots.clear();
        brood.clearEggs();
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

    static boolean blocked(Location from, Location to) {
        Vector delta = to.toVector().subtract(from.toVector());
        return delta.lengthSquared() > .001 && from.getWorld().rayTraceBlocks(from, delta, delta.length(),
                FluidCollisionMode.NEVER, true) != null;
    }

    private boolean visible(Location source) {
        return !blocked(source.clone().add(0, .85, 0), player.getLocation().add(0, .85, 0));
    }

    private void volley(int t, Location chest) {
        int offset = t - SILK.impact;
        int last = (SILK_COUNT - 1) * SILK_INTERVAL;
        if (offset < 0 && t % 3 == 0) lane();
        if (offset >= 0 && offset <= last && offset % SILK_INTERVAL == 0) {
            warning.clear();
            Vector direction = target.toVector().subtract(origin.toVector()).setY(0);
            if (direction.lengthSquared() < .001) direction = origin.getDirection().setY(0);
            if (direction.lengthSquared() < .001) direction = new Vector(0, 0, 1);
            shots.add(new WebShot(origin.clone().add(0, .85, 0), direction.normalize(), t));
            sound("minecraft:entity.breeze.shoot", 1.2f + .1f * (offset / SILK_INTERVAL));
        }
        // 每发单独锁定方向，下一发预警不改变已离膛弹道。
        if (offset > 0 && offset < last) {
            if (offset % SILK_INTERVAL == 1) {
                target = memory.predict(player.getLocation(),SILK_INTERVAL);
                target.setY(origin.getY());
                body.face(target);
            }
            if (offset % SILK_INTERVAL == 1 || offset % SILK_INTERVAL == 5) lane();
        }
        for (var it = shots.iterator(); it.hasNext();) {
            WebShot shot = it.next();
            double distance = (t - shot.fired) * 1.5;
            Location from = shot.start.clone().add(shot.direction.clone().multiply(distance));
            var obstacle = from.getWorld().rayTraceBlocks(from, shot.direction.clone(), 1.5,
                    FluidCollisionMode.NEVER, true);
            Location end = obstacle == null ? from.clone().add(shot.direction.clone().multiply(1.5))
                    : obstacle.getHitPosition().toLocation(from.getWorld());
            strand(from, end);
            player.spawnParticle(Particle.SNOWFLAKE, end, 8, .18, .18, .18, .02);
            if (segmentDistance(from, end, chest) <= SILK.radius && !blocked(from, chest)) {
                it.remove();
                sound("minecraft:block.cobweb.place", .9f);
                if (!volleyHit) {
                    volleyHit = true;
                    // 先给击退留出移动时间，随后禁锢整两秒。
                    rites.root();
                    controlUntil = age+WeaverDifficulty.ROOT_TICKS+44;
                    strike(SILK, shot.start, .95, .25);
                    if (removed || player.isDead()) return;
                } else {
                    rites.refreshRoot();
                }
            } else if (obstacle != null || distance + 1.5 >= 24) it.remove();
        }
    }

    private void silk(int t) {
        Location chest = player.getLocation().add(0, .85, 0);
        if (skill == SILK) {
            volley(t, chest);
            return;
        }
        if (t < PULL.impact && t % 3 == 0) lane();
        Location start = origin.clone().add(0, .85, 0);
        if (t == PULL.impact) {
            warning.clear();
            tether = inLane(origin, target, player.getLocation(), PULL.radius) && !blocked(start, chest);
            if (tether) {
                player.playSound(chest, "minecraft:block.chain.place", 1f, 1.25f);
                hurt(PULL);
            }
            if (removed) return;
        }
        if (!tether) return;
        Vector delta = start.toVector().subtract(chest.toVector());
        if (blocked(start, chest) || delta.lengthSquared() < 4 || delta.lengthSquared() > 28 * 28) {
            tether = false;
            sound("minecraft:block.cobweb.break", 1.3f);
            return;
        }
        if (t % 2 == 0) WeaverLightShow.tether(player, start, chest, t);
        if (t % 3 == 0 && !rites.rain.bound(age)) player.setVelocity(delta.normalize().multiply(.5).setY(.09));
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
            warning.clear();
            target = arena.groundTarget(target, target);
            boss.teleport(target);
            flight(false);
            heavyImpact(target);
            WeaverLightShow.debris(player, target, Material.STONE, 35);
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
            strike(SLAM, target, 1.6, .62);
        }
    }

    static Location radial(Location at, double r, double angle) {
        return at.clone().add(r * Math.cos(angle), 0, r * Math.sin(angle));
    }

    private void burrow(int t) {
        if (t == 12) {
            boss.setInvulnerable(true);
            decoys.clear();
            sound("minecraft:block.gravel.break", .65f);
        }
        if (t <= 18) {
            target = arena.groundTarget(memory.predict(player.getLocation(),15),target);
        }
        if (t == 18) {
            double angle = java.util.concurrent.ThreadLocalRandom.current().nextDouble(2 * Math.PI);
            for (int i = 0; i < 6 && decoys.size() < 2; i++) {
                Location fake = radial(target, 6, angle + i * 2.4);
                if (arena.safe(fake) && decoys.stream().noneMatch(existing -> existing.distanceSquared(fake) < 16))
                    decoys.add(fake);
            }
        }
        if (t >= 12) WeaverLightShow.debris(player, between(origin, target, (t - 12) / 21.0), Material.DIRT, 6);
        if (t >= 18 && t % 3 == 0) {
            ring(target, BURROW.radius);
            if (t < 30) for (int i = 0; i < decoys.size(); i++) {
                Location fake = decoys.get(i);
                if (!extra(i).circle(fake, BURROW.radius, BossArea.Circle.DANGER))
                    BossTelegraph.ring(player, fake, BURROW.radius, BossTelegraph.DANGER);
                WeaverLightShow.debris(player, fake, Material.DIRT, 6);
            }
        }
        if (t == 30) {
            extraWarnings.forEach(BossArea::clear);
            WeaverLightShow.debris(player, target, Material.COARSE_DIRT, 24);
            sound("minecraft:block.rooted_dirt.break", .8f);
        }
        if (t == BURROW.duration) {
            Location emergeAt = arena.groundTarget(target, target);
            if (boss.collidesAt(emergeAt)) emergeAt = origin;
            if (boss.collidesAt(emergeAt) || !boss.teleport(emergeAt)) { finish(); return; }
            target = emergeAt;
            body.face(player.getLocation());
            skill = EMERGE;
            elapsed = 0;
            body.play(skill.animation);
        }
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
            if (!warning.circle(origin, skill.radius, BossArea.Circle.DANGER))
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
            // 伤害检测覆盖每一段位移，包括起点到第一步。
            double angle = Math.atan2(forward.getZ(), forward.getX());
            if (warning.lane(start, end, skill.radius, true)
                    && extra(0).fan(start, skill.radius, angle + Math.PI, 180)
                    && extra(1).fan(end, skill.radius, angle, 180)) return;
            BossTelegraph.arc(player, start, skill.radius, angle + Math.PI / 2, Math.PI, BossTelegraph.DANGER);
            BossTelegraph.arc(player, end, skill.radius, angle - Math.PI / 2, Math.PI, BossTelegraph.DANGER);
        } else {
            if (warning.lane(start, end, skill.radius, false)) return;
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
            if (warning.fan(at, radius, start + Math.PI / 2, 180)) return;
            Vector side = new Vector(Math.cos(start), 0, Math.sin(start)).multiply(radius);
            BossTelegraph.arc(player, at, radius, start, Math.PI, BossTelegraph.DANGER);
            BossTelegraph.line(player, at.clone().subtract(side), at.clone().add(side), BossTelegraph.DANGER);
        } else if (skill == AWAKEN) {
            for (int i = 0; i < rites.sites().size(); i++) {
                Location mark = rites.sites().get(i).getLocation().add(.5, 0, .5);
                if (!extra(i).circle(mark, .65, BossArea.Circle.HOLY))
                    BossTelegraph.ring(player, mark, .65, WARNING);
            }
        } else if (!warning.circle(at, radius, BossArea.Circle.DANGER)) {
            BossTelegraph.ring(player, at, radius, BossTelegraph.DANGER);
        }
    }

    private void heavyImpact(Location center) {
        player.playSound(center, "minecraft:item.mace.smash_ground_heavy", 2f, .73f);
        player.playSound(center, "minecraft:entity.generic.explode", 1.5f, .65f);
        player.playSound(center, "minecraft:block.deepslate.break", 1.3f, .85f);
    }

    private void sound(String key, float pitch) {
        player.playSound(boss.getLocation(), key, 1f, pitch);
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
            WeaverLightShow.debris(player, at, Material.COARSE_DIRT, 42);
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

    private void strike(Skill action, Location source, double power, double lift) {
        // 冲锋沿行进方向推，避免冲过玩家的那一刻把人反向打回。
        Vector away = (action == DASH ? target : player.getLocation()).toVector()
                .subtract(source.toVector()).setY(0);
        if (away.lengthSquared() < .001 && origin != null)
            away = source.toVector().subtract(origin.toVector()).setY(0);
        if (away.lengthSquared() < .001) away = source.getDirection().setY(0);
        if (away.lengthSquared() < .001) away = new Vector(0, 0, 1);
        hurt(action);
        if (removed || player.isDead() || !player.isOnline() || player.getWorld() != source.getWorld()) return;
        if (rites.rain.bound(age)) return;
        // 幼蛛群攻不覆盖母蛛的禁锢或牵引。
        if (action == SUMMON && (rites.rootedOrPending() || (skill == PULL && tether))) return;
        player.setVelocity(away.normalize().multiply(power).setY(lift));
    }

    private void hurt(Skill action) {
        memory.hit(action == EMERGE ? BURROW : action);
        player.damage(stats.damage() * action.multiplier, boss);
    }

    private int wallLock, wallDirection, wallTicks, eligibleTicks, wallDecision;
    private Skill perchAction;
    private Location wallMark, eggBase;
    private int wallActionAge;

    static int patrolTicks(int wallTicks, int totalTicks) {
        // 目标 30%，只调节下一次停留，不在眩晕或无墙场地强制上墙。
        return 116 + Math.clamp((int)(totalTicks*.30-wallTicks),-38,54);
    }

    private void startPatrol() {
        wallLock = 51 + patrolTicks(wallTicks,eligibleTicks);
        pounceImpact = wallLock + (enraged ? 28 : 36);
        wallDirection = java.util.concurrent.ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
        wallDecision = 68;
        perchAction = null;
        wall = perch.base();
        body.stride(1.2);
        body.play("walk");
    }

    private void patrol(int t) {
        body.watch(player.getLocation());
        if (perchAction != null) {
            int at = ++wallActionAge;
            if (perchAction == SUMMON) {
                brood.advance(player,eggBase,age,at);
            } else {
                if (at < 20 && at % 3 == 1) ring(wallMark,SILK.radius);
                if (at == 20) {
                    clearWarnings();
                    Location start = boss.getLocation().add(0,.85,0);
                    Location end = wallMark.clone().add(0,.7,0);
                    sound("minecraft:entity.breeze.shoot",1.1f);
                    if (!blocked(start,end)) {
                        strand(start,end);
                        if (near(wallMark,SILK.radius) && !rites.rootedOrPending() && !rites.rain.bound(age)) {
                            rites.root();
                            controlUntil = age + WeaverDifficulty.ROOT_TICKS + 36;
                            strike(SILK,start,.45,.16);
                            if (removed) return;
                        }
                    }
                }
            }
            if (at >= 30) {
                perchAction = null;
                body.play("wall_idle");
            }
            return;
        }
        if (t == wallDecision && wallLock-t > 60) {
            // 只在本次贴墙期间做一次独立决策，不排队施放后续招式。
            boolean eggs = stats.skills().contains(SUMMON) && !brood.active();
            eggBase = arena.groundTarget(boss.getLocation(),null);
            if (eggs && eggBase != null && arena.safe(eggBase) && (!boss.hasLineOfSight(player)
                    || java.util.concurrent.ThreadLocalRandom.current().nextBoolean())) {
                perchAction = SUMMON;
                sound("minecraft:entity.spider.ambient",.6f);
            } else if (stats.skills().contains(SILK) && boss.hasLineOfSight(player) && age >= controlUntil
                    && !rites.rootedOrPending() && !rites.rain.bound(age)) {
                wallMark = arena.groundTarget(memory.predict(player.getLocation(),20),null);
                if (wallMark != null) {
                    perchAction = SILK;
                    body.play("wall_silk");
                }
            }
            if (perchAction != null) {
                wallActionAge = 0;
                memory.cast(perchAction,perchAction == SILK);
                tactics.used(perchAction);
                return;
            }
        }
        if (t >= wallLock-12 || t%48 < 8) { body.play("wall_idle"); return; }
        Location at = boss.getLocation();
        Vector normal = perch.face().getDirection();
        Vector tangent = new Vector(-normal.getZ(),0,normal.getX()).multiply(wallDirection);
        double rate = enraged ? .20 : .145;
        double y = Math.clamp(wall.getY()+perch.height()-.65+.65*Math.sin(t*.105)-at.getY(),-.08,.08);
        Location next = at.clone().add(tangent.clone().multiply(rate)).add(0,y,0);
        if (!tryWallStep(next) && !tryWallStep(next.clone().subtract(0,y,0))) {
            BlockFace turn = BlockFace.SELF;
            for (BlockFace face : Arena.SIDES)
                if (face.getDirection().dot(tangent) > .9) turn = face;
            // 凹角在当前格换面；凸角只沿无碰撞的相邻格绕过。
            if (!turnCorner(at,turn) && !outerCorner(at,tangent,normal,turn)) {
                wallDirection *= -1;
                body.play("wall_idle");
            }
        }
    }

    private boolean tryWallStep(Location at) {
        if (!perch.supported(at) || boss.collidesAt(at) || at.distanceSquared(arena.spawn)>32*32
                || arena.groundTarget(at,null)==null || !boss.teleport(at)) return false;
        body.stride(enraged ? 1.25 : 1);
        body.play("wall_walk");
        return true;
    }

    private boolean outerCorner(Location at, Vector tangent, Vector normal, BlockFace turn) {
        // 绕过凸角时先越过边线，再贴到相邻的墙面。全程检查碰撞和可落脚地面。
        Location edge = at.getBlock().getLocation().add(.5,0,.5).add(tangent);
        edge.setY(at.getY());
        Location next = edge.clone().add(normal);
        if (arena.groundTarget(next,null) == null || next.distanceSquared(arena.spawn)>32*32) return false;
        for (int i=1; i<=6; i++)
            if (boss.collidesAt(between(at,edge,i/6.0)) || boss.collidesAt(between(edge,next,i/6.0))) return false;
        return turnCorner(next,turn.getOppositeFace());
    }

    private boolean turnCorner(Location at, BlockFace face) {
        if (face == BlockFace.SELF) return false;
        Arena.Wall change = new Arena.Wall(at,perch.height(),face);
        if (!change.supported(at) || boss.collidesAt(at)) return false;
        at.setDirection(face.getDirection());
        if (!boss.teleport(at)) return false;
        perch = change;
        body.turn(at.getYaw());
        body.play("wall_walk");
        return true;
    }

    private static final int POUNCE_TICKS = 16;
    private void climb(int t) {
        int impact = pounceImpact;
        int launch = impact - POUNCE_TICKS;
        if (t <= 20) {
            Location at = arena.groundTarget(between(origin, wall, t / 20.0), boss.getLocation());
            if (t == 20) at.setYaw(wall.getYaw());
            if (boss.collidesAt(at) || !boss.teleport(at)) { finish(); return; }
            if (t == 20) body.turn(wall.getYaw());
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
        if (t >= 51 && t < wallLock) { patrol(t); return; }
        if (t == wallLock) {
            target = arena.groundTarget(memory.predict(player.getLocation(),impact-wallLock),null);
            if (target == null || boss.collidesAt(target)) target = arena.groundTarget(player.getLocation(),null);
            if (target == null || boss.collidesAt(target)) { finish(); return; }
            jumpHeight = arena.jumpHeight(boss.getLocation(),target);
            if (jumpHeight == 0) { finish(); return; }
            sound("minecraft:entity.spider.hurt", .75f);
        }
        if (t < wallLock) return;
        if (t <= impact && (t - wallLock) % 3 == 0) ring(target, WALL.radius);
        if (t == launch - 6) body.play(SLAM.animation);
        if (t == launch) {
            origin = boss.getLocation();
            Vector direction = target.toVector().subtract(origin.toVector()).setY(0);
            if (direction.lengthSquared() > .001) origin.setDirection(direction);
            body.face(target);
            Location contact = origin.clone().add(perch.face().getDirection().multiply(.48)).add(0, .6, 0);
            player.spawnParticle(Particle.BLOCK, contact, 24, .35, .5, .35, .14,
                    origin.getBlock().getRelative(perch.face()).getBlockData());
            player.spawnParticle(Particle.DUST_PLUME, contact, 5, .25, .35, .25, .03);
            sound("minecraft:entity.breeze.jump", .7f);
        }
        if (t > launch && t <= impact) {
            Location next = jump(origin, target, (t - launch) / (double) POUNCE_TICKS, jumpHeight);
            // 远距离飞扑每刻可能跨越多个方块，沿途也要检查碰撞。
            Location from = boss.getLocation();
            int steps = Math.max(1, (int) Math.ceil(from.distance(next) * 4));
            for (int i = 1; i <= steps; i++) {
                if (boss.collidesAt(between(from, next, i / (double) steps))) { finish(); return; }
            }
            if (!boss.teleport(next)) { finish(); return; }
            WeaverLightShow.slipstream(player, from, next, true);
            if (t == impact) pounceLand();
        }
        if (t >= impact + WALL.duration - WALL.impact) {
            finish();
            wait = 0;
        }
    }

    private void pounceLand() {
        warning.clear();
        flight(false);
        Location ground = arena.groundTarget(target, null);
        if (ground == null || Math.abs(ground.getY() - target.getY()) > .05) { finish(); return; }
        body.play("stunned");
        heavyImpact(target);
        Location center = target.clone().add(0, .25, 0);
        for (int i = 0; i < 8; i++) {
            Location edge = radial(center, WALL.radius, i * Math.PI / 4);
            if (!blocked(center, edge)) strand(center, edge);
        }
        rites.leaveWeb(target);
        if (!near(target, WALL.radius) || !visible(target)) return;
        strike(WALL, target, 1.75, .58);
    }

    private void temple(int t) {
        int rise = t - AWAKEN.impact;
        if (rise < 0 && t % 3 == 0) ring(target, AWAKEN.radius);
        if (rise == -6 || rise == 0) rites.pushAside(player);
        if (rise == 0) clearWarnings();
        if (rise >= 0 && rise <= 8 && rise % 4 == 0) rites.raisePillars(player, age, rise / 4);
    }

    private void funeral(int t) {
        if (t == 6) {
            flight(true);
            jumpHeight = 0;
            for (double h = .25; h <= 6; h += .25) {
                if (boss.collidesAt(origin.clone().add(0, h, 0))) break;
                jumpHeight = h;
            }
            sound("minecraft:entity.breeze.jump", .6f);
        }
        int land = ULTIMATE.duration - 8;
        if (t >= 6 && t <= land) {
            if (t <= ULTIMATE.impact || t > land - 12) {
                double f = t <= ULTIMATE.impact ? (t - 5.0) / (ULTIMATE.impact - 5) : (land - t) / 12.0;
                Location at = origin.clone().add(0, jumpHeight * f * (2 - f), 0);
                if (!boss.collidesAt(at)) boss.teleport(at);
            }
            if (t < land - SLAM.impact && (t - ULTIMATE.impact) % 20 == 15) body.play("idle");
            if (WeaverRites.SilkRain.waveAt(t - ULTIMATE.impact)) {
                body.face(player.getLocation());
                body.play(SILK.animation);
                rites.rain.wave(player, boss.getLocation(), ULTIMATE.radius);
            }
            if (t == land - SLAM.impact) body.play(SLAM.animation);
            if (t == land) {
                flight(false);
                heavyImpact(boss.getLocation());
                WeaverLightShow.impact(player, boss.getLocation());
            }
        }
    }

    @Override public void remove() {
        if (removed) return;
        removed = true;
        memory.close(plugin);
        if (plugin != null && eligibleTicks > 0)
            plugin.getLogger().fine("蛛王贴墙占比 " + Math.round(wallTicks*1000.0/eligibleTicks)/10.0 + "%");
        stopIntro();
        HandlerList.unregisterAll(this);
        if (task != null) task.cancel();
        if (bar != null) bar.remove();
        try {
            rites.clear();
            clearWarnings();
            shots.clear();
            brood.close();
        } finally {
            try { body.close(); }
            finally { if (ownsTicket) heldChunk.removePluginChunkTicket(plugin); }
        }
    }

    /** 只在已解锁且可施放的招式中选择。越久没用的招式优先级越高。 */
    private final class Tactics {
        private final EnumMap<Skill, Integer> used = new EnumMap<>(Skill.class);
        private final List<Skill> skills;
        private int casts;

        Tactics(List<Skill> skills) { this.skills = skills; }

        Skill select(int cursor, double distance, boolean broodAlive, boolean flowerAlive, boolean camping,
                     boolean canClimb, boolean clearSight, boolean canJump, boolean pillarsActive) {
            Skill best = null;
            int score = Integer.MIN_VALUE;
            for (int offset = 0; offset < skills.size(); offset++) {
                Skill s = skills.get((cursor + offset) % skills.size());
                int since = casts - used.getOrDefault(s, -1);
                if (since == 0) continue;
                int priority = switch (s) {
                    case BITE -> distance <= BITE.radius && clearSight ? 7 : -1;
                    case STAB -> distance <= STAB.radius && clearSight ? 6 : -1;
                    case SILK -> clearSight && distance <= 24 ? (distance >= 4 && distance <= 12 ? 5 : 1) : -1;
                    case DASH -> clearSight && distance >= 4 && distance <= 13 ? 6 : -1;
                    case SLAM -> canJump && distance <= 14 ? (distance > 7 ? 6 : 2) : -1;
                    case PULL -> clearSight && distance > 6 && distance <= 24 && since >= 2 ? 7 : -1;
                    case AWAKEN -> !pillarsActive && since >= 4 ? 5 : -1;
                    case SUMMON -> !broodAlive && since >= 3 ? 7 : -1;
                    case WALL -> canClimb && since >= 4 ? (wallTicks < eligibleTicks*.25 ? 18 : 7) : -1;
                    case BURROW -> since >= 3 ? (clearSight ? 4 : 9) : -1;
                    case BLOOM -> !flowerAlive && since >= 3 ? (camping ? 10 : 2) : -1;
                    default -> -1;
                };
                if (priority < 0) continue;
                if ((s == PULL || s == SILK) && (age < controlUntil || rites.rain.bound(age) || rites.rootedOrPending())) continue;
                priority += memory.score(s);
                if (memory.camping() && (s == SILK || s == BURROW)) priority += 6;
                if ((memory.kiting() || memory.archery()) && (s == SLAM || s == WALL || s == DASH)) priority += 6;
                if (memory.covered() && s == BURROW) priority += 8;
                if (rites.rootedOrPending() && (s == BITE || s == STAB)) priority += 6;
                if (age < huntUntil && s == DASH) priority += 10;
                if (age < defendUntil && (s == SILK || s == SLAM)) priority += 6;
                if (priority + since > score) {
                    best = s;
                    score = priority + since;
                }
            }
            return best;
        }

        void used(Skill s) { used.put(s, ++casts); }
    }

    /** 在出生点附近按实际地形寻路，石柱升起或消失后重新规划。 */
    static final class Arena {
        private static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);
        private final Location spawn;
        private final Map<Mannequin, Route> routes = new HashMap<>();

        Arena(Location spawn) { this.spawn = spawn; }

        private static final int MAX_DROP = 3;
        private static final Vector DOWN = new Vector(0, -1, 0);

        // 取碰撞面高度，支持台阶、楼梯等非整格地面。没有落脚点时不主动走入深坑。
        private static double floor(Location at, double clearance, double drop) {
            var hit = at.getWorld().rayTraceBlocks(at.clone().add(0, clearance, 0), DOWN,
                    clearance + drop + .01, FluidCollisionMode.NEVER, false);
            return hit == null ? Double.NaN : hit.getHitPosition().getY();
        }

        Location groundTarget(Location at, Location fallback) {
            if (at.getWorld() != spawn.getWorld() || at.distanceSquared(spawn) > 32 * 32) return fallback;
            double y = floor(at, .1, 6);
            if (!Double.isFinite(y)) return fallback;
            Location result = at.clone();
            result.setY(y);
            return result;
        }

        record Temple(Location center, List<Block> bases, int clearSites) {}

        // 出生点可能在靠墙的高台上。优先找能容纳完整柱环的平地，按极角保留柱序。
        Temple temple(Location current, double radius) {
            Location start = spawn.getBlock().getLocation().add(.5, 0, .5);
            Temple best = betterTemple(null, start, radius);
            for (int distance = 1; distance <= 12; distance++) {
                for (BlockFace side : SIDES) {
                    if (best != null && best.clearSites() == 8) return best;
                    best = betterTemple(best, start.clone().add(side.getModX() * distance, 0,
                            side.getModZ() * distance), radius);
                }
            }
            best = betterTemple(best, current, radius);
            // 低顶场地仍在蛛王脚下结阵，落砸时单独检查飞行空间。
            return best != null ? best : planTemple(current.clone(), radius);
        }

        private Temple betterTemple(Temple best, Location probe, double radius) {
            Location center = groundTarget(probe, null);
            if (center == null || !clear(center)) return best;
            for (int dy = 2; dy <= 6; dy += 2) {
                if (!clear(center.clone().add(0, dy, 0))) return best;
            }
            Temple plan = planTemple(center, radius);
            return best == null || plan.clearSites() > best.clearSites() ? plan : best;
        }

        static Temple planTemple(Location center, double radius) {
            List<Block> bases = new ArrayList<>(8);
            int clearSites = 0;
            for (int i = 0; i < 8; i++) {
                double angle = i * Math.PI / 4;
                Block base = center.clone().add(radius * Math.cos(angle), 0, radius * Math.sin(angle)).getBlock();
                bases.add(base);
                if (canRaise(base)) clearSites++;
            }
            return new Temple(center, List.copyOf(bases), clearSites);
        }

        static boolean canRaise(Block base) {
            return base.getRelative(BlockFace.DOWN).isSolid() && base.getType() == Material.AIR
                    && base.getRelative(BlockFace.UP).getType() == Material.AIR
                    && base.getRelative(BlockFace.UP, 2).getType() == Material.AIR;
        }

        boolean safe(Location at) {
            if (at.getWorld() != spawn.getWorld() || at.distanceSquared(spawn) > 32 * 32) return false;
            Block b = at.getBlock();
            return b.isPassable() && !b.isLiquid() && b.getRelative(BlockFace.UP).isPassable()
                    && b.getRelative(BlockFace.DOWN).isSolid();
        }

        private boolean clear(Location at) {
            for (double dx : new double[]{-.3, .3}) for (double dz : new double[]{-.3, .3}) {
                Block b = at.clone().add(dx, 0, dz).getBlock();
                if (!b.isPassable() || !b.getRelative(BlockFace.UP).isPassable()) return false;
            }
            return true;
        }

        Location path(Location from, Location to, double limit) {
            double length = from.distance(to);
            int steps = (int) Math.ceil(Math.min(length, limit) * 4);
            Location end = from.clone();
            for (int i = 1; i <= steps; i++) {
                Location at = WeaverSkills.between(from, to, Math.min(1, limit / length) * i / steps);
                if (!safe(at) || !clear(at)) break;
                end = at;
            }
            return end;
        }

        double jumpHeight(Location start, Location end) {
            // 模型 root 动画自身抬升 1.5 格，实体再补足抛物线位移。
            for (double height : new double[]{1.5, 1, .5}) {
                boolean open = true;
                for (int i = 1; i <= 32; i++) {
                    Location sample = WeaverSkills.jump(start, end, i / 32.0, height);
                    if (!clear(sample) || !clear(sample.clone().add(0, 1.5, 0))) {
                        open = false;
                        break;
                    }
                }
                if (open) return height;
            }
            return 0;
        }

        void invalidate() { routes.clear(); }
        void forget(Mannequin mob) { routes.remove(mob); }

        private record Route(ArrayDeque<Location> points, int expires) {}

        // 只在上台阶时抬高落脚点。下坡保留当前高度，让服务端重力接管下落。
        private boolean walk(Mannequin mob, Location from, Location goal, double speed) {
            Vector delta = goal.toVector().subtract(from.toVector()).setY(0);
            if (delta.lengthSquared() < 1e-8) return false;
            if (delta.lengthSquared() > speed * speed) delta.normalize().multiply(speed);
            Location next = from.clone().add(delta);
            if (next.distanceSquared(spawn) > 32 * 32) return false;
            double y = Double.NEGATIVE_INFINITY;
            for (double dx : new double[]{-.299, .299}) for (double dz : new double[]{-.299, .299}) {
                double surface = floor(next.clone().add(dx, 0, dz), 1.01, MAX_DROP);
                if (Double.isFinite(surface)) y = Math.max(y, surface);
            }
            if (!Double.isFinite(y) || y > from.getY() + 1.001 || y < from.getY() - MAX_DROP) return false;
            if (y > next.getY()) {
                Location raised = from.clone();
                raised.setY(y);
                if (mob.collidesAt(raised)) return false;
                next.setY(y);
            }
            return !next.getBlock().isLiquid() && !mob.collidesAt(next) && mob.teleport(next);
        }

        static boolean grounded(Mannequin mob) {
            // 刚传送到落点时服务端可能还没刷新 onGround。
            return mob.isOnGround() || mob.collidesAt(mob.getLocation().subtract(0, .03, 0));
        }

        boolean localStep(Mannequin mob, Location goal, double speed) {
            return grounded(mob) && walk(mob, mob.getLocation(), goal, speed);
        }

        boolean step(Mannequin mob, Location goal, double speed, int age) {
            if (!grounded(mob)) return false;
            Location from = mob.getLocation();
            Route route = routes.get(mob);
            if (route != null && age >= route.expires) {
                forget(mob);
                route = null;
            }
            if (route == null) {
                if (walk(mob, from, goal, speed)) return true;
                route = new Route(detour(from, goal), age + 24);
                routes.put(mob, route);
            }
            var points = route.points;
            while (!points.isEmpty() && Math.hypot(from.getX() - points.peek().getX(),
                    from.getZ() - points.peek().getZ()) < .1) points.remove();
            if (points.isEmpty()) return false;
            return walk(mob, from, points.peek(), speed);
        }

        private Block neighbor(Block current, BlockFace face) {
            Block next = current.getRelative(face);
            if (!next.isPassable()) {
                if (!current.getRelative(BlockFace.UP, 2).isPassable()) return null;
                next = next.getRelative(BlockFace.UP);
            } else {
                for (int i = 0; i < MAX_DROP && next.getRelative(BlockFace.DOWN).isPassable(); i++) {
                    next = next.getRelative(BlockFace.DOWN);
                }
            }
            return safe(next.getLocation().add(.5, 0, .5)) ? next : null;
        }

        // 仅被挡住时进行局部广度搜索，限制每次访问的格数，避免隔墙反复直撞。
        private ArrayDeque<Location> detour(Location from, Location goal) {
            Block first = from.getBlock(), best = first;
            Map<Block, Block> previous = new HashMap<>();
            ArrayDeque<Block> queue = new ArrayDeque<>();
            previous.put(first, first);
            queue.add(first);
            double distance = Double.MAX_VALUE;
            while (!queue.isEmpty() && previous.size() < 160) {
                Block b = queue.remove();
                double d = b.getLocation().add(.5, 0, .5).distanceSquared(goal);
                if (d < distance) { best = b; distance = d; }
                if (b.equals(goal.getBlock())) break;
                for (BlockFace face : SIDES) {
                    Block next = neighbor(b, face);
                    if (next == null || previous.containsKey(next)) continue;
                    previous.put(next, b);
                    queue.add(next);
                }
            }
            ArrayDeque<Location> points = new ArrayDeque<>();
            for (Block b = best; ; b = previous.get(b)) {
                Location at = b.getLocation().add(.5, 0, .5);
                points.addFirst(at);
                if (b.equals(first)) return points;
            }
        }

        record Wall(Location base, double height, BlockFace face) {
            boolean supported(Location at) {
                Block contact = at.getBlock().getRelative(face);
                return contact.isSolid() && contact.getRelative(BlockFace.UP).isSolid();
            }
        }

        Wall findWall(Location from) {
            // 按方形边界逐格向外检查，不漏掉斜向的单格墙面。
            Block start = from.getBlock();
            for (int radius = 0; radius <= 20; radius++) {
                for (int i = 0; i < Math.max(1, 8 * radius); i++) {
                    int edge = radius == 0 ? 0 : i / (2 * radius);
                    int along = radius == 0 ? 0 : i % (2 * radius) - radius;
                    int dx = switch (edge) { case 0 -> along; case 1 -> radius; case 2 -> -along; default -> -radius; };
                    int dz = switch (edge) { case 0 -> -radius; case 1 -> along; case 2 -> radius; default -> -along; };
                    if (dx * dx + dz * dz > 400) continue;
                    Block b = start.getRelative(dx, 0, dz);
                    if (!b.isPassable()) continue;
                    for (BlockFace face : SIDES) {
                        if (!b.getRelative(face).isSolid()) continue;
                        int height = 0;
                        while (height < 7) {
                            Block cell = b.getRelative(BlockFace.UP, height);
                            if (!cell.isPassable() || !cell.getRelative(face).isSolid()) break;
                            height++;
                        }
                        if (height < 4) continue;
                        Location base = b.getLocation().add(.5, 0, .5).setDirection(face.getDirection());
                        base.setY(from.getY());
                        if (!safe(base) || path(from, base, 21).distanceSquared(base) > .001) continue;
                        return new Wall(base, Math.min(4, height - 2), face);
                    }
                }
            }
            return null;
        }

        /** 仅在选招间隙移动，不持有施法时钟。每段移动只选一次方向。 */
        static final class Movement {
            enum Mode { CHASE, ROAM, ORBIT, RETREAT, PAUSE }

            private final Arena arena;
            private final Mannequin boss;
            private final RandomGenerator random;
            private Mode mode;
            private Location goal;
            private int remaining, direction;

            Movement(Arena arena, Mannequin boss, RandomGenerator random) {
                this.arena = arena;
                this.boss = boss;
                this.random = random;
            }

            void reset() {
                arena.forget(boss);
                mode = null;
                goal = null;
                remaining = 0;
            }

            static Mode choose(double distance, boolean sight, boolean rage, double roll) {
                if (!sight || distance > 6) return Mode.CHASE;
                if (roll < (rage ? .07 : .20)) return Mode.PAUSE;
                if (distance < 2.3 && roll < .50) return Mode.RETREAT;
                if (distance > 3 && roll < .55) return Mode.CHASE;
                return roll < .78 ? Mode.ORBIT : Mode.ROAM;
            }

            boolean step(Player player, boolean rage, int age, double speed) {
                Location from = boss.getLocation(), target = player.getLocation();
                double distance = from.distance(target);
                boolean sight = boss.hasLineOfSight(player);
                boolean pursue = !sight || distance > 6 || Math.abs(from.getY() - target.getY()) > 1.5;

                if (remaining <= 0 || (pursue && mode != Mode.CHASE)
                        || (mode == Mode.CHASE && sight && distance <= 2.3)) {
                    reset();
                    mode = pursue ? Mode.CHASE : choose(distance, sight, rage, random.nextDouble());
                    direction = random.nextBoolean() ? 1 : -1;
                    remaining = switch (mode) {
                        case PAUSE -> rage ? random.nextInt(4, 11) : random.nextInt(10, 31);
                        case CHASE -> 24;
                        case ORBIT, RETREAT, ROAM -> {
                            if (mode == Mode.ROAM) {
                                goal = wanderGoal(from, target);
                                if (goal == null) mode = Mode.ORBIT;
                            }
                            double length = goal == null ? random.nextDouble(2, 5) : from.distance(goal);
                            yield (int) Math.ceil(length / speed);
                        }
                    };
                }
                remaining--;
                if (mode == Mode.PAUSE) return false;
                if (mode == Mode.CHASE) {
                    if (distance > 2 && arena.path(from,target,1.4).distanceSquared(from)<.7) speed *= .65;
                    return arena.step(boss,target,speed,age);
                }

                Vector forward = target.toVector().subtract(from.toVector()).setY(0);
                if (distance < .001) forward = from.getDirection().setY(0);
                if (forward.lengthSquared() < .0001) forward = new Vector(0, 0, 1);
                forward.normalize();
                Location next;
                if (mode == Mode.ROAM) {
                    next = goal;
                } else if (mode == Mode.RETREAT) {
                    next = from.clone().subtract(forward.multiply(speed));
                } else {
                    // 随玩家移动重算切线，贴身时稍微拉开，避免穿过玩家。
                    Vector tangent = new Vector(-forward.getZ(), 0, forward.getX()).multiply(direction);
                    double correction = Math.clamp((distance - 2.6) * .35, -.85, .7);
                    next = from.clone().add(tangent.add(forward.multiply(correction)).normalize().multiply(speed));
                }
                if (arena.localStep(boss, next, speed)) return true;
                reset();
                return false;
            }

            private Location wanderGoal(Location from, Location target) {
                for (int i = 0; i < 5; i++) {
                    double angle = random.nextDouble(2 * Math.PI);
                    double length = random.nextDouble(2, 5);
                    Location at = from.clone().add(length * Math.cos(angle), 0, length * Math.sin(angle));
                    if (at.distanceSquared(target) > 36 || at.distanceSquared(target) < 4) continue;
                    if (WeaverSkills.segmentDistance(from, at, target) < Math.min(1.5, from.distance(target))) continue;
                    if (arena.path(from, at, length).distanceSquared(at) < .001) return at;
                }
                return null;
            }
        }
    }
}
