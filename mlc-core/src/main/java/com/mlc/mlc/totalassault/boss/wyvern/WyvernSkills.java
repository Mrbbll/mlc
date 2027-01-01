package com.mlc.mlc.totalassault.boss.wyvern;

import com.google.gson.Gson;
import com.mlc.mlc.totalassault.boss.AssaultBossBar;
import com.mlc.mlc.totalassault.boss.BossHandle;
import com.mlc.mlc.totalassault.boss.BossTelegraph;
import com.mlc.mlc.totalassault.boss.wyvern.Wyvern.Progress;
import com.mlc.mlc.totalassault.boss.wyvern.WyvernDifficulty.Skill;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityShootBowEvent;

import java.util.EnumMap;
import java.util.List;
import java.util.UUID;

import static com.mlc.mlc.totalassault.boss.wyvern.WyvernDifficulty.Skill.*;
import static com.mlc.mlc.totalassault.boss.wyvern.WyvernFlight.*;

final class WyvernSkills implements BossHandle, Listener {
    private static final Gson GSON = new Gson();
    private static final List<Skill> COMBO = List.of(CRYSTAL, DIVE);
    private final Wyvern.Model body;
    private final Mannequin boss;
    private final WyvernDifficulty stats;
    private final WyvernFlight flight;
    private final WyvernRites rites = new WyvernRites();
    private final WyvernLightShow effects = new WyvernLightShow();
    private JavaPlugin plugin;
    private Player player;
    private AssaultBossBar bar;
    private BukkitTask task, intro;
    private Skill skill;
    private Location origin, mark;
    private int age, cursor, time, delay, wave, wait = 60, stunned, landing, introTick;
    private enum Phase { GROUND, ASCEND, AIR, DESCEND, LANDING }
    private Phase phase = Phase.GROUND;
    private Location launch, aim;
    private int airTicks, groundLeft = 60, centerTicks;
    private boolean groundCast = true, combo;
    private final List<Skill> diveCombo;
    private int idleAfter, finalRun, sweepCooldown, imbalance;
    private double diveContact;
    private final Budget budget = new Budget();
    private final Tactics tactics = new Tactics();
    private boolean crashed;
    private double stun, charge;
    private boolean removed, winter, struck;

    WyvernSkills(Wyvern.Model body, WyvernDifficulty stats) {
        this.body = body;
        this.boss = body.entity;
        this.stats = stats;
        diveCombo = diveCombo(stats);
        flight = new WyvernFlight(boss.getLocation());
    }

    static List<Skill> diveCombo(WyvernDifficulty stats) {
        return stats.skills().containsAll(COMBO) ? COMBO : List.of();
    }

