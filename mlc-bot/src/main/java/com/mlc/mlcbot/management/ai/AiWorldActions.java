package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.aiplayer.api.VirtualPlayerAdapter;
import com.mlc.mlcbot.navigation.BotNavigator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Furnace;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Item;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Shared Bukkit-safe world interaction primitives for Mindcraft-inspired skills:
 * door opening, soft-block/leaf clearing, best-gear equipping, smelting, containers, beds, and item gifting.
 */
final class AiWorldActions {

    private static final Set<Material> SOFT_OBSTRUCTIONS = Set.of(
            Material.VINE,
            Material.GLOW_LICHEN,
            Material.WEEPING_VINES,
            Material.WEEPING_VINES_PLANT,
            Material.TWISTING_VINES,
            Material.TWISTING_VINES_PLANT,
            Material.CAVE_VINES,
            Material.CAVE_VINES_PLANT,
            Material.BAMBOO,
            Material.BAMBOO_SAPLING,
            Material.SUGAR_CANE,
            Material.COBWEB,
            Material.SNOW,
            Material.TALL_GRASS,
            Material.LARGE_FERN,
            Material.DEAD_BUSH,
            Material.AZALEA,
            Material.FLOWERING_AZALEA,
            Material.MOSS_CARPET);

    private AiWorldActions() {}

    static boolean openDoorAlongPath(VirtualPlayerAdapter handle) {
        Player bot = handle.player();
        Location base = bot.getLocation();
        Vector dir = base.getDirection().setY(0);
        if (dir.lengthSquared() < 1e-4) dir = new Vector(1, 0, 0);
        dir.normalize();
        Block feet = base.getBlock();
        List<Block> candidates = List.of(
                feet,
                feet.getRelative(0, 1, 0),
                base.clone().add(dir.clone().multiply(1.0)).getBlock(),
                base.clone().add(dir.clone().multiply(1.0)).add(0, 1, 0).getBlock(),
                base.clone().add(dir.clone().multiply(1.5)).getBlock());
        for (Block block : candidates) {
            if (!BotNavigator.isOpenableDoorOrGate(block)) continue;
            if (!(block.getBlockData() instanceof Openable openable) || openable.isOpen()) continue;
            PlayerInteractEvent interact = new PlayerInteractEvent(
                    bot, Action.RIGHT_CLICK_BLOCK, bot.getInventory().getItemInMainHand(), block, BlockFace.NORTH, EquipmentSlot.OFF_HAND);
            Bukkit.getPluginManager().callEvent(interact);
            if (interact.useInteractedBlock() == Event.Result.DENY) continue;
            openable.setOpen(true);
            block.setBlockData(openable, true);
            handle.swingMainHand();
            return true;
        }
        return false;
    }

    static boolean clearBlockingSoftBlock(VirtualPlayerAdapter handle, Location toward, Map<String, Long> denied, long tick) {
        Player bot = handle.player();
        Location base = bot.getLocation();
        Vector dir = toward != null && toward.getWorld() == bot.getWorld()
                ? toward.toVector().subtract(base.toVector()).setY(0)
                : base.getDirection().setY(0);
        if (dir.lengthSquared() < 1e-4) dir = new Vector(1, 0, 0);
        dir.normalize();

        List<Block> candidates = new ArrayList<>();
        candidates.add(base.getBlock().getRelative(0, 1, 0));
        candidates.add(base.getBlock());
        Location front1 = base.clone().add(dir.clone().multiply(1.1));
        candidates.add(front1.getBlock().getRelative(0, 1, 0));
        candidates.add(front1.getBlock());
        if (toward != null && toward.getWorld() == bot.getWorld() && base.distanceSquared(toward) <= 20.0) {
            Block targetBlock = toward.getBlock();
            candidates.add(targetBlock.getRelative(0, 1, 0));
            candidates.add(targetBlock.getRelative(1, 0, 0));
            candidates.add(targetBlock.getRelative(-1, 0, 0));
            candidates.add(targetBlock.getRelative(0, 0, 1));
            candidates.add(targetBlock.getRelative(0, 0, -1));
        }
        for (Block block : candidates) {
            if (!isSoftClearable(block)) continue;
            String key = AiBody.resourceKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
            if (denied.getOrDefault(key, 0L) > tick) continue;
            if (bot.getEyeLocation().distanceSquared(block.getLocation().add(0.5, 0.5, 0.5)) > 20.25) continue;
            lookAt(handle, block.getLocation().add(0.5, 0.5, 0.5));
            handle.swingMainHand();
            Material before = block.getType();
            if (bot.breakBlock(block) && block.getType() != before) return true;
            denied.entrySet().removeIf(entry -> entry.getValue() <= tick);
            if (denied.size() >= 128 && !denied.containsKey(key)) denied.remove(denied.keySet().iterator().next());
            denied.put(key, tick + 6000);
        }
        return false;
    }

