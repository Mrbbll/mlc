package com.mlc.mlc.mlcmain.damageindicator;

import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.combat.Effectiveness;
import com.mlc.mlc.combat.EquipmentAttributes;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public final class DamageIndicatorService implements Listener {
    record CombatHit(Effectiveness effectiveness, boolean critical) {}

    private final JavaPlugin plugin;
    private final DamageIndicatorConfig config;
    private final EquipmentAttributes equipmentAttributes;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final DecimalFormat damageFormat = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private final Set<DamageHologram> activeHolograms = new HashSet<>();
    private final Map<EntityDamageByEntityEvent, CombatHit> combatHits = new IdentityHashMap<>();

    public DamageIndicatorService(JavaPlugin plugin) {
        this.plugin = plugin;
        this.config = new DamageIndicatorConfig(plugin);
        this.equipmentAttributes = new EquipmentAttributes(plugin);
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

        CombatHit resolvedHit = hit != null ? hit : resolveFromEquipment(event.getDamager(), victim);
        // Capture the position before a lethal hit can remove the victim.
        Location location = createLocation(victim);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (config.enabled() && !event.isCancelled()) {
                show(location, event.getFinalDamage(), resolvedHit);
            }
        });
    }

    public void reload() {
        config.reload();
    }

    public void shutdown() {
        combatHits.clear();
        activeHolograms.forEach(DamageHologram::destroy);
        activeHolograms.clear();
    }

    String formatText(double finalDamage, CombatHit hit) {
        if (finalDamage <= 0.0d) {
            return config.missFormat();
        }
        String formatted = config.damageFormat(hit.effectiveness()).replace("<damage>", damageFormat.format(finalDamage));
        return hit.critical() ? "<bold>" + formatted + "</bold>" : formatted;
    }

    private void show(Location location, double finalDamage, CombatHit hit) {
        double viewDistance = config.viewDistance();
        double viewDistanceSquared = viewDistance * viewDistance;
        List<Player> viewers = location.getWorld().getPlayers().stream()
                .filter(player -> player.getLocation().distanceSquared(location) <= viewDistanceSquared)
                .toList();
        if (viewers.isEmpty()) return;

        boolean critical = finalDamage > 0.0d && hit.critical();
        String format = formatText(finalDamage, hit);
        DamageHologram hologram = new DamageHologram(plugin, config, location, miniMessage.deserialize(format), critical, viewers);
        activeHolograms.add(hologram);
        hologram.start(() -> {
            if (activeHolograms.remove(hologram)) {
                hologram.destroy();
            }
        });
    }

    private CombatHit resolveFromEquipment(Entity damager, LivingEntity victim) {
        CombatTypes.Attack attack = equipmentAttributes.read(damager).type();
        CombatTypes.Defense defense = equipmentAttributes.readDefense(victim);
        return new CombatHit(Effectiveness.of(attack, defense), false);
    }

    private Location createLocation(LivingEntity victim) {
        double spread = config.horizontalSpread();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double x = spread > 0.0d ? random.nextDouble(-spread, spread) : 0.0d;
        double z = spread > 0.0d ? random.nextDouble(-spread, spread) : 0.0d;
        return victim.getLocation().add(x, victim.getHeight() + config.heightOffset(), z);
    }
}
