package com.mlc.client;

import com.mlc.client.CameraController.Position;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Map;
import java.util.WeakHashMap;

public final class CameraOcclusion {
    private record Mask(ClientLevel level, OcclusionVolume volume) {}
    private static volatile Mask current = new Mask(null, null);
    private static final OcclusionSchedule schedule = new OcclusionSchedule();
    // Only touched on the client thread. Tracking actual loaded columns avoids a distance cutoff.
    private static final Map<ClientLevel, LongSet> loaded = new WeakHashMap<>();

    private CameraOcclusion() {}

    static void register() {
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) ->
                loaded.computeIfAbsent(level, ignored -> new LongOpenHashSet()).add(chunk.getPos().pack()));
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var columns = loaded.get(level);
            if (columns != null) columns.remove(chunk.getPos().pack());
        });
    }

    public static OcclusionVolume snapshot(ClientLevel level) {
        Mask mask = current;
        return mask.level == level ? mask.volume : null;
    }

    public static void update(Position camera, float partialTick) {
        var client = Minecraft.getInstance();
        var level = client.level;
        var player = client.player;
        if (level == null || player == null || player.isDeadOrDying()) {
            clear();
            return;
        }
        if (current.level != level) schedule.reset();
        var view = new OcclusionSchedule.View(camera, player.getPosition(partialTick), player.getBbHeight(),
                CameraControls.overheadRadius(), CameraControls.occlusionConeAngle());
        if (schedule.accept(view, System.nanoTime())) publish(level, new OcclusionVolume(view));
    }

    public static void clear() {
        schedule.reset();
        if (current.volume != null) publish(Minecraft.getInstance().level, null);
    }

    private static void publish(ClientLevel level, OcclusionVolume next) {
        var old = snapshot(level);
        current = new Mask(next == null ? null : level, next);
        var columns = loaded.get(level);
        if (level == null || columns == null) return;
        var batch = new SectionRefresh();
        var it = columns.iterator();
        while (it.hasNext()) {
            long key = it.nextLong();
            int sx = ChunkPos.getX(key), sz = ChunkPos.getZ(key);
            int x = sx << 4, z = sz << 4;
            if ((old == null || !old.intersectsColumn(x, z)) && (next == null || !next.intersectsColumn(x, z))) continue;
            var chunk = level.getChunkSource().getChunk(sx, sz, ChunkStatus.FULL, false);
            if (chunk == null) continue;
            var sections = chunk.getSections();
            for (int i = 0; i < sections.length; i++) {
                if (sections[i].hasOnlyAir()) continue;
                int y = level.getMinY() + (i << 4);
                var before = old != null && old.intersectsSection(x, y, z) ? old : null;
                var after = next != null && next.intersectsSection(x, y, z) ? next : null;
                if (before == after) continue;
                var section = sections[i];
                batch.compare(x, y, z, before, after,
                        (xx, yy, zz) -> !section.getBlockState(xx & 15, yy & 15, zz & 15).isAir());
            }
        }
        batch.flush(level::setSectionRangeDirty);
    }

    static ClipContext cursorRay(Minecraft client, Vec3 from, Vec3 to) {
        var volume = snapshot(client.level);
        return new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player) {
            @Override
            public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos pos) {
                return volume != null && volume.hides(level, state, pos.getX(), pos.getY(), pos.getZ())
                        ? Shapes.empty() : super.getBlockShape(state, level, pos);
            }
        };
    }
}