    static boolean isSoftClearable(Block block) {
        if (block == null) return false;
        Material type = block.getType();
        if (type.isAir()) return false;
        return Tag.LEAVES.isTagged(type) || SOFT_OBSTRUCTIONS.contains(type);
    }

    static Location findPlaceableAdjacentCell(Player bot) {
        Location center = bot.getLocation();
        World world = center.getWorld();
        if (world == null) return null;
        BoundingBox botBox = bot.getBoundingBox().clone().expand(0.05);
        int ox = center.getBlockX(), oy = center.getBlockY(), oz = center.getBlockZ();
        for (int r = 1; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int dy = 0; dy <= 1; dy++) {
                        int x = ox + dx, y = oy + dy, z = oz + dz;
                        if (y <= world.getMinHeight() || y >= world.getMaxHeight() - 1) continue;
                        if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                        Block target = world.getBlockAt(x, y, z);
                        Block floor = world.getBlockAt(x, y - 1, z);
                        if (!target.getType().isAir() && !target.isReplaceable()) continue;
                        if (!floor.getType().isSolid() || floor.isReplaceable()) continue;
                        if (botBox.overlaps(BoundingBox.of(target))) continue;
                        return target.getLocation();
                    }
                }
            }
        }
        return null;
    }

    /** Applies a small set of vanilla-like interactions after protection listeners approve. */
    static String interactSwitch(org.bukkit.plugin.java.JavaPlugin plugin, Player bot, Block block) {
        Material type = block.getType();
        var data = block.getBlockData();
        boolean door = (data instanceof org.bukkit.block.data.type.Door || data instanceof org.bukkit.block.data.type.Gate)
                && type != Material.IRON_DOOR;
        boolean button = org.bukkit.Tag.BUTTONS.isTagged(type);
        boolean lever = type == Material.LEVER;
        if (!door && !button && !lever) return "INTERACTION_UNSUPPORTED";
        PlayerInteractEvent event = new PlayerInteractEvent(bot, Action.RIGHT_CLICK_BLOCK,
                bot.getInventory().getItemInMainHand(), block, BlockFace.UP, EquipmentSlot.OFF_HAND);
        Bukkit.getPluginManager().callEvent(event);
        if (event.useInteractedBlock() == Event.Result.DENY) return "INTERACTION_PROTECTED";
        if (block.getType() != type) return "INTERACTION_TARGET_CHANGED";
        data = block.getBlockData();
        if (door && data instanceof org.bukkit.block.data.Openable openable) {
            openable.setOpen(!openable.isOpen());
            block.setBlockData(openable, true);
        } else if (data instanceof org.bukkit.block.data.Powerable powered) {
            if (button && powered.isPowered()) return null;
            int oldPower = powered.isPowered() ? 15 : 0;
            int requested = button || !powered.isPowered() ? 15 : 0;
            var redstone = new org.bukkit.event.block.BlockRedstoneEvent(block, oldPower, requested);
            Bukkit.getPluginManager().callEvent(redstone);
            powered.setPowered(redstone.getNewCurrent() > 0);
            block.setBlockData(powered, true);
            if (button && powered.isPowered()) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (block.getType() != type || !(block.getBlockData() instanceof org.bukkit.block.data.Powerable current) || !current.isPowered()) return;
                    var off = new org.bukkit.event.block.BlockRedstoneEvent(block, 15, 0);
                    Bukkit.getPluginManager().callEvent(off);
                    if (off.getNewCurrent() <= 0) { current.setPowered(false); block.setBlockData(current, true); }
                }, type.name().contains("STONE") || type == Material.POLISHED_BLACKSTONE_BUTTON ? 20L : 30L);
            }
        } else return "INTERACTION_TARGET_CHANGED";
        bot.swingMainHand();
        return null;
    }

    static String placeBlockFromInventory(VirtualPlayerAdapter handle, Material blockType, Location at) {
        if (at == null || at.getWorld() == null) return "PLACE_NO_SPOT";
        Player bot = handle.player();
        PlayerInventory inv = bot.getInventory();
        int slot = findInventorySlot(inv, blockType);
        if (slot < 0) return "MISSING_" + blockType.name();
        Block block = at.getBlock();
        if (!block.getType().isAir() && !block.isReplaceable()) return "PLACE_BLOCKED";
        if (bot.getBoundingBox().overlaps(BoundingBox.of(block))) return "PLACE_OCCUPIED";

        ItemStack source = inv.getItem(slot);
        if (source == null || source.getAmount() <= 0) return "MISSING_" + blockType.name();
        ItemStack inHand = source.clone();
        inHand.setAmount(1);

        Block below = block.getRelative(BlockFace.DOWN);
        if (!below.getType().isSolid()) {
            for (BlockFace face : List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST)) {
                Block adjacent = block.getRelative(face);
                if (adjacent.getType().isSolid()) { below = adjacent; break; }
            }
        }
        if (!below.getType().isSolid()) return "PLACE_NO_SUPPORT";
        BlockState previousState = block.getState();
        Block otherBed = null;
        BlockState otherBedPrevious = null;
        if (Tag.BEDS.isTagged(blockType)) {
            BlockFace facing = BlockFace.NORTH;
            otherBed = block.getRelative(facing);
            if ((!otherBed.getType().isAir() && !otherBed.isReplaceable())
                    || !otherBed.getRelative(BlockFace.DOWN).getType().isSolid()
                    || bot.getWorld().getNearbyEntities(BoundingBox.of(otherBed)).stream().anyMatch(Entity::isValid)) return "PLACE_BLOCKED";
            otherBedPrevious = otherBed.getState();
            org.bukkit.block.data.type.Bed foot = (org.bukkit.block.data.type.Bed) Bukkit.createBlockData(blockType);
            foot.setFacing(facing);
            foot.setPart(org.bukkit.block.data.type.Bed.Part.FOOT);
            org.bukkit.block.data.type.Bed head = (org.bukkit.block.data.type.Bed) foot.clone();
            head.setPart(org.bukkit.block.data.type.Bed.Part.HEAD);
            block.setBlockData(foot, false);
            otherBed.setBlockData(head, false);
        } else block.setType(blockType, false);
        BlockPlaceEvent event = otherBedPrevious == null
                ? new BlockPlaceEvent(block, previousState, below, inHand, bot, true, EquipmentSlot.HAND)
                : new org.bukkit.event.block.BlockMultiPlaceEvent(List.of(previousState, otherBedPrevious), below, inHand, bot, true, EquipmentSlot.HAND);
        Bukkit.getPluginManager().callEvent(event);
        ItemStack current = inv.getItem(slot);
        boolean changed = !AiItemPolicy.ordinary(current) || !inHand.isSimilar(current);
        if (event.isCancelled() || !event.canBuild() || changed) {
            previousState.update(true, false);
            if (otherBedPrevious != null) otherBedPrevious.update(true, false);
            return changed ? "PLACE_MATERIAL_CHANGED" : "PLACE_PROTECTED";
        }
        if (block.getType() != blockType) return "PLACE_CHANGED";
        if (otherBed == null) block.setBlockData(block.getBlockData(), true);
        consumeOneFromSlot(inv, slot);
        lookAt(handle, block.getLocation().add(0.5, 0.5, 0.5));
        handle.swingMainHand();
        return "PLACED_" + blockType.name();
    }

    static Location findSidestepSpot(Player bot, Location blockingBlock) {
        if (blockingBlock == null || bot.getWorld() == null) return null;
        World world = bot.getWorld();
        int bx = blockingBlock.getBlockX(), by = blockingBlock.getBlockY(), bz = blockingBlock.getBlockZ();
        int[][] dirs = { {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1} };
        for (int[] d : dirs) {
            int nx = bx + d[0], nz = bz + d[1];
            Location candidate = new Location(world, nx + 0.5, bot.getLocation().getY(), nz + 0.5);
            if (BotNavigator.canStand(candidate)) return candidate;
            Location lower = new Location(world, nx + 0.5, by, nz + 0.5);
            if (BotNavigator.canStand(lower)) return lower;
        }
        return null;
    }

    static String equipBestGear(Player bot) {
        PlayerInventory inv = bot.getInventory();
        boolean changed = false;
        changed |= equipArmorSlot(inv, EquipmentSlot.HEAD);
        changed |= equipArmorSlot(inv, EquipmentSlot.CHEST);
        changed |= equipArmorSlot(inv, EquipmentSlot.LEGS);
        changed |= equipArmorSlot(inv, EquipmentSlot.FEET);
        changed |= equipBestOffhand(inv);
        changed |= selectBestWeaponSlot(inv);
        return changed ? "EQUIPPED_BEST_GEAR" : "GEAR_ALREADY_OPTIMAL";
    }

    private static boolean equipArmorSlot(PlayerInventory inv, EquipmentSlot slot) {
        ItemStack current = inv.getItem(slot);
        int currentScore = armorScore(current, slot);
        int bestIdx = -1;
        int bestScore = currentScore;
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            int score = armorScore(contents[i], slot);
            if (score > bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        if (bestIdx < 0) return false;
        ItemStack chosen = contents[bestIdx].clone();
        inv.setItem(bestIdx, current == null || current.getType().isAir() ? null : current.clone());
        inv.setItem(slot, chosen);
        return true;
    }

    private static boolean equipBestOffhand(PlayerInventory inv) {
        ItemStack off = inv.getItemInOffHand();
        int currentScore = offhandScore(off);
        int bestIdx = -1;
        int bestScore = currentScore;
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            int score = offhandScore(contents[i]);
            if (score > bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        if (bestIdx < 0) return false;
        ItemStack chosen = contents[bestIdx].clone();
        inv.setItem(bestIdx, off == null || off.getType().isAir() ? null : off.clone());
        inv.setItemInOffHand(chosen);
        return true;
    }

    private static boolean selectBestWeaponSlot(PlayerInventory inv) {
        int currentHotbar = inv.getHeldItemSlot();
        int bestSlot = -1;
        int bestScore = weaponScore(inv.getItem(currentHotbar));
        for (int i = 0; i < 36; i++) {
            int score = weaponScore(inv.getItem(i));
            if (score > bestScore) {
                bestScore = score;
                bestSlot = i;
            }
        }
        if (bestSlot < 0) return false;
        if (bestSlot < 9) {
            inv.setHeldItemSlot(bestSlot);
            return true;
        }
        ItemStack oldHotbar0 = inv.getItem(0);
        inv.setItem(0, inv.getItem(bestSlot).clone());
        inv.setItem(bestSlot, oldHotbar0);
        inv.setHeldItemSlot(0);
        return true;
    }

    private static int armorScore(ItemStack item, EquipmentSlot slot) {
        if (item == null || item.getType().isAir()) return 0;
        String name = item.getType().name();
        String expectedSuffix = switch (slot) {
            case HEAD -> "_HELMET";
            case CHEST -> "_CHESTPLATE";
            case LEGS -> "_LEGGINGS";
            case FEET -> "_BOOTS";
            default -> "";
        };
        boolean match = !expectedSuffix.isEmpty() && name.endsWith(expectedSuffix)
                || (slot == EquipmentSlot.HEAD && name.equals("TURTLE_HELMET"))
                || (slot == EquipmentSlot.CHEST && name.equals("ELYTRA"));
        if (!match) return 0;
        return materialTierScore(name);
    }

    private static int offhandScore(ItemStack item) {
        if (item == null || item.getType().isAir()) return 0;
        return switch (item.getType()) {
            case TOTEM_OF_UNDYING -> 100;
            case SHIELD -> 80;
            default -> 0;
        };
    }

    private static int weaponScore(ItemStack item) {
        if (item == null || item.getType().isAir()) return 0;
        String name = item.getType().name();
        if (name.endsWith("_SWORD")) return 100 + materialTierScore(name);
        if (name.equals("TRIDENT")) return 115;
        if (name.equals("MACE")) return 120;
        if (name.endsWith("_AXE")) return 70 + materialTierScore(name);
        return 0;
    }

    private static int materialTierScore(String name) {
        if (name.startsWith("NETHERITE_")) return 60;
        if (name.startsWith("DIAMOND_")) return 50;
        if (name.startsWith("IRON_")) return 40;
        if (name.startsWith("CHAINMAIL_")) return 32;
        if (name.startsWith("COPPER_") || name.startsWith("TURTLE_")) return 28;
        if (name.startsWith("GOLDEN_")) return 20;
        if (name.startsWith("STONE_")) return 25;
        if (name.startsWith("LEATHER_") || name.startsWith("WOODEN_")) return 15;
        return 10;
    }

    static String giveItemsToPlayer(
            VirtualPlayerAdapter handle,
            Player recipient,
            Material itemType,
            int requestedCount) {
        if (recipient == null || !recipient.isOnline() || recipient.getWorld() != handle.player().getWorld()) {
            return "RECIPIENT_UNAVAILABLE";
        }
        Player bot = handle.player();
        PlayerInventory inv = bot.getInventory();
        int remaining = Math.max(1, requestedCount);
        List<ItemStack> toDrop = new ArrayList<>();
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack stack = contents[i];
            if (!AiItemPolicy.ordinary(stack)) continue;
            if (itemType != null && stack.getType() != itemType) continue;
            int take = Math.min(remaining, stack.getAmount());
            ItemStack dropped = stack.clone();
            dropped.setAmount(take);
            toDrop.add(dropped);
            if (take >= stack.getAmount()) {
                inv.setItem(i, null);
            } else {
                stack.setAmount(stack.getAmount() - take);
                inv.setItem(i, stack);
            }
            remaining -= take;
        }
        if (toDrop.isEmpty()) return "NO_MATCHING_ITEM";

        Location eye = bot.getEyeLocation();
        Location targetEye = recipient.getEyeLocation();
        lookAt(handle, targetEye);
        Vector toss = targetEye.toVector().subtract(eye.toVector());
        if (toss.lengthSquared() < 1e-4) toss = bot.getLocation().getDirection();
        toss.normalize().multiply(0.32).add(new Vector(0, 0.12, 0));

        int given = 0;
        for (ItemStack dropStack : toDrop) {
            Item entity = bot.getWorld().dropItem(eye.clone().add(0, -0.25, 0), dropStack);
            entity.setVelocity(toss.clone());
            entity.setPickupDelay(10);
            PlayerDropItemEvent event = new PlayerDropItemEvent(bot, entity);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                entity.remove();
                Map<Integer, ItemStack> leftover = inv.addItem(dropStack);
                for (ItemStack extra : leftover.values()) {
                    bot.getWorld().dropItemNaturally(bot.getLocation(), extra);
                }
                continue;
            }
            given += dropStack.getAmount();
        }
        handle.swingMainHand();
        return given > 0 ? "GAVE_" + given + "_" + (itemType != null ? itemType.name() : toDrop.get(0).getType().name())
                : "GIVE_CANCELLED";
    }

    static String interactContainer(
            VirtualPlayerAdapter handle,
            Block containerBlock,
            boolean deposit,
            Material filterType,
            int requestedCount) {
        if (containerBlock == null) return "NO_CONTAINER_NEARBY";
        Player bot = handle.player();
        if (!deposit && filterType == null) return "MISSING_ITEM_FILTER";
        if (!AiBlockAccess.interact(bot, containerBlock)) return "CONTAINER_PROTECTED";

        BlockState state = containerBlock.getState(false);
        if (!(state instanceof Container container)) return "NOT_A_CONTAINER";

        lookAt(handle, containerBlock.getLocation().add(0.5, 0.5, 0.5));
        handle.swingMainHand();

        Inventory containerInv = container instanceof org.bukkit.block.Chest chest
                ? chest.getBlockInventory() : container.getInventory();
        PlayerInventory botInv = bot.getInventory();
        int limit = requestedCount <= 0 ? 64 * 9 : requestedCount;

        if (deposit) {
            int moved = transferItems(botInv, containerInv, filterType, limit, true);
            return moved > 0 ? "DEPOSITED_" + moved : "NOTHING_TO_DEPOSIT";
        } else {
            int moved = transferItems(containerInv, botInv, filterType, limit, false);
            return moved > 0 ? "WITHDREW_" + moved : "CONTAINER_NO_MATCH";
        }
    }

    private static int transferItems(
            Inventory source,
            Inventory dest,
            Material filterType,
            int limit,
            boolean skipCoreGear) {
        int remaining = limit;
        int moved = 0;
        int slots = source instanceof PlayerInventory ? 36 : source.getSize();
        for (int i = 0; i < slots && remaining > 0; i++) {
            ItemStack stack = source.getItem(i);
            if (!AiItemPolicy.ordinary(stack)) continue;
            if (filterType != null && stack.getType() != filterType) continue;
            if (filterType == null && skipCoreGear && isCoreSurvivalItem(stack.getType())) continue;

            int want = Math.min(remaining, stack.getAmount());
            ItemStack moving = stack.clone();
            moving.setAmount(want);
            Map<Integer, ItemStack> overflow = dest.addItem(moving);
            int notMoved = overflow.values().stream().mapToInt(ItemStack::getAmount).sum();
            int actualMoved = want - notMoved;
            if (actualMoved <= 0) continue;

            if (actualMoved >= stack.getAmount()) {
                source.setItem(i, null);
            } else {
                stack.setAmount(stack.getAmount() - actualMoved);
                source.setItem(i, stack);
            }
            moved += actualMoved;
            remaining -= actualMoved;
        }
        return moved;
    }

    private static boolean isCoreSurvivalItem(Material type) {
        String name = type.name();
        return name.endsWith("_SWORD") || name.endsWith("_PICKAXE") || name.endsWith("_AXE")
                || name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS")
                || type == Material.SHIELD || type == Material.TOTEM_OF_UNDYING || type.isEdible();
    }

    /** Checks access before exposing the observed furnace slots to the model. */
    static String inspectFurnace(Player bot, Block block) {
        if (block == null || !(block.getState(false) instanceof Furnace)) return "NOT_A_FURNACE";
        if (!AiBlockAccess.interact(bot, block)) return "FURNACE_PROTECTED";
        if (!(block.getState(false) instanceof Furnace current)) return "NOT_A_FURNACE";
        return "FURNACE_INSPECTION|" + describeFurnace(current);
    }
    static String describeFurnace(Furnace furnace) {
        FurnaceInventory inventory = furnace.getInventory();
        com.google.gson.JsonObject observation = new com.google.gson.JsonObject();
        observation.addProperty("input", describeFurnaceSlot(inventory.getSmelting()));
        observation.addProperty("fuel", describeFurnaceSlot(inventory.getFuel()));
        observation.addProperty("output", describeFurnaceSlot(inventory.getResult()));
        observation.addProperty("burning", furnace.getBurnTime() > 0);
        observation.addProperty("remaining_burn_ticks", Math.max(0, furnace.getBurnTime()));
        observation.addProperty("note", "仅反映观察时的熔炉内容，不能推断物品是谁的或是否有玩家正在查看。");
        return observation.toString();
    }
    private static String describeFurnaceSlot(ItemStack item) {
        return item == null || item.getType().isAir() ? "EMPTY" : item.getType().name() + " x" + item.getAmount();
    }

    static String sleepInBed(VirtualPlayerAdapter handle, Block bedBlock) {
        if (bedBlock == null) return "NO_BED_NEARBY";
        Player bot = handle.player();
        if (!Tag.BEDS.isTagged(bedBlock.getType()) || !AiBlockAccess.interact(bot, bedBlock)) return "BED_PROTECTED";

        lookAt(handle, bedBlock.getLocation().add(0.5, 0.5, 0.5));
        bot.setRespawnLocation(bedBlock.getLocation(), false);
        World world = bot.getWorld();
        long time = world.getTime();
        boolean canSleepNow = (time >= 12541 && time <= 23458) || world.isThundering();
        if (!canSleepNow) return "RESPAWN_SET_NOT_NIGHT";

        boolean slept = bot.sleep(bedBlock.getLocation(), false);
        return slept ? "SLEEPING_IN_BED" : "CANNOT_SLEEP_MONSTERS_OR_BLOCKED";
    }

    static Material findBedInInventory(PlayerInventory inv) {
        for (ItemStack item : inv.getStorageContents()) {
            if (AiItemPolicy.ordinary(item) && Tag.BEDS.isTagged(item.getType())) return item.getType();
        }
        return null;
    }

    static int findInventorySlot(PlayerInventory inv, Material type) {
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (AiItemPolicy.ordinary(item) && item.getType() == type) return i;
        }
        return -1;
    }

    static void consumeOneFromSlot(PlayerInventory inv, int slot) {
        ItemStack stack = inv.getItem(slot);
        if (stack == null) return;
        if (stack.getAmount() <= 1) inv.setItem(slot, null);
        else {
            stack.setAmount(stack.getAmount() - 1);
            inv.setItem(slot, stack);
        }
    }

    static void lookAt(VirtualPlayerAdapter handle, Location target) {
        Vector delta = target.toVector().subtract(handle.eyeLocation().toVector());
        if (delta.lengthSquared() < 1e-6) return;
        Location tmp = handle.eyeLocation().clone().setDirection(delta);
        handle.look(tmp.getYaw(), tmp.getPitch());
    }
}
