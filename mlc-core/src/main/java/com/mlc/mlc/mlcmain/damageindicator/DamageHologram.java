/**
 * 文件说明：通过 PacketEvents 向客户端发送临时 TextDisplay 浮字。
 * 浮字从不加入 Bukkit 世界；生成、缩放和销毁由服务统一调度，并只发送给可见玩家。
 */
package com.mlc.mlc.mlcmain.damageindicator;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import io.github.retrooper.packetevents.util.SpigotReflectionUtil;
import net.kyori.adventure.text.Component;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Creates a client-only text display and animates it entirely through packets. */
final class DamageHologram {
    private static final byte BILLBOARD_CENTER = 3;
    private static final byte TEXT_FLAGS = 0x03; // shadow + see-through
    private static final float SHRINK_SCALE = 0.01f;

    /* Minecraft 1.20.2+ TextDisplay tracked-data indices; this plugin targets Paper 26.3+. */
    private static final int TRANSFORMATION_INTERPOLATION_DELAY = 8;
    private static final int TRANSFORMATION_INTERPOLATION_DURATION = 9;
    private static final int POSITION_ROTATION_INTERPOLATION_DURATION = 10;
    private static final int TRANSLATION = 11;
    private static final int SCALE = 12;
    private static final int BILLBOARD_CONSTRAINTS = 15;
    private static final int TEXT = 23;
    private static final int BACKGROUND_COLOR = 25;
    private static final int TEXT_FLAGS_INDEX = 27;

    private final DamageIndicatorConfig config;
    private final double x;
    private final double y;
    private final double z;
    private final Component text;
    private final Collection<? extends Player> viewers;
    private final int entityId;
    private final UUID entityUuid = UUID.randomUUID();
    private final float popScale;
    private final float settleScale;
    private final float bounceHeight;
    private final float settleHeight;
    private long spawnTick;
    private byte stage;
    private boolean destroyed;

    DamageHologram(DamageIndicatorConfig config, World world, double x, double y, double z,
                   Component text, boolean critical, Collection<? extends Player> viewers) {
        this.config = config;
        this.x = x;
        this.y = y;
        this.z = z;
        this.text = text;
        this.viewers = viewers;
        this.entityId = SpigotReflectionUtil.generateEntityId(world);
        this.popScale = critical ? config.criticalPopScale() : config.popScale();
        this.settleScale = critical ? config.criticalSettleScale() : config.settleScale();
        this.bounceHeight = critical ? config.criticalBounceHeight() : 0.0f;
        this.settleHeight = this.bounceHeight * 0.35f;
    }

    void spawn(long currentTick) {
        this.spawnTick = currentTick;
        sendToViewers(new WrapperPlayServerSpawnEntity(
                entityId,
                Optional.of(entityUuid),
                EntityTypes.TEXT_DISPLAY,
                new Vector3d(x, y, z),
                0.0f, 0.0f, 0.0f, 0,
                Optional.of(Vector3d.zero())
        ));
        sendToViewers(new WrapperPlayServerEntityMetadata(entityId, initialMetadata()));
        if (config.popDelay() == 0L) {
            sendTransform(popScale, bounceHeight, 4);
            stage = 1;
        }
    }

    /** 推进浮字动画状态；返回 true 表示浮字已完成生命周期并已销毁。 */
    boolean tick(long currentTick) {
        if (destroyed) {
            return true;
        }
        long elapsed = currentTick - spawnTick;
        if (elapsed >= config.removeDelay()) {
            destroy();
            return true;
        }
        if (stage < 1 && elapsed >= config.popDelay()) {
            sendTransform(popScale, bounceHeight, 4);
            stage = 1;
        }
        if (stage < 2 && elapsed >= config.settleDelay()) {
            sendTransform(settleScale, settleHeight, 1);
            stage = 2;
        }
        if (stage < 3 && elapsed >= config.shrinkDelay()) {
            sendTransform(SHRINK_SCALE, settleHeight, 3);
            stage = 3;
        }
        return false;
    }

    private List<EntityData<?>> initialMetadata() {
        List<EntityData<?>> metadata = new ArrayList<>(9);
        metadata.add(new EntityData<>(TRANSFORMATION_INTERPOLATION_DELAY, EntityDataTypes.INT, 0));
        metadata.add(new EntityData<>(TRANSFORMATION_INTERPOLATION_DURATION, EntityDataTypes.INT, 0));
        metadata.add(new EntityData<>(POSITION_ROTATION_INTERPOLATION_DURATION, EntityDataTypes.INT, 0));
        metadata.add(new EntityData<>(TRANSLATION, EntityDataTypes.VECTOR3F, new Vector3f(0.0f, 0.0f, 0.0f)));
        metadata.add(new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, vector(config.spawnScale())));
        metadata.add(new EntityData<>(BILLBOARD_CONSTRAINTS, EntityDataTypes.BYTE, BILLBOARD_CENTER));
        metadata.add(new EntityData<>(TEXT, EntityDataTypes.ADV_COMPONENT, text));
        metadata.add(new EntityData<>(BACKGROUND_COLOR, EntityDataTypes.INT, 0));
        metadata.add(new EntityData<>(TEXT_FLAGS_INDEX, EntityDataTypes.BYTE, TEXT_FLAGS));
        return metadata;
    }

    private void sendTransform(float scale, float yOffset, int interpolationTicks) {
        if (destroyed) return;
        List<EntityData<?>> metadata = List.of(
                new EntityData<>(TRANSFORMATION_INTERPOLATION_DELAY, EntityDataTypes.INT, 0),
                new EntityData<>(TRANSFORMATION_INTERPOLATION_DURATION, EntityDataTypes.INT, interpolationTicks),
                new EntityData<>(POSITION_ROTATION_INTERPOLATION_DURATION, EntityDataTypes.INT, interpolationTicks),
                new EntityData<>(TRANSLATION, EntityDataTypes.VECTOR3F, new Vector3f(0.0f, yOffset, 0.0f)),
                new EntityData<>(SCALE, EntityDataTypes.VECTOR3F, vector(scale))
        );
        sendToViewers(new WrapperPlayServerEntityMetadata(entityId, metadata));
    }

    void destroy() {
        if (destroyed) return;
        destroyed = true;
        sendToViewers(new WrapperPlayServerDestroyEntities(entityId));
    }

    private void sendToViewers(PacketWrapper<?> packet) {
        for (Player viewer : viewers) {
            if (viewer.isOnline()) PacketEvents.getAPI().getPlayerManager().sendPacket(viewer, packet);
        }
    }

    private static Vector3f vector(float scale) {
        return new Vector3f(scale, scale, scale);
    }
}
