package com.mlc.mlc.combat;

/** 战斗攻击类型、防御类型及其克制与抵抗关系（标准蔚蓝档案四属性表）。 */
public final class CombatTypes {
    private CombatTypes() {}

    public enum Attack {
        NONE("无属性"), EXPLOSIVE("爆发"), PIERCING("贯穿"), MYSTIC("神秘"), SONIC("振动");
        private final String displayName;
        Attack(String displayName) { this.displayName = displayName; }
        public String displayName() { return displayName; }
    }

    public enum Defense {
        NONE("无属性"), LIGHT("轻装甲"), HEAVY("重装甲"), SPECIAL("特殊装甲"), ELASTIC("弹力装甲");
        private final String displayName;
        Defense(String displayName) { this.displayName = displayName; }
        public String displayName() { return displayName; }
    }

    /**
     * 玩家攻击 Boss 时的属性倍率：
     * - 无属性武器攻击任何目标伤害减半（0.5x）；
     * - Boss 未配置防御类型（NONE）时，有属性武器按 1.0x 计算；
     * - 其余按标准四属性克制/抵抗表计算。
     */
    public static double playerAttackMultiplier(Attack attack, Defense defense) {
        if (attack == null || attack == Attack.NONE) return 0.5;
        if (defense == null || defense == Defense.NONE) return 1.0;
        return elementalMultiplier(attack, defense);
    }

    /**
     * Boss 攻击玩家时的属性倍率：
     * - 玩家头盔无属性（或未佩戴头盔）时，受到所有攻击均为两倍伤害（2.0x）；
     * - 无属性攻击命中带有防御属性的头盔时伤害减半（0.5x）；
     * - 其余按标准四属性克制/抵抗表计算。
     */
    public static double bossAttackMultiplier(Attack attack, Defense defense) {
        if (defense == null || defense == Defense.NONE) return 2.0;
        if (attack == null || attack == Attack.NONE) return 0.5;
        return elementalMultiplier(attack, defense);
    }

    /** 通用四属性克制表：无属性防优先吃 2.0x，无属性攻打有属性防 0.5x，其余走四属性矩阵。 */
    public static double multiplier(Attack attack, Defense defense) {
        if (defense == null || defense == Defense.NONE) return attack == null || attack == Attack.NONE ? 1.0 : 2.0;
        if (attack == null || attack == Attack.NONE) return 0.5;
        return elementalMultiplier(attack, defense);
    }

    private static double elementalMultiplier(Attack attack, Defense defense) {
        return switch (attack) {
            case EXPLOSIVE -> switch (defense) {
                case LIGHT -> 2.0;
                case HEAVY -> 1.0;
                case SPECIAL, ELASTIC -> 0.5;
                case NONE -> 1.0;
            };
            case PIERCING -> switch (defense) {
                case LIGHT -> 0.5;
                case HEAVY -> 2.0;
                case SPECIAL, ELASTIC -> 1.0;
                case NONE -> 1.0;
            };
            case MYSTIC -> switch (defense) {
                case LIGHT, ELASTIC -> 1.0;
                case HEAVY -> 0.5;
                case SPECIAL -> 2.0;
                case NONE -> 1.0;
            };
            case SONIC -> switch (defense) {
                case LIGHT -> 1.0;
                case HEAVY -> 0.5;
                case SPECIAL -> 1.5;
                case ELASTIC -> 2.0;
                case NONE -> 1.0;
            };
            case NONE -> 0.5;
        };
    }
}
