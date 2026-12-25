package com.mlc.mlc.mlcmain.mlcworld;

/**
 * mlcworld 四季定义（按 {@link #ordinal()} 顺序循环）。
 */
public enum Season {
    SPRING("SPRING", "春"),
    SUMMER("SUMMER", "夏"),
    AUTUMN("AUTUMN", "秋"),
    WINTER("WINTER", "冬");

    private final String id;
    private final String displayName;

    Season(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public Season next() {
        Season[] values = values();
        return values[(ordinal() + 1) % values.length];
    }
}
