package com.mlc.mlc.totalassault.boss.wyvern;

import org.bukkit.Location;
import org.bukkit.entity.Mannequin;
import org.bukkit.util.Vector;

import java.util.function.IntPredicate;

/** 只从有落脚点的上空通过，打断时可以原地迫降。 */
final class WyvernFlight {
    static final int TAKEOFF = 32, LAND = 32, LIFT_START = 10;
    static final int AIR_LIMIT = 440;
    private final Location home;
    private Location center;
    private int direction = 1;
    private double height;

    WyvernFlight(Location home) { this.home = home.clone(); }

    // 活动没有单独的场地中心坐标，采用双方出生点的中点。
    void setCenter(Location playerSpawn) {
        center = home.clone().add(playerSpawn.toVector().subtract(home.toVector()).multiply(.5));
    }

    Location center() { return center.clone(); }

    // 从实体离地开始计时。下次起飞动作的前十刻仍在地面。
    static int groundTicks(int airborneTicks) {
        return Math.max(60, Math.round(airborneTicks / 4f) - LIFT_START);
    }

    static Vector heading(Location from, Location to) {
        Vector delta = to.toVector().subtract(from.toVector()).setY(0);
        if (delta.lengthSquared() < .001) delta = from.getDirection().setY(0);
        return delta.lengthSquared() < .001 ? new Vector(1, 0, 0) : delta.normalize();
    }

    private static final double[] OFFSETS = {-.55, 0, .55};

    private static boolean clear(Location at) {
        for (double x : OFFSETS) for (double z : OFFSETS) {
            var foot = at.clone().add(x, .05, z).getBlock();
            for (int h = 0; h <= 3; h++) {
                var block = foot.getRelative(0,h,0);
                if (!block.isPassable() || block.isLiquid()) return false;
            }
        }
        return true;
    }

    static boolean open(Location at) {
        if (!clear(at)) return false;
        for (double x : new double[]{-.52, .52}) for (double z : new double[]{-.52, .52}) {
            if (!at.clone().add(x,-.1,z).getBlock().getType().isSolid()) return false;
        }
        return true;
    }

    /** 把玩家跳跃中或飞龙空中的坐标投影到实际地面。 */
    Location floor(Location position) {
        Location probe = position.clone();
        for (int y = position.getBlockY(); y >= position.getBlockY() - 14; y--) {
            probe.setY(y);
            if (probe.getBlock().getRelative(0,-1,0).getType().isSolid()) return probe;
        }
        probe.setY(home.getY());
        return probe;
    }

    boolean planLift(Location from, boolean winter) {
        if (!open(from)) return false;
        int rise = availableLift(winter, h -> clear(from.clone().add(0,h,0)));
        height = from.getY() + rise;
        return rise > 0;
    }

    static int availableLift(boolean winter, IntPredicate clearAt) {
        int rise = 0;
        while (rise < (winter ? 8 : 6) && clearAt.test(rise + 1)) rise++;
        return rise >= 3 ? rise : 0;
    }

    private boolean move(Mannequin boss, Location target) {
        if (horizontal(home,target) > 29) return false;
        Location from = boss.getLocation();
        Vector delta = target.toVector().subtract(from.toVector());
        int steps = Math.max(1, (int)Math.ceil(delta.length() / .3));
        for (int i = 1; i <= steps; i++) {
            if (!clear(from.clone().add(delta.clone().multiply((double)i / steps)))) return false;
        }
        target.setYaw(from.getYaw());
        target.setPitch(0);
        boss.setFallDistance(0);
        return boss.teleport(target);
    }

    boolean lift(Mannequin boss, Location start, int tick) {
        double u = Math.clamp((tick - LIFT_START) / (double)(TAKEOFF - LIFT_START), 0, 1);
        return move(boss, start.clone().add(0,(height-start.getY()) * u*u*(3-2*u),0));
    }

