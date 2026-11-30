package com.mlc.mlc.combat;

import java.util.Locale;

/** 战斗攻击类型与防御类型定义。 */
public final class CombatTypes {
    private CombatTypes() {}

    public enum Attack {
        NONE("无属性"), EXPLOSIVE("爆发"), PIERCING("贯穿"), MYSTIC("神秘"), SONIC("振动");

        private final String displayName;

        Attack(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public static Attack parse(String raw) {
            if (raw == null || raw.isBlank()) return NONE;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return NONE;
            }
        }
    }

    public enum Defense {
        NONE("无属性"), LIGHT("轻装甲"), HEAVY("重装甲"), SPECIAL("特殊装甲"), ELASTIC("弹力装甲");

        private final String displayName;

        Defense(String displayName) {
            this.displayName = displayName;
        }

        public String displayName() {
            return displayName;
        }

        public static Defense parse(String raw) {
            if (raw == null || raw.isBlank()) return NONE;
            try {
                return valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return NONE;
            }
        }
    }
}
