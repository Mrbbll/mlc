package com.mlc.mlc.totalassault.boss;

import java.util.EnumMap;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

/** 单次出战的观测值。只为本体提供选招依据，不调度技能或召唤物。 */
public final class BossTactics<S extends Enum<S>> implements Listener {
    private final EnumMap<S, Result> history;
    private final Vector motion = new Vector();
    private Player player;
    private Location last;
    private int age, shots, lastBow = -100, lastDodge = -100;
    private int close, far, still, hidden;
    private static final class Result {
        int casts, hits, misses, last;
        boolean pending;
    }

    public BossTactics(Class<S> type) { history = new EnumMap<>(type); }

    public void start(JavaPlugin plugin, Player player) {
        this.player = player;
        plugin.getServer().getPluginManager().registerEvents(this,plugin);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void bow(EntityShootBowEvent event) {
        if (event.getEntity() != player) return;
        shots = age-lastBow <= 60 ? shots+1 : 1;
        lastBow = age;
    }

    public void sample(Location target, double range, boolean sight) {
        age++;
        if (last != null) {
            Vector delta = target.toVector().subtract(last.toVector()).setY(0);
            if (delta.lengthSquared() > 2.25) motion.zero();
            else motion.multiply(.72).add(delta.multiply(.28));
        }
        last = target.clone();
        still = motion.lengthSquared() < .0025 ? still+1 : 0;
        close = range < 3.6 ? close+1 : 0;
        far = range > 12 ? far+1 : 0;
        hidden = sight ? 0 : hidden+1;
    }

    public Location predict(Location at, int ticks) {
        Vector lead = motion.clone().multiply(Math.clamp(ticks*.45,0,10));
        if (lead.lengthSquared() > 6.25) lead.normalize().multiply(2.5);
        return at.clone().add(lead);
    }

    public boolean camping() { return still >= 35; }
    public boolean kiting() { return far >= 32; }
    public boolean pressed() { return close >= 12; }
    public boolean covered() { return hidden >= 8; }
    public boolean archery() { return shots >= 2 && age-lastBow <= 48; }
    public boolean dodgeReady() { return archery() && age-lastDodge >= 42; }
    public void dodged() { lastDodge = age; }

    public void cast(S skill, boolean offensive) {
        Result r = history.computeIfAbsent(skill,k -> new Result());
        if (r.pending) r.misses = Math.min(3,r.misses+1);
        r.pending = offensive;
        r.casts++;
        r.last = age;
    }

    public void hit(S skill) {
        Result r = history.get(skill);
        if (r != null && r.pending) {
            r.hits++;
            r.pending = false;
            r.misses = 0;
        }
    }

    public void interrupt(S skill) {
        Result r = history.get(skill);
        if (r != null) r.pending = false;
    }

    public int score(S skill) {
        Result r = history.get(skill);
        if (r == null) return 3;
        return Math.min(6,(age-r.last)/55) - 3*(r.misses+(r.pending ? 1 : 0));
    }

    public void close(JavaPlugin plugin) {
        HandlerList.unregisterAll(this);
        if (plugin != null) history.forEach((s,r) -> plugin.getLogger().fine(
                s + " 施放 " + r.casts + " 次，命中 " + r.hits + " 次"));
    }
}