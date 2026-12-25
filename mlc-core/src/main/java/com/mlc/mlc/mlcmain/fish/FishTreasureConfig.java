package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.Mlc;
import com.mlc.mlc.mlcmain.hook.economy.Moneyfilemanager;
import com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 钓鱼奖励、鱼饵定价、图鉴阶梯里程碑与沉船宝箱配置服务（fish/treasure.yml）。
 */
public final class FishTreasureConfig {

    public static final NamespacedKey KEY_TREASURE_CHEST = new NamespacedKey(Mlc.instance, "fish_treasure");
    private static final String RESOURCE_PATH = "fish/treasure.yml";

    public record RecordBonusConfig(double firstServerRecord, double breakServerRecord) {
    }

    public record MilestoneReward(String id, int requiredCount, double money, int chests, String title) {
    }

    public record TreasureRewardEntry(String type, String id, double weight, int amountMin, int amountMax, String name) {
    }

    public record TreasureSettings(
            double baseChance,
            double luckBonusPerLevel,
            double perfectCatchBonus,
            double treasureBaitBonus,
            int rollsMin,
            int rollsMax,
            List<TreasureRewardEntry> rewards
    ) {
    }

    private static volatile RecordBonusConfig recordBonus = new RecordBonusConfig(25.0, 80.0);
    private static volatile Map<FishBait, Double> baitPrices = defaultBaitPrices();
    private static volatile List<MilestoneReward> milestones = defaultMilestones();
    private static volatile TreasureSettings treasureSettings = defaultTreasureSettings();

    private FishTreasureConfig() {
    }

    private static Map<FishBait, Double> defaultBaitPrices() {
        Map<FishBait, Double> map = new EnumMap<>(FishBait.class);
        for (FishBait bait : FishBait.values()) {
            map.put(bait, bait.defaultPrice());
        }
        return Map.copyOf(map);
    }

    private static List<MilestoneReward> defaultMilestones() {
        return List.of(
                new MilestoneReward("tier_20", 20, 150.0, 1, "初入渔门"),
                new MilestoneReward("tier_60", 60, 450.0, 2, "湖海游钓"),
                new MilestoneReward("tier_105", 105, 1000.0, 4, "垂钓宗师"),
                new MilestoneReward("tier_all", 151, 3500.0, 6, "万鱼图鉴全收集")
        );
    }

    private static TreasureSettings defaultTreasureSettings() {
        return new TreasureSettings(
                0.08, 0.02, 0.05, 0.22, 1, 2,
                List.of(
                        new TreasureRewardEntry("money", "", 30.0, 20, 55, "沉船钱袋"),
                        new TreasureRewardEntry("material", "DIAMOND", 16.0, 1, 3, "深海钻石"),
                        new TreasureRewardEntry("material", "HEART_OF_THE_SEA", 4.0, 1, 1, "海洋之心")
                )
        );
    }

    public static void initConfig() {
        if (Mlc.instance == null) return;
        File file = new File(Mlc.instance.getDataFolder(), RESOURCE_PATH);
        if (!file.exists()) {
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            Mlc.instance.saveResource(RESOURCE_PATH, false);
        }
    }

