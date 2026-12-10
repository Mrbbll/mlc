package com.mlc.mlcbot.management.pvp;

import com.mlc.mlcbot.BotService;
import com.mlc.mlcbot.BotStrength;
import com.mlc.mlcbot.BotType;
import com.mlc.mlcbot.combat.CombatRuntime;
import com.mlc.mlcbot.nms.BotPlayer;
import com.mlc.mlcbot.practice.PracticeBotPlugin;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Owns PvP combat setup and event handling; entity ownership remains with the bot manager. */
public final class PvpBotManager implements Listener, WildBotAccess, AutoCloseable {
    private final JavaPlugin plugin;
    private final Function<UUID, BotSession> sessions;
    private final BotService entities;
    private final BooleanSupplier entitiesClosed;
    private PracticeBotPlugin combat;

    public PvpBotManager(JavaPlugin plugin, Function<UUID, BotSession> sessions,
                         BotService entities, BooleanSupplier entitiesClosed) {
        this.plugin = plugin;
        this.sessions = sessions;
        this.entities = entities;
        this.entitiesClosed = entitiesClosed;
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override public boolean isClosed() { return entitiesClosed.getAsBoolean(); }

    @Override public void spawnWild(Location at) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        BotType[] types = BotType.values();
        BotStrength[] strengths = BotStrength.values();
        BotType type = types[random.nextInt(types.length)];
        BotStrength strength = strengths[random.nextInt(strengths.length)];
        entities.spawnPvp(at, type, strength);
        plugin.getLogger().info("废弃营地生成机器人: " + at.getWorld().getName() + " "
                + at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ()
                + " 模式=" + type + " 难度=" + strength);
    }

    public BotSession createSession(UUID owner, BotType type, BotStrength strength, BotPlayer handle) {
        return new BotSession(owner, type, strength, handle);
    }

    public void closeSession(BotSession session) {
        session.brain.close();
    }

    public void initialize(BotSession session) {
        if (combat == null) combat = new PracticeBotPlugin(plugin);
        DefaultKits.equip(session.handle.getBukkitEntity(), session.type);
        session.brain.initialize(combat, session);
    }

    public boolean isStopped(BotSession session) {
        return session.brain.isStopped();
    }

    public void tick(BotSession session, Player bot, long tick) {
        session.totems.refill(bot.getInventory());
        Player target = BotTargets.nearest(bot, Bukkit.getOnlinePlayers());
        session.brain.selectTarget(target);
        if (target != null) session.brain.tick(session, target, tick);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void checkTotemSupply(EntityResurrectEvent event) {
        BotSession session = sessions.apply(event.getEntity().getUniqueId());
        if (session != null && (session.totems.remaining() == 0 || event.getHand() == null)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void consumeTotemSupply(EntityResurrectEvent event) {
        BotSession session = sessions.apply(event.getEntity().getUniqueId());
        if (session != null) session.totems.consume();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        BotSession session = sessions.apply(event.getEntity().getUniqueId());
        if (session != null && event.getFinalDamage() > 0) {
            session.brain.hit(event.getFinalDamage(), event.getDamager() instanceof Player);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectile(ProjectileLaunchEvent event) {
        CombatRuntime.trackProjectile(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKnockback(EntityKnockbackEvent event) {
        BotSession session = sessions.apply(event.getEntity().getUniqueId());
        if (session != null && event.getKnockback().lengthSquared() > 0.0001) session.brain.knockedBack();
    }

    @Override
    public void close() {
        HandlerList.unregisterAll(this);
        if (combat != null) {
            PracticeBotPlugin.shutdown();
            combat = null;
        }
    }
}
