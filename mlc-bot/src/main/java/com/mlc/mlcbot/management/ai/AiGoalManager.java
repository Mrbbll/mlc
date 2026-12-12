package com.mlc.mlcbot.management.ai;

import com.google.gson.Gson;
import java.util.*;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;

/** Main-thread goal state. Only value objects cross the save boundary. */
final class AiGoalManager {
    private static final Gson JSON = new Gson();
    enum Kind { GATHER, CRAFT, FOOD, HOME, SHELTER, STORE, EXPLORE, RECOVER, ASSIST, FARM, SLEEP, EQUIP, DELIVER }
    record Job(Kind kind, String key, int target, UUID owner, String source, int priority, int requested, boolean deliver) {
        Job(Kind kind, String key, int target, UUID owner, String source, int priority) {
            this(kind,key,target,owner,source,priority,target,false);
        }
        String label() { return kind + " " + key + (requested > 0 ? " ×" + requested : ""); }
        boolean order() { return owner != null || priority == 85; }
    }
    record Point(UUID world, int x, int y, int z) {
        static Point of(Location at) {
            return new Point(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
        }
        Location in(Player bot) {
            return bot.getWorld().getUID().equals(world) ? new Location(bot.getWorld(), x+.5, y, z+.5) : null;
        }
    }

    Job current;
    final List<Job> queue = new ArrayList<>();
    final Map<String, Point> places = new LinkedHashMap<>();
    final Map<String, Long> cooldown = new HashMap<>();
    boolean paused;
    String focus = "balanced", last = "";
    int successes;
    transient UUID action;
    transient long next;
    transient int retries;
    transient boolean prerequisite;
    transient boolean returning;
    transient boolean withdrew, spare;
    transient boolean relocated;
    transient int attempts;
    final List<Job> suspended = new ArrayList<>();
    final Map<String,AiMinePlan.Progress> shafts = new HashMap<>();
    transient AiResourceScript activeScript;

    String shaftKey() { return current.label() + "/" + current.owner(); }

    void rememberShaft() {
        if (current == null || activeScript == null) return;
        var progress = activeScript.progress();
        if (progress != null && AiMinePlan.supports(progress.resource())) shafts.put(shaftKey(),progress);
    }

    void attach(AiResourceScript script) {
        activeScript = script;
        script.resume(shafts.get(shaftKey()));
    }
    void cancelFirst() {
        var job = queue.removeFirst();
        suspended.remove(job);
        shafts.remove(job.label() + "/" + job.owner());
        cooldown.put(job.kind + "/" + job.key,System.currentTimeMillis()+60_000);
    }

