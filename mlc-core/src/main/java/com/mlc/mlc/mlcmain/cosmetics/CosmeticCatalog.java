package com.mlc.mlc.mlcmain.cosmetics;

import net.kyori.adventure.key.Key;
import org.bukkit.Material;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * mlccosmetics 时装目录（背饰、光环、脚步/拖尾）。
 */
public final class CosmeticCatalog {
    public static final String NAMESPACE = "mlccosmetics";

    public enum SlotType {
        BACK("back", "背饰"),
        AURA("aura", "光环"),
        TRAIL("trail", "脚步");

        private final String key;
        private final String displayName;

        SlotType(String key, String displayName) {
            this.key = key;
            this.displayName = displayName;
        }

        public String key() {
            return key;
        }

        public String displayName() {
            return displayName;
        }

        public static SlotType parse(String input) {
            if (input == null) return null;
            return switch (input.trim().toLowerCase(Locale.ROOT)) {
                case "back", "backs", "背饰" -> BACK;
                case "aura", "auras", "光环" -> AURA;
                case "trail", "trails", "脚步" -> TRAIL;
                default -> null;
            };
        }
    }

    public record BackCosmetic(
            String id,
            String displayName,
            String defaultModel,
            String sneakModel,
            boolean dyeable
    ) {
        public Key modelKey(boolean sneaking) {
            return Key.key(NAMESPACE, "back/" + (sneaking ? sneakModel : defaultModel));
        }
    }

    public enum AuraStyle {
        CHERRY_RAIN,
        PALE_PETALS,
        FROST_SNOW,
        SPORE_RAIN,
        OBSIDIAN_TEARS,
        HONEY_DEW,
        RISING_EMBER,
        SOUL_ASCEND,
        COPPER_BLAZE,
        STARLIGHT_RISE,
        ARCANE_ENCHANT,
        TRIAL_SPARK
    }

    public record AuraCosmetic(
            String id,
            String displayName,
            Material icon,
            boolean rising,
            AuraStyle style
    ) {
    }

    public enum TrailStyle {
        FLAME_STEP,
        SOUL_STEP,
        COPPER_STEP,
        FROST_STEP,
        CHERRY_STEP,
        STAR_STEP,
        MAGIC_STEP,
        SPARK_STEP,
        HEART_STEP,
        NOTE_STEP
    }

    public record TrailCosmetic(
            String id,
            String displayName,
            Material icon,
            TrailStyle style
    ) {
    }

