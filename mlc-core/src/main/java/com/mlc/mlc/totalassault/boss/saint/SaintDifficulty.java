package com.mlc.mlc.totalassault.boss.saint;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.boss.AssaultBoss;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 圣徒各难度的血量和技能表；每个技能名称后紧跟该难度的参数。 */
public record SaintDifficulty(double health, Map<Skill, SkillSettings> skills) {
    /** 技能名称和说明与实际伤害参数分开，菜单按当前难度自动组合。 */
    public enum Skill {
        NORMAL_ATTACK("蚀界连环", "连续锁定玩家位置，释放圆形攻击。"),
        LIGHTNING("苍雷神罚", "锁定玩家位置，短暂预警后降下雷击并留下持续伤害区，ins及以上难度会额外缓慢效果。"),
        SHOCKWAVE("裂空之息", "向目标方向释放扇形冲击波。"),
        MOVE("幻影追魂", "依次移动到固定点位，并发射追踪弹，ins及以上难度会额外霜冻效果。", ProjectileSkill.class),
        BARRAGE("星陨天幕", "在上方持续生成射向玩家的弹幕。", ProjectileSkill.class),
        ULTIMATE("终焉·万象归墟", "蓄力满后攻击全场，无法通过走位躲避。"),
        HOLY_PRISON("神圣囚笼", "预警后对圈内目标造成一次伤害，半径 3 格的光柱阻止双向穿越。", RiteSkill.class),
        MIRROR_SPLIT("镜像分身", "生命降至 60% 时召唤两个可击杀的分身，独立移动并交替释放落雷和扇形冲击。", MirrorSkill.class),
        SANCTUARY("圣域庇护", "六翼合拢，施法期间获得抗性提升 III。", RiteSkill.class),
        STAR_RING("星环爆破", "半径 4、8、12 格的星环逐个出现，变金时即将引爆。", RiteSkill.class),
        BLINK("瞬身降临", "向目标身旁瞬移，短暂预警后震击周围 3 格。", RiteSkill.class),
        CROSS_BURST("神罚十字", "金光从四端汇聚，1.5 秒后引爆十字光带。每臂长 15 格、宽 4 格，可向斜角躲避。", RiteSkill.class),
        GRAVITY_PULL("万象牵引", "将目标拉向法阵中心，随后引爆内圈。", RiteSkill.class),
        AWAKEN("圣痕觉醒", "生命降至 70% 时展开六翼，普通技能伤害永久提高 25%。", RiteSkill.class),
        LAST_PRAYER("最后的祈祷", "生命降至 30% 时获得最大生命 3% 的护盾，4 秒内未击破则回复最大生命的 20%。", RiteSkill.class);

        private final String displayName;
        private final String description;
        private final Class<? extends SkillSettings> settingsType;

        Skill(String displayName, String description) {
            this(displayName, description, AreaSkill.class);
        }

        Skill(String displayName, String description, Class<? extends SkillSettings> settingsType) {
            this.displayName = displayName;
            this.description = description;
            this.settingsType = settingsType;
        }

        public boolean isRite() { return Ritual.class.isAssignableFrom(settingsType); }
        public String animation() { return name().toLowerCase(Locale.ROOT); }
        public String displayName() { return displayName; }
        public String description() { return description; }
    }

    /** 入场文字：主标题按字符显示，副标题在主标题完成后出现。 */
    public static final String INTRO_TITLE = Saint.DISPLAY_NAME;
    public static final String INTRO_SUBTITLE = "<#c4abd9>—— 无垢的审判者 ——";
    public static final String INTRO_DIALOGUE = "<#e2d2f0>「愿群星见证，愿神明垂怜。」";
    public static final int INTRO_TITLE_CHARACTER_TICKS = 4;
    /** 镜头结束并开始计时后，圣徒延迟激活技能的时间。 */
    public static final int ACTIVATION_DELAY_TICKS = 200;
    /** 每次有效暴击增加的眩晕值；满一百点触发眩晕，数值越小越难触发。 */
    public static final double STUN_PER_CRITICAL = 8;
    /** 按难度设置攻击类型：低难度（normal~ex）为无属性，ins 及以上为神秘。 */
    public static CombatTypes.Attack attackType(String difficulty) {
        return switch (difficulty) {
            case "normal", "hard", "hardcore", "ex" -> CombatTypes.Attack.NONE;
            case "ins", "tm", "lu" -> CombatTypes.Attack.MYSTIC;
            default -> throw new IllegalArgumentException("未知圣徒难度：" + difficulty);
        };
    }

