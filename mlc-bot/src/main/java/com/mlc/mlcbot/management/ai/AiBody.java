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
    enum Task { IDLE, MOVE, CHOP_WOOD, MINE_STONE, BUILD_SHELTER, PLACE_TABLE, CRAFT, FIGHT, FLEE, SHIELD, EAT, SURFACE }
    private final VirtualPlayerAdapter handle;
    private final AiBotEntities combat;
    private final BotNavigator navigator = new BotNavigator();
    private Task task = Task.IDLE;
    private UUID taskId;
    private UUID taskRequester;
    record TaskResult(UUID id, String task, UUID requester, String target, String resourceKey, String status, String outcome) { }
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
    private boolean selectedTool, hunting, eatingStarted, pvpActive, emergency;
    private int foodSlot, foodLevelBefore;
    private ItemStack foodBefore;
    private String gesture;
    private long gestureStarted, currentTick, typingUntil;
    private UUID typingFocus;
    AiBody(VirtualPlayerAdapter handle, AiBotEntities combat) { this.handle = handle; this.combat = combat; }
    String task() { return task.name(); }
    String taskDescription() { return taskId == null ? task.name() : task.name() + " id=" + taskId; }
    boolean idle() { return task == Task.IDLE && currentTick >= typingUntil; }
    boolean inCombat() { return task == Task.FIGHT || task == Task.FLEE || task == Task.SHIELD; }
    boolean surfacing() { return task == Task.SURFACE; }
    boolean emergency() { return emergency; }
    void stop() { stop("INTERRUPTED"); }
    void cancel() { stop("CANCELLED"); }
    private void stop(String outcome) {
        if (!advancing && taskId != null) enqueueResult(currentResult(outcome, outcome));
        if (pvpActive) { pvpActive = false; combat.stopCombat(handle.uniqueId()); }
        hunting = false; emergency = false; gaze = null;
        if ((task == Task.SHIELD || task == Task.EAT) && handle.player().hasActiveItem()) handle.player().clearActiveItem();
        handle.player().setSprinting(false); building.clear(); task = Task.IDLE; taskId = null; taskRequester = null;
        destination = null; target = null; moveTarget = null; navigator.stop(); handle.steer(new Vector(), false);
    }
    private void begin(Task next) { task = next; taskId = UUID.randomUUID(); }
    UUID taskId() { return taskId; }
    void taskRequester(UUID requester) { taskRequester = requester; }
    void move(Location at, long tick) { move(at, tick, false); }
    void move(Location at, long tick, boolean sprint) {
        stop(); begin(Task.MOVE); destination = at.clone(); started = lastProgress = tick; previous = handle.player().getLocation();
        taskTimeLimit = Math.min(2400, 900 + (long) (previous.distance(at) * 12));
        handle.player().setSprinting(sprint && handle.player().getFoodLevel() > 6);
    }
    void follow(LivingEntity entity, long tick, boolean sprint) {
        move(entity.getLocation(), tick, sprint); moveTarget = entity.getUniqueId(); lastTargetSeen = tick;
        taskTimeLimit = 2400;
    }
    void gather(AiPerception.BlockSeen block, boolean wood, long tick) {
        Player bot = handle.player(); stop();
        begin(wood ? Task.CHOP_WOOD : Task.MINE_STONE);
        taskTimeLimit = 900;
        breakProgress = 0; selectedTool = false;
        blockX = block.x(); blockY = block.y(); blockZ = block.z(); expectedBlock = block.material();
        destination = new Location(bot.getWorld(), blockX + .5, blockY, blockZ + .5);
        started = lastProgress = tick; previous = bot.getLocation();
    }
    boolean fight(UUID id, boolean flee, long tick) {
        if (task == (flee ? Task.FLEE : Task.FIGHT) && id.equals(target)) return true;
        stop(); begin(flee ? Task.FLEE : Task.FIGHT); target = id; started = lastProgress = tick;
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
    String buildShelter(long tick) {
        Player bot = handle.player();
        Location center = bot.getLocation().getBlock().getLocation();
        List<Location> planned = new ArrayList<>();
        // Build a two-block-high wall with a doorway, then attach the roof to it.
        for (int y = 0; y <= 1; y++) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if ((Math.abs(x) == 1 || Math.abs(z) == 1) && !(x == 0 && z == 1)) planned.add(center.clone().add(x, y, z));
        }
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x != 0 || z != 0) planned.add(center.clone().add(x, 2, z));
        }
        planned.add(center.clone().add(0, 2, 0));
        boolean sameOrigin = shelterOrigin != null && shelterOrigin.equals(center);
        List<Location> remaining = new ArrayList<>();
        for (Location at : planned) {
            if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                    || !at.getWorld().getWorldBorder().isInside(at) || at.distanceSquared(bot.getEyeLocation()) > 25) return "BUILD_TARGET_INVALID";
            Block block = at.getBlock();
            BlockData previous = sameOrigin ? shelterPlaced.get(at) : null;
            if (previous != null && previous.equals(block.getBlockData())) continue;
            if (!block.getType().isAir()) return "BUILD_BLOCKED";
            BoundingBox occupied = new BoundingBox(at.getX(), at.getY(), at.getZ(), at.getX() + 1, at.getY() + 1, at.getZ() + 1);
            if (at.getWorld().getNearbyEntities(occupied).stream().anyMatch(Entity::isValid)) return "BUILD_OCCUPIED";
            remaining.add(at);
        }
        int materials = 0;
        for (ItemStack item : bot.getInventory().getStorageContents()) {
            if (item != null && (item.getType() == Material.COBBLESTONE || item.getType() == Material.DIRT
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
        stop(); begin(Task.SURFACE); started = tick; taskTimeLimit = 240;
        emergency = true;
        look(handle.eyeLocation().add(0, 3, 0));
    }
    void eat(long tick) {
        stop(); begin(Task.EAT); started = tick; taskTimeLimit = 100;
        Player bot = handle.player();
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
    /** Returns a P2 completion/failure description when a task ends. */
    TaskResult tick(long tick) {
        TaskResult snapshot = currentResult("", "");
        String outcome;
        advancing = true;
        try { outcome = advance(tick); } finally { advancing = false; }
        if (outcome == null) return taskResults.pollFirst();
        boolean success = outcome.equals("ARRIVED") || outcome.equals("GATHERED_BLOCK") || outcome.equals("ATE_FOOD")
                || outcome.equals("BREATHED") || outcome.equals("ESCAPED") || outcome.equals("SHIELD_FINISHED")
                || outcome.equals("HUNT_FINISHED") || outcome.equals("FOLLOW_FINISHED") || outcome.equals("SHELTER_BUILT")
                || outcome.equals("CRAFTING_TABLE_PLACED") || outcome.startsWith("CRAFTED_");
        enqueueResult(new TaskResult(snapshot.id(), snapshot.task(), snapshot.requester(), snapshot.target(), snapshot.resourceKey(),
                success ? "SUCCEEDED" : "FAILED", outcome));
        return taskResults.pollFirst();
    }
    private TaskResult currentResult(String status, String outcome) {
        String taskTarget = task == Task.BUILD_SHELTER ? "SHELTER_PLACED=" + shelterPlaced.size()
                : target != null ? target.toString() : moveTarget != null ? moveTarget.toString()
                : destination == null ? "" : "LOCATION";
        String resource = task == Task.CHOP_WOOD || task == Task.MINE_STONE
                ? resourceKey(handle.player().getWorld().getUID(), blockX, blockY, blockZ) : "";
        return new TaskResult(taskId, task.name(), taskRequester, taskTarget, resource, status, outcome);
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
        if (tick - started > taskTimeLimit) {
            boolean followed = task == Task.MOVE && moveTarget != null;
            stop(); return followed ? "FOLLOW_FINISHED" : "TASK_TIMEOUT";
        }
        if (task == Task.SURFACE) {
            Material eyeBlock = bot.getEyeLocation().getBlock().getType();
            boolean submerged = eyeBlock == Material.WATER || eyeBlock == Material.BUBBLE_COLUMN;
            if (!submerged || bot.getRemainingAir() >= bot.getMaximumAir() * .8) { stop(); return "BREATHED"; }
            handle.steer(new Vector(), true);
            return null;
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
            boolean table = craftTable != null && craftTable.getWorld().equals(bot.getWorld())
                    && craftTable.getWorld().isChunkLoaded(craftTable.getBlockX() >> 4, craftTable.getBlockZ() >> 4)
                    && craftTable.getBlock().getType() == Material.CRAFTING_TABLE
                    && bot.getEyeLocation().distanceSquared(craftTable.clone().add(.5,.5,.5)) <= 25
                    && AiPerception.visibleBlock(bot.getEyeLocation(), craftTable.getBlock());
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
                if (!block.getType().isAir() || !block.getRelative(BlockFace.DOWN).getType().isSolid()
                        || !AiPerception.visible(bot.getEyeLocation(), at.clone().add(.5, .5, .5))) continue;
                String outcome = placeBuildingBlock(bot, block, Material.CRAFTING_TABLE);
                if ("BUILD_OCCUPIED".equals(outcome) || "BUILD_NO_SUPPORT".equals(outcome)) continue;
                if (outcome == null) lastPlacedTable = at.clone();
                stop(); return outcome == null ? "CRAFTING_TABLE_PLACED" : outcome;
            }
            stop(); return "NO_TABLE_PLACEMENT";
        }
        if (task == Task.BUILD_SHELTER) {
            if (building.isEmpty()) { shelterPlaced.clear(); shelterOrigin = null; stop(); return "SHELTER_BUILT"; }
            if (tick - lastPlacement < 10) return null;
            lastPlacement = tick;
            Location target = building.removeFirst();
            if (!target.getWorld().equals(bot.getWorld()) || !target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)
                    || !target.getWorld().getWorldBorder().isInside(target) || target.distanceSquared(bot.getEyeLocation()) > 25) { stop(); return "BUILD_TARGET_INVALID"; }
            Block block = target.getBlock();
            if (!block.getType().isAir() || !AiPerception.visible(bot.getEyeLocation(), target.clone().add(.5, .5, .5))) { stop(); return "BUILD_BLOCKED"; }
            String result = placeBuildingBlock(bot, block, null);
            if (result != null) { stop(); return result; }
            shelterPlaced.put(target.clone(), block.getBlockData().clone());
            return null;
        }
        if (task == Task.SHIELD) {
            Entity enemy = target == null ? null : Bukkit.getEntity(target);
            if (enemy instanceof LivingEntity living && enemy.isValid() && enemy.getWorld().equals(bot.getWorld()) && AiPerception.visible(bot.getEyeLocation(), living.getEyeLocation())) look(living.getEyeLocation());
            if (tick - started >= 60 || enemy == null || !enemy.isValid()) { stop(); return "SHIELD_FINISHED"; }
            return null;
        }
        if (task == Task.FIGHT || task == Task.FLEE) {
            Entity entity = target == null ? null : Bukkit.getEntity(target);
            if (!(entity instanceof LivingEntity enemy) || !enemy.isValid() || enemy.isDead()
                    || !enemy.getWorld().equals(bot.getWorld()) || bot.getLocation().distanceSquared(enemy.getLocation()) > 24 * 24
                    || !AiPerception.visible(bot.getEyeLocation(), enemy.getEyeLocation())) {
                boolean defeated = hunting && entity instanceof LivingEntity living && living.isDead();
                String result = defeated ? "HUNT_FINISHED" : hunting ? "HUNT_LOST" : "THREAT_LOST";
                stop(); return result;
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
                handle.steer(new Vector(), false);
                previous = bot.getLocation(); lastProgress = tick;
                if (tick - lastAttack >= 14) { handle.attack(enemy); handle.swingMainHand(); lastAttack = tick; }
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
                handle.steer(new Vector(), false);
                lastProgress = tick;
                return null;
            }
        }
        if (destination == null || !destination.getWorld().equals(bot.getWorld())) { stop(); return "TARGET_INVALID"; }
        if (task == Task.CHOP_WOOD || task == Task.MINE_STONE) {
            if (!bot.getWorld().isChunkLoaded(blockX >> 4, blockZ >> 4)) { stop(); return "TARGET_UNLOADED"; }
            Block block = bot.getWorld().getBlockAt(blockX, blockY, blockZ);
            Location center = block.getLocation().add(.5,.5,.5);
            if (!block.getType().name().equals(expectedBlock)) { stop(); return "TARGET_CHANGED"; }
            if (bot.getEyeLocation().distanceSquared(center) <= 16 && AiPerception.visibleBlock(bot.getEyeLocation(), block)) {
                handle.steer(new Vector(), false); look(center);
                if (!selectedTool) {
                    equipBestTool(bot, block); selectedTool = true;
                    if (!AiInventoryCapacity.canGather(bot, block)) { stop(); return "INVENTORY_FULL_OR_NO_DROPS"; }
                }
                float speed = block.getBreakSpeed(bot);
                if (Float.isFinite(speed) && speed > 0) breakProgress += Math.min(1, speed);
                if (tick % 6 == 0) bot.swingMainHand();
                if (breakProgress >= 1) {
                    if (!AiInventoryCapacity.canGather(bot, block)) { stop(); return "INVENTORY_FULL_OR_NO_DROPS"; }
                    boolean broken = bot.breakBlock(block); stop(); return broken ? "GATHERED_BLOCK" : "BREAK_DENIED";
                }
                return null;
            }
            breakProgress = 0;
        } else if (bot.getLocation().distanceSquared(destination) < 2.25) {
            if (task == Task.MOVE && moveTarget != null) {
                handle.steer(new Vector(), false);
                previous = bot.getLocation(); lastProgress = tick;
                return null;
            }
            stop(); return "ARRIVED";
        }
        walk(bot, destination, tick);
        if (movementBlocked(bot, tick)) { stop(); return "PATH_BLOCKED"; }
        return null;
    }
    private boolean movementBlocked(Player bot, long tick) {
        if (previous == null || previous.distanceSquared(bot.getLocation()) > .25) {
            previous = bot.getLocation(); lastProgress = tick;
        }
        return tick - lastProgress > 100;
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
            if (item != null && nutrition(item.getType()) > 0) return true;
        }
        return false;
    }
    private static void equipBestTool(Player bot, Block block) {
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
        Location at = bot.getLocation(); Vector direction = navigator.direction(at, goal, tick);
        if (direction.lengthSquared() > 0) look(at.clone().add(direction));
        handle.steer(direction, navigator.shouldJump(at));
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
            if (candidate != null && (required != null ? candidate.getType() == required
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
        BlockCanBuildEvent canBuild = new BlockCanBuildEvent(block, bot, item.getType().createBlockData(), true, EquipmentSlot.HAND);
        Bukkit.getPluginManager().callEvent(canBuild);
        if (!canBuild.isBuildable()) return "BUILD_DENIED";
        if (!block.getType().isAir() || bot.getInventory().getHeldItemSlot() != slot
                || !bot.getInventory().getItemInMainHand().equals(item)) return "BUILD_MATERIAL_CHANGED";
        BlockState previous = block.getState();
        block.setType(item.getType(), false);
        BlockPlaceEvent event = new BlockPlaceEvent(block, previous, against, item.clone(), bot, true, EquipmentSlot.HAND);
        try { Bukkit.getPluginManager().callEvent(event); }
        catch (RuntimeException | LinkageError failure) {
            if (block.getType() == item.getType()) previous.update(true, false);
            throw failure;
        }
        if (event.isCancelled() || !event.canBuild()) {
            if (block.getType() == item.getType()) previous.update(true, false);
            return "BUILD_DENIED";
        }
        // Respect plugins which replace the block or the held stack during the event.
        if (block.getType() != item.getType()) return "BUILD_CHANGED";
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
            int value = item == null ? 0 : nutrition(item.getType());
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
        PlayerInteractEvent event = new PlayerInteractEvent(bot, Action.RIGHT_CLICK_AIR, original.clone(), null, BlockFace.SELF, EquipmentSlot.HAND);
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
    static int nutrition(Material material) {
        return switch (material) {
            case BREAD, BAKED_POTATO, COOKED_RABBIT -> 5;
            case APPLE -> 4;
            case CARROT, BEEF, PORKCHOP, RABBIT -> 3;
            case MUTTON -> 2;
            case COOKED_BEEF, COOKED_PORKCHOP -> 8;
            case COOKED_CHICKEN, COOKED_MUTTON -> 6;
            default -> 0;
        };
    }
}