    void pursue(Mannequin boss, Location player) {
        Location at = boss.getLocation();
        if (horizontal(at,player) < 3 || !open(at)) return;
        Vector step = heading(at,player).multiply(.125);
        for (double turn : new double[]{0, .9 * direction, -.9 * direction}) {
            Location next = at.clone().add(step.clone().rotateAroundY(turn));
            if (open(next) && move(boss,next)) return;
        }
        direction *= -1;
    }

    static Vector course(Location from, Location player, int direction, boolean winter) {
        Vector inward = heading(from, player);
        Vector tangent = new Vector(-inward.getZ(),0,inward.getX()).multiply(direction);
        double radial = Math.clamp((horizontal(from,player) - 10) / 4, -2, 2);
        return tangent.add(inward.multiply(radial)).normalize().multiply(winter ? .32 : .24);
    }

    enum Route { ORBIT, EIGHT, FLANK, CLIMB, CENTER, EVADE, APPROACH, RETREAT }

    /** 统计实际脚底净空，开场等待、强制破绽不参与下一轮的时间补偿。 */
    static final class Budget {
        private long airborne, total;
        private int error;
        private boolean active;
        void sample(boolean flying, boolean forced) {
            total++;
            if (flying) airborne++;
            if (active && !forced) error += flying ? -1 : 4;
        }
        double fraction() { return total == 0 ? 0 : (double)airborne / total; }
        int nextCycle() {
            // 在下一次起飞时结算整轮偏差，不在空中或地面的半个周期内截断。
            int correction = Math.clamp(error / 2, -30, 30);
            active = true;
            error = 0;
            return correction;
        }
    }

    private Vector velocity = new Vector();
    private int failures, escape, bank, bankHold, moving;
    private Location checkpoint;
    private Vector escapeHeading;
    private int routeIndex;

    void reset() {
        velocity.zero();
        failures = escape = bank = bankHold = moving = 0;
        checkpoint = null;
        direction *= -1;
        routeIndex++;
    }

    boolean stuck() { return failures >= 24; }

    void stagger() {
        velocity.multiply(-.45).setY(-.15);
        direction *= -1;
    }

    void displace(Mannequin boss) {
        Location next = boss.getLocation().add(velocity);
        if (safeColumn(next)) move(boss,next);
        velocity.multiply(.78);
    }

    static Vector accelerate(Vector current, Vector desired) {
        Vector delta = desired.clone().subtract(current);
        if (delta.lengthSquared() > .0036) delta.normalize().multiply(.06);
        return current.clone().add(delta);
    }

    static float turnToward(float yaw, float target, float limit) {
        float delta = (((target-yaw) % 360 + 540) % 360) - 180;
        return yaw + Math.clamp(delta,-limit,limit);
    }

    private boolean inside(Location p) {
        return horizontal(home,p) <= 29 && horizontal(center,p) <= 26;
    }

    private boolean safeColumn(Location next) {
        if (!inside(next) || !clear(next)) return false;
        Location base = floor(next);
        return next.getY() >= base.getY() && next.getY()-base.getY() <= 12
                && Math.abs(home.getY()-base.getY()) <= 2 && open(base);
    }

    private boolean ahead(Location at, Vector step) {
        Vector look = step.clone().multiply(6);
        for (double f : new double[]{.33,.66,1}) {
            Location p = at.clone().add(look.clone().multiply(f));
            if (!inside(p) || !clear(p)) return false;
        }
        return true;
    }

    private void replan(Location at) {
        direction *= -1;
        escape = 18;
        escapeHeading = heading(at,center);
        double best = -1;
        for (int i = 0; i < 12; i++) {
            Vector dir = new Vector(Math.cos(i*Math.PI/6),0,Math.sin(i*Math.PI/6));
            double score = dir.dot(heading(at,center)) * .7;
            for (int d = 1; d <= 5; d++) {
                if (!safeColumn(at.clone().add(dir.clone().multiply(d)))) break;
                score++;
            }
            if (score > best) { escapeHeading = dir; best = score; }
        }
        velocity.zero();
    }