    /** 按难度设置攻击类型、暴击率与暴击倍率。 */
    public static CombatAttributes.BossAttack bossAttack(String difficulty) {
        CombatTypes.Attack type = attackType(difficulty);
        return switch (difficulty) {
            case "normal", "hard" -> new CombatAttributes.BossAttack(type, 0.0, 1.5);
            case "hardcore" -> new CombatAttributes.BossAttack(type, 0.05, 1.5);
            case "ex" -> new CombatAttributes.BossAttack(type, 0.10, 1.5);
            case "ins" -> new CombatAttributes.BossAttack(type, 0.20, 2.0);
            case "tm" -> new CombatAttributes.BossAttack(type, 0.40, 2.0);
            case "lu" -> new CombatAttributes.BossAttack(type, 0.80, 2.0);
            default -> throw new IllegalArgumentException("未知圣徒难度：" + difficulty);
        };
    }

    /** 按难度设置防御类型、暴击抗性、闪避率与基础减伤；概率使用零至一的小数。 */
    public static CombatAttributes.Defender combatAttributes(String difficulty) {
        return switch (difficulty) {
            case "normal" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0, 0, 0, 0, 0.10, 0.0);
            case "hard" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0, 0, 0, 0, 0.20, 0.0);
            case "hardcore" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0, 0, 0, 0, 0.30, 0.0);
            case "ex" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0, 0, 0, 0, 0.40, 0.5);
            case "ins" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0.10, 0, 0, 0, 0.60, 1.0);
            case "tm" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0.18, 0, 0, 0, 0.70, 2.0);
            case "lu" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0.25, 0, 0, 0, 0.80, 3.0);
            default -> throw new IllegalArgumentException("未知圣徒难度：" + difficulty);
        };
    }
    public static final List<AssaultBoss.CameraPoint> INTRO_POINTS = List.of(
            // 示例：new AssaultBoss.CameraPoint(20, 78, 70, 0, 10, 60),
            //       new AssaultBoss.CameraPoint(25, 76, 80, 90, 5, 60)
            new AssaultBoss.CameraPoint(23,70,87,-12.9f,-25.6f,80),
            new AssaultBoss.CameraPoint(19,70,88,-45.3f,-26.3f,0)
    );

    /** 挑战世界内的绝对坐标；移动时严格按列表填写顺序依次经过所有点位。 */
    public record Point(double x, double y, double z) {}
    public static final List<Point> MOVEMENT_POINTS = List.of(
            // 示例：new Point(100, 70, 100), new Point(110, 70, 100)
            new Point(27, 74, 77),
            new Point(28, 74, 86),
            new Point(21, 74, 77),
            new Point(24, 71, 92)
    );

    public sealed interface SkillSettings permits AreaSkill, ProjectileSkill, Ritual {}

    public sealed interface Ritual extends SkillSettings permits RiteSkill, MirrorSkill {
        double damage();
        int durationTicks();
        int recoveryTicks();
    }

    /** 每只分身的生命、单次伤害、两次施法之间的冷却、本体召唤动作时长、本体后摇（时间均为刻）。 */
    public record MirrorSkill(double health, double damage, int cooldownTicks, int durationTicks,
                              int recoveryTicks) implements Ritual {
        public MirrorSkill {
            if (!Double.isFinite(health) || health <= 0 || !Double.isFinite(damage) || damage <= 0
                    || cooldownTicks <= 0 || durationTicks <= 0 || recoveryTicks < 0) {
                throw new IllegalArgumentException("圣徒镜像分身参数无效");
            }
        }
    }

    /** 追加技能：单次伤害、动画持续刻数、结束后的技能间隔刻数。 */
    public record RiteSkill(double damage, int durationTicks, int recoveryTicks) implements Ritual {
        public RiteSkill {
            if (!Double.isFinite(damage) || damage < 0 || durationTicks <= 0 || recoveryTicks < 0) {
                throw new IllegalArgumentException("圣徒追加技能参数无效");
            }
        }
    }

    /** 范围技能：伤害、半径、半角（度）、预警刻数、冷却秒数、攻击次数、攻击间隔刻数、结束后的技能间隔刻数、
     * 迟缓持续刻数、迟缓等级（0 为一级）、持续伤害区单次伤害、持续伤害区持续刻数、持续伤害区伤害间隔刻数。 */
    public record AreaSkill(double damage, double radius, double halfAngleDegrees, int warningTicks,
                            int cooldownSeconds, int strikes, int strikeIntervalTicks, int recoveryTicks,
                            int slownessTicks, int slownessAmplifier,
                            double zoneDamage, int zoneDurationTicks, int zoneIntervalTicks) implements SkillSettings {
        /** 没有额外迟缓与持续伤害区的技能可以使用这个简写。 */
        public AreaSkill(double damage, double radius, double halfAngleDegrees, int warningTicks,
                         int cooldownSeconds, int strikes, int strikeIntervalTicks, int recoveryTicks) {
            this(damage, radius, halfAngleDegrees, warningTicks, cooldownSeconds, strikes, strikeIntervalTicks, recoveryTicks,
                    0, 0, 0, 0, 0);
        }

        /** 带有迟缓但没有持续伤害区的技能可以使用这个简写。 */
        public AreaSkill(double damage, double radius, double halfAngleDegrees, int warningTicks,
                         int cooldownSeconds, int strikes, int strikeIntervalTicks, int recoveryTicks,
                         int slownessTicks, int slownessAmplifier) {
            this(damage, radius, halfAngleDegrees, warningTicks, cooldownSeconds, strikes, strikeIntervalTicks, recoveryTicks,
                    slownessTicks, slownessAmplifier, 0, 0, 0);
        }
    }

    /** 弹幕技能：伤害、冷却秒数、每刻飞行距离、发射间隔刻数、持续刻数、生成高度、水平偏移、垂直偏移、结束后的技能间隔刻数、命中时的霜冻刻数。
     * 移动追踪弹的持续刻数表示移动至每一个点分别需要的时间；头顶弹幕则表示整个技能的持续时间。
     */
    public record ProjectileSkill(double damage, int cooldownSeconds, double speed, int intervalTicks,
                                  int durationTicks, double spawnHeight, double horizontalSpread,
                                  double verticalSpread, int recoveryTicks, int freezeTicks) implements SkillSettings {
        /** 没有额外霜冻效果的技能可以使用这个简写。 */
        public ProjectileSkill(double damage, int cooldownSeconds, double speed, int intervalTicks,
                               int durationTicks, double spawnHeight, double horizontalSpread, double verticalSpread, int recoveryTicks) {
            this(damage, cooldownSeconds, speed, intervalTicks, durationTicks, spawnHeight, horizontalSpread, verticalSpread, recoveryTicks, 0);
        }
    }

    public SaintDifficulty {
        skills = Map.copyOf(skills);
        skills.forEach((skill, settings) -> {
            if (!skill.settingsType.isInstance(settings)) {
                throw new IllegalArgumentException("技能参数类型不匹配：" + skill);
            }
        });
    }

    /** 未在该难度列出的技能不可使用。 */
    public boolean hasSkill(Skill skill) { return skills.containsKey(skill); }
    public AreaSkill area(Skill skill) { return (AreaSkill) skills.get(skill); }
    public ProjectileSkill projectile(Skill skill) { return (ProjectileSkill) skills.get(skill); }

    public Ritual rite(Skill skill) { return (Ritual) skills.get(skill); }

    public static SaintDifficulty of(String id) {
        return switch (id) {
            case "normal" -> new SaintDifficulty(40, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(1, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(1.5, 3, 180, 30, 12, 1, 0, 60, 0, 0, 0.4, 80, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.MOVE, new ProjectileSkill(2, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.ULTIMATE, new AreaSkill(4.5, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "hard" -> new SaintDifficulty(100, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(2.5, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(3, 3, 180, 30, 12, 1, 0, 60, 0, 0, 0.6, 80, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(3.5, 12, 45, 40, 16, 1, 0, 60)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(5, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.ULTIMATE, new AreaSkill(10, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "hardcore" -> new SaintDifficulty(300, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(5, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(7.5, 3, 180, 30, 12, 1, 0, 60, 0, 0, 0.8, 100, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(10, 12, 45, 40, 16, 1, 0, 60)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(5, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.STAR_RING, new RiteSkill(5.75, SaintLightShow.DURATION, 18)), // 星环爆破
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(7.25, 40, 18)), // 神罚十字
                    Map.entry(Skill.ULTIMATE, new AreaSkill(24, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "ex" -> new SaintDifficulty(500, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(10, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(12.5, 3, 180, 30, 12, 1, 0, 60, 0, 0, 1.2, 100, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(15, 12, 45, 40, 16, 1, 0, 60)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(10, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(9.6, 20, 0.45, 5, 80, 2.5, 0.75, 0.5, 60)), // 头顶弹幕
                    Map.entry(Skill.STAR_RING, new RiteSkill(11.5, SaintLightShow.DURATION, 18)), // 星环爆破
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(14.5, 40, 18)), // 神罚十字
                    Map.entry(Skill.AWAKEN, new RiteSkill(0, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.ULTIMATE, new AreaSkill(39, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "ins" -> new SaintDifficulty(1500, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(20, 3, 180, 20, 8, 5, 12, 62)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(44, 3, 180, 30, 12, 1, 0, 62, 60, 0, 2.1, 120, 4)), // 落雷：迟缓 60 刻，一级 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(41, 12, 45, 40, 16, 1, 0, 62, 60, 0)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(21, 18, 0.32, 10, 40, 1, 0.75, 0.5, 62, 140)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(17, 20, 0.48, 5, 80, 2.5, 0.75, 0.5, 62)), // 头顶弹幕
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(16, 120, 24)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new MirrorSkill(60, 28, 120, 50, 24)), // 镜像分身
                    Map.entry(Skill.STAR_RING, new RiteSkill(23, SaintLightShow.DURATION, 24)), // 星环爆破
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(29, 40, 24)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(30, 48, 24)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(0, 60, 24)), // 圣痕觉醒
                    Map.entry(Skill.ULTIMATE, new AreaSkill(69, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "tm" -> new SaintDifficulty(4000, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(22.5, 3, 180, 18, 7, 5, 11, 56)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(60, 3, 180, 28, 11, 1, 0, 56, 120, 1, 2.9, 120, 4)), // 落雷：迟缓 120 刻，二级 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(57, 12, 45, 36, 15, 1, 0, 56, 80, 0)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(29, 16, 0.34, 9, 40, 1, 0.75, 0.5, 56, 160)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(25, 18, 0.50, 5, 85, 2.5, 0.75, 0.5, 56)), // 头顶弹幕
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(18, 120, 24)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new MirrorSkill(120, 31.5, 110, 50, 24)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 24)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(25.875, SaintLightShow.DURATION, 24)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(28.125, 24, 24)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(32.625, 40, 24)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(33.75, 48, 24)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(0, 60, 24)), // 圣痕觉醒
                    Map.entry(Skill.ULTIMATE, new AreaSkill(93, 20, 180, 56, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "lu" -> new SaintDifficulty(8000, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(25, 3.2, 180, 16, 6, 5, 10, 50)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(81, 3.2, 180, 26, 10, 1, 0, 50, 180, 1, 4.0, 140, 4)), // 落雷：迟缓 180 刻，二级 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(78, 13, 48, 34, 14, 1, 0, 50, 100, 1)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(41, 15, 0.36, 8, 40, 1, 0.75, 0.5, 50, 180)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(37, 16, 0.52, 4, 90, 2.5, 0.75, 0.5, 50)), // 头顶弹幕
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(20, 120, 24)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new MirrorSkill(200, 35, 100, 50, 24)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 24)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(28.75, SaintLightShow.DURATION, 24)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(31.25, 24, 24)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(36.25, 40, 24)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(37.5, 48, 24)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(0, 60, 24)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(0, 80, 24)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(120, 20, 180, 52, 0, 1, 0, 0)))); // 大招，进度满时触发
            default -> throw new IllegalArgumentException("未知圣徒难度：" + id);
        };
    }
}