    void beginIntro() {
        var plugin = JavaPlugin.getProvidingPlugin(Wyvern.class);
        intro = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (!boss.isValid()) { intro.cancel(); return; }
            if (++introTick == 1) body.play("takeoff");
            if (introTick == 33) body.play("fly");
            if (introTick == 75) body.play("land");
            if (introTick == 95) boss.getWorld().spawnParticle(Particle.SNOWFLAKE, boss.getLocation(), 70, 3, .4, 3, .12);
            if (introTick >= 107) {
                body.play("idle");
                intro.cancel();
            }
        }, 1, 1);
    }

    static Progress parseProgress(String json) {
        try {
            Progress p = GSON.fromJson(json, Progress.class);
            if (p != null && Double.isFinite(p.stun()) && Double.isFinite(p.charge()))
                return new Progress(Math.clamp(p.stun(), 0, 100), Math.clamp(p.charge(), 0, 100),
                        Math.max(0, p.cursor()), p.winter());
        } catch (RuntimeException ignored) {
            // 无效的可选状态不影响已保存的血量。
        }
        return new Progress(0, 0, 0, false);
    }

    @Override public UUID entityId() { return boss.getUniqueId(); }
    @Override public double health() { return boss.getHealth(); }
    @Override public String saveStateJson() {
        return GSON.toJson(new Progress(stun, charge, cursor, winter));
    }

    @Override public void start(JavaPlugin plugin, Player player, String json) {
        if (removed || task != null) throw new IllegalStateException("飞龙已启动或关闭");
        if (intro != null) intro.cancel();
        this.plugin = plugin;
        this.player = player;
        flight.setCenter(player.getLocation());
        boss.setGravity(true);
        Progress p = parseProgress(json);
        stun = p.stun();
        charge = p.charge();
        cursor = p.cursor() % 2;
        winter = p.winter() && stats.skills().contains(WINTER);
        body.play("idle");
        body.face(player.getLocation());
        bar = new AssaultBossBar(player, Wyvern.NAME, health(), stats.health(), stun, charge);
        plugin.getServer().getPluginManager().registerEvents(this,plugin);
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1, 1);
    }

    @Override public void onCritical() {
        onCritical(1.0);
    }

    @Override public void onCritical(double stunMultiplier) {
        if (removed || task == null || stunned > 0) return;
        stun = Math.min(100, stun + WyvernDifficulty.STUN_PER_CRITICAL * Math.max(0.0, stunMultiplier));
        // 受击只占用空闲时间，不能盖掉施法、迫降或暴击眩晕。
        if (stun < 100 && phase == Phase.AIR && skill == null && idleAfter == 0) {
            flight.stagger();
            body.play("air_hit");
            idleAfter = imbalance = 10;
        }
        if (stun < 100 && phase == Phase.GROUND && skill == null && groundLeft >= 8 && idleAfter == 0 && !crashed) {
            body.play("hurt");
            idleAfter = 8;
        }
    }

    private void tick() {
        if (removed || !boss.isValid() || !player.isOnline() || player.isDead() || player.getWorld() != boss.getWorld()) return;
        if (++age % 20 == 0) body.ensureVisible(player);
        Location position = boss.getLocation();
        double clearance = position.getY()-flight.floor(position).getY();
        budget.sample(clearance > .2, stunned > 0 || crashed || age <= 60);
        tactics.sample(player.getLocation(),horizontal(position,player.getLocation()),boss.hasLineOfSight(player));
        body.soundTick(player);
        if (phase == Phase.AIR && clearance <= 2.8 && age%3 == 0 && skill != SKIM)
            WyvernLightShow.wake(player,flight.floor(position),position.getDirection().setY(0),1.6);
        if (stun >= 100) {
            stunned = WyvernDifficulty.STUN_TICKS;
            stun = charge = 0;
            effects.clear();
            skill = null;
            wait = 0;
            idleAfter = imbalance = 0;
            rites.clear();
            combo = false;
            if (phase == Phase.AIR || phase == Phase.ASCEND || phase == Phase.DESCEND) {
                flight.selectLanding(position,player.getLocation(),true);
                phase = Phase.DESCEND;
                body.play("crash");
            } else {
                phase = Phase.GROUND;
                groundLeft = 0;
                body.play("stunned");
            }
            WyvernLightShow.breakIce(player, boss.getLocation());
        }
        bar.update(health(), stats.health(), stun, charge);
        if (phase == Phase.DESCEND) {
            if (flight.descend(boss, stunned > 0 || crashed ? .9 : .52)) touchDown();
            return;
        }
        if (stunned > 0) {
            if (--stunned == 0) body.play("idle");
            return;
        }
        if (imbalance > 0 && phase == Phase.AIR) {
            imbalance--;
            flight.displace(boss);
        }
        if (idleAfter > 0 && --idleAfter == 0) body.play(phase == Phase.AIR ? "fly" : "idle");
        if (skill != ULTIMATE) charge = Math.min(100, charge + (winter ? .16 : .1));
        if (phase == Phase.LANDING) {
            if (--landing == 0) {
                phase = Phase.GROUND;
                body.play(crashed ? "stunned" : "idle");
            }
            return;
        }
        if (phase == Phase.ASCEND) {
            body.face(player.getLocation());
            if (++time > LIFT_START) {
                airTicks++;
                if (!flight.lift(boss, launch, time)) { descend(false); return; }
            }
            if (time == TAKEOFF) {
                phase = Phase.AIR;
                body.play("fly");
                wait = 18;
            }
            return;
        }
        if (phase == Phase.AIR) airTicks++;
        else if (groundLeft > 0) groundLeft--;
        if (phase == Phase.AIR && airTicks >= AIR_LIMIT) {
            descend(false);
            return;
        }
        if (skill != null) { advance(); return; }
        if (crashed && groundLeft > 0) return;
        if (crashed) { crashed = false; body.play("idle"); }
        if (phase == Phase.GROUND) { body.face(player.getLocation()); ground(); }
        else airborne();
    }

    private boolean winterReady() {
        return !winter && stats.skills().contains(WINTER)
                && health() <= stats.health() * WyvernDifficulty.WINTER_THRESHOLD;
    }

    private void ground() {
        Location here = boss.getLocation(), target = player.getLocation();
        if (idleAfter > 0) return;
        if (groundLeft <= 0) {
            if (flight.planLift(here, winter)) {
                launch = here;
                time = airTicks = centerTicks = 0;
                flight.reset();
                finalRun = (winter ? 200 : 225) + budget.nextCycle();
                crashed = false;
                phase = Phase.ASCEND;
                boss.setGravity(false);
                body.play("takeoff");
                return;
            }
            // 低顶或脚下不稳时继续地面战斗，换位置后重新尝试。
            groundLeft = 50;
            groundCast = false;
            wait = 0;
        }
        if (wait > 0) wait--;
        if (groundCast && tactics.pressure >= 12 && age > 60) groundLeft = Math.min(groundLeft,5);
        if (!groundCast && wait == 0 && boss.hasLineOfSight(player)) {
            groundCast = true;
            if (winterReady()) { winter = true; begin(WINTER); }
            else if (charge >= 100 && !flight.planLift(here,winter)) { charge = 0; begin(ULTIMATE); }
            else if (stats.skills().contains(WING) && horizontal(here,target) <= WING.radius) begin(WING);
            else begin(BREATH);
            return;
        }
        flight.pursue(boss,target);
    }

    static final class Tactics {
        private final EnumMap<Skill,Integer> misses = new EnumMap<>(Skill.class);
        private final EnumMap<Skill,Integer> lastUse = new EnumMap<>(Skill.class);
        private final Vector motion = new Vector();
        private Location previous;
        private Skill last;
        private int still, distant, hidden, arrows, shotAge, pressure, decisions;
        private boolean hit;

        void sample(Location at, double distance, boolean visible) {
            if (previous != null) {
                Vector delta = at.toVector().subtract(previous.toVector()).setY(0);
                if (delta.lengthSquared() > 2.25) motion.zero();
                else motion.multiply(.72).add(delta.multiply(.28));
            }
            previous = at.clone();
            still = motion.lengthSquared() < .0025 ? still+1 : 0;
            distant = distance > 17 ? distant+1 : Math.max(0,distant-2);
            hidden = visible ? 0 : hidden+1;
            pressure = distance < 3.5 ? pressure+1 : 0;
            if (++shotAge > 65) arrows = 0;
        }

        void shot() { arrows = Math.min(4,arrows+1); shotAge = 0; }

        Location predict(Location current, int ticks) {
            Vector lead = motion.clone().multiply(Math.min(12,ticks*.4));
            if (lead.lengthSquared() > 9) lead.normalize().multiply(3);
            return current.clone().add(lead);
        }

        void begin(Skill s) {
            hit = false;
            if (s == HAIL || s == BREATH || s == SWEEP || s == SKIM) {
                last = s;
                lastUse.put(s,++decisions);
            }
        }

        void record(Skill s) {
            if (s == null) return;
            misses.put(s,hit ? 0 : Math.min(3,misses.getOrDefault(s,0)+1));
        }

        int penalty(Skill s) { return 24*misses.getOrDefault(s,0); }

        Route route(int ticks, boolean center, boolean climb) {
            if (center) return Route.CENTER;
            if (climb) return Route.CLIMB;
            if (hidden > 3) return Route.FLANK;
            if (pressure > 2) return Route.RETREAT;
            if (distant > 8) return Route.APPROACH;
            if (arrows >= 2) return Route.EVADE;
            return switch ((ticks/44+decisions)%4) {
                case 1 -> Route.EIGHT;
                case 3 -> Route.FLANK;
                default -> Route.ORBIT;
            };
        }

        Skill choose(WyvernDifficulty stats, double distance, boolean visible, int cursor, boolean runway) {
            if ((!visible && hidden < 24) || (pressure > 2 && pressure < 18)) return null;
            Skill best = null;
            int high = Integer.MIN_VALUE;
            for (Skill s : List.of(BREATH,HAIL,SKIM,SWEEP)) {
                if (!stats.skills().contains(s)) continue;
                int score = switch (s) {
                    case BREATH -> visible && distance <= 32 ? 42 + (cursor == 0 ? 10 : 0) : -1000;
                    case HAIL -> 30 + (still >= 30 ? 45 : 0) + (cursor == 1 ? 15 : 0) + (distance > 22 ? 32 : 0);
                    case SKIM -> visible && runway && distance >= 6 && distance <= 22
                            ? 48 + (distant > 15 ? 30 : 0) + (arrows >= 2 ? 25 : 0) : -1000;
                    case SWEEP -> visible && distance <= SWEEP.radius
                            ? 45 + (motion.lengthSquared() > .025 ? 20 : 0) : -1000;
                    default -> -1000;
                };
                if (score < -500) continue;
                score += Math.min(4,decisions-lastUse.getOrDefault(s,0))*15 - penalty(s);
                if (s == last) score -= 55;
                if (score > high) { best = s; high = score; }
            }
            return best;
        }
    }

    private void cruise(boolean center, boolean climb) {
        if (flight.stuck()) { descend(false); return; }
        flight.orbit(body,player.getLocation(),airTicks,winter,tactics.route(airTicks,center,climb));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void bow(EntityShootBowEvent event) {
        if (event.getEntity().equals(player)) tactics.shot();
    }

    private void airborne() {
        Location here = boss.getLocation(), target = player.getLocation();
        if (wait > 0) wait--;
        if (idleAfter > 0) return;
        boolean ultimate = charge >= 100 && !combo && airTicks <= AIR_LIMIT-ULTIMATE.delay-72
                && (airTicks < finalRun || centerTicks > 0);
        if (ultimate && horizontal(here,flight.center()) > 2 && centerTicks < 55) {
            centerTicks++;
            cruise(true,false);
            return;
        }
        if (ultimate) {
            if (wait > 0) { flight.brake(); body.face(target); body.play("fly"); return; }
            charge = 0;
            centerTicks = 0;
            begin(ULTIMATE);
            return;
        }
        if (wait > 0) {
            if (wait <= 4 && !combo) {
                flight.brake();
                body.play("fly");
                Vector dir = heading(here,target);
                body.turn(turnToward(here.getYaw(),(float)Math.toDegrees(Math.atan2(-dir.getX(),dir.getZ())),14));
            } else cruise(false,combo && wait <= 12);
            return;
        }
        boolean visible = boss.hasLineOfSight(player);
        double distance = horizontal(here,target);
        if (combo) {
            if (airTicks >= AIR_LIMIT - 64) { descend(false); return; }
            if (airTicks < Math.max(265,finalRun+60) || !visible || distance < 4 || distance > 24) {
                cruise(false,false);
                return;
            }
            if (runway(here,target)) begin(diveCombo.getLast());
            else cruise(false,false);
            return;
        }
        boolean intercept = tactics.still >= 55 || tactics.distant >= 35;
        if (airTicks >= finalRun || (intercept && airTicks >= finalRun-24)) {
            if (airTicks > AIR_LIMIT - CRYSTAL.delay - stats.recovery() - 64 || diveCombo.isEmpty()) {
                descend(false);
                return;
            }
            begin(diveCombo.getFirst());
            return;
        }
        if (winterReady()) { winter = true; begin(WINTER); return; }
        Skill next = tactics.choose(stats,distance,visible,cursor,
                stats.skills().contains(SKIM) && distance >= 6 && distance <= 22 && runway(here,target));
        if (next == null) { cruise(false,false); return; }
        cursor = (cursor+1)%2;
        begin(next);
    }

    private boolean runway(Location here, Location target) {
        Location start = flight.floor(here);
        return horizontal(start,flight.destination(start,target)) >= horizontal(here,target)-.3;
    }

    private Location groundTarget() {
        Location actual = player.getLocation();
        Location projected = flight.floor(tactics.predict(actual,skill.delay));
        if (skill == ULTIMATE || !open(projected) || !boss.hasLineOfSight(player)) return flight.floor(actual);
        if ((skill == SKIM || skill == DIVE) && (horizontal(origin,projected) < 4
                || !runway(boss.getLocation(),projected))) return flight.floor(actual);
        return projected;
    }

    private void begin(Skill next) {
        flight.brake();
        tactics.begin(next);
        skill = next;
        launch = boss.getLocation();
        origin = flight.floor(launch);
        time = wave = 0;
        delay = next.delay;
        struck = false;
        Location target = groundTarget();
        mark = switch (next) {
            case DIVE, SKIM -> flight.destination(origin, target);
            case SWEEP -> origin.clone().add(heading(origin,target).multiply(SWEEP.radius));
            case BREATH -> origin.clone().add(heading(origin, target).multiply(32));
            case WING, WINTER -> origin;
            default -> target;
        };
        diveContact = horizontal(origin,target) / Math.max(1,horizontal(origin,mark)) * .86;
        sweepCooldown = 0;
        aim = next == SWEEP ? WyvernLightShow.ray(origin,sweepAngle(
                Math.atan2(mark.getZ()-origin.getZ(),mark.getX()-origin.getX()),0),SWEEP.radius) : target;
        BossTelegraph.cast(player, Wyvern.NAME, next.title);
        if (phase == Phase.AIR) {
            body.play(switch (next) {
                case SKIM, SWEEP, DIVE, ULTIMATE -> "fly";
                default -> "air_" + next.animation;
            });
        } else body.play(next == ULTIMATE ? "takeoff" : next.animation);
        player.playSound(origin, next == ULTIMATE ? "minecraft:entity.ender_dragon.growl" :
                "minecraft:block.amethyst_block.chime", 2f, .7f);
        effects.warn(player, skill, origin, mark, 0);
    }

    private void advance() {
        time++;
        if (time <= delay) {
            Location here = boss.getLocation();
            Vector dir = heading(here,aim);
            body.turn(turnToward(here.getYaw(),(float)Math.toDegrees(Math.atan2(-dir.getX(),dir.getZ())),14));
        }
        if (skill == SKIM && time >= delay) { skim(); return; }
        if (skill == SWEEP && time >= delay) { sweep(); return; }
        if (skill == DIVE && time >= delay) {
            dive();
            return;
        }
        if (skill == ULTIMATE && wave == 0 && time == TAKEOFF) body.play(ULTIMATE.animation);
        if (time < delay) {
            effects.warn(player, skill, origin, mark, time);
            if (skill == BREATH && time % 4 == 0)
                WyvernLightShow.ice(player, boss.getLocation().add(0,6,0), mouth(), 5);
            return;
        }
        effects.clear();
        Location at = player.getLocation();
        boolean inside = horizontal(at, mark) <= skill.radius;
        switch (skill) {
            case BREATH -> {
                Location mouth = mouth();
                for (int i = 1; i <= 16; i++) {
                    Location point = origin.clone().add(heading(origin, mark).multiply(i * 2)).add(0,.6,0);
                    WyvernLightShow.ice(player, mouth, point, 4);
                    player.spawnParticle(Particle.SNOWFLAKE, point, 8, .6,.5,.6,.12);
                }
                player.playSound(origin, "minecraft:entity.ender_dragon.shoot", 2, .8f);
                if (inLane(origin, mark, at, skill.radius) && boss.hasLineOfSight(player)) hurt();
            }
            case CRYSTAL, HAIL -> {
                WyvernLightShow.breakIce(player, mark);
                if (skill == CRYSTAL) { rites.freeze(mark); combo = true; }
                if (inside) hurt();
                if (!removed && skill == HAIL && ++wave < 3) { repeat(groundTarget(), skill.delay); return; }
            }
            case WING, WINTER -> {
                WyvernLightShow.burst(player, origin, skill.radius);
                if (inside && boss.hasLineOfSight(player)) {
                    hurt();
                    if (!removed && !player.isDead()) player.setVelocity(heading(origin, at).multiply(1.4).setY(.48));
                }
            }
            case ULTIMATE -> {
                WyvernLightShow.burst(player, mark, skill.radius);
                if (!inside) hurt();
                if (removed) return;
                if (++wave < 3) {
                    Location eye = WyvernRites.nextEye(mark, origin);
                    // 墙或断层截住风眼时保留上一处安全区。
                    for (int i = 1; i <= 10; i++) {
                        Vector offset = eye.toVector().subtract(mark.toVector()).multiply(i / 10.0);
                        if (!open(mark.clone().add(offset))) { eye = mark; break; }
                    }
                    repeat(eye, 36);
                    return;
                }
                idleAfter = ULTIMATE.followThrough;
                finish(stats.recovery());
                return;
            }
            default -> throw new IllegalStateException(skill.name());
        }
        if (!removed) {
            idleAfter = skill.followThrough;
            finish(stats.recovery());
        }
    }

    private Location mouth() {
        return body.bonePoint("jaw", boss.getLocation().add(0,3.5,0));
    }

    private void repeat(Location next, int ticks) {
        mark = next;
        aim = next;
        delay = ticks;
        time = 0;
        effects.warn(player, skill, origin, mark, 0);
        player.playSound(mark, "minecraft:block.amethyst_block.chime", 2f, 1.3f);
    }

    private void skim() {
        int elapsed = time-delay;
        if (elapsed == 0) {
            body.play(SKIM.animation);
            player.playSound(launch,"minecraft:entity.phantom.swoop",2f,.85f);
        }
        double progress = (elapsed+1)/24.0;
        Location next = skimPoint(launch,mark,progress);
        if (!flight.dive(boss,next)) { descend(false); return; }
        Vector forward = heading(origin,mark);
        Location base = flight.floor(next);
        if (next.getY()-base.getY() < 3 && elapsed%2 == 0)
            WyvernLightShow.wake(player,base,forward,SKIM.radius);
        Location p = player.getLocation();
        if (!struck && Math.abs(next.getY()-p.getY()) <= 2.8 && inLane(origin,mark,p,SKIM.radius)
                && Math.abs(p.toVector().subtract(next.toVector()).dot(forward)) <= 1.2 && boss.hasLineOfSight(player)) {
            struck = true;
            hurt();
            if (removed) return;
            if (!player.isDead()) player.setVelocity(forward.multiply(1.65).setY(.55));
        }
        if (progress >= 1) {
            body.play("fly");
            finish(stats.recovery());
        }
    }

    static double sweepAngle(double middle, int elapsed) {
        return middle + Math.PI/2 * (Math.clamp(elapsed/40.0,0,1)-.5);
    }

    static boolean onSweep(Location origin, Location mark, Location tip, Location p) {
        Vector offset = p.toVector().subtract(origin.toVector()).setY(0);
        return offset.length() <= SWEEP.radius && horizontal(origin,tip) > .01
                && offset.dot(heading(origin,mark)) + 1e-6 >= offset.length()*Math.cos(Math.PI/4)
                && inLane(origin,tip,p,1.05);
    }

    private void sweep() {
        int elapsed = time-delay;
        if (elapsed == 0) {
            body.play(SWEEP.animation);
            player.playSound(launch,"minecraft:entity.ender_dragon.shoot",2,.7f);
        }
        double mid = Math.atan2(mark.getZ()-origin.getZ(),mark.getX()-origin.getX());
        double angle = sweepAngle(mid,elapsed);
        // 扇区固定在地面，飞龙沿扇区切线横移，扫线从左边界推进至右边界。
        if (elapsed > 0) {
            Location next = boss.getLocation().add(-Math.sin(mid)*.105,0,Math.cos(mid)*.105);
            flight.dive(boss,next);
        }
        Vector forward = new Vector(Math.cos(angle),0,Math.sin(angle));
        Location start = origin.clone().add(0,.75,0);
        var obstacle = start.getWorld().rayTraceBlocks(start,forward,SWEEP.radius);
        double distance = obstacle == null ? SWEEP.radius : obstacle.getHitPosition().distance(start.toVector());
        Location tip = WyvernLightShow.ray(origin,angle,distance);
        body.face(tip);
        WyvernLightShow.frost(player,mouth(),origin,tip,elapsed);
        Location p = player.getLocation();
        if (elapsed >= sweepCooldown && onSweep(origin,mark,tip,p) && boss.hasLineOfSight(player)) {
            sweepCooldown = elapsed+12;
            hurt();
            if (removed) return;
        }
        if (elapsed >= 40) {
            idleAfter = SWEEP.followThrough;
            finish(stats.recovery());
        }
    }

    private void dive() {
        if (time == delay) {
            body.play(DIVE.animation);
            player.playSound(boss.getLocation(), "minecraft:entity.ender_dragon.flap", 2, .8f);
        }
        Location here = boss.getLocation();
        int duration = Math.max(10, (int)Math.ceil(horizontal(origin,mark) / (winter ? 1.08 : .85)));
        double progress = (time - delay + 1.0) / duration;
        Location next = divePoint(launch, mark, progress, diveContact);
        if (!flight.dive(boss,next)) { descend(false); return; }
        WyvernLightShow.ice(player, next.clone().add(0,2,0), here.clone().add(0,1,0), 6);
        if (rites.shatter(player,next)) { descend(true); return; }
        Location p = player.getLocation();
        if (!struck && Math.abs(next.getY()-p.getY()) <= 2.7 && inLane(origin,mark,p,skill.radius)
                && Math.abs(p.toVector().subtract(next.toVector()).dot(heading(origin,mark))) <= 1.1) {
            struck = true;
            hurt();
            if (removed) return;
        }
        if (progress >= 1) descend(false);
    }

    private void hurt() {
        tactics.hit = true;
        player.damage(stats.damage() * skill.multiplier, boss);
    }

    private void descend(boolean crash) {
        boolean skillWasDive = skill == DIVE;
        finish(0);
        combo = false;
        idleAfter = 0;
        rites.clear();
        crashed = crash;
        phase = Phase.DESCEND;
        flight.selectLanding(boss.getLocation(),player.getLocation(),crash || skillWasDive);
        body.play(crash ? "crash" : "land");
        if (flight.descend(boss, crash ? .9 : .52)) touchDown();
    }

    private void touchDown() {
        boss.setFallDistance(0);
        boss.setGravity(true);
        groundCast = false;
        centerTicks = 0;
        WyvernLightShow.burst(player,boss.getLocation(),2);
        if (stunned > 0) {
            phase = Phase.GROUND;
            crashed = false;
            groundLeft = 0;
            body.play("stunned");
            return;
        }
        phase = Phase.LANDING;
        landing = LAND;
        groundLeft = crashed ? WyvernDifficulty.CRASH_TICKS : groundTicks(airTicks) - LAND;
        wait = Math.clamp(groundLeft - BREATH.delay - BREATH.followThrough, 0, 10);
    }

    private void finish(int recovery) {
        effects.clear();
        tactics.record(skill);
        skill = null;
        wait = recovery;
    }

    @Override public void remove() {
        if (removed) return;
        removed = true;
        HandlerList.unregisterAll(this);
        if (plugin != null) plugin.getLogger().fine("极冠飞龙实测滞空占比 " + Math.round(1000*budget.fraction())/10.0 + "%");
        if (intro != null) intro.cancel();
        if (task != null) task.cancel();
        if (bar != null) bar.remove();
        effects.clear();
        rites.clear();
        try {
            if (plugin != null && boss.getHealth() <= 0) body.death(player, plugin);
        } catch (RuntimeException | LinkageError failure) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "飞龙退场演出失败", failure);
        } finally {
            body.close();
        }
    }
}
