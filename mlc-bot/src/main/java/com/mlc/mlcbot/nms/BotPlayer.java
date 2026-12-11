// HumanController/EntityHumanNPC lifecycle adapted from Citizens2 v26_3_R1 (OSL-3.0).
package com.mlc.mlcbot.nms;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.util.Vector;
import org.bukkit.plugin.java.JavaPlugin;

/** A real, damageable ServerPlayer with no socket and no login/PlayerList entry. */
public final class BotPlayer extends ServerPlayer {
    private double requestedWorldY;
    private double requestedWorldX;
    private double requestedWorldZ;
    private boolean jumpRequested;
    private final JavaPlugin plugin;
    private final boolean simulatesPlayer;
    private final boolean survivalAi;
    private boolean chunkLoadingPaused;
    private ItemStack lastWeapon = ItemStack.EMPTY;

    public BotPlayer(JavaPlugin plugin, Location at, String name, BotSkin skin, boolean simulatesPlayer) {
        this(plugin, at, name, skin, simulatesPlayer, false);
    }

    public BotPlayer(JavaPlugin plugin, Location at, String name, BotSkin skin, boolean simulatesPlayer, boolean survivalAi) {
        super(MinecraftServer.getServer(), ((CraftWorld) at.getWorld()).getHandle(),
                skin.profile(name), botClientInformation());
        this.plugin = plugin;
        this.simulatesPlayer = simulatesPlayer;
        this.survivalAi = survivalAi;
        EmptyConnection network = new EmptyConnection();
        connection = new EmptyPacketListener(MinecraftServer.getServer(), network, this,
                CommonListenerCookie.createInitial(getGameProfile(), false));
        network.setListenerForServerboundHandshake(connection);
        EmptyConnection.setField(ServerGamePacketListenerImpl.class, connection, "waitingForRespawn", false);
        EmptyConnection.setField(ServerGamePacketListenerImpl.class, connection, "clientLoadedTimeoutTimer", 0);
        snapTo(at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch());
        setYHeadRot(at.getYaw());
        getBukkitEntity().setSleepingIgnored(true);
        getBukkitEntity().setPersistent(false);
        moonrise$setRealPlayer(simulatesPlayer);
    }

    private static ClientInformation botClientInformation() {
        ClientInformation defaults = ClientInformation.createDefault();
        int allSkinLayers = 0x7f;
        return new ClientInformation(defaults.language(), defaults.viewDistance(), defaults.chatVisibility(),
                defaults.chatColors(), allSkinLayers, defaults.mainHand(), defaults.textFilteringEnabled(),
                defaults.allowsListing(), defaults.particleStatus());
    }

    /** Input is a world-space direction; yaw still faces the opponent. */
    public void steer(Vector direction, boolean jump) {
        requestedWorldY = direction.getY();
        requestedWorldX = direction.getX();
        requestedWorldZ = direction.getZ();
        jumpRequested = jump;
    }

