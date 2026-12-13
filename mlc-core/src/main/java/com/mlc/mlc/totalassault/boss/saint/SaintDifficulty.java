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
        ULTIMATE("终焉·万象归墟", "战斗中逐渐蓄力，充满后释放范围攻击。"),
        JUDGMENT("圣光裁决", "连续三次锁定，避开半径 2.5 格的光柱。", RiteSkill.class),
        HOLY_PRISON("神圣囚笼", "预警结束后圈内目标被困在光柱内。", RiteSkill.class),
        MIRROR_SPLIT("镜像分身", "本体和两道镜像同时向锁定位置释放三道光束。", RiteSkill.class),
        SANCTUARY("圣域庇护", "六翼合拢，施法期间获得抗性提升 III。", RiteSkill.class),
        STAR_RING("星环爆破", "依次引爆半径 4、8、12 格的光环。", RiteSkill.class),
        BLINK("瞬身降临", "向目标身旁瞬移，短暂预警后震击周围 3 格。", RiteSkill.class),
        CROSS_BURST("神罚十字", "以锁定点为中心引爆十字形光带。", RiteSkill.class),
        GRAVITY_PULL("万象牵引", "将目标拉向法阵中心，随后引爆内圈。", RiteSkill.class),
        AWAKEN("圣痕觉醒", "生命降至 70% 时展开六翼，释放冲击波。", RiteSkill.class),
        LAST_PRAYER("最后的祈祷", "生命降至 10% 时跪地蓄力，随后引爆半径 15 格的区域。", RiteSkill.class);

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

        public boolean isRite() { return settingsType == RiteSkill.class; }
        public String animation() { return name().toLowerCase(Locale.ROOT); }
        public String displayName() { return displayName; }
        public String description() { return description; }
    }

    /** 入场文字：主标题按字符显示，副标题在主标题完成后出现。 */
    public static final String INTRO_TITLE = "第七圣徒";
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

    /** 按难度设置防御类型与暴击抗性；概率使用零至一的小数。 */
    public static CombatAttributes.Defender combatAttributes(String difficulty) {
        return switch (difficulty) {
            case "normal" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0);
            case "hard" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0);
            case "hardcore" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0);
            case "ex" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0);
            case "ins" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0.10);
            case "tm" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0.18);
            case "lu" -> new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, 0.25);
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

    public sealed interface SkillSettings permits AreaSkill, ProjectileSkill, RiteSkill {}

    /** 追加技能：单次伤害、动画持续刻数、结束后的技能间隔刻数。 */
    public record RiteSkill(double damage, int durationTicks, int recoveryTicks) implements SkillSettings {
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

    public RiteSkill rite(Skill skill) { return (RiteSkill) skills.get(skill); }

    public static SaintDifficulty of(String id) {
        return switch (id) {
            case "normal" -> new SaintDifficulty(40, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(2, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(3, 3, 180, 30, 12, 1, 0, 60, 0, 0, 0.8, 80, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.MOVE, new ProjectileSkill(4, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.JUDGMENT, new RiteSkill(1.7, 48, 18)), // 圣光裁决
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(1.6, 52, 18)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new RiteSkill(2.8, 50, 18)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 18)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(2.3, 56, 18)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(2.5, 24, 18)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(2.9, 40, 18)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(3, 48, 18)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(3.2, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(5.2, 80, 18)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(9, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "hard" -> new SaintDifficulty(100, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(5, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(6, 3, 180, 30, 12, 1, 0, 60, 0, 0, 1.2, 80, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(7, 12, 45, 40, 16, 1, 0, 60)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(10, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.JUDGMENT, new RiteSkill(4.25, 48, 18)), // 圣光裁决
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(4, 52, 18)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new RiteSkill(7, 50, 18)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 18)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(5.75, 56, 18)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(6.25, 24, 18)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(7.25, 40, 18)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(7.5, 48, 18)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(8, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(13, 80, 18)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(20, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "hardcore" -> new SaintDifficulty(300, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(10, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(15, 3, 180, 30, 12, 1, 0, 60, 0, 0, 1.6, 100, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(20, 12, 45, 40, 16, 1, 0, 60)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(10, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.JUDGMENT, new RiteSkill(8.5, 48, 18)), // 圣光裁决
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(8, 52, 18)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new RiteSkill(14, 50, 18)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 18)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(11.5, 56, 18)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(12.5, 24, 18)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(14.5, 40, 18)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(15, 48, 18)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(16, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(26, 80, 18)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(48, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "ex" -> new SaintDifficulty(500, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(20, 3, 180, 20, 8, 5, 12, 60)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(25, 3, 180, 30, 12, 1, 0, 60, 0, 0, 2.4, 100, 4)), // 落雷 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(30, 12, 45, 40, 16, 1, 0, 60)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(20, 18, 0.30, 10, 40, 1, 0.75, 0.5, 60)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(19.2, 20, 0.45, 5, 80, 2.5, 0.75, 0.5, 60)), // 头顶弹幕
                    Map.entry(Skill.JUDGMENT, new RiteSkill(17, 48, 18)), // 圣光裁决
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(16, 52, 18)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new RiteSkill(28, 50, 18)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 18)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(23, 56, 18)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(25, 24, 18)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(29, 40, 18)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(30, 48, 18)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(32, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(52, 80, 18)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(78, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "ins" -> new SaintDifficulty(1500, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(40, 3, 180, 20, 8, 5, 12, 56)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(88, 3, 180, 30, 12, 1, 0, 56, 60, 0, 4.2, 120, 4)), // 落雷：迟缓 60 刻，一级 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(82, 12, 45, 40, 16, 1, 0, 56, 60, 0)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(42, 18, 0.32, 10, 40, 1, 0.75, 0.5, 56, 140)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(34, 20, 0.48, 5, 80, 2.5, 0.75, 0.5, 56)), // 头顶弹幕
                    Map.entry(Skill.JUDGMENT, new RiteSkill(34, 48, 18)), // 圣光裁决
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(32, 52, 18)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new RiteSkill(56, 50, 18)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 18)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(46, 56, 18)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(50, 24, 18)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(58, 40, 18)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(60, 48, 18)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(64, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(104, 80, 18)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(138, 20, 180, 60, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "tm" -> new SaintDifficulty(4000, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(45, 3, 180, 18, 7, 5, 11, 50)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(120, 3, 180, 28, 11, 1, 0, 50, 120, 1, 5.8, 120, 4)), // 落雷：迟缓 120 刻，二级 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(114, 12, 45, 36, 15, 1, 0, 50, 80, 0)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(58, 16, 0.34, 9, 40, 1, 0.75, 0.5, 50, 160)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(50, 18, 0.50, 5, 85, 2.5, 0.75, 0.5, 50)), // 头顶弹幕
                    Map.entry(Skill.JUDGMENT, new RiteSkill(38.25, 48, 18)), // 圣光裁决
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(36, 52, 18)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new RiteSkill(63, 50, 18)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 18)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(51.75, 56, 18)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(56.25, 24, 18)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(65.25, 40, 18)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(67.5, 48, 18)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(72, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(117, 80, 18)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(186, 20, 180, 56, 0, 1, 0, 0)))); // 大招，进度满时触发
            case "lu" -> new SaintDifficulty(8000, Map.ofEntries(
                    Map.entry(Skill.NORMAL_ATTACK, new AreaSkill(50, 3.2, 180, 16, 6, 5, 10, 44)), // 普通攻击
                    Map.entry(Skill.LIGHTNING, new AreaSkill(162, 3.2, 180, 26, 10, 1, 0, 44, 180, 1, 8.0, 140, 4)), // 落雷：迟缓 180 刻，二级 + 持续伤害区
                    Map.entry(Skill.SHOCKWAVE, new AreaSkill(156, 13, 48, 34, 14, 1, 0, 44, 100, 1)), // 冲击波
                    Map.entry(Skill.MOVE, new ProjectileSkill(82, 15, 0.36, 8, 40, 1, 0.75, 0.5, 44, 180)), // 移动追踪弹
                    Map.entry(Skill.BARRAGE, new ProjectileSkill(74, 16, 0.52, 4, 90, 2.5, 0.75, 0.5, 44)), // 头顶弹幕
                    Map.entry(Skill.JUDGMENT, new RiteSkill(42.5, 48, 18)), // 圣光裁决
                    Map.entry(Skill.HOLY_PRISON, new RiteSkill(40, 52, 18)), // 神圣囚笼
                    Map.entry(Skill.MIRROR_SPLIT, new RiteSkill(70, 50, 18)), // 镜像分身
                    Map.entry(Skill.SANCTUARY, new RiteSkill(0, 60, 18)), // 圣域庇护
                    Map.entry(Skill.STAR_RING, new RiteSkill(57.5, 56, 18)), // 星环爆破
                    Map.entry(Skill.BLINK, new RiteSkill(62.5, 24, 18)), // 瞬身降临
                    Map.entry(Skill.CROSS_BURST, new RiteSkill(72.5, 40, 18)), // 神罚十字
                    Map.entry(Skill.GRAVITY_PULL, new RiteSkill(75, 48, 18)), // 万象牵引
                    Map.entry(Skill.AWAKEN, new RiteSkill(80, 60, 18)), // 圣痕觉醒
                    Map.entry(Skill.LAST_PRAYER, new RiteSkill(130, 80, 18)), // 最后的祈祷
                    Map.entry(Skill.ULTIMATE, new AreaSkill(240, 20, 180, 52, 0, 1, 0, 0)))); // 大招，进度满时触发
            default -> throw new IllegalArgumentException("未知圣徒难度：" + id);
        };
    }
}
