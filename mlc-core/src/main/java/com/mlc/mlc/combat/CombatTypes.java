package com.mlc.mlc.combat;

/** 战斗攻击类型、防御类型及其克制关系。 */
public final class CombatTypes {
    private CombatTypes() {}

    public enum Attack { NONE, EXPLOSIVE, PIERCING, MYSTIC, SONIC }

    public enum Defense {
        NONE("无属性"), LIGHT("轻装甲"), HEAVY("重装甲"), SPECIAL("特殊装甲"), ELASTIC("弹力装甲");
        private final String displayName;
        Defense(String displayName) { this.displayName = displayName; }
        public String displayName() { return displayName; }
    }

    /** 攻击类型与对应装甲匹配时克制，其余组合不改变伤害。 */
    public static double multiplier(Attack attack, Defense defense) {
        return switch (attack) {
            case EXPLOSIVE -> defense == Defense.LIGHT ? 2.0 : 1.0;
            case PIERCING -> defense == Defense.HEAVY ? 2.0 : 1.0;
            case MYSTIC -> defense == Defense.SPECIAL ? 2.0 : 1.0;
            case SONIC -> defense == Defense.ELASTIC ? 2.0 : 1.0;
            case NONE -> 1.0;
        };
    }
}
