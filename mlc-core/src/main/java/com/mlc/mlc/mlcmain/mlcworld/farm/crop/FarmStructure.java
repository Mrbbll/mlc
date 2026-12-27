package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanType;
import java.util.UUID;
import org.bukkit.util.BoundingBox;

/** Integer anchor at the middle of the footprint, first air block above the foundation. */
public record FarmStructure(String world, int x, int y, int z, Kind kind, int turn, UUID owner, long placed) {
    public enum Kind {
        WELL("well", "水井", 1, 3, 800, 37, "手持水壶右键补满水"),
        WINDMILL("windmill", "风车", 2, 8, 1800, 43, "右键打开风车，投入金秋麦穗，30 秒磨制一份"),
        PRESERVES("preserves_jar", FarmArtisanType.PICKLES, 2, 350),
        KEG("keg", FarmArtisanType.ARTISAN_WINE, 2, 800),
        SMOKER("smoker", FarmArtisanType.SMOKED_FISH, 3, 600),
        APIARY("bee_house", FarmArtisanType.WILD_HONEY, 2, 500),
        RACK("ferment_rack", FarmArtisanType.FERMENTED_TOFU, 2, 650),
        COMPOSTER("composter", FarmArtisanType.COMPOST, 2, 300),
        PIG_PEN("pig_pen","猪圈",1,2,450,-1,"手持猪右键入住，最多 1 头"),
        CHICKEN_COOP("chicken_coop","鸡笼",1,2,200,-1,"手持鸡右键入住，最多 1 只"),
        DUCK_COOP("duck_coop","鸭笼",1,2,230,-1,"手持鸭右键入住，最多 1 只"),
        GOOSE_COOP("goose_coop","鹅笼",1,2,260,-1,"手持鹅右键入住，最多 1 只");

        public boolean housing() { return recipe == null && this != WELL && this != WINDMILL; }

        public final FarmArtisanType recipe;

        Kind(String id, FarmArtisanType recipe, int height, int price) {
            this(id, recipe.machineName(), 1, height, price, -1, recipe == FarmArtisanType.WILD_HONEY ? "周围 5 格内有成熟花卉时每日自动采蜜" : "右键打开加工面板", recipe);
        }

        public int productionSeconds() {
            return switch (this) {
                case WINDMILL -> 30;
                case PRESERVES -> 180;
                case KEG -> 600;
                case SMOKER, COMPOSTER -> 300;
                case RACK -> 480;
                default -> 0;
            };
        }

        public String icon() {
            return recipe == null ? "mlc:crops/decor_" + id : recipe.machineModel();
        }

        public static Kind machine(FarmArtisanType recipe) {
            for (Kind k : values()) if (recipe != null && k.recipe == recipe) return k;
            throw new IllegalArgumentException("未注册的加工配方 " + recipe);
        }

        public final String id, label, help;
        public final int radius, height, price, slot;

        Kind(String id, String label, int radius, int height, int price, int slot, String help) {
            this(id, label, radius, height, price, slot, help, null);
        }

        Kind(String id, String label, int radius, int height, int price, int slot, String help, FarmArtisanType recipe) {
            this.recipe = recipe;
            this.id = id;
            this.label = label;
            this.radius = radius;
            this.height = height;
            this.price = price;
            this.slot = slot;
            this.help = help;
        }

        public String size() {
            int width = 2 * radius + 1;
            return width + "×" + width + "×" + height;
        }

        public static Kind from(String id) {
            for (Kind k : values()) if (k.id.equals(id)) return k;
            return null;
        }
    }

    public FarmStructure {
        turn = Math.floorMod(turn, 4);
    }

    record Cell(String world, int x, int y, int z) {}

    void cells(java.util.function.Consumer<Cell> fn) {
        int r = kind.radius;
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++)
                for (int dy = 0; dy < kind.height; dy++)
                    fn.accept(new Cell(world, x + dx, y + dy, z + dz));
    }

    public BoundingBox bounds() {
        int r = kind.radius;
        return new BoundingBox(x-r, y, z-r, x+r+1, y+kind.height, z+r+1);
    }

    // Coordinates in model pixels, origin at ground centre. Positive Z faces the entrance.
    BoundingBox box(double halfWidth, double bottom, double top, double back, double front) {
        double angle = turn * Math.PI / 2;
        double side = Math.round(Math.sin(angle)), forward = Math.round(Math.cos(angle));
        double cx = x + .5 + side * (front + back) / 32;
        double cz = z + .5 + forward * (front + back) / 32;
        double rx = (side == 0 ? halfWidth : (front - back) / 2) / 16;
        double rz = (side == 0 ? (front - back) / 2 : halfWidth) / 16;
        return new BoundingBox(cx-rx, y+bottom/16, cz-rz, cx+rx, y+top/16, cz+rz);
    }

    boolean hits(org.bukkit.util.Vector point) {
        if (solid().contains(point)) return true;
        if (kind.recipe != null || kind.housing()) return bounds().contains(point);
        if (kind == Kind.WELL) {
            return box(23,32,48,-20,20).contains(point) || box(18,18,32,-4,4).contains(point);
        }
        return box(27,95,128,-34,26).contains(point) || box(39,45,123,27,40).contains(point)
                || box(27,50,63,-31,23).contains(point);
    }

    BoundingBox solid() {
        return switch (kind) {
            case WELL -> box(18,0,19,-18,18);
            case WINDMILL -> box(23,0,98,-27,19);
            case PRESERVES -> box(17,0,28,-13,13);
            case KEG -> box(15,0,31,-17,17);
            case SMOKER -> box(15,0,36,-14,14);
            case COMPOSTER -> box(17,0,19,-17,17);
            case RACK -> box(16,0,29,-12,12);
            case PIG_PEN, CHICKEN_COOP, DUCK_COOP, GOOSE_COOP -> box(21,0,18,-21,21);
            case APIARY -> box(16,0,31,-14,14);
        };
    }
}