    public static final List<BackCosmetic> BACKS = List.of(
            back("apex_predator_cloak/default", "Apex 掠食者披风", true),
            back("aquatank/default", "深海潜水箱", true),
            back("arcane_1_cloak/default", "奥术初级披风", false),
            back("arcane_2_cloak/default", "奥术进阶披风", false),
            back("arcane_anomaly_back/default", "奥术异象核心", false),
            back("arcane_aqua_cloak/default", "奥术潮汐披风", false),
            back("arcane_peacock_tail/default", "奥术孔雀尾羽", false),
            back("art_easel/default", "画家画架", true),
            back("baby_cthulhu/default", "迷你克苏鲁", true),
            back("beetle_wings/default", "甲虫鞘翅", true),
            back("blossom_wisp_jar/default", "花灵提灯罐", true),
            back("boogey_arms/default", "幽灵多臂", true),
            back("brain_capsule/default", "脑波培养舱", true),
            back("burger_backpack/default", "汉堡背包", true),
            back("butterfly_wings/default", "蝴蝶之翼", true),
            back("candelabra/default", "黄金烛台", false),
            back("candy_contraption/default", "糖果发条机", true),
            back("choco_cloak/default", "巧克力披风", true),
            back("climbers_pack/default", "登山行囊", true),
            back("clown_buddy/pyrotechnic", "烟火小丑伙伴", true),
            back("construction_pack/default", "工程工具包", true),
            back("cosmic_wings/default", "星辰之翼", true),
            back("crab_back/lovecraft", "古神蟹背甲", true),
            back("crystal_ice_cape/default", "晶冰披风", false),
            back("cyber_back/default", "赛博推进器", true),
            back("cyber_guitar/default", "赛博电吉他", true),
            back("explorers_backpack/default", "探险家背包", false),
            back("explorers_backpack/floral", "探险家背包 · 花海", true),
            back("fairy_wings/default", "精灵彩翼", false),
            back("floral_cape/default", "繁花披风", true),
            back("floral_vase/default", "鲜花背篓", true),
            back("flower_back/default", "向阳花背饰", true),
            back("flower_tapestry/default", "花卉挂毯披风", false),
            back("forest_wings/default", "森灵之翼", true),
            back("frost_dragon_wings/default", "冰霜龙翼", true),
            back("game_buddy/default", "掌机小搭档", true),
            back("gilded_serpents/default", "鎏金双蛇", false),
            back("griddle_pack/golden", "黄金煎烤背包", false),
            back("guardian_back/radiant", "圣光守护背饰", false),
            back("guardian_back/revenant", "亡魂守护背饰", false),
            back("halloween_cloak/default", "万圣南瓜披风", true),
            back("holo_wings/default", "全息光翼", false),
            back("infernal_wings/default", "炼狱魔翼", true),
            back("jellyfish_tendrils/default", "水母触须", true),
            back("jester_king_cloak/default", "小丑王披风", true),
            back("jolly_gifts/default", "节日礼盒堆", true),
            back("lagoon_tail/default", "礁湖鱼尾", true),
            back("lantern/void", "虚空提灯", true),
            back("leafy_wings/default", "绿叶之翼", false),
            back("lifebuoy/default", "救生圈", true),
            back("lil_gummi/default", "小软糖背包", true),
            back("lobster_tail/default", "龙虾尾", false),
            back("mcc_backpack/default", "MCC 纪念背包", false),
            back("mini_aquarium/default", "迷你水族箱", true),
            back("munchflower_leaf/default", "食人花绿叶", true),
            back("new_abnormal_wings/default", "异象羽翼", false),
            back("oni_armor/cursed", "咒怨鬼铠背饰", true),
            back("oni_back_scifi/default", "科幻鬼面背甲", false),
            back("penguin_back/default", "小企鹅背包", true),
            back("pirate_octopus_back/default", "海盗章鱼背包", true),
            back("poseidons_cloak/default", "波塞冬海披风", true),
            back("prickly_pal/default", "仙人掌伙伴", true),
            back("prospectors_pack/default", "淘金者行囊", false),
            back("rat_tail/default", "鼠尾挂饰", false),
            back("raven_back/default", "渡鸦黑翼", true),
            back("recon_drone/default", "侦察无人机", true),
            back("robo_spider_back/default", "机械蛛腿", true),
            back("robocat_tail/default", "机械猫尾", true),
            back("royal_cloak/radiant", "皇家披风 · 圣光", false),
            back("royal_cloak/revenant", "皇家披风 · 亡魂", false),
            back("scavenger_king_jr/default", "拾荒小王背饰", true),
            back("scientist_back/default", "疯狂科学罐", true),
            back("scrap_cloak/default", "废土披风", true),
            back("scuba_tank/default", "双筒氧气瓶", true),
            back("server_rack/default", "服务器机柜", false),
            back("shark_tail/default", "鲨鱼尾", true),
            back("shark_tail/lovecraft", "古神鲨鱼尾", true),
            back("ship_wheel_ashen/default", "灰烬船舵", false),
            back("singularity_core/default", "奇点核心", true),
            back("snowtube/default", "雪圈", true),
            back("spider_claws/default", "蜘蛛利爪", true),
            back("star_sailors_tutu/default", "星航纱裙", true),
            back("style_shard_back/default", "棱晶碎片翼", false),
            back("swarm_basket/default", "蜂群花篮", true),
            back("tail_of_wisdom/default", "智慧九尾", true),
            back("tarkus_back/default", "重甲背盾", false),
            back("tentacle_cloak/default", "触手披风", true),
            back("toilet_jet/default", "火箭马桶背包", true),
            back("toxin_back_pod/default", "毒液反应舱", true),
            back("wasphive/default", "胡蜂巢背饰", false),
            back("watcher_pack/default", "守望者背包", true),
            back("wind_up_key/toybot", "发条钥匙", true),
            back("witches_cauldron/default", "女巫坩埚", true)
    );

