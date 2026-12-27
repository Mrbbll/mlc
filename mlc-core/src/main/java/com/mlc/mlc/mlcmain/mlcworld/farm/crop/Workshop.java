package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import com.mlc.mlc.mlcmain.mlcworld.farm.FarmService;
import com.mlc.mlc.mlcmain.mlcworld.farm.artisan.FarmArtisanMenu;
import com.mlc.mlc.mlcmain.mlcworld.fishing.SeasonalFishingService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import java.util.*;

import static com.mlc.mlc.mlcmain.mlcworld.farm.crop.FarmStructure.Kind;
import static com.mlc.mlc.mlcmain.mlcworld.farm.crop.WorkshopQueue.Product;

final class Workshop {
    private final CropService crops;
    private final FarmService farms;
    private final StructureStore store;

    Workshop(CropService crops, FarmService farms) {
        this.crops = crops;
        this.farms = farms;
        this.store = crops.database().structures;
    }

    void daily(long day) {
        var world = farms.farmWorld();
        if (world == null) return;
        Map<Integer,List<CropInstance>> byPlot = new HashMap<>();
        for (var crop : crops.database().all()) {
            if (WorkshopQueue.FLOWERS.contains(crop.cropId()))
                byPlot.computeIfAbsent(crop.plotIndex(), i -> new ArrayList<>()).add(crop);
        }
        for (var s : store.all()) {
            if (s.kind() != Kind.APIARY || !s.world().equals(world.getName())) continue;
            var old = store.queue(s);
            if (day <= old.honeyDay()) continue;
            var plot = farms.plotAt(s.x(), s.z());
            if (plot == null) continue;
            int index = plot.plotIndex();
            var nectar = WorkshopQueue.nectar(s, index, byPlot.getOrDefault(index, List.of()), crops.registry()::get);
            store.save(s, old, old.pollinate(day, nectar));
        }
    }

    private Product nearbyFlowers(FarmStructure s) {
        var plot = farms.plotAt(s.x(),s.z());
        if (plot == null) return null;
        return WorkshopQueue.nectar(s,plot.plotIndex(),crops.database().findNear(s.x(),s.y(),s.z(),5),
                crops.registry()::get);
    }

    private static int need(Kind kind) { return kind == Kind.WINDMILL ? 1 : kind.recipe.inputCount(); }

    private Product product(Kind kind, ItemStack stack, FarmFertilizer fertilizer) {
        if (stack == null || stack.getType().isAir() || kind.productionSeconds() <= 0) return null;
        if (kind == Kind.COMPOSTER) return compost(FarmSupply.of(stack),fertilizer);
        if (kind == Kind.RACK && FarmSupply.of(stack)==FarmSupply.TOFU)
            return new Product("豆腐",kind.recipe.computeValue(FarmSupply.TOFU.price+FarmSupply.SALT.price,"tofu"),"fermented_tofu");
        if (kind == Kind.SMOKER || kind == Kind.RACK) {
            var fishing = SeasonalFishingService.instance();
            if (fishing == null) return null;
            String id = fishing.itemFactory().fishId(stack);
            var fish = id == null ? null : fishing.registry().get(id);
            if (fish == null) return null;
            double price = fishing.priceForItem(stack);
            if (kind==Kind.RACK) {
                var chili=crops.registry().get("crimson_chili");
                if (chili==null) return null;
                return new Product(fish.displayName(), Math.round(((price>0 ? price : fish.basePrice())+chili.basePrice())*20)/10.0,"qumi_fish");
            }
            double value = kind.recipe.computeValue(price > 0 ? price : fish.basePrice(), id);
            return value > 0 ? new Product(fish.displayName(), value) : null;
        }
        String id = crops.itemFactory().produceCropId(stack);
        if (id == null || (kind == Kind.WINDMILL && !"gold_wheat".equals(id))) return null;
        if (kind==Kind.PRESERVES && !vegetable(id)) return null;
        var crop = crops.registry().get(id);
        if (crop == null || crop.basePrice() <= 0) return null;
        String quality = crops.itemFactory().produceQuality(stack);
        double multiplier = "GOLD".equals(quality) ? 1.5 : "SILVER".equals(quality) ? 1.25 : 1;
        String grade = multiplier == 1.5 ? "金星·" : multiplier == 1.25 ? "银星·" : "";
        double total = crop.basePrice() * multiplier * need(kind);
        if (kind==Kind.PRESERVES) return new Product(grade + crop.displayName(),
                kind.recipe.computeValue(total+FarmSupply.SALT.price,id),"pickles");
        return new Product(grade + crop.displayName(), kind == Kind.WINDMILL
                ? Math.round(total * 15) / 10.0 : kind.recipe.computeValue(total, id));
    }

