package com.mlc.mlcbot.nms;

import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.PositionPath;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;

/** A client-side mannequin. Its detached metadata template is never added to the world. */
public final class PacketNpcVisual {
    private final int id;
    private final UUID uuid;
    private final ClientboundSetEntityDataPacket metadata;
    private final ClientboundRemoveEntitiesPacket remove;
    private byte lastYaw;
    private boolean hasMoved;

    public PacketNpcVisual(World world, String name, BotSkin skin) {
        Mannequin template = new Mannequin(EntityTypes.MANNEQUIN, ((CraftWorld) world).getHandle());
        template.setProfile(ResolvableProfile.createResolved(skin.profile(name)));
        template.setCustomName(Component.literal(name));
        template.setCustomNameVisible(true);
        template.setHideDescription(true);
        template.setNoGravity(true);
        template.getEntityData().set(Avatar.DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f);
        id = template.getId();
        uuid = template.getUUID();
        metadata = new ClientboundSetEntityDataPacket(id, template.getEntityData().packAll());
        remove = new ClientboundRemoveEntitiesPacket(id);
    }

    public int id() { return id; }

    public void show(Player viewer, Location at) {
        var spawn = new ClientboundAddEntityPacket(id, uuid, at.getX(), at.getY(), at.getZ(),
                at.getPitch(), at.getYaw(), EntityTypes.MANNEQUIN, 0, Vec3.ZERO, at.getYaw());
        send(viewer, new ClientboundBundlePacket(List.of(spawn, metadata)));
    }

    public void hide(Player viewer) {
        send(viewer, remove);
    }

    public void move(Iterable<Player> viewers, Location at) {
        var position = new ClientboundEntityPositionSyncPacket(id,
                PositionPath.of(new Vec3(at.getX(), at.getY(), at.getZ())), at.getYaw(), at.getPitch(), true);
        byte yaw = (byte) Math.floor(at.getYaw() * 256.0 / 360.0);
        Packet<? super ClientGamePacketListener> packet = position;
        if (!hasMoved || lastYaw != yaw) {
            packet = new ClientboundBundlePacket(List.of(position, rotation(yaw)));
            hasMoved = true;
            lastYaw = yaw;
        }
        for (Player viewer : viewers) send(viewer, packet);
    }

    private ClientboundRotateHeadPacket rotation(byte yaw) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer(6));
        try {
            buffer.writeVarInt(id);
            buffer.writeByte(yaw);
            return ClientboundRotateHeadPacket.STREAM_CODEC.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    private static void send(Player viewer, Packet<?> packet) {
        ((CraftPlayer) viewer).getHandle().connection.send(packet);
    }
}