    // 原版粒子光环：在玩家周围随机位置生成并上升或下降（非绕身旋转）
    public static final List<AuraCosmetic> AURAS = List.of(
            aura("cherry_blossom", "樱落花雨", Material.CHERRY_SAPLING, false, AuraStyle.CHERRY_RAIN),
            aura("pale_petals", "苍白落瓣", Material.PALE_OAK_SAPLING, false, AuraStyle.PALE_PETALS),
            aura("frost_snow", "霜雪纷飞", Material.SNOWBALL, false, AuraStyle.FROST_SNOW),
            aura("spore_rain", "幽林孢子雨", Material.SPORE_BLOSSOM, false, AuraStyle.SPORE_RAIN),
            aura("obsidian_tears", "泣曜星泪", Material.CRYING_OBSIDIAN, false, AuraStyle.OBSIDIAN_TEARS),
            aura("honey_dew", "鎏金蜜露", Material.HONEYCOMB, false, AuraStyle.HONEY_DEW),
            aura("rising_ember", "赤焰升腾", Material.BLAZE_POWDER, true, AuraStyle.RISING_EMBER),
            aura("soul_ascend", "幽冥魂火", Material.SOUL_LANTERN, true, AuraStyle.SOUL_ASCEND),
            aura("copper_blaze", "翠焰灵火", Material.OXIDIZED_COPPER, true, AuraStyle.COPPER_BLAZE),
            aura("starlight_rise", "星辉浮光", Material.END_ROD, true, AuraStyle.STARLIGHT_RISE),
            aura("arcane_enchant", "秘法铭文", Material.ENCHANTED_BOOK, true, AuraStyle.ARCANE_ENCHANT),
            aura("trial_spark", "试炼金焰", Material.TRIAL_KEY, true, AuraStyle.TRIAL_SPARK)
    );

    // 原版粒子脚步：各自独立粒子质感（无重复、无粉尘）
    public static final List<TrailCosmetic> TRAILS = List.of(
            trail("flame_step", "烈焰踏火", Material.FLINT_AND_STEEL, TrailStyle.FLAME_STEP),
            trail("soul_step", "冥火踏影", Material.SOUL_TORCH, TrailStyle.SOUL_STEP),
            trail("copper_step", "翠火流步", Material.COPPER_TORCH, TrailStyle.COPPER_STEP),
            trail("frost_step", "冰晶步履", Material.BLUE_ICE, TrailStyle.FROST_STEP),
            trail("cherry_step", "踏樱逐风", Material.PINK_PETALS, TrailStyle.CHERRY_STEP),
            trail("star_step", "踏星而行", Material.NETHER_STAR, TrailStyle.STAR_STEP),
            trail("magic_step", "奥术紫晶", Material.AMETHYST_SHARD, TrailStyle.MAGIC_STEP),
            trail("spark_step", "疾风电弧", Material.LIGHTNING_ROD, TrailStyle.SPARK_STEP),
            trail("heart_step", "心动足迹", Material.POPPY, TrailStyle.HEART_STEP),
            trail("note_step", "跃动音符", Material.NOTE_BLOCK, TrailStyle.NOTE_STEP)
    );

    private static final Map<String, BackCosmetic> BACK_BY_ID = BACKS.stream()
            .collect(Collectors.toMap(BackCosmetic::id, Function.identity()));
    private static final Map<String, AuraCosmetic> AURA_BY_ID = AURAS.stream()
            .collect(Collectors.toMap(AuraCosmetic::id, Function.identity()));
    private static final Map<String, TrailCosmetic> TRAIL_BY_ID = TRAILS.stream()
            .collect(Collectors.toMap(TrailCosmetic::id, Function.identity()));

    private CosmeticCatalog() {
    }

    private static BackCosmetic back(String model, String displayName, boolean dyeable) {
        return new BackCosmetic(model, displayName, model, model + "_sneak", dyeable);
    }

    private static AuraCosmetic aura(String id, String displayName, Material icon, boolean rising, AuraStyle style) {
        return new AuraCosmetic(id, displayName, icon, rising, style);
    }

    private static TrailCosmetic trail(String id, String displayName, Material icon, TrailStyle style) {
        return new TrailCosmetic(id, displayName, icon, style);
    }

    public static BackCosmetic findBack(String id) {
        return id == null ? null : BACK_BY_ID.get(id);
    }

    public static AuraCosmetic findAura(String id) {
        return id == null ? null : AURA_BY_ID.get(id);
    }

    public static TrailCosmetic findTrail(String id) {
        return id == null ? null : TRAIL_BY_ID.get(id);
    }

    public static boolean exists(SlotType slot, String id) {
        if (slot == null || id == null) return false;
        return switch (slot) {
            case BACK -> BACK_BY_ID.containsKey(id);
            case AURA -> AURA_BY_ID.containsKey(id);
            case TRAIL -> TRAIL_BY_ID.containsKey(id);
        };
    }

    public static List<String> idsFor(SlotType slot) {
        return switch (slot) {
            case BACK -> BACKS.stream().map(BackCosmetic::id).toList();
            case AURA -> AURAS.stream().map(AuraCosmetic::id).toList();
            case TRAIL -> TRAILS.stream().map(TrailCosmetic::id).toList();
        };
    }
}