    static Product compost(FarmSupply input,FarmFertilizer selected) {
        return input==FarmSupply.MANURE ? new Product("猪粪",0,selected.id()) : null;
    }

    static boolean vegetable(String id) {
        return switch (id) {
            case "spring_turnip","emerald_pea","sakura_radish","dewdrop_cabbage","jade_leek","dawn_potato",
                    "crimson_chili","golden_corn","summer_tomato","violet_eggplant","jade_cucumber",
                    "maple_pumpkin","yam_sweet","lantern_squash","snow_radish","glacier_cabbage" -> true;
            default -> false;
        };
    }

    static String additive(Product product) {
        return switch (Objects.toString(product.recipeId(),"")) {
            case "qumi_fish" -> "绯红辣椒";
            case "pickles","fermented_tofu" -> "盐";
            default -> "";
        };
    }

    private int available(Player p,String side,int skip,int limit,boolean consume) {
        if (side.isEmpty()) return limit;
        int found=0;
        for (int i=0; i<36 && found<limit; i++) {
            ItemStack item=p.getInventory().getItem(i);
            if (i==skip || item==null) continue;
            if (side.equals("盐") ? FarmSupply.of(item)!=FarmSupply.SALT
                    : !"crimson_chili".equals(crops.itemFactory().produceCropId(item))) continue;
            int take=Math.min(item.getAmount(),limit-found);
            if (consume) p.getInventory().setItem(i,take==item.getAmount() ? null : item.asQuantity(item.getAmount()-take));
            found+=take;
        }
        return found;
    }

    static String outputName(Kind k,Product out) {
        if (k==Kind.COMPOSTER) return FarmFertilizer.fromId(out.recipeId()).displayName();
        if ("qumi_fish".equals(out.recipeId())) return "曲米鱼";
        if (k==Kind.PRESERVES && out.recipeId()==null) return "星露果酱罐";
        return k==Kind.WINDMILL ? "黄金面粉" : k.recipe.productName();
    }

    private ItemStack finished(Kind k,Product out) {
        if (k==Kind.COMPOSTER) return crops.itemFactory().createFertilizer(FarmFertilizer.fromId(out.recipeId()),1);
        if ("qumi_fish".equals(out.recipeId())) return FarmArtisanMenu.special("qumi_fish",out.source()+"·曲米鱼","product_qumi_fish",out.value());
        if (k==Kind.PRESERVES && out.recipeId()==null)
            return FarmArtisanMenu.special("berry_jam",out.source()+"·星露果酱罐","product_berry_jam",out.value());
        return k==Kind.WINDMILL ? FarmArtisanMenu.flour(out.value())
                : FarmArtisanMenu.createArtisanProduct(k.recipe,out.source(),out.value());
    }

