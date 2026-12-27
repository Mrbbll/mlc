package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

public enum FarmDecoration {
    LANTERN("lantern", "农场暖光提灯", 80, 1, "橘色灯火，点亮田埂"),
    SCARECROW("scarecrow", "田间稻草人", 160, 2, "周围 9×9 格收获时有 15% 概率多得 1 个，效果不叠加"),
    WINDMILL("windmill", "田园风车", 360, 2, "红顶风车，装点田野"),
    WELL("well", "补水石井", 480, 1, "手持任意水壶右键补满水量");

    static final int SCARECROW_RADIUS = 4;

    private final String id, displayName, description;
    private final int price, height;

    FarmDecoration(String id, String displayName, int price, int height, String description) {
        this.id = id;
        this.displayName = displayName;
        this.price = price;
        this.height = height;
        this.description = description;
    }

    public String id() { return id; }
    public String displayName() { return displayName; }
    public int price() { return price; }
    public int height() { return height; }
    public String description() { return description; }
    public String itemModel() { return "mlc:crops/decor_" + id; }
    public String placedModel() { return itemModel() + "_placed"; }

    public static FarmDecoration fromId(String id) {
        for (FarmDecoration type : values()) {
            if (type.id.equals(id)) return type;
        }
        return null;
    }
}
