package com.mlc.mlcbot.management.ai;

import com.mlc.mlcbot.navigation.BotNavigator;
import com.mlc.mlcbot.aiplayer.api.VirtualPlayerAdapter;
import java.util.UUID;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockCanBuildEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.Event;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.bukkit.util.BoundingBox;

/** Tick-level execution. All targets must come from a current visible snapshot. */
final class AiBody {
    enum Task { IDLE, MOVE, DESCEND, TUNNEL, CHOP_WOOD, MINE_STONE, BUILD_SHELTER, PLACE_TABLE, CRAFT, FIGHT, FLEE, SHIELD, EAT, SURFACE, SMELT, CONTAINER, SLEEP, GIVE_ITEM, COLLECT_DROP }
    private final VirtualPlayerAdapter handle;
    private final AiBotEntities combat;
    private final BotNavigator navigator = new BotNavigator(true, true, true);
    private final BotNavigator breathingNavigator = new BotNavigator(true, false, false);
    private final com.mlc.mlcbot.navigation.NavigationController movement;
    private Task task = Task.IDLE;
    private AiMinePlan tunnel;
    private AiPillarDescent descent;
    private int descentLimit = 32;
    private long nextPillarCheck;
    private UUID taskId;
    private UUID taskRequester;
    enum TaskStatus { RUNNING, SUCCEEDED, PARTIAL, FAILED, INTERRUPTED, CANCELLED }
    record TaskResult(UUID id, String task, UUID requester, String target, String resourceKey, String resourceType,
                      TaskStatus status, String outcome, String detail, int completedCount) {
        boolean retryable() {
            return status == TaskStatus.FAILED && switch (outcome) {
                case "PATH_BLOCKED", "TARGET_CHANGED", "TARGET_LOST", "NO_TABLE_PLACEMENT", "FURNACE_BUSY" -> true;
                default -> false;
            };
        }
    }
    private final Deque<TaskResult> taskResults = new ArrayDeque<>();
    private boolean advancing;
    private Location destination;
    private UUID target, moveTarget;
    private long started, lastAttack, lastProgress, lastTargetSeen, taskTimeLimit = 900;
    private Location previous;
    private int blockX, blockY, blockZ;
    private String expectedBlock;
    private Location gaze;
    private final Deque<Location> building = new ArrayDeque<>();
    private final Map<Location, BlockData> shelterPlaced = new HashMap<>();
    private Location shelterOrigin;
    private long lastPlacement;
    private String craftTarget;
    private Location craftTable, lastPlacedTable;
    private float breakProgress;
    private boolean selectedTool, hunting, eatingStarted, pvpActive, emergency, collectingDrop, lastSteerZero;
    private int foodSlot, foodLevelBefore, savedHeldSlot = -1, stagnantZeroMoveTicks;
    private ItemStack foodBefore;
    private String gesture;
    private long gestureStarted, currentTick, typingUntil, collectStarted, softClearUntil;
    private UUID typingFocus;
    private Material smeltInput, smeltFuel, containerFilter, giveItemType, placePendingBlock;
    private final AiSmelting smelting = new AiSmelting();
    private AiSmelting.Result smeltResult;
    private org.bukkit.inventory.Inventory expectedContainer;
    private boolean gatherBreakCancelled;
    private boolean navigationBreakCancelled;
    private int navigationActionFailures;
    private String navigationFailure;
    private Block navigationDigBlock;
    private Material navigationDigType;
    private float navigationDigProgress;
    private BotNavigator.Cell navigationActionTarget;
    private long navigationActionStarted;
    private boolean navigationSprinting;
    private BotNavigator.Cell parkourOrigin, parkourTarget;
    private Location parkourRunup;
    private boolean parkourRunning;
    private long parkourStarted;
    private final Map<String, Long> stuckLogTimes = new java.util.LinkedHashMap<>();
    private BotNavigator.RouteSearch gatherSearch;
    private BotNavigator.RouteSearch breathingSearch;
    private long nextBreathingSearch;
    private final java.util.Set<Location> rejectedBreathingBlocks = new java.util.HashSet<>();
    private Block breathingDigBlock;
    private float breathingDigProgress;
    private BotNavigator.Cell gatherStand;
    private final java.util.Set<BotNavigator.Cell> failedGatherStands = new java.util.HashSet<>();
    private int gatherStandRetries;
    private final Map<String, Long> blockedSoftBlocks = new java.util.LinkedHashMap<>();
    private int smeltCount, containerCount, giveCount, shelterStepWaitTicks;
    private boolean containerDeposit, bedPlacedOrChecked, placePendingStarted;
    AiBody(VirtualPlayerAdapter handle, AiBotEntities combat) {
        this.handle = handle; this.combat = combat; this.movement = new AiNavigationController(handle);
    }
    String task() { return task.name(); }
    String taskDescription() {
        if (taskId == null) return task.name();
        if (descent != null) return descent.description() + " id=" + taskId;
        return task.name() + " id=" + taskId + (tunnel == null ? "" : " " + tunnel.description());
    }
    boolean idle() { return task == Task.IDLE && currentTick >= typingUntil; }
    boolean inCombat() { return task == Task.FIGHT || task == Task.FLEE || task == Task.SHIELD; }
    boolean fighting(UUID entityId) { return task == Task.FIGHT && entityId != null && entityId.equals(target); }
    boolean surfacing() { return task == Task.SURFACE; }
    boolean emergency() { return emergency; }
    void stop() { stop(TaskStatus.INTERRUPTED); }
    void cancel() { stop(TaskStatus.CANCELLED); }
    private void stop(TaskStatus outcome) {
        if (!advancing && taskId != null) enqueueResult(currentResult(outcome, outcome.name()));
        if (pvpActive) { pvpActive = false; combat.stopCombat(handle.uniqueId()); }
        hunting = false; emergency = false; gaze = null;
        if ((task == Task.SHIELD || task == Task.EAT) && handle.player().hasActiveItem()) handle.player().clearActiveItem();
        if (savedHeldSlot >= 0 && savedHeldSlot < 9 && task != Task.FIGHT) {
            handle.player().getInventory().setHeldItemSlot(savedHeldSlot);
        }
        savedHeldSlot = -1;
        collectingDrop = false;
        tunnel = null;
        descent = null; nextPillarCheck = 0;
        gatherSearch = null; gatherStand = null; failedGatherStands.clear(); gatherStandRetries = 0;
        breathingSearch = null; nextBreathingSearch = 0;
        rejectedBreathingBlocks.clear(); breathingDigBlock = null; breathingDigProgress = 0;
        navigationDigBlock = null; navigationDigType = null; navigationDigProgress = 0;
        navigationActionTarget = null; navigationActionStarted = 0; navigationSprinting = false;
        parkourOrigin = null; parkourTarget = null; parkourRunup = null; parkourRunning = false; parkourStarted = 0;
        navigationActionFailures = 0; navigationFailure = null; navigationBreakCancelled = false;
        lastSteerZero = false;
        stagnantZeroMoveTicks = 0;
        expectedContainer = null;
        smeltInput = null; smeltFuel = null; containerFilter = null; giveItemType = null; placePendingBlock = null;
        smeltCount = 0; containerCount = 0; giveCount = 0; shelterStepWaitTicks = 0; softClearUntil = 0;
        containerDeposit = false; bedPlacedOrChecked = false; placePendingStarted = false;
        movement.setSprinting(false); movement.setSneaking(false); building.clear(); task = Task.IDLE; taskId = null; taskRequester = null;
        destination = null; target = null; moveTarget = null; navigator.stop(); breathingNavigator.stop(); movement.steer(new Vector(), false);
    }
    private void begin(Task next) { task = next; taskId = UUID.randomUUID(); }
    UUID taskId() { return taskId; }
    void taskRequester(UUID requester) { taskRequester = requester; }
    void move(Location at, long tick) { move(at, tick, false); }
    void move(Location at, long tick, boolean sprint) {
        stop(); begin(Task.MOVE); destination = at.clone(); started = lastProgress = tick; previous = handle.player().getLocation();
        taskTimeLimit = Math.min(2400, 900 + (long) (previous.distance(at) * 12));
        movement.setSprinting(sprint && handle.player().getFoodLevel() > 6);
    }
    void follow(LivingEntity entity, long tick, boolean sprint) {
        move(entity.getLocation(), tick, sprint); moveTarget = entity.getUniqueId(); lastTargetSeen = tick;
        taskTimeLimit = 2400;
    }
    void observeBreak(org.bukkit.event.block.BlockBreakEvent event) {
        Block block = event.getBlock();
        if (navigationDigBlock != null && navigationDigBlock.equals(block) && event.isCancelled()) navigationBreakCancelled = true;
        if ((task == Task.CHOP_WOOD || task == Task.MINE_STONE) && block.getX() == blockX
                && block.getY() == blockY && block.getZ() == blockZ && event.isCancelled()) gatherBreakCancelled = true;
    }
    void descentLimit(int limit) { descentLimit = Math.clamp(limit, 0, 64); }

    int pillarDepth() {
        if (descentLimit == 0 || !movement.isOnGround()) return 0;
        if (descent != null) return descent.remaining();
        var plan = AiPillarDescent.plan(handle.player(), descentLimit);
        return plan == null ? 0 : plan.remaining();
    }

    void descend(long tick) {
        stop();
        begin(Task.DESCEND);
        started = lastProgress = tick;
        taskTimeLimit = 2400;
    }

    private boolean wantsDescent(Player bot) {
        double y = bot.getY();
        return switch (task) {
            case DESCEND, TUNNEL -> true;
            case MOVE, SMELT, CONTAINER, SLEEP, GIVE_ITEM -> destination != null
                    && bot.getWorld().equals(destination.getWorld()) && y - destination.getY() > 3;
            case MINE_STONE, CHOP_WOOD -> !collectingDrop && y - blockY > 3;
            default -> false;
        };
    }

    private void resetRouteAfterDescent(Player bot, long tick) {
        navigator.stop();
        gatherSearch = null;
        gatherStand = null;
        if (task == Task.CHOP_WOOD || task == Task.MINE_STONE) {
            destination = null;
            selectedTool = false;
            breakProgress = 0;
        }
        if (tunnel != null) tunnel.resume();
        lastProgress = tick;
        previous = bot.getLocation();
        stagnantZeroMoveTicks = 0;
        lastSteerZero = false;
    }

    void tunnel(AiMinePlan plan, long tick) {
        stop();
        begin(Task.TUNNEL);
        tunnel = plan;
        tunnel.resume();
        started = lastProgress = tick;
        savedHeldSlot = handle.player().getInventory().getHeldItemSlot();
        taskTimeLimit = plan.timeoutTicks();
    }

