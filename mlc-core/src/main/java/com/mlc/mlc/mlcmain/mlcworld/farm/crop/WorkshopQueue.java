package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import java.util.*;
import java.util.function.Function;
import static com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmStructure.Kind;

/** Immutable per-building state. Finished orders stay in the same bounded FIFO until collected. */
record WorkshopQueue(long honeyDay, List<Order> orders) {
    static final int LIMIT = 8;
    static final WorkshopQueue EMPTY = new WorkshopQueue(-1, List.of());
    static final Set<String> FLOWERS = Set.of("honey_tulip", "peach_blossom_tea", "solar_sunflower",
            "coral_lotus", "osmanthus_flower", "ice_rose", "snow_lotus");

    record Product(String source, double value, String recipeId) {
        Product(String source, double value) { this(source, value, null); }
        Product {
            if (source == null || source.isBlank() || !Double.isFinite(value) || value < 0 || (value == 0 && FarmFertilizer.fromId(recipeId) == null))
                throw new IllegalArgumentException("Invalid workshop product");
        }
    }
    record Order(Product product, long finish) {}

    WorkshopQueue {
        orders = List.copyOf(orders);
        if (orders.size() > LIMIT) throw new IllegalArgumentException("Workshop overflow");
    }

    int free() { return LIMIT - orders.size(); }
    int ready(long now) {
        int n = 0;
        while (n < orders.size() && orders.get(n).finish <= now) n++;
        return n;
    }

    WorkshopQueue submit(Kind kind, long now, Product product, int count) {
        long duration = kind.productionSeconds() * 1000L;
        if (duration <= 0 || count < 1 || count > free()) throw new IllegalArgumentException("Invalid batch");
        var next = new ArrayList<>(orders);
        long finish = next.isEmpty() ? now : Math.max(now, next.getLast().finish);
        for (int i=0; i<count; i++) {
            finish = Math.addExact(finish, duration);
            next.add(new Order(Objects.requireNonNull(product), finish));
        }
        return new WorkshopQueue(honeyDay, next);
    }

    WorkshopQueue collect(long now, int count) {
        if (count <= 0 || count > ready(now)) throw new IllegalArgumentException("Not ready");
        return new WorkshopQueue(honeyDay, orders.subList(count, orders.size()));
    }

    WorkshopQueue pollinate(long day, Product honey) {
        if (day <= honeyDay) return this;
        var next = new ArrayList<>(orders);
        if (honeyDay >= 0 && honey != null) {
            int count = (int) Math.min(day - honeyDay, free());
            for (int i=0; i<count; i++) next.add(new Order(honey, 0));
        }
        // Full and flowerless days expire too. Never pay twice after a restart or clock rollback.
        return new WorkshopQueue(day, next);
    }

    static Product nectar(FarmStructure hive, int plot, Iterable<CropInstance> nearby,
                          Function<String,CropDefinition> lookup) {
        CropDefinition best = null;
        int blooms = 0;
        for (var crop : nearby) {
            if (crop.plotIndex() != plot || !FLOWERS.contains(crop.cropId())
                    || Math.abs(crop.y()-hive.y()) > 2 || Math.abs(crop.x()-hive.x()) > 5
                    || Math.abs(crop.z()-hive.z()) > 5) continue;
            var def = lookup.apply(crop.cropId());
            if (def == null || !def.isMature(crop.stage()) || def.basePrice() <= 0) continue;
            blooms++;
            if (best == null || def.basePrice() > best.basePrice()
                    || (def.basePrice() == best.basePrice() && def.id().compareTo(best.id()) < 0)) best = def;
        }
        if (best == null) return null;
        double quality = blooms >= 6 ? 1.5 : blooms >= 3 ? 1.25 : 1;
        String grade = blooms >= 6 ? "金星·" : blooms >= 3 ? "银星·" : "";
        return new Product(grade + best.displayName(), Kind.APIARY.recipe.computeValue(best.basePrice()*quality, best.id()));
    }
}
