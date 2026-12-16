package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.totalassault.boss.BossVisual;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** 单场大招的临时地形。占位时先显示石柱，实体离开后再补碰撞。 */
final class TemplePillars {
    private static final Material STONE = Material.MOSSY_STONE_BRICKS;
    private record Change(Block block, BlockData original) {}
    private record Pending(Block block, BlockDisplay display) {}
    private final List<Change> changes = new ArrayList<>();
    private final List<Pending> pending = new ArrayList<>();
    private final List<BlockDisplay> overlays = new ArrayList<>();

    static BoundingBox bounds(Block base) {
        return new BoundingBox(base.getX(), base.getY(), base.getZ(),
                base.getX() + 1, base.getY() + 3, base.getZ() + 1);
    }

    static void pushAside(Player player, WeaverArena.Temple plan) {
        for (Block base : plan.bases()) {
            if (!bounds(base).overlaps(player.getBoundingBox())) continue;
            Vector middle = base.getLocation().add(.5, 0, .5).toVector();
            Vector away = player.getLocation().toVector().subtract(middle).setY(0);
            if (away.lengthSquared() < .01) away = plan.center().toVector().subtract(middle).setY(0);
            player.setVelocity(away.normalize().multiply(.85).setY(.35));
            return;
        }
    }

    void raise(Block base, int layer) {
        if (layer == 0) {
            int bottom = base.getWorld().getMinHeight();
            for (int y = base.getY() - 1; y >= bottom; y--) {
                Block below = base.getRelative(BlockFace.DOWN, base.getY() - y);
                if (below.isSolid()) break;
                place(below);
            }
        }
        place(layer == 0 ? base : base.getRelative(BlockFace.UP, layer));
    }

    private static boolean occupied(Block block) {
        return !block.getWorld().getNearbyEntities(BoundingBox.of(block), LivingEntity.class::isInstance).isEmpty();
    }

    private static boolean protectedBlock(Block block) {
        return block.getType() == Material.BEDROCK || block.getState() instanceof TileState;
    }

    private void place(Block block) {
        if (block.getType() == STONE) return;
        boolean preserve = protectedBlock(block);
        if (!preserve && !occupied(block)) {
            replace(block);
            return;
        }
        BlockDisplay display = BossVisual.block(block.getLocation().add(.5, 0, .5), STONE, 1, 1, 1);
        if (preserve) overlays.add(display);
        else pending.add(new Pending(block, display));
    }

    private void replace(Block block) {
        changes.add(new Change(block, block.getBlockData()));
        block.setType(STONE, false);
    }

    void solidify() {
        pending.removeIf(entry -> {
            if (occupied(entry.block())) return false;
            if (protectedBlock(entry.block())) overlays.add(entry.display());
            else {
                replace(entry.block());
                entry.display().remove();
            }
            return true;
        });
    }

    void clear() {
        for (Change change : changes.reversed()) {
            if (change.block().getType() == STONE) change.block().setBlockData(change.original(), false);
        }
        changes.clear();
        for (Pending entry : pending) entry.display().remove();
        pending.clear();
        overlays.forEach(BlockDisplay::remove);
        overlays.clear();
    }
}
