package com.mlc.mlcbot.management.ai;

import java.util.Collection;
import java.util.Arrays;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Conservative capacity check for the drops predicted with the currently selected tool. */
final class AiInventoryCapacity {
    private AiInventoryCapacity() { }

    /** Merge only identical stacks in the bot's own storage; never drops or transfers items. */
    static int compact(Player player) {
        ItemStack[] original = player.getInventory().getStorageContents();
        ItemStack[] next = new ItemStack[original.length];
        for (int i = 0; i < original.length; i++) if (original[i] != null) next[i] = original[i].clone();
        int freed = 0;
        for (int i = 0; i < next.length; i++) {
            ItemStack target = next[i];
            if (target == null || target.getType().isAir()) continue;
            for (int j = i + 1; j < next.length && target.getAmount() < target.getMaxStackSize(); j++) {
                ItemStack source = next[j];
                if (source == null || !target.isSimilar(source)) continue;
                int moved = Math.min(source.getAmount(), target.getMaxStackSize() - target.getAmount());
                if (moved <= 0) continue;
                target.setAmount(target.getAmount() + moved);
                if (moved == source.getAmount()) { next[j] = null; freed++; }
                else source.setAmount(source.getAmount() - moved);
            }
        }
        if (freed == 0) return 0;
        if (!Arrays.equals(original, player.getInventory().getStorageContents())) return -1;
        player.getInventory().setStorageContents(next);
        return freed;
    }

    static boolean canGather(Player player, Block block) {
        ItemStack tool = player.getInventory().getItemInMainHand();
        float best = block.getDestroySpeed(tool, true);
        for (ItemStack candidate : player.getInventory().getStorageContents()) {
            if (candidate == null || candidate.getType().isAir()) continue;
            float speed = block.getDestroySpeed(candidate, true);
            if (speed > best) { best = speed; tool = candidate; }
        }
        Collection<ItemStack> drops = block.getDrops(tool, player);
        if (drops.isEmpty()) return false;
        ItemStack[] simulated = player.getInventory().getStorageContents();
        for (int i = 0; i < simulated.length; i++) if (simulated[i] != null) simulated[i] = simulated[i].clone();
        for (ItemStack drop : drops) {
            if (drop == null || drop.getType().isAir() || drop.getAmount() <= 0) continue;
            int remaining = drop.getAmount();
            for (ItemStack stack : simulated) {
                if (stack == null || !stack.isSimilar(drop)) continue;
                int moved = Math.min(remaining, Math.max(0, stack.getMaxStackSize() - stack.getAmount()));
                stack.setAmount(stack.getAmount() + moved);
                remaining -= moved;
                if (remaining == 0) break;
            }
            for (int i = 0; i < simulated.length && remaining > 0; i++) {
                if (simulated[i] != null && !simulated[i].getType().isAir()) continue;
                int moved = Math.min(remaining, drop.getMaxStackSize());
                simulated[i] = drop.clone(); simulated[i].setAmount(moved);
                remaining -= moved;
            }
            if (remaining > 0) return false;
        }
        return true;
    }

    static boolean hasEmptyStorage(Player player) {
        for (ItemStack item : player.getInventory().getStorageContents()) {
            if (item == null || item.getType().isAir()) return true;
        }
        return false;
    }
}
