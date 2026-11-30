package com.mlc.mlc.combat;

/** 攻击属性对防御属性的克制档位，统一维护显示标签、伤害倍率与默认浮字样式。 */
public enum Effectiveness {
    WEAK("WEAK", 2.0, "<red>WEAK <damage></red>"),
    EFFECTIVE("EFFECTIVE", 1.5, "<#ff9f43>EFFECTIVE <damage></#ff9f43>"),
    NORMAL("NORMAL", 1.0, "<gray>NORMAL <white><damage></white>"),
    RESISTANT("RESISTANT", 0.5, "<#829ab1>RESISTANT <damage></#829ab1>");

    private final String label;
    private final double multiplier;
    private final String defaultFormat;

    Effectiveness(String label, double multiplier, String defaultFormat) {
        this.label = label;
        this.multiplier = multiplier;
        this.defaultFormat = defaultFormat;
    }

    public String label() {
        return label;
    }

    public double multiplier() {
        return multiplier;
    }

    public String defaultFormat() {
        return defaultFormat;
    }

    /**
     * 通用属性克制判定（标准蔚蓝档案四属性表）：
     * - 双方均无属性：NORMAL；
     * - 无属性防御受到任意非无属性攻击：WEAK；
     * - 无属性攻击命中任意非无属性防御：RESISTANT；
     * - 其余按四属性矩阵判定。
     */
    public static Effectiveness of(CombatTypes.Attack attack, CombatTypes.Defense defense) {
        boolean noAttack = attack == null || attack == CombatTypes.Attack.NONE;
        boolean noDefense = defense == null || defense == CombatTypes.Defense.NONE;
        if (noAttack && noDefense) return NORMAL;
        if (noDefense) return WEAK;
        if (noAttack) return RESISTANT;
        return elemental(attack, defense);
    }

    /**
     * 总力战玩家攻击 Boss 时的克制档位：
     * - 无属性武器攻击任何目标均为 RESISTANT（0.5x）；
     * - Boss 未配置防御类型（NONE）时，有属性武器为 NORMAL（1.0x）；
     * - 其余按四属性矩阵判定。
     */
    public static Effectiveness forPlayerAttack(CombatTypes.Attack attack, CombatTypes.Defense defense) {
        if (attack == null || attack == CombatTypes.Attack.NONE) return RESISTANT;
        if (defense == null || defense == CombatTypes.Defense.NONE) return NORMAL;
        return elemental(attack, defense);
    }

    /**
     * 总力战 Boss 攻击玩家时的克制档位：
     * - 玩家头盔无属性（或未佩戴头盔）时为 WEAK（2.0x）；
     * - 无属性攻击命中带有防御属性的头盔时为 RESISTANT（0.5x）；
     * - 其余按四属性矩阵判定。
     */
    public static Effectiveness forBossAttack(CombatTypes.Attack attack, CombatTypes.Defense defense) {
        if (defense == null || defense == CombatTypes.Defense.NONE) return WEAK;
        if (attack == null || attack == CombatTypes.Attack.NONE) return RESISTANT;
        return elemental(attack, defense);
    }

    private static Effectiveness elemental(CombatTypes.Attack attack, CombatTypes.Defense defense) {
        return switch (attack) {
            case EXPLOSIVE -> switch (defense) {
                case LIGHT -> WEAK;
                case HEAVY, NONE -> NORMAL;
                case SPECIAL, ELASTIC -> RESISTANT;
            };
            case PIERCING -> switch (defense) {
                case LIGHT -> RESISTANT;
                case HEAVY -> WEAK;
                case SPECIAL, ELASTIC, NONE -> NORMAL;
            };
            case MYSTIC -> switch (defense) {
                case LIGHT, ELASTIC, NONE -> NORMAL;
                case HEAVY -> RESISTANT;
                case SPECIAL -> WEAK;
            };
            case SONIC -> switch (defense) {
                case LIGHT, NONE -> NORMAL;
                case HEAVY -> RESISTANT;
                case SPECIAL -> EFFECTIVE;
                case ELASTIC -> WEAK;
            };
            case NONE -> RESISTANT;
        };
    }
}