    static AiGoalManager load(String value) {
        if (value != null) {
            try {
                var saved = JSON.fromJson(value, AiGoalManager.class);
                if (saved != null && saved.queue.size() <= 24 && saved.places != null && saved.cooldown != null)
                    return saved;
            } catch (RuntimeException ignored) { }
        }
        return new AiGoalManager();
    }
    String save() { rememberShaft(); return JSON.toJson(this); }
    Location place(String key, Player bot) {
        Point point = places.get(key);
        return point == null ? null : point.in(bot);
    }
    void mark(String key, Location at) { places.put(key, Point.of(at)); }
    void suspend() {
        rememberShaft();
        if (current != null) {
            queue.addFirst(current);
            if (!suspended.contains(current)) suspended.add(current);
        }
        clear();
    }
    private void clear() {
        activeScript = null;
        current = null;
        action = null;
        retries = 0;
        prerequisite = returning = withdrew = spare = relocated = false;
        attempts = 0;
        next = 0;
    }
    void finish(String reason, long now) {
        if (current == null) return;
        shafts.remove(shaftKey());
        boolean ok = reason == null;
        if (ok) successes++;
        last = current.label() + " " + (ok ? "完成" : reason);
        cooldown.put(current.kind + "/" + current.key, now + (ok ? 15_000 : 120_000));
        clear();
        next = now + 1500;
    }
    boolean offer(Job job) {
        if (queue.size() >= 16 || job.equals(current) || queue.contains(job)) return false;
        queue.add(job);
        return true;
    }
    private void suggest(Kind kind, String key, int amount, int score, long now) {
        if (cooldown.getOrDefault(kind + "/" + key, 0L) > now) return;
        if (queue.stream().noneMatch(j -> j.kind == kind && j.key.equals(key)))
            offer(new Job(kind, key, amount, null, "自主", score));
    }
    int weight(ConfigurationSection config, Player bot, String type, int score) {
        double base = config.getDouble("autonomy.weights." + type, 1);
        double value = config.getDouble("autonomy.players." + bot.getName() + "." + type, base);
        return (int)Math.clamp(score * value * (type.equals(focus) ? 1.5 : 1), 0, 76);
    }
    void select(Player bot, ConfigurationSection config, long now, boolean night, boolean full) {
        cooldown.values().removeIf(until -> until <= now);
        suspended.retainAll(queue);
        queue.removeIf(j -> !suspended.contains(j) && !j.order() && j.kind != Kind.RECOVER && j.kind != Kind.ASSIST);
        if (config.getBoolean("autonomy.enabled", true)) {
            int food = foodStock(bot);
            boolean home = place("home", bot) != null;
            if (food < 8 && (food == 0 || bot.getFoodLevel() > 12 || config.getBoolean("behavior.auto-eat",true))) suggest(Kind.FOOD, "food", 8, food == 0 && bot.getFoodLevel() <= 12 ? 96 : 54, now);
            if (full && home) suggest(Kind.STORE, "warehouse", 0, 92, now);
            if (night && home) {
                if (place("home", bot).distanceSquared(bot.getLocation()) > 16) suggest(Kind.HOME, "home", 0, 74, now);
                else if (AiFacilities.findNearestBed(bot.getLocation(), 8) != null) suggest(Kind.SLEEP, "bed", 0, 73, now);
            }
            if (!home) suggest(Kind.SHELTER, "home", 0, weight(config, bot, "building", night ? 73 : 49), now);
            else if (place("warehouse", bot) == null) suggest(Kind.STORE, "warehouse", 0, weight(config, bot, "building", 48), now);
            int tier = tier(bot, false);
            if (tier < 3 || tier(bot, true) < tier) {
                Material pick = pick(Math.min(3, tier + 1));
                suggest(Kind.CRAFT, pick.name(), count(bot,pick)+1, 69, now);
            }
            if (tier >= 3 && count(bot,Material.DIAMOND) < 10)
                suggest(Kind.GATHER, "DIAMOND_ORE", 10, weight(config, bot, "mining", 47), now);
            if (tier >= 3) {
                var armor = bot.getInventory().getArmorContents();
                Material[] pieces = {Material.IRON_BOOTS,Material.IRON_LEGGINGS,Material.IRON_CHESTPLATE,Material.IRON_HELMET};
                for (int slot : new int[]{2,1,3,0}) {
                    if (armor[slot] != null && !armor[slot].getType().isAir()) continue;
                    suggest(Kind.EQUIP, pieces[slot].name(), 1, weight(config,bot,"mining",50), now);
                    break;
                }
            }
            if (bot.getInventory().contains(Material.WHEAT_SEEDS))
                suggest(Kind.FARM,"wheat",0,weight(config,bot,"farming",45),now);
            suggest(Kind.EXPLORE, "explore", 0, weight(config, bot, "exploration", 34), now);
        }
        current = queue.stream().filter(j -> j.priority > 0).max(Comparator.comparingInt(j -> j.priority + (suspended.contains(j) ? 4 : 0))).orElse(null);
        queue.remove(current);
        suspended.remove(current);
        next = now + 3000;
    }

    static int foodStock(Player bot) {
        int food = 0;
        for (ItemStack stack : bot.getInventory().getStorageContents())
            if (AiItemPolicy.ordinary(stack) && AiBody.nutrition(stack) > 0) food += stack.getAmount();
        return food;
    }

    static int count(Player bot, Material item) { return AiResourceHelper.countMaterialInInventory(bot,item); }
    static Material pick(int tier) {
        return switch (tier) {
            case 1 -> Material.WOODEN_PICKAXE;
            case 2 -> Material.STONE_PICKAXE;
            default -> Material.IRON_PICKAXE;
        };
    }
    static int required(String key) {
        return switch (key) {
            case "DIAMOND_ORE","GOLD_ORE","EMERALD_ORE","REDSTONE_ORE" -> 3;
            case "IRON_CHESTPLATE","IRON_HELMET","IRON_BOOTS","IRON_LEGGINGS","IRON_PICKAXE","IRON_INGOT" -> 2;
            case "IRON_ORE","COPPER_ORE","LAPIS_ORE" -> 2;
            case "STONE","COAL_ORE","STONE_PICKAXE","FURNACE" -> 1;
            default -> 0;
        };
    }
    static int tier(Player bot, boolean durable) {
        int tier = 0;
        for (ItemStack stack : bot.getInventory().getStorageContents()) {
            if (stack == null || stack.getType().isAir()) continue;
            if (durable && stack.getItemMeta() instanceof Damageable damage
                    && damage.getDamage() >= stack.getType().getMaxDurability() * .85) continue;
            tier = Math.max(tier, switch (stack.getType()) {
                case WOODEN_PICKAXE, GOLDEN_PICKAXE -> 1;
                case STONE_PICKAXE, COPPER_PICKAXE -> 2;
                case IRON_PICKAXE, DIAMOND_PICKAXE, NETHERITE_PICKAXE -> 3;
                default -> 0;
            });
        }
        return tier;
    }
}
