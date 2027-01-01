package com.mlc.mlc.totalassault.boss.wyvern;

import com.mlc.mlc.combat.CombatAttributes;
import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.boss.AssaultBoss.CameraPoint;
import java.util.List;
import java.util.Set;
import static com.mlc.mlc.totalassault.boss.wyvern.WyvernDifficulty.Skill.*;

record WyvernDifficulty(double health, double damage, int recovery, double resistance,
                        double critChance, double critMultiplier, double dodgeChance, double flatDamageReduction,
                        Set<Skill> skills) {
    static final String INTRO_TITLE = Wyvern.NAME;
    static final String INTRO_SUBTITLE = "<#98eaff>—— 极光之上的守望者 ——";
    static final String INTRO_DIALOGUE = "<#c4f6ff>「风停之时，万物封冻。」";
    static final int INTRO_TITLE_CHARACTER_TICKS = 5;
    // 以默认场地 (8.5,65,0.5) 朝西为基准，换场地时一并移动镜头。
    static final List<CameraPoint> INTRO_POINTS = List.of(
            new CameraPoint(-6.5, 72, -7, -63.4f, 14, 32),
            new CameraPoint(-4, 69, .5, -90, -5, 42),
            new CameraPoint(-3, 68, 6, -115.6f, 0, 34),
            new CameraPoint(-3, 68, .5, -90, 0, 0));
    static final int STUN_TICKS = 100, STUN_PER_CRITICAL = 10, CRASH_TICKS = 60;
    static final double WINTER_THRESHOLD = .5;

    static WyvernDifficulty of(String id) {
        return switch (id) {
            case "normal" -> new WyvernDifficulty(40, 1, 48, 0, 0.0, 1.5, 0.0, 0.0, Set.of(CRYSTAL, DIVE, BREATH, ULTIMATE));
            case "hard" -> new WyvernDifficulty(100, 2.5, 44, 0, 0.0, 1.5, 0.0, 0.0, Set.of(CRYSTAL, DIVE, BREATH, WING, SKIM, ULTIMATE));
            case "hardcore" -> new WyvernDifficulty(300, 5, 40, 0, 0.05, 1.5, 0.05, 0.0, Set.of(CRYSTAL, DIVE, BREATH, WING, SKIM, HAIL, SWEEP, ULTIMATE));
            case "ex" -> new WyvernDifficulty(500, 10, 38, 0, 0.20, 2.0, 0.10, 0.5, Set.of(CRYSTAL, DIVE, BREATH, WING, SKIM, HAIL, SWEEP, WINTER, ULTIMATE));
            case "ins" -> new WyvernDifficulty(1500, 20, 36, .1, 0.30, 4.0, 0.15, 1.5, Set.of(CRYSTAL, DIVE, BREATH, WING, SKIM, HAIL, SWEEP, WINTER, ULTIMATE));
            case "tm" -> new WyvernDifficulty(4000, 27.5, 34, .18, 0.40, 6.0, 0.20, 2.5, Set.of(CRYSTAL, DIVE, BREATH, WING, SKIM, HAIL, SWEEP, WINTER, ULTIMATE));
            case "lu" -> new WyvernDifficulty(8000, 37.5, 32, .25, 0.50, 8.0, 0.30, 4.0, Set.of(CRYSTAL, DIVE, BREATH, WING, SKIM, HAIL, SWEEP, WINTER, ULTIMATE));
            default -> throw new IllegalArgumentException("未知飞龙难度：" + id);
        };
    }

    CombatTypes.Attack attackType() {
        return resistance > 0 ? CombatTypes.Attack.MYSTIC : CombatTypes.Attack.NONE;
    }

    CombatAttributes.BossAttack bossAttack() {
        return new CombatAttributes.BossAttack(attackType(), critChance, critMultiplier);
    }

    CombatAttributes.Defender combatAttributes() {
        return new CombatAttributes.Defender(CombatTypes.Defense.SPECIAL, resistance, 0, 0, 0, dodgeChance, flatDamageReduction);
    }

    enum Skill {
        CRYSTAL("crystal", 14, "霜晶坠落", "脚下落下冰晶。离开落点，站到冰晶后方诱导俯冲。", 34, 3, .85, "落点半径 3 格"),
        DIVE("dive", 0, "折翼俯冲", "空中锁定航线，侧移躲避。撞上冰晶会迫降，露出 3 秒破绽。", 32, 2, 1.35, "航线半宽 2 格，最远 24 格"),
        BREATH("breath", 16, "极光吐息", "朝锁定方向喷吐寒流，横向离开长条区域。", 28, 1.8, 1, "半宽 1.8 格，长 32 格"),
        WING("wing", 16, "逆风振翅", "双翼卷起风压，击退近身目标。", 26, 6, .8, "半径 6 格"),
        HAIL("hail", 8, "追星冰雹", "连续三次标记脚下，保持移动躲避。", 22, 2.5, .65, "每次半径 2.5 格"),
        WINTER("winter", 18, "永冬加冕", "生命降至一半时震碎周围寒霜，之后飞行和能量积累加快。", 40, 8, 1, "半径 8 格"),
        SKIM("skim", 0, "冰翼掠袭", "锁定直线后低空掠过，双翼击退目标。横移离开航线。", 30, 4, 1.15, "半宽 4 格，最远 24 格"),
        SWEEP("sweep", 8, "霜焰横扫", "从扇区一侧向另一侧喷吐霜焰。绕到身后或穿过扫线。", 32, 19, .65, "90° 扇区，射程 19 格，持续 2 秒"),
        ULTIMATE("blizzard", 4, "终焉·极夜风眼", "三轮全场暴雪。依次进入亮起的青色风眼，跟随风眼向飞龙靠近。", 60, 4, 1.6, "风眼半径 4 格，后续每 36 刻一次");

        final String animation, title, description, range;
        final int delay, followThrough;
        final double radius, multiplier;

        Skill(String animation, int followThrough, String title, String description, int delay, double radius, double multiplier, String range) {
            this.animation = animation;
            this.followThrough = followThrough;
            this.title = title;
            this.description = description;
            this.delay = delay;
            this.radius = radius;
            this.multiplier = multiplier;
            this.range = range;
        }
    }
}
