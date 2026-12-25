package com.mlc.mlcbot.combat;

import com.mlc.mlcbot.BotType;
import com.mlc.mlcbot.management.pvp.BotSession;
import com.mlc.mlcbot.management.pvp.BotTargets;
import com.mlc.mlcbot.management.pvp.TotemSupply;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Clean modular combat brain driving {@code BotPlayer} via focused sub-controllers
 * (healing/totem guard, mace/wind-charge/pearl/ranged, crystal/anchor explosives, and 1.9+ melee).
 */
public final class CombatBrain {
    private final CombatState state = new CombatState();
    private CombatProfile profile;
    private CombatRuntime runtime;
    private BotSession session;
    private long lastTick;

    public void initialize(BotSession session) {
        initialize(session, false);
    }

    /** Finite mode uses the existing survival inventory and never creates a practice kit. */
    public void initialize(BotSession session, boolean finiteSupplies) {
        this.session = session;
        session.finiteSupplies = finiteSupplies;
        this.profile = CombatProfile.of(session.type, session.strength);
        this.runtime = new CombatRuntime(session);
        session.totems = new TotemSupply(session.handle.getBukkitEntity().getInventory());
        state.resetTransient();
    }

    public void tick(BotSession session, Player target, long tick) {
        if (runtime == null || runtime.isClosed()) return;
        lastTick = tick;
        runtime.run(() -> {
            Player bot = session.handle.getBukkitEntity();
            session.handle.steer(new Vector(), false);
            if (session.type == BotType.DUMMY) {
                AimSteeringHelper.aimAt(bot, target.getEyeLocation(), 40.0f);
                return;
            }

            state.updateTargetKinematics(target.getLocation());

            // 1. Terrain survival & mobility (water auto-pickup, MLG, block clutch, fire/web/chorus escape, jump-place).
            if (TerrainMobilityModule.tick(session, bot, target, state, profile, tick)) {
                return;
            }

            // 2. Survival healing, totem readiness, buffs, and hotbar restock.
            if (HealGearModule.tick(session, bot, target, state, profile, tick)) {
                return;
            }

            // 3. Logistics (dynamic armor swap, Mending XP bottles, shulker restock & raid).
            if (LogisticsGearModule.tick(session, bot, target, state, profile, tick)) {
                return;
            }

            // 4. Elytra aerial pursuit, firework boost, obstacle guard, and elytra-mace dive.
            if (ElytraCombatModule.tick(session, bot, target, state, profile, tick)) {
                return;
            }

            // 5. Vertical / ranged / stun-slam mace / riptide / pearl catch & mobility.
            if (MaceRangedModule.tick(session, bot, target, state, profile, tick)) {
                return;
            }

            // 6. End Crystal, Respawn Anchor, TNT Minecart & prediction cobweb combat.
            if (ExplosiveCombatModule.tick(session, bot, target, state, profile, tick)) {
                return;
            }

            // 7. Core 1.9+ melee spacing, combo break, W-tap/S-tap, shield breaking, and jump crits.
            MeleeCombatModule.tick(session, bot, target, state, profile, tick);
        });
    }

    public void hit(double damage, boolean byPlayer) {
        state.onHit(damage, byPlayer, System.currentTimeMillis(), lastTick);
        faceTargetImmediately();
    }

    public void knockedBack() {
        state.onKnockback(lastTick);
        faceTargetImmediately();
    }

    /** Predicts the landing spot of a pearl thrown by our current target for Pearl Catch pursuit. */
    public void onEnemyPearl(EnderPearl pearl) {
        if (session == null || pearl == null || session.target == null) return;
        if (!(pearl.getShooter() instanceof Player shooter) || !session.target.equals(shooter.getUniqueId())) return;
        Location pos = pearl.getLocation().clone();
        Vector vel = pearl.getVelocity().clone();
        for (int step = 0; step < 50; step++) {
            pos.add(vel);
            if (!pos.getWorld().isChunkLoaded(pos.getBlockX() >> 4, pos.getBlockZ() >> 4)) break;
            if (pos.getBlock().getType().isSolid()) break;
            vel.multiply(0.99);
            vel.setY(vel.getY() - 0.03);
        }
        state.enemyPearlLanding = pos;
        state.enemyPearlCatchUntilTick = lastTick + 55;
    }

    private void faceTargetImmediately() {
        if (session == null || session.target == null || profile == null) return;
        Player bot = session.handle.getBukkitEntity();
        Player target = Bukkit.getPlayer(session.target);
        if (!BotTargets.isEligible(bot, target)) return;
        AimSteeringHelper.aimAt(bot, target.getEyeLocation(), Math.max(profile.aimTurnDegPerTick(), 45.0f));
    }

    public void selectTarget(Player target) {
        UUID next = target == null ? null : target.getUniqueId();
        if (java.util.Objects.equals(session.target, next)) return;
        pause();
        session.target = next;
    }

    public void pause() {
        if (runtime != null) runtime.cancelActions();
        state.resetTransient();
        if (session != null) {
            Player bot = session.handle.getBukkitEntity();
            ElytraCombatModule.restoreChestplate(bot.getInventory(), state);
            bot.setGliding(false);
            if (bot.hasActiveItem()) bot.clearActiveItem();
            bot.setSprinting(false);
            bot.setGravity(true);
            session.handle.steer(new Vector(), false);
            session.navigator.stop();
        }
    }

    public boolean isStopped() {
        return runtime != null && runtime.isClosed();
    }

    public boolean ownsCrystal(UUID id) {
        return runtime != null && runtime.ownsCrystal(id);
    }

    public void close() {
        state.resetTransient();
        if (runtime != null) runtime.close();
        if (session != null) {
            session.handle.steer(new Vector(), false);
            session.navigator.stop();
        }
    }
}