    public static boolean reload() {
        if (Mlc.instance == null) return false;
        initConfig();
        File file = new File(Mlc.instance.getDataFolder(), RESOURCE_PATH);
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
            RecordBonusConfig parsedBonus = parseRecordBonus(config.getConfigurationSection("record-bonus"));
            Map<FishBait, Double> parsedBaits = parseBaits(config.getConfigurationSection("baits"));
            List<MilestoneReward> parsedMilestones = parseMilestones(config.getConfigurationSection("milestones"));
            TreasureSettings parsedTreasure = parseTreasure(config.getConfigurationSection("treasure"));

            recordBonus = parsedBonus;
            baitPrices = parsedBaits;
            milestones = parsedMilestones;
            treasureSettings = parsedTreasure;
            return true;
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            Mlc.instance.getLogger().severe("无法加载 fish/treasure.yml，保留原有钓鱼奖励配置: " + e.getMessage());
            return false;
        }
    }

    private static RecordBonusConfig parseRecordBonus(ConfigurationSection section) {
        if (section == null) return recordBonus;
        double first = section.getDouble("first-server-record", 25.0);
        double broken = section.getDouble("break-server-record", 80.0);
        if (!Double.isFinite(first) || first < 0 || !Double.isFinite(broken) || broken < 0) {
            throw new IllegalArgumentException("record-bonus 金额必须 >= 0");
        }
        return new RecordBonusConfig(first, broken);
    }

    private static Map<FishBait, Double> parseBaits(ConfigurationSection section) {
        Map<FishBait, Double> map = new EnumMap<>(FishBait.class);
        for (FishBait bait : FishBait.values()) {
            double price = section != null ? section.getDouble(bait.id(), bait.defaultPrice()) : bait.defaultPrice();
            if (!Double.isFinite(price) || price < 0) {
                throw new IllegalArgumentException("baits." + bait.id() + " 价格必须 >= 0");
            }
            map.put(bait, BigDecimal.valueOf(price).setScale(2, RoundingMode.HALF_UP).doubleValue());
        }
        return Map.copyOf(map);
    }

    private static List<MilestoneReward> parseMilestones(ConfigurationSection section) {
        if (section == null) return defaultMilestones();
        List<MilestoneReward> list = new ArrayList<>();
        for (String key : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(key);
            if (entry == null) {
                throw new IllegalArgumentException("milestones." + key + " 必须是配置节点");
            }
            int required = entry.getInt("required", -1);
            double money = entry.getDouble("money", 0.0);
            int chests = entry.getInt("chests", 0);
            String title = entry.getString("title", key);
            if (required <= 0 || !Double.isFinite(money) || money < 0 || chests < 0) {
                throw new IllegalArgumentException("milestones." + key + " 参数无效");
            }
            list.add(new MilestoneReward(key, required, money, chests, title));
        }
        list.sort((a, b) -> Integer.compare(a.requiredCount(), b.requiredCount()));
        return List.copyOf(list);
    }

    private static TreasureSettings parseTreasure(ConfigurationSection section) {
        if (section == null) return defaultTreasureSettings();
        double baseChance = section.getDouble("base-chance", 0.08);
        double luckBonus = section.getDouble("luck-bonus-per-level", 0.02);
        double perfectBonus = section.getDouble("perfect-catch-bonus", 0.05);
        double baitBonus = section.getDouble("treasure-bait-bonus", 0.22);
        int rollsMin = section.getInt("rolls-min", 1);
        int rollsMax = section.getInt("rolls-max", 2);

        if (!Double.isFinite(baseChance) || baseChance < 0 || !Double.isFinite(luckBonus) || luckBonus < 0
                || !Double.isFinite(perfectBonus) || perfectBonus < 0 || !Double.isFinite(baitBonus) || baitBonus < 0) {
            throw new IllegalArgumentException("treasure 概率配置不能为负数");
        }
        if (rollsMin <= 0 || rollsMax < rollsMin) {
            throw new IllegalArgumentException("treasure rolls-min / rolls-max 无效");
        }

        ConfigurationSection rewardsSection = section.getConfigurationSection("rewards");
        if (rewardsSection == null) {
            throw new IllegalArgumentException("缺少 treasure.rewards 奖池配置");
        }

        List<TreasureRewardEntry> entries = new ArrayList<>();
        for (String key : rewardsSection.getKeys(false)) {
            ConfigurationSection entry = rewardsSection.getConfigurationSection(key);
            if (entry == null) {
                throw new IllegalArgumentException("treasure.rewards." + key + " 必须是配置节点");
            }
            String type = entry.getString("type", "").trim().toLowerCase(Locale.ROOT);
            String id = entry.getString("id", "").trim();
            double weight = entry.getDouble("weight", 1.0);
            int amountMin = entry.getInt("amount-min", 1);
            int amountMax = entry.getInt("amount-max", amountMin);
            String name = entry.getString("name", key);

            if (!Double.isFinite(weight) || weight <= 0 || amountMin <= 0 || amountMax < amountMin) {
                throw new IllegalArgumentException("treasure.rewards." + key + " 权重或数量区间无效");
            }
            switch (type) {
                case "money" -> { }
                case "material" -> {
                    Material mat = Material.matchMaterial(id.toUpperCase(Locale.ROOT));
                    if (mat == null || !mat.isItem() || mat.isAir()) {
                        throw new IllegalArgumentException("treasure.rewards." + key + " material 无效: " + id);
                    }
                    id = mat.name();
                }
                case "mlcitem" -> {
                    try {
                        Integer.parseInt(id);
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("treasure.rewards." + key + " mlcitem 编号无效: " + id);
                    }
                }
                case "bait" -> {
                    if (FishBait.byId(id) == null) {
                        throw new IllegalArgumentException("treasure.rewards." + key + " bait 无效: " + id);
                    }
                }
                default -> throw new IllegalArgumentException("treasure.rewards." + key + " type 无效: " + type);
            }
            entries.add(new TreasureRewardEntry(type, id, weight, amountMin, amountMax, name));
        }

        if (entries.isEmpty()) {
            throw new IllegalArgumentException("treasure.rewards 奖池不能为空");
        }
        return new TreasureSettings(baseChance, luckBonus, perfectBonus, baitBonus, rollsMin, rollsMax, List.copyOf(entries));
    }

    public static RecordBonusConfig recordBonus() {
        return recordBonus;
    }

    public static double baitPrice(FishBait bait) {
        return bait == null ? 0.0 : baitPrices.getOrDefault(bait, bait.defaultPrice());
    }

    public static List<MilestoneReward> milestones() {
        return milestones;
    }

    public static TreasureSettings treasureSettings() {
        return treasureSettings;
    }

    public static ItemStack createTreasureChest(int amount) {
        ItemStack item = ItemStack.of(Material.CHEST, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        meta.itemName(miniMessage.deserialize("<b><#ffd166>沉船宝箱"));
        meta.setTooltipStyle(NamespacedKey.fromString("mlc:mlc"));
        meta.setEnchantmentGlintOverride(true);
        meta.lore(List.of(
                miniMessage.deserialize("<!i><#aab8b0>从水底打捞上来的古老密封宝箱"),
                miniMessage.deserialize("<!i><#b8ffde>· <#d8e3dc>可能开出 " + FishItemFactory.MONEY_SPRITE
                        + "<#d8e3dc>、强化符文、属性核心或稀有渔具"),
                miniMessage.deserialize("<!i><#ffd166>» 手持右键立即开启")
        ));
        meta.getPersistentDataContainer().set(KEY_TREASURE_CHEST, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public static boolean isTreasureChest(ItemStack item) {
        if (item == null || item.getType() != Material.CHEST || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(KEY_TREASURE_CHEST, PersistentDataType.BYTE);
    }

    public static boolean rollTreasureDrop(int luckOfTheSea, boolean fullCrit, FishBait bait) {
        TreasureSettings s = treasureSettings;
        double chance = s.baseChance()
                + Math.max(0, luckOfTheSea) * s.luckBonusPerLevel()
                + (fullCrit ? s.perfectCatchBonus() : 0.0)
                + (bait == FishBait.TREASURE ? s.treasureBaitBonus() : 0.0);
        chance = Math.min(0.85, Math.max(0.0, chance));
        return ThreadLocalRandom.current().nextDouble() < chance;
    }

    public static void openTreasureChest(Player player) {
        TreasureSettings s = treasureSettings;
        int rolls = ThreadLocalRandom.current().nextInt(s.rollsMin(), s.rollsMax() + 1);
        List<String> summaryParts = new ArrayList<>();

        for (int i = 0; i < rolls; i++) {
            TreasureRewardEntry entry = pickReward(s.rewards());
            if (entry == null) continue;
            int amount = ThreadLocalRandom.current().nextInt(entry.amountMin(), entry.amountMax() + 1);
            switch (entry.type()) {
                case "money" -> {
                    if (depositMoney(player.getUniqueId(), amount)) {
                        summaryParts.add("<#ffd166>" + amount + " " + FishItemFactory.MONEY_SPRITE);
                    }
                }
                case "material" -> {
                    Material mat = Material.matchMaterial(entry.id());
                    if (mat != null) {
                        giveOrDrop(player, ItemStack.of(mat, amount));
                        summaryParts.add("<#b8ffde>" + entry.name() + " ×" + amount);
                    }
                }
                case "mlcitem" -> {
                    int itemId = Integer.parseInt(entry.id());
                    ItemStack template = Mlcitems.itemsmap != null ? Mlcitems.itemsmap.get(itemId) : null;
                    if (template != null) {
                        ItemStack drop = template.clone();
                        drop.setAmount(amount);
                        giveOrDrop(player, drop);
                        summaryParts.add("<#c77dff>" + entry.name() + " ×" + amount);
                    }
                }
                case "bait" -> {
                    FishBait bait = FishBait.byId(entry.id());
                    if (bait != null) {
                        giveOrDrop(player, bait.createItem(amount));
                        summaryParts.add(bait.colorTag() + bait.displayName() + " ×" + amount);
                    }
                }
            }
        }

        player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.8f, 1.15f);
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.55f, 1.5f);
        if (summaryParts.isEmpty()) {
            player.sendMessage(miniMessage.deserialize("<!i><#ffd166>[沉船宝箱] <#aab8b0>箱子里空空如也……"));
        } else {
            player.sendMessage(miniMessage.deserialize(
                    "<!i><#ffd166>★ [沉船宝箱] <#d8e3dc>你开启了宝箱，获得：" + String.join("<#71877a>、", summaryParts)
            ));
        }
    }

    private static TreasureRewardEntry pickReward(List<TreasureRewardEntry> pool) {
        if (pool.isEmpty()) return null;
        double totalWeight = 0.0;
        for (TreasureRewardEntry entry : pool) {
            totalWeight += entry.weight();
        }
        double roll = ThreadLocalRandom.current().nextDouble(totalWeight);
        double cursor = 0.0;
        for (TreasureRewardEntry entry : pool) {
            cursor += entry.weight();
            if (roll <= cursor) {
                return entry;
            }
        }
        return pool.getLast();
    }

    public static boolean depositMoney(UUID uid, double amount) {
        if (amount <= 0) return true;
        double current = Moneyfilemanager.getPlayerMoney(uid);
        double updated = BigDecimal.valueOf(current)
                .add(BigDecimal.valueOf(amount))
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
        if (!Double.isFinite(updated)) return false;
        return Moneyfilemanager.trySetPlayerMoney(uid, updated);
    }

    private static void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
        if (!leftover.isEmpty()) {
            Location loc = player.getLocation();
            for (ItemStack rest : leftover.values()) {
                player.getWorld().dropItemNaturally(loc, rest);
            }
        }
    }
}
