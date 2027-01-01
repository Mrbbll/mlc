package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.boss.AssaultBoss.CameraPoint;

import java.util.List;
import java.util.Set;

import static com.mlc.mlc.totalassault.boss.weaver.WeaverDifficulty.Skill.*;

/** 数值为属性克制结算前的伤害，时间以服务器刻计。 */
record WeaverDifficulty(double health, double damage, int recovery, double resistance,
                        double critChance, double critMultiplier, double dodgeChance, double flatDamageReduction,
                        int broodSize, Set<Skill> skills) {
    static final String INTRO_TITLE = RuinsWeaver.NAME;
    public static final String INTRO_SUBTITLE = "<#8eb87a>—— 丛林遗迹的织网者 ——";
    public static final String INTRO_DIALOGUE = "<#d9e8d0>「……踏入……禁地者……」";

    static final int INTRO_TITLE_CHARACTER_TICKS = 5;
    static final List<CameraPoint> INTRO_POINTS = List.of(
            new CameraPoint(27.5, 74.5, 82, 19.3f, 10.7f, 36),
            new CameraPoint(25.5, 71.5, 85.5, 13f, -8.5f, 30),
            new CameraPoint(21, 72.3, 86, -26.6f, -1.7f, 40),
            new CameraPoint(23.5, 71.9, 87.5, -6.3f, -7.5f, 0));
    static final int ACTIVATION_DELAY_TICKS = 60;
    static final int STUN_PER_CRITICAL = 10;
    static final int STUN_TICKS = 100;
    static final double RAGE_THRESHOLD = .4;
    static final int SILK_COUNT = 3, SILK_INTERVAL = 8, ROOT_TICKS = 40;
    static final int RAIN_WAVES = 5, RAIN_COUNT = 8, RAIN_ROOT_TICKS = 200;
    static final int YOUNG_LIFETIME = 300;

    WeaverDifficulty {
        skills = Set.copyOf(skills);
    }

    static WeaverDifficulty of(String id) {
        return switch (id) {
            case "normal" -> new WeaverDifficulty(40, 1, 48, 0, 0.0, 1.5, 0.0, 0.0, 2,
                    Set.of(BITE, SILK, SLAM, AWAKEN, ULTIMATE));
            case "hard" -> new WeaverDifficulty(100, 2.5, 44, 0, 0.0, 1.5, 0.0, 0.0, 2,
                    Set.of(BITE, SILK, SLAM, AWAKEN, ULTIMATE, DASH));
            case "hardcore" -> new WeaverDifficulty(300, 5, 40, 0, 0.05, 1.5, 0.05, 0.5, 2,
                    Set.of(BITE, SILK, SLAM, AWAKEN, ULTIMATE, DASH, SUMMON, PULL));
            case "ex" -> new WeaverDifficulty(1000, 10, 36, 0, 0.20, 2.0, 0.10, 1.0, 3,
                    Set.of(BITE, SILK, SLAM, AWAKEN, ULTIMATE, DASH, SUMMON, PULL, STAB, BURROW));
            case "ins" -> new WeaverDifficulty(5000, 20, 36, .10, 0.30, 3.0, 0.15, 2.0, 3,
                    Set.of(BITE, SILK, SLAM, AWAKEN, ULTIMATE, DASH, SUMMON, PULL, STAB, BURROW, BLOOM, WALL));
            case "tm" -> new WeaverDifficulty(10000, 30, 32, .18, 0.50, 5.0, 0.20, 3.5, 4,
                    Set.of(BITE, SILK, SLAM, AWAKEN, ULTIMATE, DASH, SUMMON, PULL, STAB, BURROW, BLOOM, WALL, RAGE));
            case "lu" -> new WeaverDifficulty(30000, 40, 28, .25, 0.90, 10.0, 0.20, 5.0, 4,
                    Set.of(BITE, SILK, SLAM, AWAKEN, ULTIMATE, DASH, SUMMON, PULL, STAB, BURROW, BLOOM, WALL, RAGE));
            default -> throw new IllegalArgumentException("未知蛛王难度：" + id);
        };
    }

    CombatTypes.Attack attackType() {
        return resistance > 0 ? CombatTypes.Attack.PIERCING : CombatTypes.Attack.NONE;
    }

    CombatAttributes.BossAttack bossAttack() {
        return new CombatAttributes.BossAttack(attackType(), critChance, critMultiplier);
    }

    CombatAttributes.Defender combatAttributes() {
        return new CombatAttributes.Defender(CombatTypes.Defense.HEAVY, resistance, 0, 0, 0, dodgeChance, flatDamageReduction);
    }

    double youngHealth() { return Math.max(2, health * .025); }
    double chargePerTick(boolean enraged) { return enraged ? .16 : .1; }

    static final int PILLAR_TICKS = 240;

    double flowerHealing() { return health * .0025; }

    double flowerHealth() { return Math.max(2, health * .01); }

    enum Skill {
        BITE("attack", "毒牙撕咬", "正面撕咬击退并施毒，10 秒内每秒每层造成基础伤害的 10%，最多三层。", 18, 8, 3, 1),
        SILK("silk_shot", "蛛丝束缚", "连续喷射三发蛛网，可用石柱阻挡。首次命中击退并禁锢 2 秒，后续命中只刷新禁锢。", 56, 20, 1.25, 1),
        DASH("dash_ram", "甲壳重撞", "沿预警线冲撞并强力击退，每人只受一次伤害。", 25, 8, 1.8, 1.5),
        SLAM("jump_slam", "跃击震地", "跃向锁定点，落地震波向外扩散并击退，可跳跃躲避。", 32, 22, 4, 1.8),
        PULL("web_pull", "蛛丝牵引", "命中后持续拉扯，绕到石柱后可切断蛛丝。", 52, 20, 1.4, .8),
        STAB("leg_stab", "八足连刺", "近身连续四轮穿刺，最后一击强力击退。", 43, 9, 4.5, .45),
        SUMMON("summon", "蛛群孵化", "召唤存活 15 秒的幼蛛，攻击可叠加毒牙的毒素。", 50, 19, 1.6, .35),
        WALL("wall_climb", "悬壁猎杀", "沿墙游走，可喷丝或孵化。锁定红圈后飞扑，落地留下 7 秒减速蛛网，自身硬直 1.5 秒。", 147, 117, 4, 2.2),
        BURROW("burrow", "地底伏击", "潜地追踪并制造假落点，最终从翻土的真圈破土击飞。", 33, 0, 4, 1.8),
        EMERGE("emerge", "破土而出", "钻出地面。", 29, 11, 4, 1.8),
        BLOOM("flower_bloom", "寄生花开", "场上限一朵，直至击毁。每秒为蛛王恢复最大生命的 0.25%，毒雾每秒叠加一层毒素。", 56, 20, 3.5, .35),
        AWAKEN("temple_awaken", "神殿觉醒", "升起八根石柱，可阻挡蛛网并切断牵引。", 60, 34, 6, 0),
        ULTIMATE("jump_slam", "终焉·神殿葬礼", "蛛王跃起，向玩家周围降下多波蛛丝。触碰后随丝下坠，落地后禁锢 10 秒。", 144, 20, 7, 0),
        RAGE("rage", "遗迹狂怒", "生命降至 40% 时永久加速，技能间隔减半，幼蛛移动和攻击加快。", 45, 38, 0, 0);

        final String animation, title, description;
        final int duration, impact;
        final double radius, multiplier;

        Skill(String animation, String title, String description, int duration, int impact,
              double radius, double multiplier) {
            this.animation = animation;
            this.title = title;
            this.description = description;
            this.duration = duration;
            this.impact = impact;
            this.radius = radius;
            this.multiplier = multiplier;
        }
    }
}