    // -2 = first matching inventory stack, -1 = cursor, otherwise explicit player inventory slot.
    void submit(Player p, FarmStructure s, int slot, boolean batch, FarmFertilizer selected) {
        var k = s.kind();
        if (k.productionSeconds() <= 0) return;
        var q = store.queue(s);
        if (q.free() == 0) { message(p,"队列已满，请先领取成品"); return; }
        var inv = p.getInventory();
        if (slot == -2) {
            for (int i=0; i<36; i++) {
                ItemStack stack = inv.getItem(i);
                Product candidate=product(k,stack,selected);
                if (candidate!=null && stack.getAmount()>=need(k) && available(p,additive(candidate),i,1,false)>0) {
                    slot = i;
                    break;
                }
            }
            if (slot == -2) { message(p, "缺少原料或配料，需要 " + requirement(k)); return; }
        }
        ItemStack stack = slot == -1 ? p.getItemOnCursor() : inv.getItem(slot);
        Product output = product(k,stack,selected);
        if (output == null || stack.getAmount() < need(k)) { message(p,"需要 " + requirement(k)); return; }
        int count = batch ? Math.min(stack.getAmount()/need(k), q.free()) : 1;
        String extra=additive(output);
        count=available(p,extra,slot,count,false);
        if (count==0) { message(p,"背包中还需要 "+extra+" ×1"); return; }
        int left = stack.getAmount() - count * need(k);
        ItemStack rest = left == 0 ? null : stack.asQuantity(left);
        if (!store.save(s,q,q.submit(k,System.currentTimeMillis(),output,count))) {
            message(p,"队列保存失败，未扣除原料");
            return;
        }
        available(p,extra,slot,count,true);
        if (slot == -1) p.setItemOnCursor(rest);
        else inv.setItem(slot,rest);
        message(p,output.source() + " · 已加入 " + count + " 份");
        p.playSound(p.getLocation(),Sound.BLOCK_BARREL_OPEN,.65f,1.2f);
    }

    void claim(Player p, FarmStructure s) {
        long now = System.currentTimeMillis();
        int given = 0;
        while (true) {
            var q = store.queue(s);
            int ready = q.ready(now);
            if (ready == 0) break;
            var out = q.orders().getFirst().product();
            ItemStack item = finished(s.kind(),out);
            var inv = p.getInventory();
            int slot = inv.firstEmpty();
            int existing = 0;
            for (int i=0; i<36; i++) {
                ItemStack cur = inv.getItem(i);
                if (cur != null && cur.isSimilar(item) && cur.getAmount() < item.getMaxStackSize()) {
                    slot = i;
                    existing = cur.getAmount();
                    break;
                }
            }
            if (slot < 0 || slot >= 36) { message(p,"背包空间不足，未领取的成品已保留"); return; }
            int n = 1;
            while (n < ready && n+existing < item.getMaxStackSize() && out.equals(q.orders().get(n).product())) n++;
            item.setAmount(existing+n);
            if (!store.save(s,q,q.collect(now,n))) { message(p,"保存失败，剩余成品已保留"); return; }
            inv.setItem(slot,item);
            given += n;
        }
        if (given > 0) p.playSound(p.getLocation(),Sound.ENTITY_ITEM_PICKUP,.7f,1.1f);
        message(p,given > 0 ? "已领取 " + given + " 份成品" : "暂无可领取的成品");
    }

    private static String requirement(Kind k) {
        return switch (k) {
            case WINDMILL -> "金秋麦穗 ×1";
            case PRESERVES -> "同种蔬菜 ×2 + 盐 ×1";
            case COMPOSTER -> "猪粪 ×1（饲养猪获得）";
            case RACK -> "豆腐 + 盐，或季节鱼 + 绯红辣椒（各 1 份）";
            case SMOKER -> "季节鱼 ×1";
            case APIARY -> "同地皮 5 格内的成熟花卉";
            default -> "同种同品质作物 ×" + need(k);
        };
    }

    private static void message(Player p, String text) {
        p.sendActionBar(Component.text(text,NamedTextColor.YELLOW));
    }

    private static Component line(String s, NamedTextColor color) {
        return Component.text(s,color).decoration(TextDecoration.ITALIC,false);
    }

    private static String duration(long ms) {
        long sec = Math.max(0,(ms+999)/1000);
        return sec/60 + " 分 " + sec%60 + " 秒";
    }

