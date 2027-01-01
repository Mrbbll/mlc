package com.mlc.mlc.totalassault.reforge;

/** 洗练词条品质分级（内部黑盒概率：普通 70% / 优秀 27% / 高级 3%）。 */
public enum ReforgeTier {
    COMMON("普通", 0.70, "<#c4cdd5>"),
    RARE("优秀", 0.27, "<#4cc9f0>"),
    EPIC("高级", 0.03, "<#ff595e>");

    private final String displayName;
    private final double weight;
    private final String colorTag;

    ReforgeTier(String displayName, double weight, String colorTag) {
        this.displayName = displayName;
        this.weight = weight;
        this.colorTag = colorTag;
    }

    public String displayName() {
        return displayName;
    }

    public double weight() {
        return weight;
    }

    public String colorTag() {
        return colorTag;
    }
}