    private Vector steer(Location at, Location player, int ticks, boolean winter, Route route) {
        double speed = winter ? .34 : .26;
        Vector radial = heading(at,player);
        Vector side = new Vector(-radial.getZ(),0,radial.getX()).multiply(direction);
        Vector step = switch (route) {
            case CENTER -> heading(at,center).multiply(.4);
            case APPROACH -> radial.multiply(.44);
            case RETREAT -> radial.multiply(-.4);
            case FLANK -> heading(at,player.clone().subtract(player.getDirection().setY(0).multiply(8))
                    .add(side.multiply(4))).multiply(speed*1.25);
            case EVADE -> side.multiply(.45);
            case CLIMB -> side.multiply(.12);
            case EIGHT -> {
                double t = ticks * .032 + routeIndex;
                Location point = player.clone().add(Math.sin(t)*12,0,Math.sin(2*t)*6);
                yield heading(at,point).multiply(speed*1.2);
            }
            case ORBIT -> course(at,player,direction,winter);
        };
        // 先向场内转向，再做近距离碰撞检查。
        double edge = Math.max(horizontal(at,center)-21,horizontal(at,home)-24);
        if (edge > 0) step.add(heading(at,center).multiply(Math.min(.72,edge*.18)));
        double goal = height - .5 + .5 * Math.sin(ticks * .073);
        if (route == Route.CLIMB) goal += 2.2;
        if (route == Route.EVADE) goal += 1.8*Math.sin(ticks*.16);
        step.setY(Math.clamp(goal-at.getY(),-.19,.24));
        return step;
    }

    void orbit(Wyvern.Model body, Location player, int ticks, boolean winter, Route route) {
        Mannequin boss = body.entity;
        Location at = boss.getLocation();
        if (checkpoint == null) checkpoint = at.clone();
        if (++moving % 18 == 0) {
            if (horizontal(at,checkpoint) < .85 && route != Route.CLIMB) replan(at);
            checkpoint = at.clone();
        }
        if (failures > 0 && failures % 5 == 0) replan(at);
        Vector desired = escape > 0 ? escapeHeading.clone().multiply(.35) : steer(at,player,ticks,winter,route);
        if (escape > 0) escape--;
        if (desired.lengthSquared() > .25) desired.normalize().multiply(.5);
        Vector step = accelerate(velocity,desired);
        for (int i = 0; i < 8; i++) {
            Vector v = switch (i) {
                case 0 -> step;
                case 1 -> step.clone().multiply(.55).setY(.22);
                case 2,3 -> step.clone().rotateAroundY((i == 2 ? 1 : -1)*direction*.85).setY(0);
                case 4,5 -> desired.clone().rotateAroundY((i == 4 ? 1 : -1)*direction*1.6).setY(0);
                case 6 -> heading(at,center).multiply(.22);
                default -> step.clone().multiply(-.7).setY(0);
            };
            Location next = at.clone().add(v);
            if (!ahead(at,v) || !safeColumn(next) || !move(boss,next)) continue;
            velocity = v;
            failures = 0;
            float yaw = at.getYaw();
            float goal = (float)Math.toDegrees(Math.atan2(-v.getX(),v.getZ()));
            float turn = turnToward(yaw,goal,12);
            if (v.getX()*v.getX()+v.getZ()*v.getZ() > .001) body.turn(turn);
            int lean = Math.abs(turn-yaw) > 1 ? (turn > yaw ? 1 : -1) : 0;
            if (bankHold > 0) bankHold--;
            if (bankHold == 0 && bank != lean) { bank = lean; bankHold = 28; }
            body.play(bank == 0 ? "fly" : bank > 0 ? "bank_right" : "bank_left");
            return;
        }
        failures++;
        velocity.multiply(.4);
    }

    void brake() {
        velocity.zero();
        bankHold = bank = moving = 0;
        checkpoint = null;
    }

