package com.mlc.mlc.totalassault.boss.wyvern;

import com.mlc.mlc.totalassault.boss.BossArea;
import com.mlc.mlc.totalassault.boss.BossTelegraph;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import static com.mlc.mlc.totalassault.boss.wyvern.WyvernDifficulty.Skill;
import static com.mlc.mlc.totalassault.boss.wyvern.WyvernFlight.heading;

final class WyvernLightShow {
    private final BossArea area = new BossArea();

    void clear() { area.clear(); }

    void warn(Player p, Skill skill, Location from, Location mark, int t) {
        if (t % 4 != 0) return;
        double r = skill.radius;
        if (skill == Skill.SWEEP) {
            double mid = Math.atan2(mark.getZ()-from.getZ(),mark.getX()-from.getX());
            if (!area.fan(from,r,mid,90)) {
                BossTelegraph.arc(p,from,r,mid-Math.PI/4,Math.PI/2,BossTelegraph.DANGER);
                for (int side : new int[]{-1,1})
                    BossTelegraph.line(p,from,ray(from,mid+side*Math.PI/4,r),BossTelegraph.DANGER);
            }
            ice(p,from.clone().add(0,.25,0),ray(from,mid-Math.PI/4,r),6);
        } else if (skill == Skill.DIVE || skill == Skill.BREATH || skill == Skill.SKIM) {
            if (!area.lane(from, mark, r, false)) {
                Vector d = heading(from, mark);
                Vector side = new Vector(-d.getZ(), 0, d.getX()).multiply(r);
                BossTelegraph.line(p, from.clone().add(side), mark.clone().add(side), BossTelegraph.DANGER);
                BossTelegraph.line(p, from.clone().subtract(side), mark.clone().subtract(side), BossTelegraph.DANGER);
            }
        } else if (skill == Skill.ULTIMATE) {
            BossTelegraph.ring(p, mark, r, BossTelegraph.WEB);
            p.spawnParticle(Particle.END_ROD, mark.clone().add(0,1,0), 8, .5, 1, .5, .02);
            p.spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0,3,0), 32, 6, 2, 6, .04);
        } else if (!area.circle(mark, r, BossArea.Circle.DANGER)) {
            BossTelegraph.ring(p, mark, r, BossTelegraph.DANGER);
        }
        if (skill == Skill.CRYSTAL || skill == Skill.HAIL)
            p.spawnParticle(Particle.SNOWFLAKE, mark.clone().add(0, 6 * (1.0 - (double)t / skill.delay), 0), 9, .35, .25, .35, .04);
    }

    static Location ray(Location at, double angle, double distance) {
        return at.clone().add(Math.cos(angle)*distance,0,Math.sin(angle)*distance);
    }

    static void frost(Player p, Location jaw, Location origin, Location tip, int tick) {
        if (tick % 2 != 0) return;
        if (tick % 10 == 0) p.playSound(jaw,"minecraft:entity.blaze.shoot",1.4f,.65f);
        ice(p,jaw,tip.clone().add(0,.5,0),3);
        Vector line = tip.toVector().subtract(origin.toVector());
        for (int i = 1; i <= 12; i++) {
            Location at = origin.clone().add(line.clone().multiply(i/12.0)).add(0,.35,0);
            p.spawnParticle(Particle.SOUL_FIRE_FLAME,at,2,.18,.25,.18,.025);
            p.spawnParticle(Particle.SNOWFLAKE,at,2,.25,.2,.25,.06);
        }
    }

    static void wake(Player p, Location feet, Vector heading, double span) {
        Vector side = new Vector(-heading.getZ(),0,heading.getX()).multiply(span);
        for (int sign : new int[]{-1,1}) {
            Location edge = feet.clone().add(side.clone().multiply(sign)).add(0,.2,0);
            p.spawnParticle(Particle.SMALL_GUST,edge,1);
            p.spawnParticle(Particle.SNOWFLAKE,edge,6,.4,.25,.4,.09);
            ice(p,edge,edge.clone().subtract(heading.clone().multiply(2)),5);
        }
    }

    static void ice(Player p, Location from, Location to, int ticks) {
        p.spawnParticle(Particle.TRAIL, from, 4, .25, .25, .25, 0,
                new Particle.Trail(to, Color.fromRGB(0x80efff), ticks));
    }

    static void breakIce(Player p, Location at) {
        p.playSound(at, "minecraft:block.glass.break", 1.8f, .65f);
        p.spawnParticle(Particle.SNOWFLAKE, at.clone().add(0,1,0), 45, .7, 1, .7, .2);
    }

    static void burst(Player p, Location at, double radius) {
        p.playSound(at, "minecraft:entity.wind_charge.wind_burst", 1.8f, .7f);
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            Location edge = at.clone().add(radius * Math.cos(a), .4, radius * Math.sin(a));
            p.spawnParticle(Particle.SMALL_GUST, edge, 1);
            ice(p, at.clone().add(0,.5,0), edge, 6);
        }
    }
}