    @Override
    public void doTick() {
        // ServerPlayer's normal doTick expects client input. Citizens supplies autonomous travel instead.
        super.baseTick();
        if (!ItemStack.isSameItem(lastWeapon, getMainHandItem())) {
            resetOnlyAttackStrengthTicker();
            lastWeapon = getMainHandItem().copy();
        }
        if (isAlive()) {
            if (jumpRequested && onGround()) {
                // Sprint jumping adds an impulse in the facing direction. Autonomous
                // movement uses world coordinates and may be looking elsewhere.
                float facing = getYRot();
                if (isSprinting() && (requestedWorldX != 0 || requestedWorldZ != 0)) {
                    setYRot((float) Math.toDegrees(Math.atan2(-requestedWorldX, requestedWorldZ)));
                }
                jumpFromGround();
                setYRot(facing);
            }
            else if (jumpRequested && onClimbable()) setDeltaMovement(getDeltaMovement().with(net.minecraft.core.Direction.Axis.Y, 0.2));
            if (isInWater()) {
                if (survivalAi) setSwimming(requestedWorldX * requestedWorldX + requestedWorldZ * requestedWorldZ > 0.001);
                if (jumpRequested || requestedWorldY > 0.01) setDeltaMovement(getDeltaMovement().add(0, 0.04, 0));
                else if (requestedWorldY < -0.01) setDeltaMovement(getDeltaMovement().add(0, -0.04, 0));
            } else if (survivalAi && isSwimming()) setSwimming(false);
            setSpeed((float) getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED));
            double x = getX(), y = getY(), z = getZ();
            // Direction is requested in world coordinates; yaw can change between scheduling and physics.
            MovementProjection.Input input = MovementProjection.forYaw(requestedWorldX, requestedWorldZ, getYRot());
            // Autonomous swim direction is independent of where the bot is looking.
            // Vanilla swimming applies pitch to travel; neutralize it here because
            // vertical movement is already controlled by requestedWorldY.
            float pitch = getXRot();
            boolean swimmingTravel = survivalAi && isInWater();
            if (swimmingTravel) setXRot(0);
            travel(new Vec3(input.strafe(), 0, input.forward()));
            if (swimmingTravel) setXRot(pitch);
            if (survivalAi) checkMovementStatistics(getX() - x, getY() - y, getZ() - z);
            doCheckFallDamage(getX() - x, getY() - y, getZ() - z, onGround());
            applyEffectsFromBlocks();
            pushEntities();
        }
        jumpRequested = false;
        ++attackStrengthTicker;
        getCooldowns().tick();
        if (isUsingItem()) updateUsingItem(getItemInHand(getUsedItemHand()));
        if (survivalAi && isAlive()) tickSurvival();
        updatePlayerPose();
    }

    /** Player.aiStep and ServerPlayer.doTick are bypassed for embedded players. */
    private void tickSurvival() {
        if (takeXpDelay > 0) --takeXpDelay;
        getInventory().tick();
        getFoodData().tick(this);
        if ((tickCount & 3) != 0) return;
        int items = 0;
        boolean collectedOrb = false;
        for (Entity entity : level().getEntities(this, getBoundingBox().inflate(1.0, 0.5, 1.0))) {
            if (entity.isRemoved()) continue;
            if (entity instanceof ItemEntity) {
                entity.playerTouch(this); // Native pickup delay, owner, inventory and protection events.
                if (++items >= 16) break;
            } else if (!collectedOrb && entity instanceof ExperienceOrb) {
                entity.playerTouch(this);
                collectedOrb = true;
            }
        }
    }

    @Override
    public void tick() {
        // Cross-world teleports normally finish when a real client acknowledges loading.
        // Embedded players have no client, so clear that state after the transfer completes.
        if (simulatesPlayer && isChangingDimension()) {
            hasChangedDimension();
            EmptyConnection.setField(ServerGamePacketListenerImpl.class, connection, "waitingForRespawn", false);
            EmptyConnection.setField(ServerGamePacketListenerImpl.class, connection, "clientLoadedTimeoutTimer", 0);
        }
        super.tick();
        // Fake connections don't tick doTick as connected players do.
        doTick();
        detectEquipmentUpdates();
    }

    @Override
    public boolean hurtServer(ServerLevel world, DamageSource source, float damage) {
        boolean hurt = super.hurtServer(world, source, damage);
        // Citizens prevents Player.attack from restoring the pre-hit velocity after sending it to a nonexistent client.
        if (hurt && syncVelocity) {
            syncVelocity = false;
            Bukkit.getScheduler().runTask(plugin, () -> { if (!isRemoved()) syncVelocity = true; });
        }
        return hurt;
    }

    public void destroy() {
        steer(new Vector(), false);
        ServerLevel world = level();
        try {
            if (simulatesPlayer) world.moonrise$getPlayerChunkLoader().removePlayer(this);
        } finally {
            world.removePlayerImmediately(this, RemovalReason.DISCARDED);
            world.getChunkSource().removeEntity(this);
        }
    }

    public void setChunkLoadingPaused(boolean paused) {
        if (!simulatesPlayer || this.chunkLoadingPaused == paused) return;
        this.chunkLoadingPaused = paused;
        if (paused) {
            if (moonrise$getChunkLoader() != null) {
                level().moonrise$getPlayerChunkLoader().removePlayer(this);
            }
        } else {
            startPlayerChunkLoading();
        }
    }

    public void startPlayerChunkLoading() {
        // Embedded bots do not go through the normal network login.
        if (simulatesPlayer && !chunkLoadingPaused && moonrise$getChunkLoader() == null) {
            level().moonrise$getPlayerChunkLoader().addPlayer(this);
        }
    }
}
