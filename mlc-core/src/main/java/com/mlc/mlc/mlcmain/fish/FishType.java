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
    WHITE_BREAM("white_bream", "白玉鲂", Material.COD, FishRarity.COMMON,
            18, 42, 8.5, Habitat.ANY, TimeCondition.ANY, WeatherCondition.ANY,
            "身形宽扁如玉盘的常见鱼类，群游时水面常泛起银波。"),
    TWILIGHT_CHUB("twilight_chub", "暮色鲦鱼", Material.COD, FishRarity.COMMON,
            12, 28, 8.0, Habitat.ANY, TimeCondition.NIGHT, WeatherCondition.ANY,
            "偏爱在夜幕低垂时贴近水草游动，性情温顺。"),
    DEWDROP_MINNOW("dewdrop_minnow", "晨露银鮈", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            10, 24, 14.5, Habitat.ANY, TimeCondition.DAY, WeatherCondition.RAIN,
            "只爱在白昼细雨中追逐落水露珠的小巧游鱼。"),
    THUNDER_CATFISH("thunder_catfish", "鸣雷胡鲶", Material.SALMON, FishRarity.RARE,
            48, 105, 27.0, Habitat.ANY, TimeCondition.NIGHT, WeatherCondition.THUNDER,
            "夜半惊雷响起时便从水底腾跃，长须能感知气压骤变。"),
    CELESTIAL_KOI("celestial_koi", "天光锦鲤", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            65, 130, 135.0, Habitat.ANY, TimeCondition.DAY, WeatherCondition.RAIN,
            "雨过天晴前一瞬才会现身的祥瑞锦鲤，鳞片映着七色虹光。"),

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
    PEBBLE_GOBY("pebble_goby", "溪石虾虎", Material.COD, FishRarity.COMMON,
            9, 20, 8.5, Habitat.RIVER, TimeCondition.ANY, WeatherCondition.ANY,
            "常伏在清澈鹅卵石间伪装自己，专挑小虫扑咬。"),
    STONE_ROACH("stone_roach", "砾滩石爬鮡", Material.COD, FishRarity.COMMON,
            14, 30, 9.0, Habitat.RIVER, TimeCondition.DAY, WeatherCondition.ANY,
            "腹鳍化作吸盘牢牢贴住急流岩石，是山溪原住民。"),
    SILVER_MANDARIN("silver_mandarin", "江雪鳜鱼", Material.SALMON, FishRarity.UNCOMMON,
            28, 62, 16.0, Habitat.RIVER, TimeCondition.ANY, WeatherCondition.ANY,
            "体侧点缀水墨般的斑纹，肉质紧实鲜美。"),
    MIST_EEL("mist_eel", "雾江白鳝", Material.SALMON, FishRarity.UNCOMMON,
            45, 95, 17.5, Habitat.RIVER, TimeCondition.NIGHT, WeatherCondition.RAIN,
            "雨夜江面起雾时才游离洞穴，滑溜得极难抓握。"),
    CRIMSON_BARBEL("crimson_barbel", "赤须裂腹鱼", Material.SALMON, FishRarity.RARE,
            36, 78, 28.5, Habitat.RIVER, TimeCondition.DAY, WeatherCondition.ANY,
            "尾鳍如赤霞般鲜艳，逆流跃滩时极具爆发力。"),
    AZURE_PIKE("azure_pike", "沧江狗鱼", Material.SALMON, FishRarity.EPIC,
            85, 165, 52.0, Habitat.RIVER, TimeCondition.ANY, WeatherCondition.ANY,
            "潜伏在缓流芦苇丛中的伏击之王，冲刺速度惊人。"),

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
    SILVER_HERRING("silver_herring", "碎银鲱鱼", Material.COD, FishRarity.COMMON,
            18, 38, 9.0, Habitat.OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "随洋流迁徙的银白鱼群，是远洋水手最常打捞的海货。"),
    FLYING_EXOCOETID("flying_exocoetid", "御风飞鱼", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            22, 46, 16.5, Habitat.OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "胸鳍宽阔如羽翼，受惊时能贴着海浪滑翔十余米。"),
    CREST_SAILFISH("crest_sailfish", "破浪旗鱼", Material.SALMON, FishRarity.RARE,
            130, 240, 31.0, Habitat.OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "高耸的背鳍如扬起的风帆，拉线时能拽动整艘小舟。"),
    MOONLIT_MANTA("moonlit_manta", "月华蝠鲼", Material.TROPICAL_FISH, FishRarity.EPIC,
            160, 290, 56.0, Habitat.OCEAN, TimeCondition.NIGHT, WeatherCondition.ANY,
            "宛如在海水中振翅的幽蓝毯影，夜间偶随波涛浮现。"),
    GALE_MARLIN("gale_marlin", "怒涛枪鱼", Material.SALMON, FishRarity.EPIC,
            180, 320, 58.0, Habitat.OCEAN, TimeCondition.ANY, WeatherCondition.THUNDER,
            "暴风雨愈烈游速愈快的海中剑客，只向强者鱼竿发起挑战。"),

    // 幽邃深海
    ABYSSAL_COD("abyssal_cod", "玄渊黑鳕", Material.COD, FishRarity.COMMON,
            32, 72, 11.0, Habitat.DEEP_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "适应深海高压的暗色鳕鱼，肉质丰腴且极耐寒。"),
    DUSK_GRENADIER("dusk_grenadier", "暗潮鼠尾鳕", Material.COD, FishRarity.COMMON,
            28, 60, 11.5, Habitat.DEEP_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "尾部长而细尖，常在幽暗海沟边缘缓缓巡游。"),
    GLOW_ANGLER("glow_angler", "幽烛鮟鱇", Material.PUFFERFISH, FishRarity.UNCOMMON,
            26, 58, 19.0, Habitat.DEEP_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "依靠头顶磷光诱饵吸引猎物的深海伏击者。"),
    VAMPIRE_SQUID_FISH("vampire_squid_fish", "深溟幽蛸鱼", Material.TROPICAL_FISH, FishRarity.RARE,
            35, 76, 32.0, Habitat.DEEP_OCEAN, TimeCondition.NIGHT, WeatherCondition.ANY,
            "披着暗红薄膜在深渊中无声滑行，夜里会点亮蓝色星斑。"),
    VIPER_FANGFISH("viper_fangfish", "玄牙蝰鱼", Material.SALMON, FishRarity.RARE,
            30, 65, 34.0, Habitat.DEEP_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "满口晶莹利齿在微弱海光下泛着寒芒，凶猛异常。"),
    COELACANTH_RELIC("coelacanth_relic", "太古腔棘鱼", Material.SALMON, FishRarity.EPIC,
            110, 195, 62.0, Habitat.DEEP_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "从远古海洋存续至今的活化石，厚重鳞甲宛如蓝钢。"),
    LEVIATHAN_SUNFISH("leviathan_sunfish", "海渊巨翻车鱼", Material.PUFFERFISH, FishRarity.LEGENDARY,
            210, 360, 148.0, Habitat.DEEP_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "宛如浮岛般沉重巨大的深海奇观，起竿时需竭尽全力。"),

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
    AZURE_DAMSEL("azure_damsel", "碧蓝雀鲷", Material.TROPICAL_FISH, FishRarity.COMMON,
            7, 15, 10.0, Habitat.WARM_OCEAN, TimeCondition.ANY, WeatherCondition.ANY,
            "如碎宝石般闪烁在鹿角珊瑚枝桠间的活泼小鱼。"),
    PARROT_WRASSE("parrot_wrasse", "彩绘鹦嘴鱼", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            24, 52, 17.5, Habitat.WARM_OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "体色仿佛泼洒了热带颜料，最爱啃食珊瑚礁上的藻类。"),
    RIBBON_MORAY("ribbon_moray", "蓝带海鳗", Material.SALMON, FishRarity.RARE,
            75, 135, 29.0, Habitat.WARM_OCEAN, TimeCondition.NIGHT, WeatherCondition.ANY,
            "夜晚从珊瑚孔洞探出鲜黄吻部，身形蜿蜒如绸带。"),
    MANDARIN_DRAGONET("mandarin_dragonet", "七彩麒麟鱼", Material.TROPICAL_FISH, FishRarity.RARE,
            10, 22, 31.5, Habitat.WARM_OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "绘满青蓝与橙红花纹的袖珍珍品，游姿优雅从容。"),
    CORAL_NAPOLEON("coral_napoleon", "苏眉海皇鱼", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            120, 215, 138.0, Habitat.WARM_OCEAN, TimeCondition.DAY, WeatherCondition.ANY,
            "额头隆起翡翠色冠冕的珊瑚礁霸主，传说中的海中贵族。"),

    // 海滨浅滩
    SAND_FLOUNDER("sand_flounder", "浅滩比目鱼", Material.COD, FishRarity.COMMON,
            20, 44, 9.5, Habitat.COAST, TimeCondition.ANY, WeatherCondition.ANY,
            "扁平的身躯完美隐入浅海细沙，双眼总警惕地望向海面。"),
    SURF_MULLET("surf_mullet", "踏浪鲻鱼", Material.COD, FishRarity.COMMON,
            22, 48, 10.0, Habitat.COAST, TimeCondition.DAY, WeatherCondition.ANY,
            "最喜欢追着白沫浪花在岸边翻跃的沿海鱼类。"),
    TIDE_NEEDLEFISH("tide_needlefish", "潮汐颌针鱼", Material.SALMON, FishRarity.UNCOMMON,
            40, 82, 16.5, Habitat.COAST, TimeCondition.DAY, WeatherCondition.ANY,
            "修长如银箭，涨潮时会在礁石水湾中急速掠过。"),
    PEARL_SEABREAM("pearl_seabream", "珍珠鲷", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            24, 50, 18.0, Habitat.COAST, TimeCondition.ANY, WeatherCondition.ANY,
            "鳞片泛着贝母般的温润粉光，在渔市颇受食客欢迎。"),
    REEF_GROUPER("reef_grouper", "石礁花斑石斑", Material.SALMON, FishRarity.RARE,
            55, 115, 29.5, Habitat.COAST, TimeCondition.ANY, WeatherCondition.ANY,
            "躲在岸边海蚀洞中守株待兔，咬钩瞬间力沉如铁。"),
    TIDE_DRAGON_EEL("tide_dragon_eel", "听潮海龙鳗", Material.TROPICAL_FISH, FishRarity.EPIC,
            90, 170, 54.0, Habitat.COAST, TimeCondition.NIGHT, WeatherCondition.RAIN,
            "雨夜涨潮时乘浪而来的奇鱼，尾鳍拖曳着淡蓝海萤。"),

    // 幽暗沼泽
    MUD_CATFISH("mud_catfish", "沼泽泥鲶", Material.COD, FishRarity.COMMON,
            35, 85, 10.0, Habitat.SWAMP, TimeCondition.ANY, WeatherCondition.ANY,
            "长着长须潜伏在腐叶淤泥底，几乎不挑食。"),
    WILLOW_GAR("willow_gar", "幽苇雀鳝", Material.SALMON, FishRarity.RARE,
            60, 130, 29.0, Habitat.SWAMP, TimeCondition.NIGHT, WeatherCondition.ANY,
            "修长的吻部布满利齿，在睡莲阴影下静候猎物。"),
    PEAT_BULLHEAD("peat_bullhead", "泥炭黑鮰", Material.COD, FishRarity.COMMON,
            22, 50, 10.0, Habitat.SWAMP, TimeCondition.ANY, WeatherCondition.ANY,
            "常年蛰伏在红树根须与泥炭水潭下的耐污鱼种。"),
    MOSS_BOWFIN("moss_bowfin", "苔衣弓鳍鱼", Material.COD, FishRarity.UNCOMMON,
            35, 72, 16.0, Habitat.SWAMP, TimeCondition.ANY, WeatherCondition.ANY,
            "背鳍长如波浪，浑身覆着仿佛沼泽青苔的暗绿花纹。"),
    BOG_SNAKEHEAD("bog_snakehead", "黑泽乌鳢", Material.SALMON, FishRarity.RARE,
            50, 105, 28.0, Habitat.SWAMP, TimeCondition.ANY, WeatherCondition.RAIN,
            "雨天常在浮萍间换气捕猎的凶猛肉食鱼，生命力极强。"),
    LANTERN_LUNGFISH("lantern_lungfish", "鬼火肺鱼", Material.TROPICAL_FISH, FishRarity.EPIC,
            70, 140, 52.0, Habitat.SWAMP, TimeCondition.NIGHT, WeatherCondition.ANY,
            "能吞吐沼泽荧光气泡的古老异鱼，夜色越浓越见其踪。"),
    MIRE_HYDRA_CATFISH("mire_hydra_catfish", "九须沼皇鲶", Material.SALMON, FishRarity.LEGENDARY,
            150, 270, 132.0, Habitat.SWAMP, TimeCondition.NIGHT, WeatherCondition.RAIN,
            "传说盘踞在腐泽深渊中的巨型老鲶，长须摆动如黑雾。"),

    // 热带雨林
    EMERALD_PIRANHA("emerald_piranha", "翡翠食人鲳", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            18, 38, 16.5, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.ANY,
            "丛林水系中脾气最暴躁的掠食鱼，咬钩极其果断。"),
    RAINFOREST_AROWANA("rainforest_arowana", "赤金龙鱼", Material.TROPICAL_FISH, FishRarity.EPIC,
            55, 110, 58.0, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.ANY,
            "通体泛着赤金鳞甲的雨林王者，跃出水面时宛如流星。"),
    BAMBOO_TETRA("bamboo_tetra", "翠竹灯鱼", Material.TROPICAL_FISH, FishRarity.COMMON,
            6, 14, 10.0, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.ANY,
            "体侧闪着霓虹绿线的微型群游鱼，雨林水洼随处可见。"),
    ORCHID_BETTA("orchid_betta", "幽兰斗鱼", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            8, 18, 16.5, Habitat.JUNGLE, TimeCondition.DAY, WeatherCondition.ANY,
            "宽大鱼鳍宛如热带兰花瓣，面对同类鱼影会立刻张鳍迎战。"),
    JUNGLE_DISCUS("jungle_discus", "雨林七彩神仙", Material.TROPICAL_FISH, FishRarity.RARE,
            16, 32, 29.0, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.ANY,
            "身圆如满月、纹如流云的观赏珍鱼，性情格外警惕。"),
    AMAZON_ARAPAIMA("amazon_arapaima", "密林巨骨舌鱼", Material.SALMON, FishRarity.EPIC,
            165, 295, 60.0, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.RAIN,
            "披着暗红巨鳞的淡水巨兽，跃出雨林河面时水声如雷。"),
    GILDED_PAYARA("gilded_payara", "金牙暴鲲", Material.SALMON, FishRarity.LEGENDARY,
            95, 185, 140.0, Habitat.JUNGLE, TimeCondition.ANY, WeatherCondition.ANY,
            "下颚生着一对金光獠牙的雨林传奇掠食者，咬钩即狂奔。"),

    // 冰原寒流
    FROST_COD("frost_cod", "霜鳞雪鳕", Material.COD, FishRarity.COMMON,
            28, 65, 11.0, Habitat.COLD, TimeCondition.ANY, WeatherCondition.ANY,
            "在冰冷浮冰下依旧保持饱满油脂的寒带鳕鱼。"),
    GLACIER_CHAR("glacier_char", "冰川红点鲑", Material.SALMON, FishRarity.RARE,
            38, 82, 32.0, Habitat.COLD, TimeCondition.ANY, WeatherCondition.ANY,
            "冰川融水孕育出的冷水名鱼，体侧缀着霜红星点。"),
    SNOW_SMELT("snow_smelt", "雪原胡瓜鱼", Material.COD, FishRarity.COMMON,
            14, 30, 10.5, Habitat.COLD, TimeCondition.ANY, WeatherCondition.ANY,
            "冰面开洞垂钓最易上钩的小鱼，散发着淡淡黄瓜清香。"),
    PINE_GRAYLING("pine_grayling", "松林茴鱼", Material.SALMON, FishRarity.UNCOMMON,
            25, 52, 17.0, Habitat.COLD, TimeCondition.DAY, WeatherCondition.ANY,
            "背鳍如紫色云帆般高高立起，栖息在针叶林冷溪中。"),
    AURORA_HERRING("aurora_herring", "极光冷鲱", Material.TROPICAL_FISH, FishRarity.RARE,
            22, 46, 30.0, Habitat.COLD, TimeCondition.NIGHT, WeatherCondition.ANY,
            "只在极夜寒流中闪耀青紫磷光的奇异冷水鱼。"),
    FROST_WOLFFISH("frost_wolffish", "寒海狼鳗", Material.SALMON, FishRarity.EPIC,
            78, 145, 55.0, Habitat.COLD, TimeCondition.ANY, WeatherCondition.ANY,
            "冰冷海域的铁颚猛兽，甚至能咬碎海胆与贝壳。"),
    GLACIAL_BELUGA("glacial_beluga", "冰封白鲟", Material.SALMON, FishRarity.LEGENDARY,
            190, 340, 145.0, Habitat.COLD, TimeCondition.NIGHT, WeatherCondition.ANY,
            "穿行于浮冰与极寒暗流间的雪白巨鲟，宛若冰雕游龙。"),

    // 地底洞穴
    BLIND_CAVEFISH("blind_cavefish", "苍白洞鱼", Material.COD, FishRarity.UNCOMMON,
            12, 28, 19.0, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "长期居于黑暗地底而退化了双眼，仅凭水流感知世界。"),
    CRYSTAL_AXOLOTL_KOI("crystal_axolotl_koi", "晶脉灵锦鲤", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            48, 96, 150.0, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "在繁茂溶洞暗河中吸纳矿脉灵气诞生的奇幻锦鲤。"),
    DRIPSTONE_LOACH("dripstone_loach", "钟乳石鳅", Material.COD, FishRarity.COMMON,
            14, 32, 11.5, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "潜藏在滴水石潭浅底的小鱼，体色与灰白石灰岩如出一辙。"),
    MOSSGLOW_TETRA("mossglow_tetra", "发光藓灯鱼", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            10, 22, 18.5, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "繁茂洞穴中以发光浆果碎屑为食，腹侧亮着暖黄微光。"),
    AMETHYST_CARP("amethyst_carp", "紫晶岩鲤", Material.TROPICAL_FISH, FishRarity.RARE,
            32, 68, 33.0, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "鳞片宛若紫水晶晶簇般棱角分明，常栖息在地下晶洞水脉。"),
    SCULK_EEL("sculk_eel", "幽匿潜鳗", Material.SALMON, FishRarity.EPIC,
            65, 130, 60.0, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "墨蓝身躯点缀青色回响纹路，循着水底震动悄然游来。"),
    GLOW_LEVIATHAN("glow_leviathan", "地心荧龙鱼", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            110, 210, 152.0, Habitat.CAVE, TimeCondition.ANY, WeatherCondition.ANY,
            "只在地下百米暗河游弋的古神级奇鱼，游过之处水波生辉。"),

    // 草原静湖
    MEADOW_CRUCIAN("meadow_crucian", "草甸花鲫", Material.COD, FishRarity.COMMON,
            15, 34, 8.5, Habitat.PLAINS, TimeCondition.ANY, WeatherCondition.ANY,
            "生长在微风草原静水塘中的小鲫鱼，肉厚刺少。"),
    SUNFLOWER_GOLDFISH("sunflower_goldfish", "向阳金鲫", Material.TROPICAL_FISH, FishRarity.COMMON,
            12, 26, 9.5, Habitat.PLAINS, TimeCondition.DAY, WeatherCondition.ANY,
            "金橙色的圆润身躯总爱在午后水草间晒太阳。"),
    BREEZE_RUDD("breeze_rudd", "风原红眼鱼", Material.COD, FishRarity.UNCOMMON,
            20, 44, 15.0, Habitat.PLAINS, TimeCondition.DAY, WeatherCondition.ANY,
            "橙红鱼鳍在清波中摇曳，是草原湖泊常见的好渔获。"),
    CLOVER_TENCH("clover_tench", "苜蓿丁桂鱼", Material.SALMON, FishRarity.UNCOMMON,
            28, 58, 16.5, Habitat.PLAINS, TimeCondition.ANY, WeatherCondition.ANY,
            "橄榄绿的细鳞光滑如绸，喜居于莲叶与水草丛下。"),
    GOLDEN_CARP_KING("golden_carp_king", "黄金草皇鲤", Material.TROPICAL_FISH, FishRarity.RARE,
            55, 108, 28.0, Habitat.PLAINS, TimeCondition.DAY, WeatherCondition.ANY,
            "草原大湖中罕见的纯金大鲤，阳光下仿佛一块移动金锭。"),
    STARRY_BLACK_BASS("starry_black_bass", "星夜大口鲈", Material.SALMON, FishRarity.EPIC,
            48, 92, 50.0, Habitat.PLAINS, TimeCondition.NIGHT, WeatherCondition.ANY,
            "夜色降临时跃出水面捕蛾的强力猎手，拉线手感极爽。"),

    // 林间湖泊
    BIRCH_PERCH("birch_perch", "白桦纹鲈", Material.COD, FishRarity.COMMON,
            18, 40, 9.0, Habitat.FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "银白体侧带着桦树皮般的黑色横纹，林间清潭常见。"),
    OAK_CHUB("oak_chub", "橡荫溪鲌", Material.COD, FishRarity.COMMON,
            16, 36, 9.0, Habitat.FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "常在垂入水面的橡树枝荫下等待落果与飞虫。"),
    BLOSSOM_BITTERLING("blossom_bitterling", "繁花鳑鲏", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            8, 18, 16.0, Habitat.FOREST, TimeCondition.DAY, WeatherCondition.ANY,
            "体侧闪耀粉紫与青蓝虹彩，繁花森林溪流中的精灵。"),
    AMBER_PIKELET("amber_pikelet", "琥珀梭鱼", Material.SALMON, FishRarity.UNCOMMON,
            36, 74, 17.5, Habitat.FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "带着秋叶般琥珀光泽的细长鱼种，游姿敏捷。"),
    EMERALD_TROUT("emerald_trout", "森翠虹鳟", Material.SALMON, FishRarity.RARE,
            42, 85, 29.0, Habitat.FOREST, TimeCondition.DAY, WeatherCondition.RAIN,
            "雨后林泉中跃动的翡翠色鳟鱼，带有虹彩侧线。"),
    FOREST_SPIRIT_KOI("forest_spirit_koi", "森灵翠锦鲤", Material.TROPICAL_FISH, FishRarity.EPIC,
            60, 115, 55.0, Habitat.FOREST, TimeCondition.NIGHT, WeatherCondition.ANY,
            "鳞片如同林海星光般点点生辉，听说能听懂风吹树叶声。"),

    // 幽影密林
    SHADOW_BASS("shadow_bass", "黑橡影鲈", Material.COD, FishRarity.COMMON,
            20, 46, 10.5, Habitat.DARK_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "通体墨灰的密林鱼类，在巨橡投下的浓荫中几乎隐形。"),
    PALE_GHOSTFISH("pale_ghostfish", "苍园幽白鱼", Material.COD, FishRarity.UNCOMMON,
            18, 38, 18.0, Habitat.DARK_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "生于苍白花园浅池中的乳白奇鱼，鱼眼微微泛红。"),
    RESIN_LOACH("resin_loach", "树脂琥珀鳅", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            22, 48, 18.5, Habitat.DARK_FOREST, TimeCondition.DAY, WeatherCondition.ANY,
            "常吸食落入黑森林水潭的嘎枝树脂，散发冷冽木香。"),
    EYEBALL_PUFFER("eyeball_puffer", "诡目瞳豚", Material.PUFFERFISH, FishRarity.RARE,
            18, 40, 31.0, Habitat.DARK_FOREST, TimeCondition.NIGHT, WeatherCondition.ANY,
            "入夜后身上斑纹会睁开般的神秘河豚，直勾勾盯着鱼钩。"),
    UMBRA_GAR("umbra_gar", "暮影长吻鱵", Material.SALMON, FishRarity.EPIC,
            72, 142, 56.0, Habitat.DARK_FOREST, TimeCondition.NIGHT, WeatherCondition.ANY,
            "如墨刃般穿梭于黑林迷雾水面下的孤傲掠食者。"),
    PALE_CREAKING_EEL("pale_creaking_eel", "苍木啸鳗", Material.SALMON, FishRarity.LEGENDARY,
            125, 230, 142.0, Habitat.DARK_FOREST, TimeCondition.NIGHT, WeatherCondition.RAIN,
            "传说伴随苍白林风鸣而苏醒的灵异巨鳗，可遇不可求。"),

    // 樱花芳林
    SAKURA_MEDAKA("sakura_medaka", "樱瓣青鳉", Material.TROPICAL_FISH, FishRarity.COMMON,
            5, 12, 10.5, Habitat.CHERRY, TimeCondition.ANY, WeatherCondition.ANY,
            "宛如一片漂浮水面的粉色花瓣，在樱花林小池中成群穿梭。"),
    PETAL_GOLDFISH("petal_goldfish", "落樱琉金", Material.TROPICAL_FISH, FishRarity.COMMON,
            14, 30, 11.0, Habitat.CHERRY, TimeCondition.DAY, WeatherCondition.ANY,
            "拖着双层粉白纱尾的小金鱼，最爱衔食落入水面的樱瓣。"),
    ROSY_SHINER("rosy_shiner", "绯樱银鲴", Material.COD, FishRarity.UNCOMMON,
            18, 40, 17.5, Habitat.CHERRY, TimeCondition.ANY, WeatherCondition.ANY,
            "银白鱼身在春风下泛出淡淡绯红，极为雅致。"),
    SPRING_KOI("spring_koi", "春绯丹顶鲤", Material.TROPICAL_FISH, FishRarity.RARE,
            45, 88, 32.0, Habitat.CHERRY, TimeCondition.DAY, WeatherCondition.ANY,
            "雪白身躯唯独头顶与尾鳍缀着鲜红樱印，身价不菲。"),
    BLOSSOM_SWALLOWFISH("blossom_swallowfish", "飞花燕鱼", Material.TROPICAL_FISH, FishRarity.EPIC,
            32, 65, 56.0, Habitat.CHERRY, TimeCondition.ANY, WeatherCondition.RAIN,
            "细雨打落樱瓣时才贴着水面起舞，宛如水中飞燕。"),
    SAKURA_DRAGON_KOI("sakura_dragon_koi", "千樱仙龙鲤", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            88, 165, 145.0, Habitat.CHERRY, TimeCondition.DAY, WeatherCondition.ANY,
            "全身游动着樱吹雪幻影的仙品锦鲤，樱林渔者梦寐以求。"),

    // 高山云瀑
    CLOUD_MINNOW("cloud_minnow", "云溪鱥鱼", Material.COD, FishRarity.COMMON,
            10, 22, 10.0, Habitat.HIGHLAND, TimeCondition.ANY, WeatherCondition.ANY,
            "栖息在海拔百米以上山甸清泉中的小鱼，活力充沛。"),
    ALPINE_DACE("alpine_dace", "崖风雅罗", Material.COD, FishRarity.COMMON,
            18, 38, 10.5, Habitat.HIGHLAND, TimeCondition.DAY, WeatherCondition.ANY,
            "顶着呼啸山风在石峰溪流中巡游，身姿矫健。"),
    RAINBOW_CHINOOK("rainbow_chinook", "虹瀑山鳟", Material.SALMON, FishRarity.UNCOMMON,
            32, 68, 18.0, Habitat.HIGHLAND, TimeCondition.ANY, WeatherCondition.ANY,
            "沿着高山瀑布逆水跳跃的虹彩鳟鱼，劲道十足。"),
    MIST_CATFISH("mist_catfish", "云雾岩鲶", Material.COD, FishRarity.RARE,
            40, 82, 29.5, Habitat.HIGHLAND, TimeCondition.NIGHT, WeatherCondition.RAIN,
            "隐藏在云雾缭绕的高山石隙里，唯有雨夜才出来觅食。"),
    SKY_SALMON("sky_salmon", "霄汉飞鲑", Material.SALMON, FishRarity.EPIC,
            68, 130, 55.0, Habitat.HIGHLAND, TimeCondition.DAY, WeatherCondition.ANY,
            "传说曾飞越云端瀑布的高山王者，鳞片透着晴空蓝光。"),
    PEAK_CELESTIAL_STURGEON("peak_celestial_sturgeon", "天池玄鲟", Material.SALMON, FishRarity.LEGENDARY,
            135, 250, 140.0, Habitat.HIGHLAND, TimeCondition.ANY, WeatherCondition.THUNDER,
            "沉睡在雪峰火山口天池底部的神鲟，惊雷响起方浮出水面。"),

    // 沙海绿洲
    OASIS_TILAPIA("oasis_tilapia", "绿洲罗非鱼", Material.COD, FishRarity.COMMON,
            18, 40, 10.0, Habitat.ARID, TimeCondition.ANY, WeatherCondition.ANY,
            "在烈日沙海唯一的水源中繁衍生息，十分耐热。"),
    CANYON_BASS("canyon_bass", "赤谷斑鲈", Material.SALMON, FishRarity.COMMON,
            22, 48, 10.5, Habitat.ARID, TimeCondition.DAY, WeatherCondition.ANY,
            "身披红褐色砂岩花纹，在恶地赤色峡谷河道中极难察觉。"),
    SAVANNA_TIGERFISH("savanna_tigerfish", "草原虎鱼", Material.SALMON, FishRarity.UNCOMMON,
            35, 75, 18.0, Habitat.ARID, TimeCondition.DAY, WeatherCondition.ANY,
            "金黄体侧带有黑虎斑的热带河鱼，咬钩凶狠干脆。"),
    SUNSTONE_PUFFER("sunstone_puffer", "日珀刺豚", Material.PUFFERFISH, FishRarity.RARE,
            16, 34, 30.0, Habitat.ARID, TimeCondition.DAY, WeatherCondition.ANY,
            "浑身金红如赤金琥珀，常栖息在炙热的沙漠绿洲深处。"),
    MIRAGE_BICHIR("mirage_bichir", "蜃景恐龙鱼", Material.SALMON, FishRarity.EPIC,
            62, 118, 56.0, Habitat.ARID, TimeCondition.NIGHT, WeatherCondition.ANY,
            "长着排排背棘的古老奇鱼，只在夜晚绿洲起沙雾时出没。"),
    SCORCHING_AROWANA("scorching_arowana", "赤漠金龙鱼", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            95, 180, 142.0, Habitat.ARID, TimeCondition.DAY, WeatherCondition.ANY,
            "宛如熔金锻造而成的沙海神鱼，正午烈日下鳞甲耀眼夺目。"),

    // 菌丝秘境
    SPORE_GUPPY("spore_guppy", "孢子孔雀鱼", Material.TROPICAL_FISH, FishRarity.COMMON,
            6, 15, 12.0, Habitat.MUSHROOM, TimeCondition.ANY, WeatherCondition.ANY,
            "尾巴绽放紫红菌伞纹样的小鱼，在菌丝岛海岸轻松可见。"),
    MYCELIUM_COD("mycelium_cod", "菌斑雪鳕", Material.COD, FishRarity.UNCOMMON,
            26, 56, 19.5, Habitat.MUSHROOM, TimeCondition.ANY, WeatherCondition.ANY,
            "背脊长着淡紫菌斑的奇特海鳕，带着淡淡蘑菇清香。"),
    RED_CAP_PUFFER("red_cap_puffer", "赤伞花斑豚", Material.PUFFERFISH, FishRarity.RARE,
            18, 38, 34.0, Habitat.MUSHROOM, TimeCondition.ANY, WeatherCondition.ANY,
            "鼓起时活脱脱像一朵漂浮水面的红白毒蘑菇。"),
    VIOLET_ANGLER("violet_angler", "紫菌幽灯鱼", Material.PUFFERFISH, FishRarity.EPIC,
            34, 70, 62.0, Habitat.MUSHROOM, TimeCondition.NIGHT, WeatherCondition.ANY,
            "头顶摇曳着荧光孢子灯笼，夜间会把浅海映成梦幻紫。"),
    MOOSHROOM_KOI("mooshroom_koi", "蘑菇灵锦鲤", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            68, 130, 155.0, Habitat.MUSHROOM, TimeCondition.ANY, WeatherCondition.ANY,
            "菌丝秘境孕育出的至宝锦鲤，据说鱼鳞能散发治愈香气。"),

    // 末地虚空池
    CHORUS_DARTFISH("chorus_dartfish", "紫颂镖鱼", Material.TROPICAL_FISH, FishRarity.COMMON,
            14, 30, 13.0, Habitat.END, TimeCondition.ANY, WeatherCondition.ANY,
            "在末地水池中如紫颂果般轻微闪烁的小鱼，偶会短距瞬移。"),
    ENDER_MINNOW("ender_minnow", "末影碎鳞鱼", Material.COD, FishRarity.UNCOMMON,
            20, 44, 21.0, Habitat.END, TimeCondition.ANY, WeatherCondition.ANY,
            "漆黑如夜的鱼身散落着紫色粒子，咬钩时手感飘忽。"),
    PEARL_PUFFER("pearl_puffer", "末影珠豚", Material.PUFFERFISH, FishRarity.RARE,
            22, 46, 36.0, Habitat.END, TimeCondition.ANY, WeatherCondition.ANY,
            "腹内仿佛藏着一颗温润的末影珍珠，受惊时会发出清脆响声。"),
    SHULKER_RAY("shulker_ray", "潜影蝠鲼", Material.TROPICAL_FISH, FishRarity.EPIC,
            65, 125, 65.0, Habitat.END, TimeCondition.ANY, WeatherCondition.ANY,
            "背甲呈紫罗兰方形甲壳状的虚空奇鱼，能短暂对抗重力。"),
    VOID_DRAGON_EEL("void_dragon_eel", "虚空龙鳗", Material.SALMON, FishRarity.LEGENDARY,
            160, 310, 168.0, Habitat.END, TimeCondition.ANY, WeatherCondition.ANY,
            "诞生于末地虚空边缘水脉的传说巨鳗，周身萦绕星辰紫焰。"),

    // 下界荒原
    MAGMA_LOACH("magma_loach", "熔岩泥鳅", Material.COD, FishRarity.COMMON,
            18, 40, 14.0, Habitat.NETHER_WASTES, TimeCondition.ANY, WeatherCondition.ANY,
            "在滚烫岩浆表层穿梭自如的耐火小鱼，鱼皮带着余温。"),
    QUARTZ_DACE("quartz_dace", "石英银鲦", Material.COD, FishRarity.UNCOMMON,
            22, 48, 22.0, Habitat.NETHER_WASTES, TimeCondition.ANY, WeatherCondition.ANY,
            "鳞片如同下界石英般洁白闪亮，常在岩浆岸边集群游动。"),
    GLOWSTONE_PUFFER("glowstone_puffer", "荧石河豚", Material.PUFFERFISH, FishRarity.RARE,
            20, 44, 38.0, Habitat.NETHER_WASTES, TimeCondition.ANY, WeatherCondition.ANY,
            "鼓起时腹内宛如点亮一簇荧石，把暗红熔岩映得金亮。"),
    BLAZE_BARRACUDA("blaze_barracuda", "烈焰梭鱼", Material.SALMON, FishRarity.EPIC,
            75, 145, 72.0, Habitat.NETHER_WASTES, TimeCondition.ANY, WeatherCondition.ANY,
            "背鳍燃着烈焰般的火纹，咬钩瞬间仿佛扯动烧红的铁链。"),
    NETHER_GOLD_KOI("nether_gold_koi", "赤金炎鲤", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            88, 175, 175.0, Habitat.NETHER_WASTES, TimeCondition.ANY, WeatherCondition.ANY,
            "吸纳下界金矿脉与熔火灵气蜕变而成的神异锦鲤。"),

    // 绯红森林
    CRIMSON_MINNOW("crimson_minnow", "绯红小鱼", Material.TROPICAL_FISH, FishRarity.COMMON,
            10, 24, 15.0, Habitat.CRIMSON_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "通体绯红如垂泪藤蔓，常躲在绯红菌岸边的熔岩湾里。"),
    SHROOMLIGHT_CARP("shroomlight_carp", "菌光鲤", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            30, 62, 24.0, Habitat.CRIMSON_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "鳞片间透着暖橙菌光，在暗红森林的火海旁格外显眼。"),
    HOGLIN_CATFISH("hoglin_catfish", "獠牙熔鲶", Material.SALMON, FishRarity.RARE,
            55, 112, 42.0, Habitat.CRIMSON_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "生着一对弯曲耐火獠牙的凶猛熔岩鲶鱼，脾气极其暴躁。"),
    WEEPING_EEL("weeping_eel", "垂泪焰鳗", Material.SALMON, FishRarity.EPIC,
            90, 175, 76.0, Habitat.CRIMSON_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "尾鳍拖曳着炽红火星，如垂泪藤般在岩浆中缓缓舒展。"),
    CRIMSON_PHOENIX_FISH("crimson_phoenix_fish", "赤凰火龙鱼", Material.TROPICAL_FISH, FishRarity.LEGENDARY,
            115, 220, 185.0, Habitat.CRIMSON_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "展开羽扇般燃烧鱼鳍的绯红王者，跃出岩浆时火雨纷飞。"),

    // 诡异森林
    WARPED_GUPPY("warped_guppy", "诡异孔雀鱼", Material.TROPICAL_FISH, FishRarity.COMMON,
            8, 18, 15.5, Habitat.WARPED_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "青蓝与紫纹交织的奇特小鱼，丝毫不畏惧周遭炽热岩浆。"),
    TWISTING_NEEDLEFISH("twisting_needlefish", "缠怨针鱼", Material.SALMON, FishRarity.UNCOMMON,
            38, 76, 25.0, Habitat.WARPED_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "细长青绿的身躯在熔岩中扭转穿行，速度极快。"),
    ENDER_FLAME_PUFFER("ender_flame_puffer", "青焰末影豚", Material.PUFFERFISH, FishRarity.RARE,
            22, 46, 44.0, Habitat.WARPED_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "散发诡异青紫微光的河豚，偶会在鱼钩旁短距闪现。"),
    WARPED_MANTA("warped_manta", "幽蓝熔鲼", Material.TROPICAL_FISH, FishRarity.EPIC,
            120, 215, 80.0, Habitat.WARPED_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "翼展如蓝绿菌伞的熔岩巨鲼，滑翔过岩浆时几乎无声。"),
    ABYSSAL_WARP_DRAGON("abyssal_warp_dragon", "诡林溟龙鱼", Material.SALMON, FishRarity.LEGENDARY,
            155, 290, 192.0, Habitat.WARPED_FOREST, TimeCondition.ANY, WeatherCondition.ANY,
            "栖息在诡异森林深处岩浆湖的幽蓝神兽，鳞片透着虚空火光。"),

    // 灵魂沙峡谷
    ASH_GOBY("ash_goby", "玄灰虾虎", Material.COD, FishRarity.COMMON,
            12, 26, 16.0, Habitat.SOUL_SAND_VALLEY, TimeCondition.ANY, WeatherCondition.ANY,
            "覆着一层灰白骨灰般保护膜的底栖小鱼，静伏在灵魂沙畔。"),
    SOUL_LANTERN_FISH("soul_lantern_fish", "魂火灯鱼", Material.TROPICAL_FISH, FishRarity.UNCOMMON,
            20, 44, 26.0, Habitat.SOUL_SAND_VALLEY, TimeCondition.ANY, WeatherCondition.ANY,
            "额前挂着幽蓝灵魂火光囊，在峡谷浓雾下显得格外凄美。"),
    BONE_STURGEON("bone_sturgeon", "白骨冥鲟", Material.SALMON, FishRarity.RARE,
            72, 145, 45.0, Habitat.SOUL_SAND_VALLEY, TimeCondition.ANY, WeatherCondition.ANY,
            "体表覆着骨板般坚硬的白甲，是灵魂沙峡谷古老的化石鱼。"),
    GHAST_RAY("ghast_ray", "恶魂幽蝠鲼", Material.TROPICAL_FISH, FishRarity.EPIC,
            110, 205, 82.0, Habitat.SOUL_SAND_VALLEY, TimeCondition.ANY, WeatherCondition.ANY,
            "苍白宽扁的鱼身带着长长哀鸣声，浮上岩浆面时宛如幽灵。"),
    SOUL_REAPER_EEL("soul_reaper_eel", "青魂冥皇鳗", Material.SALMON, FishRarity.LEGENDARY,
            170, 320, 198.0, Habitat.SOUL_SAND_VALLEY, TimeCondition.ANY, WeatherCondition.ANY,
            "周身燃烧苍蓝灵魂烈焰的传说巨鳗，据说能吞吐峡谷回响。"),

    // 玄武岩三角洲
    CINDER_SMELT("cinder_smelt", "余烬银鱼", Material.COD, FishRarity.COMMON,
            14, 30, 16.0, Habitat.BASALT_DELTAS, TimeCondition.ANY, WeatherCondition.ANY,
            "在玄武岩柱间飞溅的岩浆塘中穿梭，全身泛着暗红炭光。"),
    OBSIDIAN_SNAPPER("obsidian_snapper", "黑曜石鲷", Material.COD, FishRarity.UNCOMMON,
            32, 68, 26.5, Habitat.BASALT_DELTAS, TimeCondition.ANY, WeatherCondition.ANY,
            "鳞片坚硬如冷却后的黑曜石，咬合力惊人。"),
    MAGMA_CUBE_PUFFER("magma_cube_puffer", "熔浆弹跳豚", Material.PUFFERFISH, FishRarity.RARE,
            24, 52, 46.0, Habitat.BASALT_DELTAS, TimeCondition.ANY, WeatherCondition.ANY,
            "会像岩浆怪一样鼓胀弹跳的奇特河豚，表皮裂纹渗出火光。"),
    BASALT_COELACANTH("basalt_coelacanth", "玄武古棘鱼", Material.SALMON, FishRarity.EPIC,
            115, 210, 84.0, Habitat.BASALT_DELTAS, TimeCondition.ANY, WeatherCondition.ANY,
            "披着厚重火山岩甲的古老鱼类，在最狂暴的熔岩池中依旧沉稳。"),
    NETHERITE_LEVIATHAN("netherite_leviathan", "残骸熔龙鲟", Material.SALMON, FishRarity.LEGENDARY,
            195, 360, 215.0, Habitat.BASALT_DELTAS, TimeCondition.ANY, WeatherCondition.ANY,
            "啃食远古残骸锻就合金鳞甲的熔海至尊，拉竿重若千钧。");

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
