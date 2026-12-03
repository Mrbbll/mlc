package com.mlc.network;

import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDamageEvent;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntitySoundEffect;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHurtAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerParticle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfo;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerInfoUpdate;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSoundEffect;
import net.minecraft.server.level.ServerLevel;

import java.util.concurrent.atomic.LongAdder;
import java.util.function.DoubleSupplier;

final class AfkPackets {
    private static final LongAdder SUPPRESSED = new LongAdder();

    record Rules(double particle, double sound, double entitySound, double hurt, double damage,
                 double headLook, boolean time, boolean gameMode, boolean latency) {}

    record Position(ServerLevel level, double x, double y, double z) {
        double distanceSquared(double px, double py, double pz) {
            double dx = x - px;
            double dy = y - py;
            double dz = z - pz;
            return dx * dx + dy * dy + dz * dz;
        }

        double entityDistanceSquared(int id) {
            try {
                var entity = level.getEntity(id);
                if (entity == null) return Double.POSITIVE_INFINITY;
                var pos = entity.position();
                return distanceSquared(pos.x(), pos.y(), pos.z());
            } catch (RuntimeException ignored) {
                return Double.POSITIVE_INFINITY;
            }
        }
    }

    static long suppressedCount() {
        return SUPPRESSED.sum();
    }

    static boolean suppress(PacketSendEvent event, Position viewer, Rules rules) {
        if (!(event.getPacketType() instanceof PacketType.Play.Server type)) return false;
        boolean cancel = switch (type) {
            case PARTICLE -> outside(rules.particle(), () -> {
                var pos = new WrapperPlayServerParticle(event).getPosition();
                return viewer.distanceSquared(pos.x, pos.y, pos.z);
            });
            case SOUND_EFFECT -> outside(rules.sound(), () -> {
                var pos = new WrapperPlayServerSoundEffect(event).getPosition();
                return viewer.distanceSquared(pos.x, pos.y, pos.z);
            });
            case ENTITY_SOUND_EFFECT -> outside(rules.entitySound(), () ->
                viewer.entityDistanceSquared(new WrapperPlayServerEntitySoundEffect(event).getEntityId()));
            case HURT_ANIMATION -> outside(rules.hurt(), () ->
                viewer.entityDistanceSquared(new WrapperPlayServerHurtAnimation(event).getEntityId()));
            case DAMAGE_EVENT -> outside(rules.damage(), () ->
                viewer.entityDistanceSquared(new WrapperPlayServerDamageEvent(event).getEntityId()));
            case ENTITY_HEAD_LOOK -> outside(rules.headLook(), () ->
                viewer.entityDistanceSquared(new WrapperPlayServerEntityHeadLook(event).getEntityId()));
            case TIME_UPDATE -> !rules.time();
            case PLAYER_INFO_UPDATE -> {
                var actions = new WrapperPlayServerPlayerInfoUpdate(event).getActions();
                yield !actions.isEmpty() && actions.stream()
                    .allMatch(action -> switch (action) {
                        case UPDATE_LATENCY -> !rules.latency();
                        case UPDATE_GAME_MODE -> !rules.gameMode();
                        default -> false;
                    });
            }
            case PLAYER_INFO -> switch (new WrapperPlayServerPlayerInfo(event).getAction()) {
                case UPDATE_LATENCY -> !rules.latency();
                case UPDATE_GAME_MODE -> !rules.gameMode();
                default -> false;
            };
            default -> false;
        };
        if (cancel) SUPPRESSED.increment();
        return cancel;
    }

    private static boolean outside(double radius, DoubleSupplier squaredDistance) {
        return radius >= 0 && (radius == 0 || squaredDistance.getAsDouble() > radius * radius);
    }
}