    // 退场航线受阻时，从周围可达的平台中选择留有起飞空间的一处。
    Location landingSite(Location at, Location player) {
        Location best = null;
        double score = Double.MAX_VALUE;
        for (int r = 0; r <= 6; r += 2) for (int i = 0; i < (r == 0 ? 1 : 12); i++) {
            Location p = at.clone().add(r*Math.cos(i*Math.PI/6),0,r*Math.sin(i*Math.PI/6));
            if (!safeColumn(p)) continue;
            Location base = floor(p);
            if (availableLift(false,h -> clear(base.clone().add(0,h,0))) == 0) continue;
            double cost = .7*r + Math.abs(horizontal(base,player)-5);
            if (cost < score && direct(at,base)) { score = cost; best = base; }
        }
        return best;
    }

    private static boolean direct(Location from, Location to) {
        Vector delta = to.toVector().subtract(from.toVector());
        int steps = Math.max(1,(int)Math.ceil(delta.length()/.45));
        for (int i = 1; i <= steps; i++)
            if (!clear(from.clone().add(delta.clone().multiply((double)i/steps)))) return false;
        return true;
    }

    Location destination(Location from, Location target) {
        Vector step = heading(from,target).multiply(.25);
        Location end = from.clone();
        double length = Math.min(24, horizontal(from,target) + 3);
        for (int i = 1; i <= length * 4; i++) {
            Location next = end.clone().add(step);
            if (!inside(next) || !open(next)) break;
            end = next;
        }
        return end;
    }

    // 前七成航程斜降，末段掠过地面。晶体和玩家只在低空发生接触。
    static Location divePoint(Location start, Location end, double progress) {
        return divePoint(start,end,progress,.72);
    }

    static Location divePoint(Location start, Location end, double progress, double contact) {
        double t = Math.clamp(progress, 0, 1);
        Location point = start.clone().add(end.toVector().subtract(start.toVector()).multiply(t));
        point.setY(end.getY() + (start.getY()-end.getY()) * Math.max(0, 1 - t / Math.clamp(contact,.24,.72)));
        return point;
    }

    static Location skimPoint(Location start, Location end, double t) {
        double progress = Math.clamp(t,0,1);
        Location point = start.clone().add(end.toVector().subtract(start.toVector()).multiply(progress));
        double high = Math.max(0,1-Math.min(progress,1-progress)*4);
        point.setY(end.getY()+1.15+(start.getY()-end.getY()-1.15)*high*high);
        return point;
    }

    boolean dive(Mannequin boss, Location next) { return safeColumn(next) && move(boss,next); }

    private Location landing;

    void selectLanding(Location at, Location player, boolean forced) {
        landing = forced || at.getY()-floor(at).getY() < 1 ? null : landingSite(at,player);
    }

    boolean descend(Mannequin boss, double speed) {
        if (landing != null) {
            Location here = boss.getLocation();
            Vector d = landing.toVector().subtract(here.toVector());
            double length = d.length();
            if (move(boss,length <= speed ? landing.clone() : here.add(d.normalize().multiply(speed)))) {
                if (length <= speed) landing = null;
                return length <= speed;
            }
            landing = null;
        }
        Location at = boss.getLocation();
        double remaining = at.getY() - floor(at).getY();
        if (remaining <= .01) return true;
        if (!move(boss,at.clone().subtract(0,Math.min(remaining,speed),0))) {
            boss.setGravity(true);
            return true;
        }
        return remaining <= speed;
    }

    static double horizontal(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    static boolean inLane(Location a, Location b, Location p, double width) {
        Vector direction = heading(a, b);
        Vector offset = p.toVector().subtract(a.toVector()).setY(0);
        double along = offset.dot(direction);
        return along >= 0 && along <= horizontal(a,b)
                && Math.abs(offset.getX()*direction.getZ() - offset.getZ()*direction.getX()) <= width;
    }
}
