package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.aiplayer.api.VirtualPlayerAdapter;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.Furnace;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

/** One outstanding batch per bot. Keep it across short interruptions so input is never loaded twice. */
final class AiSmelting {
    enum Status { RUNNING, COMPLETE, PARTIAL, FAILED }
    record Result(Status status, String reason, int collected) {
        static Result failure(String reason) { return new Result(Status.FAILED, reason, 0); }
        static Result collection(int expected, int collected, String output) {
            if (collected <= 0) return failure("INVENTORY_FULL");
            return new Result(collected == expected ? Status.COMPLETE : Status.PARTIAL,
                    "SMELTED_" + collected + "_" + output, collected);
        }
    }

    record Batch(Location at, Material station, Material input, int count, ItemStack output,
                         Material fuel, long expires) {}
    private Batch batch;
    private int collected;

    static long timeout(int count, int cookTicks) {
        return 900L + Math.max(1, count) * (long) Math.max(1, cookTicks);
    }

    Batch pending(long tick) {
        if (batch != null && tick > batch.expires) batch = null;
        return batch;
    }

    Location resume(Material input, int amount, Location near, long tick) {
        if (pending(tick) == null || batch.input != input || batch.count != amount
                || !near.getWorld().equals(batch.at.getWorld()) || near.distanceSquared(batch.at) > 32 * 32) return null;
        return batch.at.clone();
    }

    static boolean available(Furnace furnace) {
        var inv = furnace.getInventory();
        return empty(inv.getSmelting()) && empty(inv.getFuel()) && empty(inv.getResult())
                && inv.getViewers().isEmpty();
    }

    private static boolean empty(ItemStack item) {
        return item == null || item.getType().isAir() || item.getAmount() <= 0;
    }

    Result step(VirtualPlayerAdapter handle, Block block, Material input, Material requestedFuel, int count, long tick) {
        var bot = handle.player();
        if (!AiBlockAccess.interact(bot, block)) return Result.failure("FURNACE_PROTECTED");
        if (!(block.getState(false) instanceof Furnace furnace)) return Result.failure("NOT_A_FURNACE");
        var inv = furnace.getInventory();
        var storage = bot.getInventory();
        Location at = block.getLocation().add(.5, .5, .5);
        AiWorldActions.lookAt(handle, at);
        if (resume(input, count, at, tick) == null || !batch.at.equals(at)) {
            if (!available(furnace)) return Result.failure("FURNACE_BUSY|" + AiWorldActions.describeFurnace(furnace));
            var recipe = AiCookingRecipes.lookup(input, block.getType());
            if (recipe == null) return Result.failure("NO_SMELTING_RECIPE");
            ItemStack output = recipe.getResult().clone();
            if (count < 1 || count > input.getMaxStackSize() || count > output.getMaxStackSize() / output.getAmount())
                return Result.failure("INVALID_BATCH_SIZE");
            Material fuel = requestedFuel == null ? chooseFuel(storage, input, count) : requestedFuel;
            if (fuel != null && !fuel.isFuel()) return Result.failure("INVALID_FUEL");
            if (furnace.getBurnTime() <= 0 && (fuel == null || availableCount(storage, fuel) <= (fuel == input ? count : 0)))
                return Result.failure("MISSING_SMELT_FUEL");
            ItemStack loaded = take(storage, input, count);
            if (loaded == null) return Result.failure("MISSING_SMELT_INPUT");
            collected = 0;
            inv.setSmelting(loaded);
            batch = new Batch(at, block.getType(), input, count, output, fuel,
                    tick + timeout(count, recipe.getCookingTime()) + 6000);
        }
        ItemStack raw = inv.getSmelting(), result = inv.getResult(), fuel = inv.getFuel();
        int remaining = empty(raw) ? 0 : raw.getAmount();
        int produced = empty(result) ? 0 : result.getAmount();
        if (block.getType() != batch.station
                || (!empty(raw) && (raw.getType() != input || !AiItemPolicy.ordinary(raw)))
                || (!empty(result) && !batch.output.isSimilar(result))
                || (!empty(fuel) && (fuel.getType() != batch.fuel || !AiItemPolicy.ordinary(fuel)))
                || produced + collected != (count - remaining) * batch.output.getAmount()) {
            batch = null;
            return Result.failure("FURNACE_CONTENT_CHANGED|" + AiWorldActions.describeFurnace(furnace));
        }
        if (remaining == 0) {
            String outputName = result.getType().name();
            int left = storage.addItem(result.clone()).values().stream().mapToInt(ItemStack::getAmount).sum();
            if (left > 0) {
                result.setAmount(left);
                inv.setResult(result);
            } else inv.setResult(null);
            if (left == 0) batch = null;
            else collected += produced - left;
            handle.swingMainHand();
            return Result.collection(produced, produced - left, outputName);
        }
        if (empty(fuel) && furnace.getBurnTime() <= 0) {
            Material next = batch.fuel != null ? batch.fuel : chooseFuel(storage, input, 0);
            ItemStack unit = next == null ? null : take(storage, next, 1);
            if (unit == null) return Result.failure("MISSING_SMELT_FUEL");
            inv.setFuel(unit);
            if (next != batch.fuel) batch = new Batch(at, batch.station, input, count, batch.output, next, batch.expires);
        }
        return new Result(Status.RUNNING, "SMELTING_IN_PROGRESS", 0);
    }

    private static Material chooseFuel(PlayerInventory storage, Material input, int reserved) {
        for (Material type : new Material[]{Material.COAL, Material.CHARCOAL}) {
            if (availableCount(storage, type) > (input == type ? reserved : 0)) return type;
        }
        for (var item : storage.getStorageContents()) {
            if (!AiItemPolicy.ordinary(item)) continue;
            Material type = item.getType();
            if ((Tag.PLANKS.isTagged(type) || Tag.LOGS.isTagged(type)) && type.isFuel()
                    && (input != type || availableCount(storage, type) > reserved)) return type;
        }
        return null;
    }

    private static int availableCount(PlayerInventory storage, Material type) {
        int count = 0;
        for (var item : storage.getStorageContents())
            if (AiItemPolicy.ordinary(item) && item.getType() == type) count += item.getAmount();
        return count;
    }

    // Stage the entire deduction before updating the inventory. Never merge different metadata.
    static ItemStack take(PlayerInventory storage, Material type, int count) {
        var slots = storage.getStorageContents();
        ItemStack combined = null;
        int remaining = count;
        for (int i = 0; i < slots.length && remaining > 0; i++) {
            var item = slots[i];
            if (!AiItemPolicy.ordinary(item) || item.getType() != type) continue;
            if (combined == null) combined = item.clone();
            if (!combined.isSimilar(item) || count > combined.getMaxStackSize()) continue;
            int used = Math.min(remaining, item.getAmount());
            remaining -= used;
            if (used == item.getAmount()) slots[i] = null;
            else {
                slots[i] = item.clone();
                slots[i].setAmount(item.getAmount() - used);
            }
        }
        if (remaining != 0 || combined == null) return null;
        combined.setAmount(count);
        storage.setStorageContents(slots);
        return combined;
    }
}
