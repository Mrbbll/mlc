package com.mlc.mlc.totalassault.boss.weaver;

import com.mlc.mlc.combat.CombatTypes;
import com.mlc.mlc.totalassault.boss.AssaultBoss.SkillInfo;

import java.util.List;

/** 数值为属性克制结算前的伤害，时间以服务器刻计。 */
record WeaverDifficulty(double health, double damage, int recovery, double resistance, int broodSize) {
    static WeaverDifficulty of(String id) {
        return switch (id) {
            case "normal" -> new WeaverDifficulty(40, 2, 48, 0, 2);
            case "hard" -> new WeaverDifficulty(100, 5, 44, 0, 2);
            case "hardcore" -> new WeaverDifficulty(300, 10, 40, 0, 2);
            case "ex" -> new WeaverDifficulty(500, 20, 36, 0, 3);
            case "ins" -> new WeaverDifficulty(1500, 40, 32, .10, 3);
            case "tm" -> new WeaverDifficulty(4000, 55, 28, .18, 4);
            case "lu" -> new WeaverDifficulty(8000, 75, 24, .25, 4);
            default -> throw new IllegalArgumentException("未知蛛王难度：" + id);
        };
    }

    CombatTypes.Attack attackType() {
        return resistance > 0 ? CombatTypes.Attack.PIERCING : CombatTypes.Attack.NONE;
    }

    enum Skill {
        BITE("attack", "毒牙撕咬", "朝正前方撕咬。", 18, 8, 3, 1),
        SILK("silk_shot", "蛛丝束缚", "沿直线喷丝，命中后迟缓两秒。", 42, 20, 1.25, 1),
        DASH("dash_ram", "甲壳重撞", "沿预警线冲撞，每人只受一次伤害。", 25, 8, 1.8, 1.5),
        SLAM("jump_slam", "跃击震地", "跃向锁定点，落地造成范围伤害。", 32, 22, 4, 1.8),
        PULL("web_pull", "蛛丝牵引", "命中后将目标拉向蛛王。", 52, 20, 1.4, .8),
        STAB("leg_stab", "八足连刺", "近身连续四轮穿刺，尽快后撤。", 43, 9, 4.5, .45),
        SUMMON("summon", "蛛群孵化", "召唤可击杀的幼蛛追击，存活十五秒。", 50, 19, 1.6, .35),
        WALL("wall_climb", "悬壁蛛袭", "攀上附近墙面，向锁定位置喷射蛛网。", 24, 0, 3, 1.3),
        BURROW("burrow", "地底伏击", "潜入地下，随后从预警圈破土而出。", 33, 0, 4, 1.8),
        EMERGE("emerge", "破土而出", "钻出地面。", 29, 11, 4, 1.8),
        BLOOM("flower_bloom", "寄生花开", "向目标释放三次孢子脉冲。", 56, 20, 3.5, .6),
        AWAKEN("temple_awaken", "神殿觉醒", "蓄力满后冲击周围，暴击破防可打断。", 60, 34, 10, 3),
        RAGE("rage", "遗迹狂怒", "生命降至四成时震击，随后缩短技能间隔。", 45, 38, 6, 2);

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

    List<SkillInfo> menu() {
        return java.util.Arrays.stream(Skill.values()).filter(s -> s != Skill.EMERGE)
                .map(s -> new SkillInfo(s.title, s.description, List.of(
                        "单次伤害：" + Math.round(damage * s.multiplier * 100) / 100.0
                                + (s == Skill.SUMMON ? "　数量：" + broodSize : ""),
                        (s == Skill.SILK || s == Skill.PULL || s == Skill.DASH ? "半宽：" : "半径：")
                                + s.radius + " 格")))
                .toList();
    }
}