    void gather(AiPerception.BlockSeen block, boolean wood, long tick) {
        Player bot = handle.player(); stop();
        begin(wood ? Task.CHOP_WOOD : Task.MINE_STONE);
        taskTimeLimit = 900;
        breakProgress = 0; selectedTool = false; collectingDrop = false;
        lastSteerZero = false; stagnantZeroMoveTicks = 0;
        savedHeldSlot = bot.getInventory().getHeldItemSlot();
        blockX = block.x(); blockY = block.y(); blockZ = block.z(); expectedBlock = block.material();
        Block targetBlock = bot.getWorld().getBlockAt(blockX, blockY, blockZ);
        Location center = targetBlock.getLocation().add(.5, .5, .5);
        destination = bot.getEyeLocation().distanceSquared(center) <= 16
                && AiPerception.visibleBlockAnyFace(bot.getEyeLocation(), targetBlock) ? bot.getLocation() : null;
        started = lastProgress = tick; previous = bot.getLocation();
    }
    private java.util.Set<BotNavigator.Cell> findGatherStandPositions(Player bot, int bx, int by, int bz) {
        var world = bot.getWorld();
        Block targetBlock = world.getBlockAt(bx, by, bz);
        Location origin = bot.getLocation();
        List<BotNavigator.Cell> candidates = new ArrayList<>();
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = -4; dy <= 2; dy++) {
            if (dx == 0 && dz == 0 && (dy == 0 || dy == 1)) continue;
            int x = bx + dx, y = by + dy, z = bz + dz;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            var cell = new BotNavigator.Cell(x, y, z);
            if (failedGatherStands.contains(cell)) continue;
            Location candidate = new Location(world, x + .5, y, z + .5);
            if (!BotNavigator.canStand(candidate)) continue;
            Location eye = candidate.clone().add(0, 1.62, 0);
            if (eye.distanceSquared(targetBlock.getLocation().add(.5, .5, .5)) > 16) continue;
            if (!AiPerception.visibleBlockAnyFace(eye, targetBlock)) continue;
            candidates.add(cell);
        }
        candidates.sort(java.util.Comparator.comparingDouble(cell -> {
            double dx = cell.x() + .5 - origin.getX(), dy = cell.y() - origin.getY(), dz = cell.z() + .5 - origin.getZ();
            return dx * dx + dy * dy + dz * dz;
        }));
        return new java.util.LinkedHashSet<>(candidates.subList(0, Math.min(64, candidates.size())));
    }
    boolean fight(UUID id, boolean flee, long tick) {
        if (task == (flee ? Task.FLEE : Task.FIGHT) && id.equals(target)) return true;
        stop(); begin(flee ? Task.FLEE : Task.FIGHT); target = id; started = lastProgress = lastTargetSeen = tick;
        emergency = flee;
        previous = handle.player().getLocation(); taskTimeLimit = 900;
        if (!flee) {
            try { pvpActive = combat.startCombat(handle.uniqueId(), id); }
            catch (RuntimeException | LinkageError failure) { stop(); throw failure; }
            if (!pvpActive && Bukkit.getEntity(id) instanceof Player) { stop(); return false; }
            if (!pvpActive) equipWeapon(handle.player());
        }
        return true;
    }
    void hunt(UUID id, long tick) { fight(id, false, tick); hunting = true; }
    boolean shield(UUID enemy, long tick) {
        Player bot = handle.player();
        EquipmentSlot hand = bot.getInventory().getItemInOffHand().getType() == Material.SHIELD ? EquipmentSlot.OFF_HAND
                : bot.getInventory().getItemInMainHand().getType() == Material.SHIELD ? EquipmentSlot.HAND : null;
        if (hand == null) return false;
        stop(); begin(Task.SHIELD); target = enemy; started = tick; taskTimeLimit = 900; bot.startUsingItem(hand); return true;
    }
    void craft(String target, Location table, long tick) { stop(); craftTarget = target; craftTable = table == null ? null : table.clone(); begin(Task.CRAFT); started = tick; taskTimeLimit = 900; }
    Location lastPlacedTable() { return lastPlacedTable == null ? null : lastPlacedTable.clone(); }
    void placeCraftingTable(long tick) { stop(); begin(Task.PLACE_TABLE); started = tick; taskTimeLimit = 900; }
    Material pendingInput(Material requested, int count, long tick) {
        var batch = smelting.pending(tick);
        if (batch == null || batch.count() != count) return null;
        return batch.input() == requested || batch.output().getType() == requested ? batch.input() : null;
    }

    boolean resumeSmelting(long tick) {
        var pending = smelting.pending(tick);
        if (pending == null || smelting.resume(pending.input(), pending.count(), handle.player().getLocation(), tick) == null) return false;
        smelt(pending.input(), pending.fuel(), pending.count(), pending.at(), tick);
        return true;
    }

    void smelt(Material input, Material fuel, int count, Location furnaceLoc, long tick) {
        stop();
        begin(Task.SMELT);
        smeltInput = input;
        smeltFuel = fuel;
        smeltCount = Math.max(1, count);
        started = lastProgress = tick;
        previous = handle.player().getLocation();
        destination = smelting.resume(input, smeltCount, previous, tick);
        if (destination == null && furnaceLoc != null) destination = furnaceLoc.clone();
        if (destination == null) {
            Block existing = AiFacilities.forSmelting(previous, 16, input);
            if (existing != null) destination = existing.getLocation().add(.5, .5, .5);
        }
        placePendingStarted = destination != null;
        if (!placePendingStarted) placePendingBlock = Material.FURNACE;
        Material station = destination == null || !destination.isChunkLoaded() ? Material.FURNACE : destination.getBlock().getType();
        var recipe = AiCookingRecipes.lookup(input, station);
        taskTimeLimit = AiSmelting.timeout(smeltCount, recipe == null ? 200 : recipe.getCookingTime());
    }

    long taskTimeLimit() { return taskTimeLimit; }

    void interactContainer(boolean deposit, Material filterType, int count, Location containerLoc, long tick) {
        stop();
        begin(Task.CONTAINER);
        containerDeposit = deposit;
        containerFilter = filterType;
        containerCount = count;
        started = lastProgress = tick;
        previous = handle.player().getLocation();
        taskTimeLimit = 900;
        if (containerLoc != null) {
            destination = containerLoc.clone();
        } else {
            Block existing = AiFacilities.findNearestContainer(handle.player().getLocation(), 16);
            destination = existing != null ? existing.getLocation().add(0.5, 0.5, 0.5) : null;
        }
        expectedContainer = destination == null || !destination.isChunkLoaded() ? null : AiBlockAccess.inventory(destination.getBlock());
    }
    void sleepInBed(Location bedLoc, long tick) {
        stop();
        begin(Task.SLEEP);
        started = lastProgress = tick;
        previous = handle.player().getLocation();
        taskTimeLimit = 900;
        bedPlacedOrChecked = false;
        if (bedLoc != null) {
            destination = bedLoc.clone();
        } else {
            Block existing = AiFacilities.findNearestBed(handle.player().getLocation(), 16);
            if (existing != null) {
                destination = existing.getLocation().add(0.5, 0.5, 0.5);
            } else {
                placePendingBlock = AiWorldActions.findBedInInventory(handle.player().getInventory());
            }
        }
    }
    void giveItem(UUID recipientId, Material itemType, int count, long tick) {
        Player recipient = recipientId == null ? null : Bukkit.getPlayer(recipientId);
        stop();
        begin(Task.GIVE_ITEM);
        target = recipientId;
        giveItemType = itemType;
        giveCount = Math.max(1, count);
        started = lastProgress = lastTargetSeen = tick;
        previous = handle.player().getLocation();
        destination = recipient != null ? recipient.getLocation() : null;
        taskTimeLimit = 900;
    }
    boolean collectNearbyDrop(long tick) {
        Player bot = handle.player();
        Item nearest = null;
        double best = Double.MAX_VALUE;
        for (Entity nearby : bot.getWorld().getNearbyEntities(bot.getLocation(), 8, 4, 8)) {
            if (!(nearby instanceof Item item) || !item.isValid() || item.getPickupDelay() > 20) continue;
            if (!AiInventoryCapacity.hasEmptyStorage(bot)) {
                boolean stackable = false;
                for (ItemStack slot : bot.getInventory().getStorageContents()) {
                    if (slot != null && slot.isSimilar(item.getItemStack()) && slot.getAmount() < slot.getMaxStackSize()) {
                        stackable = true;
                        break;
                    }
                }
                if (!stackable) continue;
            }
            double dist = item.getLocation().distanceSquared(bot.getLocation());
            if (dist < best) { best = dist; nearest = item; }
        }
        if (nearest == null) return false;
        stop();
        begin(Task.COLLECT_DROP);
        target = nearest.getUniqueId();
        destination = nearest.getLocation();
        started = lastProgress = tick;
        previous = bot.getLocation();
        taskTimeLimit = 120;
        return true;
    }
    String equipBestGear() {
        return AiWorldActions.equipBestGear(handle.player());
    }
    Location placeStorage() {
        Player bot = handle.player();
        Location at = AiWorldActions.findPlaceableAdjacentCell(bot);
        if (at == null || !at.isChunkLoaded() || !bot.getWorld().getWorldBorder().isInside(at)
                || !at.getBlock().getType().isAir()) return null;
        for (BlockFace face : List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.WEST, BlockFace.EAST)) {
            Block neighbor = at.getBlock().getRelative(face);
            if (!neighbor.getLocation().isChunkLoaded() || neighbor.getType() == Material.CHEST) return null;
        }
        return placeBuildingBlock(bot, at.getBlock(), Material.CHEST) == null ? at : null;
    }

    boolean plantWheat() {
        Player bot = handle.player();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            Location at = bot.getLocation().add(dx,0,dz);
            if (!at.isChunkLoaded() || !bot.getWorld().getWorldBorder().isInside(at)) continue;
            Block cell = at.getBlock();
            Block soil = cell.getRelative(BlockFace.DOWN);
            if (!cell.getType().isAir() || soil.getType() != Material.FARMLAND
                    || !AiBlockAccess.reachable(bot.getEyeLocation(), soil)) continue;
            return placeBuildingBlock(bot, cell, Material.WHEAT_SEEDS) == null;
        }
        return false;
    }

    String buildShelter(long tick) {
        Player bot = handle.player();
        Location base = bot.getLocation().getBlock().getLocation();
        Location center = null;
        List<Location> remaining = null;
        String failure = "BUILD_BLOCKED";
        // Prefer the current position, then nearby sites within placement reach.
        int[][] offsets = {{0,0},{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
        for (int[] offset : offsets) {
            Location candidate = base.clone().add(offset[0], 0, offset[1]);
            List<Location> planned = new ArrayList<>();
            for (int y = 0; y <= 1; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                if ((Math.abs(x) == 1 || Math.abs(z) == 1) && !(x == 0 && z == 1)) planned.add(candidate.clone().add(x, y, z));
            }
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                if (x != 0 || z != 0) planned.add(candidate.clone().add(x, 2, z));
            }
            planned.add(candidate.clone().add(0, 2, 0));
            boolean same = shelterOrigin != null && shelterOrigin.equals(candidate);
            List<Location> trial = new ArrayList<>();
            String rejected = null;
            for (Location at : planned) {
                if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                        || !at.getWorld().getWorldBorder().isInside(at) || at.distanceSquared(bot.getEyeLocation()) > 25) {
                    rejected = "BUILD_TARGET_INVALID"; break;
                }
                Block block = at.getBlock();
                BlockData previous = same ? shelterPlaced.get(at) : null;
                if (previous != null && previous.equals(block.getBlockData())) continue;
                if (!block.getType().isAir() && !block.isReplaceable()) { rejected = "BUILD_BLOCKED"; break; }
                if (at.getBlockY() == candidate.getBlockY() && !block.getRelative(0, -1, 0).getType().isSolid()) {
                    rejected = "BUILD_NO_SUPPORT"; break;
                }
                BoundingBox occupied = BoundingBox.of(block);
                if (at.getWorld().getNearbyEntities(occupied).stream().anyMatch(e -> e.isValid() && !e.getUniqueId().equals(bot.getUniqueId()))) {
                    rejected = "BUILD_OCCUPIED"; break;
                }
                trial.add(at);
            }
            if (rejected == null) { center = candidate; remaining = trial; break; }
            if (offset[0] == 0 && offset[1] == 0) failure = rejected;
        }
        if (remaining == null) return failure;
        boolean sameOrigin = shelterOrigin != null && shelterOrigin.equals(center);
        int materials = 0;
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (AiItemPolicy.ordinary(item) && (item.getType() == Material.COBBLESTONE || item.getType() == Material.DIRT
                    || item.getType().name().endsWith("_PLANKS"))) materials += item.getAmount();
        }
        if (materials < remaining.size()) return "NO_BUILDING_MATERIAL";
        if (!sameOrigin) { shelterPlaced.clear(); shelterOrigin = center.clone(); }
        stop(); begin(Task.BUILD_SHELTER); started = tick; lastPlacement = tick; taskTimeLimit = 900;
        building.addAll(remaining);
        return null;
    }
    void escapeHazard(long tick) {
        Player bot = handle.player(); Location origin = bot.getLocation();
        stop();
        for (int radius = 2; radius <= 8; radius += 2) {
            for (int x = -radius; x <= radius; x += 2) for (int z = -radius; z <= radius; z += 2) {
                if (Math.abs(x) != radius && Math.abs(z) != radius) continue;
                for (int y : new int[]{0, 1, -1}) {
                    Location candidate = origin.clone().add(x, y, z);
                    if (candidate.getWorld().isChunkLoaded(candidate.getBlockX() >> 4, candidate.getBlockZ() >> 4)
                            && candidate.getWorld().getWorldBorder().isInside(candidate) && BotNavigator.canStand(candidate)) { move(candidate, tick); emergency = true; return; }
                }
            }
        }
    }
    void surface(long tick) {
        stop(); begin(Task.SURFACE); started = lastProgress = tick; taskTimeLimit = 600;
        previous = handle.player().getLocation();
        emergency = true;
        look(handle.eyeLocation().add(0, 3, 0));
    }
    void eat(long tick) {
        stop(); begin(Task.EAT); started = tick; taskTimeLimit = 100;
        Player bot = handle.player();
        savedHeldSlot = bot.getInventory().getHeldItemSlot();
        eatingStarted = beginEating(bot);
        if (eatingStarted) {
            foodSlot = bot.getInventory().getHeldItemSlot();
            foodBefore = bot.getInventory().getItemInMainHand().clone();
            foodLevelBefore = bot.getFoodLevel();
            taskTimeLimit = Math.min(200, Math.max(40, bot.getActiveItemRemainingTime() + 20L));
        }
    }
    void sendChat(String message) { handle.sendChat(message); }
    void typing(UUID focus, long untilTick) { typingFocus = focus; typingUntil = untilTick; }
    void gesture(String name, long tick) { gesture = name; gestureStarted = tick; }
    void look(Location at) { gaze = at == null ? null : at.clone(); }
    void turn(float yawDelta, float pitchDelta) {
        Location facing = handle.player().getLocation();
        gaze = null;
        float yaw = (float) Math.IEEEremainder(facing.getYaw() + yawDelta, 360);
        float pitch = Math.max(-90, Math.min(90, facing.getPitch() + pitchDelta));
        handle.look(yaw, pitch);
    }
    /** Returns a P2 completion/failure description when a task ends. */
    TaskResult tick(long tick) {
        if (inCombat() && handle.player().isInWater() && handle.player().getRemainingAir() < 80
                && handle.player().isUnderWater()) surface(tick);
        smeltResult = null;
        TaskResult snapshot = currentResult(TaskStatus.RUNNING, "");
        String outcome;
        advancing = true;
        try { outcome = advance(tick); } finally { advancing = false; }
        if (outcome == null) return taskResults.pollFirst();
        String detail = "";
        int detailSeparator = outcome.indexOf('|');
        if (detailSeparator >= 0) { detail = outcome.substring(detailSeparator + 1); outcome = outcome.substring(0, detailSeparator); }
        boolean success = outcome.equals("PILLAR_DESCENDED") || outcome.equals("TUNNEL_COMPLETE") || outcome.equals("ORE_EXPOSED")
                || outcome.equals("ARRIVED") || outcome.equals("GATHERED_BLOCK") || outcome.equals("ATE_FOOD")
                || outcome.equals("BREATHED") || outcome.equals("ESCAPED") || outcome.equals("SHIELD_FINISHED")
                || outcome.equals("HUNT_FINISHED") || outcome.equals("FOLLOW_FINISHED") || outcome.equals("SHELTER_BUILT")
                || outcome.equals("CRAFTING_TABLE_PLACED") || outcome.startsWith("CRAFTED_")
                || outcome.startsWith("DEPOSITED_") || outcome.startsWith("WITHDREW_")
                || outcome.equals("SLEEPING_IN_BED") || outcome.equals("RESPAWN_SET_NOT_NIGHT")
                || outcome.startsWith("GAVE_") || outcome.equals("COLLECTED_DROP");
        TaskStatus status = smeltResult == null ? (success ? TaskStatus.SUCCEEDED : TaskStatus.FAILED)
                : switch (smeltResult.status()) {
                    case COMPLETE -> TaskStatus.SUCCEEDED;
                    case PARTIAL -> TaskStatus.PARTIAL;
                    case FAILED -> TaskStatus.FAILED;
                    case RUNNING -> throw new IllegalStateException("Unfinished batch");
                };
        enqueueResult(new TaskResult(snapshot.id(), snapshot.task(), snapshot.requester(), snapshot.target(), snapshot.resourceKey(), snapshot.resourceType(),
                status, outcome, detail, smeltResult == null ? 0 : smeltResult.collected()));
        return taskResults.pollFirst();
    }
    private TaskResult currentResult(TaskStatus status, String outcome) {
        String taskTarget = tunnel != null ? tunnel.description() : task == Task.BUILD_SHELTER ? "SHELTER_PLACED=" + shelterPlaced.size()
                : target != null ? target.toString() : moveTarget != null ? moveTarget.toString()
                : destination == null ? "" : "LOCATION";
        String resource = task == Task.CHOP_WOOD || task == Task.MINE_STONE
                ? resourceKey(handle.player().getWorld().getUID(), blockX, blockY, blockZ) : "";
        return new TaskResult(taskId, task.name(), taskRequester, taskTarget, resource,
                resource.isEmpty() ? "" : expectedBlock, status, outcome, "", 0);
    }
    static String resourceKey(UUID world, int x, int y, int z) { return world + ":" + x + ":" + y + ":" + z; }
    private void enqueueResult(TaskResult result) {
        if (taskResults.size() >= 32) taskResults.removeFirst();
        taskResults.addLast(result);
    }
    private String advance(long tick) {
        Player bot = handle.player();
        currentTick = tick;
        if (!bot.isValid() || bot.isDead()) return null;
        if (task == Task.IDLE && typingFocus != null && tick < typingUntil) {
            Entity focus = Bukkit.getEntity(typingFocus);
            if (focus instanceof LivingEntity living && focus.isValid() && focus.getWorld().equals(bot.getWorld())
                    && bot.getLocation().distanceSquared(focus.getLocation()) <= 24 * 24
                    && AiPerception.visible(bot.getEyeLocation(), living.getEyeLocation())) gaze = living.getEyeLocation();
            else { gaze = null; typingFocus = null; }
        } else if (typingFocus != null && tick >= typingUntil) { typingFocus = null; if (task == Task.IDLE) gaze = null; }
        if (gesture != null) {
            long elapsed = tick - gestureStarted;
            if (elapsed >= 16) gesture = null;
            else {
                Location current = bot.getLocation();
                float step = elapsed < 4 || elapsed >= 12 ? 3 : -3;
                if ("NOD".equals(gesture)) handle.look(current.getYaw(), Math.max(-89, Math.min(89, current.getPitch() + step)));
                else handle.look(current.getYaw() + step, current.getPitch());
            }
        } else if (gaze != null && gaze.getWorld().equals(bot.getWorld())) rotate(bot, gaze);
        if (task == Task.IDLE) return null;
        if (navigationFailure != null) { String failure = navigationFailure; stop(); return failure; }
        if (tick - started > taskTimeLimit) {
            boolean followed = task == Task.MOVE && moveTarget != null;
            stop(); return followed ? "FOLLOW_FINISHED" : "TASK_TIMEOUT";
        }
        if (descent == null && tick >= nextPillarCheck && wantsDescent(bot)) {
            nextPillarCheck = tick + 10;
            if (movement.isOnGround() && descentLimit > 0) {
                descent = AiPillarDescent.plan(bot, descentLimit);
                if (descent != null) {
                    navigator.stop();
                    if (savedHeldSlot < 0) savedHeldSlot = bot.getInventory().getHeldItemSlot();
                }
            }
            if (task == Task.DESCEND && descent == null) {
                stop(); return "PILLAR_NO_SAFE_EXIT";
            }
        }
        if (descent != null) {
            if (descentLimit == 0) { stop(); return "PILLAR_DISABLED"; }
            String outcome = descent.tick(bot, movement, this::look, tick);
            if (outcome == null) return null;
            descent = null;
            if (task == Task.DESCEND || !"PILLAR_DESCENDED".equals(outcome)) { stop(); return outcome; }
            resetRouteAfterDescent(bot, tick);
            return null;
        }
        if (task == Task.TUNNEL) {
            String outcome = tunnel.tick(bot, movement, this::look, tick);
            if (outcome != null) stop();
            return outcome;
        }
        if (task == Task.SURFACE) {
            Material eyeBlock = bot.getEyeLocation().getBlock().getType();
            boolean submerged = eyeBlock == Material.WATER || eyeBlock == Material.BUBBLE_COLUMN;
            if (!submerged || bot.getRemainingAir() >= bot.getMaximumAir() * .8) { stop(); return "BREATHED"; }
            return seekBreath(bot, tick);
        }
        if (task == Task.EAT) {
            if (!eatingStarted) { stop(); return "FOOD_UNAVAILABLE_OR_DENIED"; }
            if (bot.hasActiveItem()) return null;
            ItemStack current = bot.getInventory().getItem(foodSlot);
            boolean changed = current == null || !current.isSimilar(foodBefore) || current.getAmount() < foodBefore.getAmount()
                    || bot.getFoodLevel() > foodLevelBefore;
            stop(); return changed ? "ATE_FOOD" : "FOOD_UNAVAILABLE_OR_DENIED";
        }
        if (task == Task.CRAFT) {
            if (tick - started < 20) return null;
            Block tableBlock = craftTable != null && craftTable.getWorld().equals(bot.getWorld()) && craftTable.isChunkLoaded()
                    ? craftTable.getBlock() : null;
            boolean table = tableBlock != null && tableBlock.getType() == Material.CRAFTING_TABLE
                    && AiBlockAccess.interact(bot, tableBlock);
            if (craftTable != null && !table) { stop(); return "TABLE_UNAVAILABLE"; }
            String outcome = AiCrafting.craft(handle, craftTarget, table); stop(); return outcome;
        }
        if (task == Task.PLACE_TABLE) {
            if (tick - started < 10) return null;
            Location origin = bot.getLocation().getBlock().getLocation();
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                Location at = origin.clone().add(x, 0, z);
                if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                        || !at.getWorld().getWorldBorder().isInside(at) || at.distanceSquared(bot.getEyeLocation()) > 16) continue;
                Block block = at.getBlock();
                if ((!block.getType().isAir() && !block.isReplaceable()) || !block.getRelative(BlockFace.DOWN).getType().isSolid()) continue;
                String outcome = placeBuildingBlock(bot, block, Material.CRAFTING_TABLE);
                if ("BUILD_OCCUPIED".equals(outcome) || "BUILD_NO_SUPPORT".equals(outcome)) continue;
                if (outcome == null) lastPlacedTable = at.clone();
                stop(); return outcome == null ? "CRAFTING_TABLE_PLACED" : outcome;
            }
            stop(); return "NO_TABLE_PLACEMENT";
        }
        if (task == Task.BUILD_SHELTER) {
            if (building.isEmpty()) {
                if (shelterOrigin != null && AiWorldActions.findInventorySlot(bot.getInventory(), Material.TORCH) >= 0) {
                    movement.placeBlock(Material.TORCH, shelterOrigin);
                }
                shelterPlaced.clear(); shelterOrigin = null; stop(); return "SHELTER_BUILT";
            }
            if (tick - lastPlacement < 10) return null;
            Location target = building.peekFirst();
            if (!target.getWorld().equals(bot.getWorld()) || !target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)
                    || !target.getWorld().getWorldBorder().isInside(target) || target.distanceSquared(bot.getEyeLocation()) > 25) {
                building.removeFirst();
                stop();
                return "BUILD_TARGET_INVALID";
            }
            Block block = target.getBlock();
            if (!block.getType().isAir() && !block.isReplaceable()) {
                if (AiWorldActions.isSoftClearable(block)) {
                    bot.breakBlock(block);
                } else {
                    building.removeFirst();
                    stop();
                    return "BUILD_BLOCKED";
                }
            }
            BoundingBox occupied = BoundingBox.of(block);
            boolean selfOnlyOverlap = bot.getBoundingBox().overlaps(occupied)
                    && block.getWorld().getNearbyEntities(occupied).stream().noneMatch(e -> e.isValid() && !e.getUniqueId().equals(bot.getUniqueId()));
            if (selfOnlyOverlap && shelterStepWaitTicks < 20) {
                shelterStepWaitTicks++;
                Location recenter = shelterOrigin != null ? shelterOrigin.clone().add(0.5, 0, 0.5)
                        : AiWorldActions.findSidestepSpot(bot, target);
                if (recenter != null) walk(bot, recenter, tick);
                return null;
            }
            building.removeFirst();
            lastPlacement = tick;
            shelterStepWaitTicks = 0;
            String result = placeBuildingBlock(bot, block, null);
            if (result != null) { stop(); return result; }
            shelterPlaced.put(target.clone(), block.getBlockData().clone());
            return null;
        }
        if (task == Task.SMELT) {
            if (!placePendingStarted && placePendingBlock != null) {
                Location spot = AiWorldActions.findPlaceableAdjacentCell(bot);
                if (AiCookingRecipes.lookup(smeltInput, Material.FURNACE) == null) { stop(); return "NO_SMELTING_RECIPE"; }
                if (AiWorldActions.findInventorySlot(bot.getInventory(), Material.FURNACE) < 0) { stop(); return "NO_FURNACE_OR_ITEM"; }
                if (spot == null) { stop(); return "NO_FURNACE_SPOT"; }
                String placed = movement.placeBlock(placePendingBlock, spot);
                if (!placed.startsWith("PLACED_")) { stop(); return placed; }
                destination = spot.clone().add(0.5, 0.5, 0.5);
                placePendingStarted = true;
                lastProgress = tick;
            }
            if (destination == null || !destination.getWorld().equals(bot.getWorld())) { stop(); return "NO_FURNACE_NEARBY"; }
            if (bot.getEyeLocation().distanceSquared(destination) > 12.25) {
                walk(bot, destination, tick);
                if (movementBlocked(bot, tick)) { stop(); return "PATH_BLOCKED"; }
                return null;
            }
            movement.steer(new Vector(), false);
            lastProgress = tick;
            if ((tick - started) % 10 != 0) return null;
            smeltResult = smelting.step(handle, destination.getBlock(), smeltInput, smeltFuel, smeltCount, tick);
            if (smeltResult.status() == AiSmelting.Status.RUNNING) return null;
            stop();
            return smeltResult.reason();
        }
        if (task == Task.CONTAINER) {
            if (destination == null || !destination.getWorld().equals(bot.getWorld())) { stop(); return "NO_CONTAINER_NEARBY"; }
            if (bot.getEyeLocation().distanceSquared(destination) > 12.25) {
                walk(bot, destination, tick);
                if (movementBlocked(bot, tick)) { stop(); return "PATH_BLOCKED"; }
                return null;
            }
            movement.steer(new Vector(), false);
            if (expectedContainer == null || !destination.isChunkLoaded() || !expectedContainer.equals(AiBlockAccess.inventory(destination.getBlock()))) { stop(); return "TARGET_CHANGED"; }
            String result = AiWorldActions.interactContainer(handle, destination.getBlock(), containerDeposit, containerFilter, containerCount);
            stop();
            return result;
        }
        if (task == Task.SLEEP) {
            if (destination == null && placePendingBlock != null) {
                Location spot = AiWorldActions.findPlaceableAdjacentCell(bot);
                if (spot == null) { stop(); return "NO_BED_SPOT"; }
                String placed = movement.placeBlock(placePendingBlock, spot);
                if (!placed.startsWith("PLACED_")) { stop(); return placed; }
                destination = spot.clone().add(0.5, 0.5, 0.5);
                lastProgress = tick;
            }
            if (destination == null || !destination.getWorld().equals(bot.getWorld())) { stop(); return "NO_BED_NEARBY"; }
            if (bot.getEyeLocation().distanceSquared(destination) > 9.0) {
                walk(bot, destination, tick);
                if (movementBlocked(bot, tick)) { stop(); return "PATH_BLOCKED"; }
                return null;
            }
            movement.steer(new Vector(), false);
            if (!bedPlacedOrChecked) {
                bedPlacedOrChecked = true;
                String sleepResult = AiWorldActions.sleepInBed(handle, destination.getBlock());
                if (!"SLEEPING_IN_BED".equals(sleepResult)) { stop(); return sleepResult; }
                return null;
            }
            if (!bot.isSleeping() || bot.getWorld().getTime() < 12000) {
                stop();
                return "SLEEPING_IN_BED";
            }
            return null;
        }
        if (task == Task.GIVE_ITEM) {
            Entity recipientEntity = target == null ? null : Bukkit.getEntity(target);
            if (!(recipientEntity instanceof Player recipient) || !recipient.isOnline() || !recipient.getWorld().equals(bot.getWorld())) {
                stop();
                return "RECIPIENT_UNAVAILABLE";
            }
            destination = recipient.getLocation();
            if (bot.getLocation().distanceSquared(destination) > 10.24) {
                walk(bot, destination, tick);
                if (movementBlocked(bot, tick)) { stop(); return "PATH_BLOCKED"; }
                return null;
            }
            movement.steer(new Vector(), false);
            String given = AiWorldActions.giveItemsToPlayer(handle, recipient, giveItemType, giveCount);
            stop();
            return given;
        }
        if (task == Task.COLLECT_DROP) {
            Entity dropEntity = target == null ? null : Bukkit.getEntity(target);
            if (!(dropEntity instanceof Item drop) || !drop.isValid() || !drop.getWorld().equals(bot.getWorld())) {
                stop();
                return "COLLECTED_DROP";
            }
            destination = drop.getLocation();
            if (bot.getLocation().distanceSquared(destination) <= 0.81) {
                stop();
                return "COLLECTED_DROP";
            }
            walk(bot, destination, tick);
            if (movementBlocked(bot, tick)) { stop(); return "PATH_BLOCKED"; }
            return null;
        }
        if (task == Task.SHIELD) {
            Entity enemy = target == null ? null : Bukkit.getEntity(target);
            if (enemy instanceof LivingEntity living && enemy.isValid() && enemy.getWorld().equals(bot.getWorld()) && AiPerception.visible(bot.getEyeLocation(), living.getEyeLocation())) look(living.getEyeLocation());
            if (tick - started >= 60 || (target != null && (enemy == null || !enemy.isValid()))) { stop(); return "SHIELD_FINISHED"; }
            return null;
        }
        if (task == Task.FIGHT || task == Task.FLEE) {
            Entity entity = target == null ? null : Bukkit.getEntity(target);
            double maxRangeSq = pvpActive ? 28 * 28 : 24 * 24;
            if (!(entity instanceof LivingEntity enemy) || !enemy.isValid() || enemy.isDead()
                    || !enemy.getWorld().equals(bot.getWorld()) || bot.getLocation().distanceSquared(enemy.getLocation()) > maxRangeSq) {
                boolean defeated = hunting && entity instanceof LivingEntity living && living.isDead();
                String result = defeated ? "HUNT_FINISHED" : hunting ? "HUNT_LOST" : "THREAT_LOST";
                stop(); return result;
            }
            if (AiPerception.visible(bot.getEyeLocation(), enemy.getEyeLocation())) {
                lastTargetSeen = tick;
            } else if (tick - lastTargetSeen > (pvpActive ? 80 : 20)) {
                stop(); return hunting ? "HUNT_LOST" : "THREAT_LOST";
            }
            // The practice controller writes velocity directly. In water let only the survival
            // swimmer steer, including when the target is close enough to stop approaching.
            if (bot.isInWater()) {
                if (pvpActive && (!(enemy instanceof Player player)
                        || !com.mlc.mlcbot.management.pvp.BotTargets.isEligible(bot, player))) {
                    stop(); return "COMBAT_FINISHED";
                }
                return swimCombat(bot, enemy, tick);
            }
            if (pvpActive) {
                if (!combat.tickCombat(handle.uniqueId(), tick)) { stop(); return "COMBAT_FINISHED"; }
                return null;
            }
            look(enemy.getEyeLocation());
            if (task == Task.FLEE) {
                Vector away = bot.getLocation().toVector().subtract(enemy.getLocation().toVector()).setY(0);
                if (away.lengthSquared() < .01) away = bot.getLocation().getDirection().setY(0).multiply(-1);
                Location safe = bot.getLocation().add(away.normalize().multiply(8));
                if (!safe.getWorld().isChunkLoaded(safe.getBlockX() >> 4, safe.getBlockZ() >> 4)) { stop(); return "ESCAPE_BLOCKED"; }
                walk(bot, safe, tick);
                if (bot.getLocation().distanceSquared(enemy.getLocation()) > 12 * 12) { stop(); return "ESCAPED"; }
            } else if (bot.getLocation().distanceSquared(enemy.getLocation()) <= 9) {
                movement.steer(new Vector(), false);
                previous = bot.getLocation(); lastProgress = tick;
                if (tick - lastAttack >= 14 && bot.hasLineOfSight(enemy)) { handle.attack(enemy); handle.swingMainHand(); lastAttack = tick; }
            } else walk(bot, enemy.getLocation(), tick);
            if (movementBlocked(bot, tick)) { stop(); return "PATH_BLOCKED"; }
            return null;
        }
        if (task == Task.MOVE && moveTarget != null) {
            Entity entity = Bukkit.getEntity(moveTarget);
            if (!(entity instanceof LivingEntity living) || !entity.isValid() || !entity.getWorld().equals(bot.getWorld())
                    || bot.getLocation().distanceSquared(entity.getLocation()) > 24 * 24) { stop(); return "TARGET_LOST"; }
            if (AiPerception.visible(bot.getEyeLocation(), living.getEyeLocation())) {
                destination = entity.getLocation();
                lastTargetSeen = tick;
            } else if (tick - lastTargetSeen > 60) { stop(); return "TARGET_LOST"; }
            else if (bot.getLocation().distanceSquared(destination) < 2.25) {
                movement.steer(new Vector(), false);
                lastProgress = tick;
                return null;
            }
        }
        if ((task == Task.CHOP_WOOD || task == Task.MINE_STONE) && destination == null) {
            if (!bot.getWorld().isChunkLoaded(blockX >> 4, blockZ >> 4)) { stop(); return "TARGET_UNLOADED"; }
            if (!bot.getWorld().getBlockAt(blockX, blockY, blockZ).getType().name().equals(expectedBlock)) { stop(); return "TARGET_CHANGED"; }
            if (gatherSearch == null) {
                var candidates = findGatherStandPositions(bot, blockX, blockY, blockZ);
                if (candidates.isEmpty()) {
                    if (tick < softClearUntil) { lastProgress = tick; return null; }
                    Location targetCenter = bot.getWorld().getBlockAt(blockX, blockY, blockZ).getLocation().add(.5, .5, .5);
                    if (AiWorldActions.clearBlockingSoftBlock(handle, targetCenter, blockedSoftBlocks, tick)) {
                        softClearUntil = tick + 5; lastProgress = tick;
                        return null;
                    }
                    stop(); return "NO_REACHABLE_STAND";
                }
                gatherSearch = navigator.planToAny(bot.getWorld(), BotNavigator.Cell.at(bot.getLocation()), candidates, tick);
            }
            movement.steer(new Vector(), false);
            List<BotNavigator.Cell> route = gatherSearch.advance(96);
            lastProgress = tick;
            if (route == null) return null;
            if (!gatherSearch.reached()) { stop(); return "NO_REACHABLE_STAND"; }
            gatherStand = gatherSearch.reachedGoal();
            destination = new Location(bot.getWorld(), gatherStand.x() + .5, gatherStand.y(), gatherStand.z() + .5);
            navigator.followRoute(route, gatherStand, tick, gatherSearch.actions());
            gatherSearch = null;
            previous = bot.getLocation();
        }
        if (destination == null || !destination.getWorld().equals(bot.getWorld())) { stop(); return "TARGET_INVALID"; }
        if (task == Task.CHOP_WOOD || task == Task.MINE_STONE) {
            if (collectingDrop) {
                Item nearestDrop = null;
                double bestDist = Double.MAX_VALUE;
                for (Entity nearby : destination.getWorld().getNearbyEntities(destination, 5, 5, 5)) {
                    if (!(nearby instanceof Item item) || !item.isValid()) continue;
                    if (item.getOwner() != null && !item.getOwner().equals(bot.getUniqueId())) continue;
                    double dist = item.getLocation().distanceSquared(bot.getLocation());
                    if (dist < bestDist) { bestDist = dist; nearestDrop = item; }
                }
                if (nearestDrop != null && bestDist > 0.64 && tick - collectStarted < 35) {
                    walk(bot, nearestDrop.getLocation(), tick);
                    return null;
                }
                if ((nearestDrop == null && tick - collectStarted >= 3) || tick - collectStarted >= 35) {
                    stop(); return "GATHERED_BLOCK";
                }
                movement.steer(new Vector(), false);
                return null;
            }
            if (!bot.getWorld().isChunkLoaded(blockX >> 4, blockZ >> 4)) { stop(); return "TARGET_UNLOADED"; }
            Block block = bot.getWorld().getBlockAt(blockX, blockY, blockZ);
            Location center = block.getLocation().add(.5,.5,.5);
            if (!block.getType().name().equals(expectedBlock)) { stop(); return "TARGET_CHANGED"; }
            if (bot.getEyeLocation().distanceSquared(center) <= 16 && !AiPerception.visibleBlockAnyFace(bot.getEyeLocation(), block)) {
                if (tick >= softClearUntil && AiWorldActions.clearBlockingSoftBlock(handle, center, blockedSoftBlocks, tick)) {
                    softClearUntil = tick + 4;
                    navigator.stop();
                }
            }
            // Do not abandon an upward swim as soon as the block becomes visible:
            // without completing the stand position, the bot sinks and repeatedly
            // switches between swimming and breaking.
            boolean stillAscending = bot.isInWater() && gatherStand != null
                    && bot.getLocation().getY() < gatherStand.y() - .3;
            if (!stillAscending && bot.getEyeLocation().distanceSquared(center) <= 16 && AiPerception.visibleBlockAnyFace(bot.getEyeLocation(), block)) {
                Vector hold = new Vector();
                if (bot.isInWater() && gatherStand != null && bot.getLocation().getY() < gatherStand.y() + .3) hold.setY(1);
                movement.steer(hold, false); look(center);
                if (!selectedTool) {
                    equipBestTool(bot, block); selectedTool = true;
                    if (!AiInventoryCapacity.canGather(bot, block)) { stop(); return "INVENTORY_FULL_OR_NO_DROPS"; }
                }
                float speed = block.getBreakSpeed(bot);
                if (Float.isFinite(speed) && speed > 0) breakProgress += Math.min(1, speed);
                if (tick % 6 == 0) bot.swingMainHand();
                if (breakProgress >= 1) {
                    if (!AiInventoryCapacity.canGather(bot, block)) { stop(); return "INVENTORY_FULL_OR_NO_DROPS"; }
                    gatherBreakCancelled = false;
                    boolean broken = movement.breakBlock(block);
                    String failure = breakFailure(gatherBreakCancelled, broken, block.getType().name().equals(expectedBlock));
                    if (failure != null) { stop(); return failure; }
                    collectingDrop = true; collectStarted = tick; destination = center;
                    movement.steer(new Vector(), false);
                    return null;
                }
                return null;
            }
            breakProgress = 0;
        } else if (bot.getLocation().distanceSquared(destination) < 2.25) {
            if (task == Task.MOVE && moveTarget != null) {
                movement.steer(new Vector(), false);
                previous = bot.getLocation(); lastProgress = tick;
                return null;
            }
            stop(); return "ARRIVED";
        }
        walk(bot, destination, tick);
        if (movementBlocked(bot, tick)) {
            if ((task == Task.CHOP_WOOD || task == Task.MINE_STONE) && gatherStandRetries++ < 2) {
                if (gatherStand != null) failedGatherStands.add(gatherStand); gatherStand = null; destination = null; gatherSearch = null;
                navigator.stop(); lastProgress = tick; stagnantZeroMoveTicks = 0;
                return null;
            }
            stop(); return "PATH_BLOCKED";
        }
        return null;
    }
    private String seekBreath(Player bot, long tick) {
        if (destination == null && tick - started >= 30 && digBreathingPocket(bot, tick)) return null;
        if (destination == null && breathingSearch == null && tick >= nextBreathingSearch) {
            var goals = nearbyBreathingPositions(bot);
            if (goals.isEmpty()) {
                nextBreathingSearch = tick + 40;
                if (allowStuckLog("BREATH_NO_AIR", tick)) Bukkit.getLogger().info("[mlc-bot] 缺氧未找到附近空气口 bot=" + bot.getName() + " world="
                        + bot.getWorld().getName() + " pos=" + bot.getLocation().getBlockX() + ","
                        + bot.getLocation().getBlockY() + "," + bot.getLocation().getBlockZ());
                breathingIdle(bot);
                return null;
            }
            breathingSearch = BotNavigator.planRouteToAny(bot.getWorld(), BotNavigator.Cell.at(bot.getLocation()), goals);
        }
        if (breathingSearch != null) {
            breathingIdle(bot);
            List<BotNavigator.Cell> route = breathingSearch.advance(192);
            if (route == null) return null;
            if (!breathingSearch.reached()) {
                breathingSearch = null; nextBreathingSearch = tick + 40;
                if (allowStuckLog("BREATH_UNREACHABLE", tick))
                    Bukkit.getLogger().info("[mlc-bot] 缺氧空气口不可达 bot=" + bot.getName());
                return null;
            }
            BotNavigator.Cell goal = breathingSearch.reachedGoal();
            destination = new Location(bot.getWorld(), goal.x() + .5, goal.y(), goal.z() + .5);
            breathingNavigator.followRoute(route, goal, tick, breathingSearch.actions());
            breathingSearch = null; previous = bot.getLocation(); lastProgress = tick;
        }
        if (destination != null) {
            Location at = bot.getLocation();
            double dx = destination.getX() - at.getX(), dz = destination.getZ() - at.getZ();
            if (bot.isInWater() && dx * dx + dz * dz < .20 && at.getY() >= destination.getY() - .25
                    && destination.getBlock().getRelative(BlockFace.UP).getType().isAir()) {
                // A swimming player's eyes are lower than a standing player's.
                movement.steer(new Vector(0, 1, 0), false);
            } else walk(bot, destination, tick);
            if (movementBlocked(bot, tick)) {
                breathingNavigator.stop(); destination = null; breathingSearch = null;
                nextBreathingSearch = tick + 10; previous = bot.getLocation(); lastProgress = tick;
            }
        } else breathingIdle(bot);
        return null;
    }

    private void breathingIdle(Player bot) {
        Block above = bot.getEyeLocation().getBlock().getRelative(BlockFace.UP);
        // Ascend through water, but do not keep pushing into a solid ceiling.
        movement.steer(new Vector(0, bot.isInWater() && above.isPassable() ? 1 : 0, 0), false);
    }

    /** Breaks only a roof block with an actual air space above and no adjacent fluids. */
    private boolean digBreathingPocket(Player bot, long tick) {
        Block chosen = breathingDigBlock;
        if (chosen == null || chosen.getType().isAir()) {
            chosen = null;
            Block eye = bot.getEyeLocation().getBlock();
            for (int dy = 1; dy <= 2; dy++) {
                Block block = eye.getRelative(0, dy, 0);
                if (rejectedBreathingBlocks.contains(block.getLocation()) || !safeBreathingTarget(block)
                        || bot.getEyeLocation().distanceSquared(block.getLocation().add(.5, .5, .5)) > 20.25) continue;
                chosen = block; break;
            }
            breathingDigBlock = chosen; breathingDigProgress = 0;
            if (chosen != null) equipBestTool(bot, chosen);
        }
        if (chosen == null) return false;
        if (!safeBreathingTarget(chosen)) {
            rejectedBreathingBlocks.add(chosen.getLocation()); breathingDigBlock = null; return false;
        }
        movement.steer(new Vector(0, 1, 0), false);
        look(chosen.getLocation().add(.5, .5, .5));
        float speed = chosen.getBreakSpeed(bot);
        if (!Float.isFinite(speed) || speed <= 0) {
            rejectedBreathingBlocks.add(chosen.getLocation()); breathingDigBlock = null; return false;
        }
        breathingDigProgress += Math.min(1, speed);
        if (tick % 6 == 0) handle.swingMainHand();
        if (breathingDigProgress >= 1) {
            Material before = chosen.getType();
            navigationDigBlock = chosen; navigationBreakCancelled = false;
            boolean removed = movement.breakBlock(chosen) && chosen.getType() != before;
            navigationDigBlock = null; breathingDigBlock = null; breathingDigProgress = 0;
            if (!removed) rejectedBreathingBlocks.add(chosen.getLocation());
            else { breathingSearch = null; nextBreathingSearch = tick; }
        }
        return true;
    }
    static boolean safeBreathingTarget(Block block) {
        Material above = block.getRelative(BlockFace.UP).getType();
        if (block.isPassable() || !safeBreathingRoof(block.getType())
                || !(above == Material.AIR || above == Material.CAVE_AIR || above == Material.VOID_AIR)) return false;
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Material adjacent = block.getRelative(face).getType();
            if (adjacent == Material.WATER || adjacent == Material.LAVA || adjacent == Material.BUBBLE_COLUMN) return false;
        }
        return true;
    }
    private static boolean safeBreathingRoof(Material type) {
        // Only exclude indestructible/high-risk ceilings; break speed and the
        // server's normal BlockBreakEvent remain authoritative for other blocks.
        return type != Material.BEDROCK && type != Material.OBSIDIAN && type != Material.CRYING_OBSIDIAN
                && type != Material.REINFORCED_DEEPSLATE && type != Material.END_PORTAL_FRAME
                && type != Material.BARRIER && type != Material.STRUCTURE_BLOCK
                && type != Material.JIGSAW && type != Material.COMMAND_BLOCK
                && type != Material.CHAIN_COMMAND_BLOCK && type != Material.REPEATING_COMMAND_BLOCK;
    }

    private java.util.Set<BotNavigator.Cell> nearbyBreathingPositions(Player bot) {
        Location origin = bot.getLocation();
        var world = bot.getWorld();
        List<BotNavigator.Cell> candidates = new ArrayList<>();
        int baseX = origin.getBlockX(), baseY = origin.getBlockY(), baseZ = origin.getBlockZ();
        for (int dx = -10; dx <= 10; dx++) for (int dz = -10; dz <= 10; dz++) {
            if (dx * dx + dz * dz > 100 || !world.isChunkLoaded((baseX + dx) >> 4, (baseZ + dz) >> 4)) continue;
            for (int dy = -3; dy <= 12; dy++) {
                int y = baseY + dy;
                if (y <= world.getMinHeight() || y + 2 >= world.getMaxHeight()) continue;
                Block feet = world.getBlockAt(baseX + dx, y, baseZ + dz);
                if (!feet.getRelative(BlockFace.UP).getType().isAir() || !feet.getRelative(0, 2, 0).getType().isAir()) continue;
                Location candidate = new Location(world, baseX + dx + .5, y, baseZ + dz + .5);
                if (BotNavigator.canStand(candidate)) candidates.add(BotNavigator.Cell.at(candidate));
            }
        }
        candidates.sort(java.util.Comparator.comparingDouble(cell -> {
            double x = cell.x() + .5 - origin.getX(), y = cell.y() - origin.getY(), z = cell.z() + .5 - origin.getZ();
            return x*x + y*y + z*z;
        }));
        return new java.util.LinkedHashSet<>(candidates.subList(0, Math.min(96, candidates.size())));
    }

    static String breakFailure(boolean cancelled, boolean reportedSuccess, boolean blockUnchanged) {
        if (cancelled) return "BREAK_CANCELLED";
        return !reportedSuccess || blockUnchanged ? "BREAK_DENIED" : null;
    }
    private boolean movementBlocked(Player bot, long tick) {
        if (previous == null || previous.distanceSquared(bot.getLocation()) > .25) {
            previous = bot.getLocation(); lastProgress = tick; stagnantZeroMoveTicks = 0;
        } else if (lastSteerZero && (task == Task.CHOP_WOOD || task == Task.MINE_STONE)) {
            if (++stagnantZeroMoveTicks > 30) { logStuck(bot, tick, "NO_MOVEMENT_INPUT"); return true; }
        }
        if (tick - lastProgress > 100) { logStuck(bot, tick, "NO_PROGRESS"); return true; }
        return false;
    }
    private void logStuck(Player bot, long tick, String reason) {
        Location at = bot.getLocation();
        String goal = destination == null ? "none" : destination.getWorld().getName() + ":"
                + destination.getBlockX() + "," + destination.getBlockY() + "," + destination.getBlockZ();
        if (!allowStuckLog(task + ":" + goal, tick)) return;
        org.bukkit.Bukkit.getLogger().info("[mlc-bot] 寻路卡住 bot=" + bot.getName() + " task=" + task
                + " reason=" + reason + " world=" + at.getWorld().getName() + " pos="
                + at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ() + " goal=" + goal
                + " waypoint=" + (task == Task.SURFACE ? breathingNavigator : navigator).pendingTarget()
                + " action=" + (task == Task.SURFACE ? breathingNavigator : navigator).pendingAction()
                + " inWater=" + bot.isInWater() + " idleTicks=" + (tick - lastProgress));
    }
    boolean allowStuckLog(String key, long tick) {
        Long last = stuckLogTimes.get(key);
        if (last != null && tick - last < 600) return false;
        if (stuckLogTimes.size() >= 128 && !stuckLogTimes.containsKey(key)) stuckLogTimes.remove(stuckLogTimes.keySet().iterator().next());
        stuckLogTimes.put(key, tick);
        return true;
    }
    private static void equipWeapon(Player bot) {
        int selected = -1, best = 0;
        for (int slot = 0; slot < bot.getInventory().getStorageContents().length; slot++) {
            ItemStack item = bot.getInventory().getItem(slot);
            if (item == null) continue;
            String name = item.getType().name();
            if (!name.endsWith("_SWORD") && !name.endsWith("_AXE")) continue;
            int quality = name.startsWith("NETHERITE_") ? 6 : name.startsWith("DIAMOND_") ? 5
                    : name.startsWith("IRON_") ? 4 : name.startsWith("STONE_") ? 3
                    : name.startsWith("GOLDEN_") ? 2 : 1;
            int score = quality * 2 + (name.endsWith("_SWORD") ? 1 : 0);
            if (score > best) { best = score; selected = slot; }
        }
        if (selected >= 9) {
            int held = bot.getInventory().getHeldItemSlot();
            ItemStack previous = bot.getInventory().getItem(held);
            bot.getInventory().setItem(held, bot.getInventory().getItem(selected));
            bot.getInventory().setItem(selected, previous);
        } else if (selected >= 0) bot.getInventory().setHeldItemSlot(selected);
    }
    static boolean hasFood(Player bot) {
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (AiItemPolicy.ordinary(item) && nutrition(item) > 0) return true;
        }
        return false;
    }
    static void equipBestTool(Player bot, Block block) {
        int bestSlot = bot.getInventory().getHeldItemSlot();
        float best = block.getDestroySpeed(bot.getInventory().getItemInMainHand(), true);
        for (int slot = 0; slot < bot.getInventory().getStorageContents().length; slot++) {
            ItemStack item = bot.getInventory().getItem(slot);
            if (item == null || item.getType().isAir()) continue;
            float speed = block.getDestroySpeed(item, true);
            if (speed > best) { best = speed; bestSlot = slot; }
        }
        if (bestSlot >= 9) {
            int held = bot.getInventory().getHeldItemSlot();
            ItemStack previous = bot.getInventory().getItem(held);
            bot.getInventory().setItem(held, bot.getInventory().getItem(bestSlot));
            bot.getInventory().setItem(bestSlot, previous);
        } else bot.getInventory().setHeldItemSlot(bestSlot);
    }
    private void walk(Player bot, Location goal, long tick) {
        BotNavigator navigator = task == Task.SURFACE ? breathingNavigator : this.navigator;
        Location at = bot.getLocation();
        if (tick % 4 == 0) {
            AiWorldActions.openDoorAlongPath(handle);
        }
        Location target = segmentedGoal(at, goal);
        Vector direction = navigator.direction(at, target, tick);
        lastSteerZero = direction.lengthSquared() < 0.001;
        BotNavigator.Action action = navigator.pendingAction();
        if (action == BotNavigator.Action.MINE || action == BotNavigator.Action.BRIDGE || action == BotNavigator.Action.PILLAR) {
            executeNavigationAction(bot, action, tick);
            lastSteerZero = false; lastProgress = tick;
            return;
        }
        if (action == BotNavigator.Action.PARKOUR) {
            executeParkour(bot, direction, tick);
            lastSteerZero = false; lastProgress = tick;
            return;
        }
        if (navigationSprinting) { movement.setSprinting(false); navigationSprinting = false; }
        parkourOrigin = null; parkourTarget = null; parkourRunup = null; parkourRunning = false;
        if ((lastSteerZero || tick - lastProgress >= 20) && tick >= softClearUntil
                && (task == Task.CHOP_WOOD || task == Task.MINE_STONE || task == Task.MOVE || task == Task.COLLECT_DROP)) {
            if (AiWorldActions.clearBlockingSoftBlock(handle, goal, blockedSoftBlocks, tick)) {
                softClearUntil = tick + 5; stagnantZeroMoveTicks = 0; navigator.stop();
            }
        }
        if (!lastSteerZero) look(at.clone().add(direction));
        boolean inWater = bot.isInWater();
        BotNavigator.Cell waypoint = navigator.pendingTarget();
        if (inWater && waypoint != null) {
            double vertical = waypoint.y() - at.getY();
            if (vertical > .05) direction.setY(1);
            else if (vertical < -.4) direction.setY(-1);
        }
        lastSteerZero = direction.lengthSquared() < 0.001 && !navigator.isSearching();
        movement.steer(direction, !inWater && navigator.shouldJump(at));
    }

    private void executeParkour(Player bot, Vector direction, long tick) {
        BotNavigator.Cell target = navigator.pendingTarget();
        if (target == null) return;
        if (!target.equals(parkourTarget)) {
            parkourTarget = target; parkourOrigin = BotNavigator.Cell.at(bot.getLocation()); parkourStarted = tick;
            int dx = Integer.signum(target.x() - parkourOrigin.x()), dz = Integer.signum(target.z() - parkourOrigin.z());
            int distance = Math.abs(target.x() - parkourOrigin.x()) + Math.abs(target.z() - parkourOrigin.z());
            parkourRunning = distance <= 2;
            if (!parkourRunning) {
                BotNavigator.Cell behind = new BotNavigator.Cell(parkourOrigin.x() - dx, parkourOrigin.y(), parkourOrigin.z() - dz);
                parkourRunup = new Location(bot.getWorld(), behind.x() + .5, behind.y(), behind.z() + .5);
                if (!BotNavigator.canStand(parkourRunup) || !BotNavigator.canTraverse(bot.getWorld(), parkourOrigin, behind)) {
                    rejectNavigationAction(target, tick, "PARKOUR_UNAVAILABLE"); parkourTarget = null; return;
                }
            }
        }
        if (tick - parkourStarted > 120 || !bot.getWorld().isChunkLoaded(target.x() >> 4, target.z() >> 4)) {
            rejectNavigationAction(target, tick, "PARKOUR_UNAVAILABLE"); parkourTarget = null; return;
        }
        Location at = bot.getLocation();
        if (!parkourRunning) {
            Vector back = parkourRunup.toVector().subtract(at.toVector()).setY(0);
            if (back.lengthSquared() > .09) {
                movement.setSprinting(false); movement.steer(back.normalize(), false); return;
            }
            parkourRunning = true;
        }
        int dx = Integer.signum(target.x() - parkourOrigin.x()), dz = Integer.signum(target.z() - parkourOrigin.z());
        double progress = (at.getX() - (parkourOrigin.x() + .5)) * dx + (at.getZ() - (parkourOrigin.z() + .5)) * dz;
        // A descending jump can land beyond its nominal waypoint. Replan from
        // the actual landing instead of continuing to run toward empty space.
        int distance = Math.abs(target.x() - parkourOrigin.x()) + Math.abs(target.z() - parkourOrigin.z());
        if (progress >= distance - .5 && movement.isOnGround() && Math.abs(at.getY() - target.y()) < .6) {
            navigator.stop(); parkourTarget = null;
            movement.setSprinting(false); navigationSprinting = false;
            movement.steer(new Vector(), false);
            return;
        }
        Vector forward = new Vector(dx, 0, dz);
        movement.setSprinting(true); navigationSprinting = true;
        look(at.clone().add(forward));
        movement.steer(forward, progress >= .20 && progress < 1.0);
    }

    private void executeNavigationAction(Player bot, BotNavigator.Action action, long tick) {
        BotNavigator.Cell target = navigator.pendingTarget();
        if (target == null) return;
        if (!target.equals(navigationActionTarget)) {
            navigationActionTarget = target; navigationActionStarted = tick;
            navigationDigBlock = null; navigationDigType = null; navigationDigProgress = 0;
        }
        if (tick - navigationActionStarted > 200 || !bot.getWorld().isChunkLoaded(target.x() >> 4, target.z() >> 4)) {
            rejectNavigationAction(target, tick, "NAVIGATION_ACTION_UNAVAILABLE"); return;
        }
        if (action == BotNavigator.Action.MINE) {
            Block feet = bot.getWorld().getBlockAt(target.x(), target.y(), target.z());
            Block head = feet.getRelative(BlockFace.UP);
            Block block = !feet.isPassable() ? feet : !head.isPassable() ? head : null;
            if (block == null) { navigator.actionComplete(); navigationActionTarget = null; return; }
            if (!naturalNavigationObstacle(block.getType()) || bot.getEyeLocation().distanceSquared(block.getLocation().add(.5, .5, .5)) > 20.25
                    || !AiInventoryCapacity.canGather(bot, block)) { rejectNavigationAction(target, tick, "NAVIGATION_ACTION_UNAVAILABLE"); return; }
            if (navigationDigBlock == null || !navigationDigBlock.equals(block) || navigationDigType != block.getType()) {
                navigationDigBlock = block; navigationDigType = block.getType(); navigationDigProgress = 0; equipBestTool(bot, block);
            }
            movement.steer(new Vector(), false); look(block.getLocation().add(.5, .5, .5));
            float speed = block.getBreakSpeed(bot);
            if (!Float.isFinite(speed) || speed <= 0) { rejectNavigationAction(target, tick, "NAVIGATION_ACTION_UNAVAILABLE"); return; }
            navigationDigProgress += Math.min(1, speed);
            if (tick % 6 == 0) handle.swingMainHand();
            if (navigationDigProgress >= 1) {
                navigationBreakCancelled = false;
                boolean removed = movement.breakBlock(block) && block.getType() != navigationDigType;
                navigationDigBlock = null; navigationDigType = null; navigationDigProgress = 0;
                if (!removed) rejectNavigationAction(target, tick, navigationBreakCancelled ? "NAVIGATION_BREAK_CANCELLED" : "NAVIGATION_BREAK_DENIED");
            }
            return;
        }
        movement.setSneaking(action == BotNavigator.Action.BRIDGE);
        Block placement = bot.getWorld().getBlockAt(target.x(), target.y() - 1, target.z());
        if (action == BotNavigator.Action.BRIDGE && placement.getType().isSolid()) {
            movement.setSneaking(false); navigator.actionComplete(); navigationActionTarget = null; return;
        }
        if (action == BotNavigator.Action.PILLAR && bot.getLocation().getY() < target.y() + .02) {
            movement.steer(new Vector(), true); return;
        }
        Material material = null;
        for (ItemStack item : bot.getInventory().getStorageContents())
            if (AiItemPolicy.ordinary(item) && bridgeMaterial(item.getType())) { material = item.getType(); break; }
        if (material == null) { rejectNavigationAction(target, tick, "NAVIGATION_NO_BLOCKS"); return; }
        if (!placement.getType().isAir()) { rejectNavigationAction(target, tick, "NAVIGATION_PLACE_BLOCKED"); return; }
        String result = movement.placeBlock(material, placement.getLocation());
        if (result.startsWith("PLACED_")) { movement.setSneaking(false); navigator.actionComplete(); navigationActionTarget = null; }
        else rejectNavigationAction(target, tick, "NAVIGATION_" + result);
    }
    private void rejectNavigationAction(BotNavigator.Cell target, long tick, String reason) {
        navigator.rejectAction(target, tick + 6000);
        movement.setSneaking(false);
        if (++navigationActionFailures >= 3) navigationFailure = reason;
        navigationActionTarget = null; navigationDigBlock = null; navigationDigType = null; navigationDigProgress = 0;
    }
    static boolean bridgeMaterial(Material type) {
        return com.mlc.mlcbot.navigation.BlockTraversalPolicy.canBuild(type);
    }
    static boolean naturalNavigationObstacle(Material type) {
        return com.mlc.mlcbot.navigation.BlockTraversalPolicy.canMine(type);
    }

    private static Location segmentedGoal(Location at, Location goal) {
        if (!at.getWorld().equals(goal.getWorld()) || at.distanceSquared(goal) <= 400) return goal;
        Vector delta = goal.toVector().subtract(at.toVector());
        Vector horizontal = delta.clone().setY(0);
        if (horizontal.lengthSquared() < 0.01) return goal;
        Location projected = at.clone().add(horizontal.normalize().multiply(18));
        int bx = projected.getBlockX(), bz = projected.getBlockZ();
        if (at.getWorld().isChunkLoaded(bx >> 4, bz >> 4)) {
            int baseY = Math.max(at.getWorld().getMinHeight() + 1, Math.min(at.getWorld().getMaxHeight() - 2, at.getBlockY()));
            for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3, 4, -4}) {
                Location candidate = new Location(at.getWorld(), bx + 0.5, baseY + dy, bz + 0.5);
                if (BotNavigator.canStand(candidate)) return candidate;
            }
        }
        return projected;
    }
    private String swimCombat(Player bot, LivingEntity enemy, long tick) {
        boolean flee = task == Task.FLEE;
        Location eye = bot.getEyeLocation();
        Vector delta = enemy.getEyeLocation().toVector().subtract(eye.toVector());
        double rangeSquared = delta.lengthSquared();
        if (flee && rangeSquared > 144) { stop(); return "ESCAPED"; }
        boolean clear = bot.hasLineOfSight(enemy);
        Vector heading = delta.clone().setY(0);
        if (heading.lengthSquared() > .001) heading.normalize();
        else heading.zero();
        if (flee) heading.multiply(-1);
        else if (!clear || rangeSquared <= 4) heading.zero();
        else if (rangeSquared < 9) heading.multiply(.35);

        boolean dive = !flee && clear && enemy.isInWater() && delta.getY() < -1.25
                && bot.getRemainingAir() > 140;
        // NMS consumes the sign of Y as swim input. Stop rising once the eyes clear the water.
        boolean rise = bot.isUnderWater() || delta.getY() > .8 || bot.getVelocity().getY() < -.08;
        movement.setSprinting(false);
        movement.steer(heading.clone().setY(dive ? -1 : rise ? 1 : 0), false);
        if (flee) look(eye.clone().add(heading));
        else {
            look(enemy.getEyeLocation());
            if (clear && rangeSquared <= 9 && rangeSquared > .001 && eye.getDirection().dot(delta.normalize()) > .7
                    && bot.getAttackCooldown() >= .9f && tick - lastAttack >= 10) {
                handle.attack(enemy);
                handle.swingMainHand();
                lastAttack = tick;
            }
        }
        return null;
    }

    private void rotate(Player bot, Location target) {
        Location eye = bot.getEyeLocation();
        Vector desired = target.toVector().subtract(eye.toVector());
        if (desired.lengthSquared() < .001) return;
        desired.normalize();
        Vector current = eye.getDirection().normalize();
        double angle = Math.acos(Math.max(-1, Math.min(1, current.dot(desired))));
        double step = Math.min(angle, Math.toRadians(15));
        Vector next;
        if (angle <= step + 1e-9) next = desired;
        else {
            Vector axis = current.clone().crossProduct(desired);
            if (axis.lengthSquared() < 1e-12) {
                // Antipodal directions have no unique rotation plane.
                Vector reference = Math.abs(current.getY()) < .9 ? new Vector(0, 1, 0) : new Vector(1, 0, 0);
                axis = current.clone().crossProduct(reference);
            }
            axis.normalize();
            next = current.clone().multiply(Math.cos(step))
                    .add(axis.crossProduct(current.clone()).multiply(Math.sin(step))).normalize();
        }
        Location facing = eye.setDirection(next);
        handle.look(facing.getYaw(), facing.getPitch());
    }
    /** Uses the real player inventory and the standard cancellable placement event. */
    private static String placeBuildingBlock(Player bot, Block block, Material required) {
        int slot = -1;
        for (int i = 0; i < bot.getInventory().getStorageContents().length; i++) {
            ItemStack candidate = bot.getInventory().getItem(i);
            if (AiItemPolicy.ordinary(candidate) && (required != null ? candidate.getType() == required
                    : candidate.getType() == Material.COBBLESTONE || candidate.getType() == Material.DIRT
                    || candidate.getType().name().endsWith("_PLANKS"))) { slot = i; break; }
        }
        if (slot < 0) return "NO_BUILDING_MATERIAL";
        // Never place into another entity's space.
        BoundingBox occupied = new BoundingBox(block.getX(), block.getY(), block.getZ(), block.getX() + 1, block.getY() + 1, block.getZ() + 1);
        for (Entity entity : block.getWorld().getNearbyEntities(occupied)) {
            if (entity.isValid()) return "BUILD_OCCUPIED";
        }
        Block against = null;
        for (BlockFace face : new BlockFace[]{BlockFace.DOWN, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP}) {
            Block candidate = block.getRelative(face);
            if (candidate.getWorld().isChunkLoaded(candidate.getX() >> 4, candidate.getZ() >> 4)
                    && candidate.getType().isSolid()) { against = candidate; break; }
        }
        if (against == null) return "BUILD_NO_SUPPORT";
        if (slot >= 9) {
            int handSlot = bot.getInventory().getHeldItemSlot();
            ItemStack hand = bot.getInventory().getItem(handSlot), material = bot.getInventory().getItem(slot);
            bot.getInventory().setItem(handSlot, material); bot.getInventory().setItem(slot, hand); slot = handSlot;
        } else bot.getInventory().setHeldItemSlot(slot);
        ItemStack item = bot.getInventory().getItemInMainHand().clone();
        Material placed = required == Material.WHEAT_SEEDS ? Material.WHEAT : item.getType();
        BlockCanBuildEvent canBuild = new BlockCanBuildEvent(block, bot, placed.createBlockData(), true, EquipmentSlot.HAND);
        Bukkit.getPluginManager().callEvent(canBuild);
        if (!canBuild.isBuildable()) return "BUILD_DENIED";
        if ((!block.getType().isAir() && !block.isReplaceable()) || bot.getInventory().getHeldItemSlot() != slot
                || !bot.getInventory().getItemInMainHand().equals(item)) return "BUILD_MATERIAL_CHANGED";
        BlockState previous = block.getState();
        block.setType(placed, false);
        BlockPlaceEvent event = new BlockPlaceEvent(block, previous, against, item.clone(), bot, true, EquipmentSlot.HAND);
        try { Bukkit.getPluginManager().callEvent(event); }
        catch (RuntimeException | LinkageError failure) {
            if (block.getType() == placed) previous.update(true, false);
            throw failure;
        }
        if (event.isCancelled() || !event.canBuild()) {
            if (block.getType() == placed) previous.update(true, false);
            return "BUILD_DENIED";
        }
        // Respect plugins which replace the block or the held stack during the event.
        if (block.getType() != placed) return "BUILD_CHANGED";
        ItemStack held = bot.getInventory().getItemInMainHand();
        if (bot.getInventory().getHeldItemSlot() != slot || !held.isSimilar(item) || held.getAmount() < 1) { previous.update(true, false); return "BUILD_MATERIAL_CHANGED"; }
        if (held.getAmount() == 1) bot.getInventory().setItemInMainHand(null);
        else { held.setAmount(held.getAmount() - 1); bot.getInventory().setItemInMainHand(held); }
        bot.swingMainHand();
        return null;
    }
    /** Starts native item use; the fake player's tick completes consumption and its server events. */
    private static boolean beginEating(Player bot) {
        var inventory = bot.getInventory();
        int slot = -1, best = 0;
        for (int i = 0; i < inventory.getStorageContents().length; i++) {
            ItemStack item = inventory.getItem(i);
            int value = AiItemPolicy.ordinary(item) ? nutrition(item) : 0;
            if (value > best) { best = value; slot = i; }
        }
        if (slot < 0 || bot.getFoodLevel() >= 20) return false;
        int handSlot = inventory.getHeldItemSlot();
        if (slot < 9) {
            inventory.setHeldItemSlot(slot); handSlot = slot;
        } else {
            ItemStack oldHand = inventory.getItem(handSlot), food = inventory.getItem(slot);
            inventory.setItem(handSlot, food); inventory.setItem(slot, oldHand);
        }
        ItemStack original = inventory.getItemInMainHand().clone();
        PlayerInteractEvent event = new PlayerInteractEvent(bot, Action.RIGHT_CLICK_AIR, original.clone(), null, BlockFace.SELF, EquipmentSlot.OFF_HAND);
        Bukkit.getPluginManager().callEvent(event);
        if (!bot.isValid() || bot.isDead() || event.useItemInHand() == Event.Result.DENY || inventory.getHeldItemSlot() != handSlot
                || !inventory.getItemInMainHand().equals(original)) return false;
        bot.startUsingItem(EquipmentSlot.HAND);
        if (!bot.hasActiveItem() || bot.getActiveItemRemainingTime() <= 0) {
            if (bot.hasActiveItem()) bot.clearActiveItem();
            return false;
        }
        return true;
    }
    static int nutrition(ItemStack item) {
        if (item == null || item.getType().isAir()) return 0;
        Material type = item.getType();
        if (isHarmfulFood(type)) return 0;
        if (item.hasItemMeta()) {
            var meta = item.getItemMeta();
            if (meta != null && meta.hasFood()) {
                return Math.max(1, meta.getFood().getNutrition());
            }
        }
        return nutrition(type);
    }
    static int nutrition(Material material) {
        if (isHarmfulFood(material)) return 0;
        return switch (material) {
            case COOKED_BEEF, COOKED_PORKCHOP, PUMPKIN_PIE -> 8;
            case COOKED_CHICKEN, COOKED_MUTTON, COOKED_SALMON, GOLDEN_CARROT -> 6;
            case BREAD, BAKED_POTATO, COOKED_RABBIT, COOKED_COD -> 5;
            case APPLE, GOLDEN_APPLE, ENCHANTED_GOLDEN_APPLE -> 4;
            case CARROT, BEEF, PORKCHOP, RABBIT -> 3;
            case MUTTON, CHICKEN, COD, SALMON, MELON_SLICE, SWEET_BERRIES, GLOW_BERRIES, COOKIE -> 2;
            default -> material.isEdible() ? 2 : 0;
        };
    }
    private static boolean isHarmfulFood(Material material) {
        return switch (material) {
            case ROTTEN_FLESH, SPIDER_EYE, PUFFERFISH, POISONOUS_POTATO, SUSPICIOUS_STEW, CHORUS_FRUIT -> true;
            default -> false;
        };
    }
}
