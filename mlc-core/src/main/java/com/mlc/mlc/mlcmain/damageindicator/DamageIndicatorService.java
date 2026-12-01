package com.mlc.mlc.mlcmain.damageindicator;

import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.combat.Effectiveness;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

public final class DamageIndicatorService implements Listener {
    record CombatHit(Effectiveness effectiveness, boolean critical) {}

    private record PendingHit(
            EntityDamageByEntityEvent event,
            World world,
            double x,
            double y,
            double z,
            CombatHit hit
    ) {}

    private final JavaPlugin plugin;
    private final DamageIndicatorConfig config;
    private final DecimalFormat damageFormat = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private final ArrayDeque<DamageHologram> activeHolograms = new ArrayDeque<>();
    private final List<PendingHit> pendingHits = new ArrayList<>();
    private final Map<EntityDamageByEntityEvent, CombatHit> combatHits = new IdentityHashMap<>();
    private BukkitTask ticker;

    public DamageIndicatorService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.config = new DamageIndicatorConfig(plugin);
    }

    /** 记录总力战战斗系统本次攻击的属性克制与暴击结果（不含原版跳劈暴击）。 */
    public void recordCombatHit(EntityDamageByEntityEvent event, CombatTypes.Attack attack,
                                CombatTypes.Defense defense, boolean critical) {
        if (event == null) return;
        combatHits.put(event, new CombatHit(Effectiveness.of(attack, defense), critical));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamage(EntityDamageByEntityEvent event) {
        CombatHit hit = combatHits.remove(event);
        if (event.isCancelled() || !config.enabled() || !(event.getEntity() instanceof LivingEntity victim)) return;

        int maxActive = config.maxActiveHolograms();
        if (hit == null && activeHolograms.size() + pendingHits.size() >= maxActive) return;

        World world = victim.getWorld();
        double viewDistance = config.viewDistance();
        double viewDistanceSquared = viewDistance * viewDistance;
        double vx = victim.getX();
        double hy = victim.getY() + victim.getHeight() + config.heightOffset();
        double vz = victim.getZ();
        if (!hasNearbyPlayer(world, vx, hy, vz, viewDistanceSquared)) return;

        double spread = config.horizontalSpread();
        double ox = spread > 0.0d ? ThreadLocalRandom.current().nextDouble(-spread, spread) : 0.0d;
        double oz = spread > 0.0d ? ThreadLocalRandom.current().nextDouble(-spread, spread) : 0.0d;
        pendingHits.add(new PendingHit(event, world, vx + ox, hy, vz + oz, hit));
        ensureTickerRunning();
    }

    public void reload() {
        config.reload();
    }

    public void shutdown() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
        pendingHits.clear();
        combatHits.clear();
        activeHolograms.forEach(DamageHologram::destroy);
        activeHolograms.clear();
    }

    Component renderText(double finalDamage, CombatHit hit) {
        if (finalDamage <= 0.0d) {
            return config.missComponent();
        }
        String damageText = damageFormat.format(finalDamage);
        if (hit == null) {
            return config.plainTemplate().render(damageText, false);
        }
        return config.damageTemplate(hit.effectiveness()).render(damageText, hit.critical());
    }

    private void ensureTickerRunning() {
        if (ticker == null && plugin.isEnabled()) {
            ticker = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        }
    }

    private void tick() {
        long currentTick = Bukkit.getCurrentTick();
        Iterator<DamageHologram> it = activeHolograms.iterator();
        while (it.hasNext()) {
            if (it.next().tick(currentTick)) {
                it.remove();
            }
        }

        if (!pendingHits.isEmpty()) {
            boolean enabled = config.enabled();
            for (int i = 0; i < pendingHits.size(); i++) {
                PendingHit pending = pendingHits.get(i);
                if (enabled && !pending.event().isCancelled()) {
                    show(pending, currentTick);
                }
            }
            pendingHits.clear();
        }

        if (activeHolograms.isEmpty() && pendingHits.isEmpty() && ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    private void show(PendingHit pending, long currentTick) {
        int maxActive = config.maxActiveHolograms();
        if (activeHolograms.size() >= maxActive) {
            if (pending.hit() == null) return;
            DamageHologram oldest = activeHolograms.pollFirst();
            if (oldest != null) oldest.destroy();
        }

        double viewDistance = config.viewDistance();
        double viewDistanceSquared = viewDistance * viewDistance;
        List<Player> viewers = collectViewers(pending.world(), pending.x(), pending.y(), pending.z(), viewDistanceSquared);
        if (viewers.isEmpty()) return;

        double finalDamage = pending.event().getFinalDamage();
        boolean critical = finalDamage > 0.0d && pending.hit() != null && pending.hit().critical();
        Component text = renderText(finalDamage, pending.hit());
        DamageHologram hologram = new DamageHologram(
                config, pending.world(), pending.x(), pending.y(), pending.z(), text, critical, viewers);
        activeHolograms.addLast(hologram);
        hologram.spawn(currentTick);
    }

    private static boolean hasNearbyPlayer(World world, double x, double y, double z, double distSq) {
        List<Player> players = world.getPlayers();
        for (int i = 0; i < players.size(); i++) {
            Player player = players.get(i);
            if (distanceSquared(player, x, y, z) <= distSq) {
                return true;
            }
        }
        return false;
    }

    private static List<Player> collectViewers(World world, double x, double y, double z, double distSq) {
        List<Player> players = world.getPlayers();
        List<Player> viewers = null;
        for (int i = 0; i < players.size(); i++) {
            Player player = players.get(i);
            if (distanceSquared(player, x, y, z) <= distSq) {
                if (viewers == null) viewers = new ArrayList<>(2);
                viewers.add(player);
            }
        }
        return viewers == null ? List.of() : viewers;
    }

    private static double distanceSquared(Player player, double x, double y, double z) {
        double dx = player.getX() - x;
        double dy = player.getY() - y;
        double dz = player.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }
}
