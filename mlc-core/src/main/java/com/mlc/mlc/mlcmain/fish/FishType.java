package com.mlc.mlc.mlcmain.fish;

import com.mlc.mlc.mlcmain.fish.FishSpecies.FishRarity;
import com.mlc.mlc.mlcmain.fish.FishSpecies.Habitat;
import com.mlc.mlc.mlcmain.fish.FishSpecies.TimeCondition;
import com.mlc.mlc.mlcmain.fish.FishSpecies.WeatherCondition;
import org.bukkit.Material;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * 内置鱼种默认枚举表（可被 fish.yml 覆盖价格、属性或禁用）。
 */
public enum FishType {

    // 通用水域
    RIVER_CARP("river_carp", "青背草鲤", Material.COD, FishRarity.COMMON,
            22, 55, 8.0, Habitat.ANY, TimeCondition.ANY, WeatherCondition.ANY,
            "最常见也最肥厚的淡水鱼，在各大水域都能轻松咬钩。"),
    SILVER_DACE("silver_dace", "银鳞雅罗鱼", Material.COD, FishRarity.COMMON,
            14, 34, 7.5, Habitat.ANY, TimeCondition.DAY, WeatherCondition.ANY,
            "阳光穿透水面时喜欢成群游弋，鳞片折射出碎银光泽。"),
    GOLDEN_LOACH("golden_loach", "金纹泥鳅", Material.SALMON, FishRarity.UNCOMMON,
            18, 42, 14.0, Habitat.ANY, TimeCondition.NIGHT, WeatherCondition.ANY,
            "只在夜色降临后悄然贴近浅滩觅食，肉质细嫩。"),
    RAIN_PERCH("rain_perch", "雨歌鲈鱼", Material.SALMON, FishRarity.RARE,
            30, 72, 24.0, Habitat.ANY, TimeCondition.ANY, WeatherCondition.RAIN,
            "每逢细雨叩击水面便会异常活跃，力量感十足。"),
    STORM_EEL("storm_eel", "逐雷电鳗", Material.TROPICAL_FISH, FishRarity.EPIC,
            65, 135, 48.0, Habitat.ANY, TimeCondition.ANY, WeatherCondition.THUNDER,
            "游动时身侧带起静电微光，只会在雷暴天气追逐鱼饵。"),

    // 河流溪涧
    BROOK_TROUT("brook_trout", "山涧溪鳟", Material.SALMON, FishRarity.COMMON,
            20, 48, 9.5, Habitat.RIVER, TimeCondition.ANY, WeatherCondition.ANY,
            "沿着清澈湍急的河道逆流而上，背脊带有淡雅斑点。"),
    JADE_CRUCIAN("jade_crucian", "翠玉鲫鱼", Material.COD, FishRarity.UNCOMMON,
            18, 40, 15.0, Habitat.RIVER, TimeCondition.DAY, WeatherCondition.ANY,
            "通体泛着微绿玉色，是老练垂钓者偏爱的河鲜。"),
    MOON_SALMON("moon_salmon", "月影鲑鱼", Material.SALMON, FishRarity.RARE,
            42, 95, 28.0, Habitat.RIVER, TimeCondition.NIGHT, WeatherCondition.ANY,
            "银蓝色的身躯只在月光照进河面时显现。"),
    DRAGON_STURGEON("dragon_sturgeon", "古河皇鲟", Material.SALMON, FishRarity.LEGENDARY,
            140, 260, 120.0, Habitat.RIVER, TimeCondition.ANY, WeatherCondition.ANY,
            "传闻栖息在大河深潭的活化石，咬钩时仿佛拉住沉锚。"),

    // 广袤海洋
    SEA_MACKEREL("sea_mackerel", "海风鲭鱼", Material.COD, FishRarity.COMMON,
            24, 52, 9.0, Habitat.OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "流线型的高速远洋鱼类，在浪涛中成列游行。"),
    AZURE_TUNA("azure_tuna", "碧海金枪鱼", Material.SALMON, FishRarity.UNCOMMON,
            70, 150, 18.0, Habitat.OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "体力充沛的远洋猎手，拉线时拉力格外沉稳。"),
    STARRY_PUFFER("starry_puffer", "星斑刺豚", Material.PUFFERFISH, FishRarity.RARE,
            20, 45, 26.0, Habitat.OCEAN, TimeCondition.NIGHT, WeatherCondition.ANY,
            "受惊时会鼓成圆球，夜间腹部的斑点会发出微弱荧光。"),
    ABYSS_LANTERN("abyss_lantern", "深海灯笼鱼", Material.PUFFERFISH, FishRarity.EPIC,
            32, 68, 52.0, Habitat.OCEAN, TimeCondition.NIGHT, WeatherCondition.ANY,
            "额前悬着幽蓝光囊，只在深夜游上中层海域。"),
    OCEAN_OARFISH("ocean_oarfish", "沧溟皇带鱼", Material.SALMON, FishRarity.LEGENDARY,
            220, 420, 145.0, Habitat.OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "修长如银带的深海巨兽，传说中只有在海风低吟时才现身。"),