    void render(Inventory inv, FarmStructure s, FarmFertilizer selected) {
        Kind k = s.kind();
        var q = store.queue(s);
        long now = System.currentTimeMillis();
        int ready = q.ready(now);
        String name = k == Kind.WINDMILL ? "黄金面粉" : k.recipe.productName();
        if (!q.orders().isEmpty()) name=outputName(k,q.orders().getFirst().product());
        else if (k==Kind.RACK) name="腐乳 / 曲米鱼";
        final String heading=k==Kind.COMPOSTER ? "配方 · "+selected.displayName() : name;
        var machine = crops.itemFactory().createDisplayModelItem(k.icon());
        var info = new ArrayList<Component>();
        info.add(line(requirement(k),NamedTextColor.GRAY));
        if (k==Kind.RACK || k==Kind.PRESERVES) info.add(line("提交主料，配料自动从背包扣除",NamedTextColor.YELLOW));
        if (k == Kind.APIARY) {
            Product honey = nearbyFlowers(s);
            if (q.free()==0) info.add(line("蜂箱已满，领取后恢复采蜜",NamedTextColor.YELLOW));
            else if (honey == null) info.add(line("暂无成熟花卉，今日无法采蜜",NamedTextColor.RED));
            else info.add(line("当前蜜源 · " + honey.source(),NamedTextColor.GREEN));
            info.add(line("每日自动采蜜，不消耗花卉",NamedTextColor.GREEN));
            info.add(line("3 株银星 · 6 株金星 · 满仓停产",NamedTextColor.YELLOW));
        } else {
            info.add(line("每份 " + duration(k.productionSeconds()*1000L) + " · 离线继续",NamedTextColor.GRAY));
            info.add(line("拖入此处或 Shift 点击背包原料",NamedTextColor.GREEN));
            info.add(line("空手点击自动选料 · 左键 1 份 / 右键整组",NamedTextColor.YELLOW));
        }
        machine.editMeta(m -> {
            m.itemName(line(k.label + " · " + q.orders().size() + "/" + WorkshopQueue.LIMIT,NamedTextColor.GOLD));
            m.lore(info);
        });
        inv.setItem(13,machine);
        var icon = crops.itemFactory().createDisplayModelItem(k == Kind.WINDMILL ? "mlc:crops/mill_flour" : k.recipe.productModel());
        if (k==Kind.COMPOSTER) icon=crops.itemFactory().createDisplayModelItem(selected.itemModel());
        if ("曲米鱼".equals(name)) icon=crops.itemFactory().createDisplayModelItem("mlc:crops/product_qumi_fish");
        if ("星露果酱罐".equals(name)) icon=crops.itemFactory().createDisplayModelItem("mlc:crops/product_berry_jam");
        var lines = new ArrayList<Component>();
        if (ready < q.orders().size()) {
            long remain = q.orders().get(ready).finish()-now;
            int percent = (int)Math.clamp(100 - (remain+10*k.productionSeconds()-1)/(10*k.productionSeconds()),0,99);
            lines.add(line("当前 " + percent + "% · 剩余 " + duration(remain),NamedTextColor.YELLOW));
            lines.add(line("全部完成还需 " + duration(q.orders().getLast().finish()-now),NamedTextColor.GRAY));
        }
        for (int i=0;i<q.orders().size();i++) {
            var order = q.orders().get(i);
            lines.add(line((i < ready ? "可领取" : i == ready ? "加工中" : "等待中") + " · " + order.product().source()+" → "+outputName(k,order.product()),
                    i < ready ? NamedTextColor.GREEN : NamedTextColor.GRAY));
        }
        if (k==Kind.COMPOSTER) lines.add(line("右键切换新订单配方，已排队的配方不变",NamedTextColor.YELLOW));
        lines.add(line("左键领取全部成品，背包满时保留",NamedTextColor.GREEN));
        icon.editMeta(m -> {
            m.itemName(line(heading + " · 可领取 " + ready + " 份",NamedTextColor.GOLD));
            m.lore(lines);
        });
        icon.setAmount(Math.max(1,ready));
        inv.setItem(15,icon);
    }
}