    // 暖水珊瑚海
    CORAL_CLOWN("coral_clown", "珊瑚小丑鱼", Material.TROPICAL_FISH, FishRarity.COMMON,
            8, 18, 10.5, Habitat.WARM_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "橙白相间的小巧鱼儿，常在暖海珊瑚礁间穿梭。"),
    SUNBURST_ANGELFISH("sunburst_angelfish", "日耀神仙鱼", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            14, 30, 17.0, Habitat.WARM_OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "舒展的鱼鳍宛如金色日冕，是珊瑚海最耀眼的风景。"),
    PRISM_BUTTERFLY("prism_butterfly", "虹彩蝶鱼", Material.TROPICAL_FISH, FishRarity.RARE,
            16, 36, 30.0, Habitat.WARM_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "鳞片随着角度变化出七彩流光，深受收藏家喜爱。"),
    PHOENIX_LIONFISH("phoenix_lionfish", "炎鳍蓑鲉", Material.PUFFERFISH, FishRarity.EPIC,
            25, 52, 56.0, Habitat.WARM_OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "宛如火焰般展开的背鳍带着骄傲锋芒，极为少见。"),

    // 幽暗沼泽
    MUD_CATFISH("mud_catfish", "沼泽泥鲶", Material.COD, FishRarity.COMMON,
            35, 85, 10.0, Habitat.SWAMP, TimeCondition.ANY, WeatherCondition.ANY,
            "长着长须潜伏在腐叶淤泥底，几乎不挑食。"),
    WILLOW_GAR("willow_gar", "幽苇雀鳝", Material.SALMON, FishRarity.RARE,
            60, 130, 29.0, Habitat.SWAMP, TimeCondition.NIGHT, WeatherCondition.ANY,
            "修长的吻部布满利齿，在睡莲阴影下静候猎物。"),

    // 热带雨林
    EMERALD_PIRANHA("emerald_piranha", "翡翠食人鲳", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            18, 38, 16.5, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.ANY,
            "丛林水系中脾气最暴躁的掠食鱼，咬钩极其果断。"),
    RAINFOREST_AROWANA("rainforest_arowana", "赤金龙鱼", Material.TROPICAL_FISH, FishRarity.EPIC,
            55, 110, 58.0, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.ANY,
            "通体泛着赤金鳞甲的雨林王者，跃出水面时宛如流星。"),

    // 冰原寒流
    FROST_COD("frost_cod", "霜鳞雪鳕", Material.COD, FishRarity.COMMON,
            28, 65, 11.0, Habitat.COLD, TimeCondition.ANY, WeatherCondition.ANY,
            "在冰冷浮冰下依旧保持饱满油脂的寒带鳕鱼。"),
    GLACIER_CHAR("glacier_char", "冰川红点鲑", Material.SALMON, FishRarity.RARE,
            38, 82, 32.0, Habitat.COLD, TimeCondition.ANY, WeatherCondition.ANY,
            "冰川融水孕育出的冷水名鱼，体侧缀着霜红星点。"),

    // 地底洞穴
    BLIND_CAVEFISH("blind_cavefish", "苍白洞鱼", Material.COD, FishRarity.UNCOMMON,
            12, 28, 19.0, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "长期居于黑暗地底而退化了双眼，仅凭水流感知世界。"),
    CRYSTAL_AXOLOTL_KOI("crystal_axolotl_koi", "晶脉灵锦鲤", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            48, 96, 150.0, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "在繁茂溶洞暗河中吸纳矿脉灵气诞生的奇幻锦鲤。");

    private static final Map<String, FishType> BY_ID;

    static {
        Map<String, FishType> map = new HashMap<>();
        for (FishType type : values()) {
            map.put(type.id, type);
        }
        BY_ID = Collections.unmodifiableMap(map);
    }

    private final String id;
    private final String displayName;
    private final Material material;
    private final FishRarity rarity;
    private final double minCm;
    private final double maxCm;
    private final double basePrice;
    private final Habitat habitat;
    private final TimeCondition time;
    private final WeatherCondition weather;
    private final String flavor;

    FishType(String id, String displayName, Material material, FishRarity rarity,
             double minCm, double maxCm, double basePrice,
             Habitat habitat, TimeCondition time, WeatherCondition weather, String flavor) {
        this.id = id;
        this.displayName = displayName;
        this.material = material;
        this.rarity = rarity;
        this.minCm = minCm;
        this.maxCm = maxCm;
        this.basePrice = basePrice;
        this.habitat = habitat;
        this.time = time;
        this.weather = weather;
        this.flavor = flavor;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public Material material() {
        return material;
    }

    public FishRarity rarity() {
        return rarity;
    }

    public double minCm() {
        return minCm;
    }

    public double maxCm() {
        return maxCm;
    }

    public double basePrice() {
        return basePrice;
    }

    public Habitat habitat() {
        return habitat;
    }

    public TimeCondition time() {
        return time;
    }

    public WeatherCondition weather() {
        return weather;
    }

    public String flavor() {
        return flavor;
    }

    public FishSpecies toDefaultSpecies() {
        return new FishSpecies(id, displayName, material, rarity, minCm, maxCm,
                basePrice, habitat, time, weather, flavor, null);
    }

    public static FishType byId(String id) {
        return id == null ? null : BY_ID.get(id);
    }
}
