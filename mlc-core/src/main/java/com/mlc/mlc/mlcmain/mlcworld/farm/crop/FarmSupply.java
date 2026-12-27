package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;

public enum FarmSupply {
    SALT("盐",3,"咸菜罐和腐乳发酵架的辅料",null),
    TOFU("豆腐",12,"与盐一起放上发酵架制作腐乳",null),
    FEED("养殖饲料",5,"右键投喂 1 份，潜行投喂最多 8 份",null),
    CHICKEN("鸡",100,"散养、围栏圈养或鸡笼 · 每日鸡蛋",FarmStructure.Kind.CHICKEN_COOP),
    DUCK("鸭",140,"散养、围栏圈养或鸭笼 · 每日鸭蛋",FarmStructure.Kind.DUCK_COOP),
    GOOSE("鹅",180,"散养、围栏圈养或鹅笼 · 每日鹅蛋",FarmStructure.Kind.GOOSE_COOP),
    PIG("猪",240,"必须入住猪圈 · 每日猪粪，需堆肥后施用",FarmStructure.Kind.PIG_PEN),
    DOG("狗",220,"地面散养 · 陪伴动物，无每日产物",null),
    MANURE("猪粪",0,"投入堆肥箱加工为肥料，不能直接施用",null);

    public static final List<FarmSupply> SHOP = List.of(SALT,TOFU,FEED,CHICKEN,DUCK,GOOSE,PIG,DOG);

    public final String label, help;
    public final int price;
    final FarmStructure.Kind home;
    private static final NamespacedKey KEY = Objects.requireNonNull(NamespacedKey.fromString("mlc:farm_supply"));

    FarmSupply(String label,int price,String help,FarmStructure.Kind home) {
        this.label=label; this.price=price; this.help=help; this.home=home;
    }

    public boolean animal() { return home!=null || this==DOG; }
    boolean accepts(FarmStructure.Kind kind) { return animal() && (kind==null ? this!=PIG : kind==home); }
    public String model() { return "mlc:crops/ranch_"+name().toLowerCase(Locale.ROOT); }

    public ItemStack item(int count) {
        ItemStack item=ItemStack.of(Material.PAPER,count);
        item.editMeta(meta -> {
            meta.setItemModel(NamespacedKey.fromString(model()));
            meta.itemName(Component.text(label, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC,false));
            var lore=new ArrayList<Component>();
            lore.add(Component.text(help,NamedTextColor.GRAY).decoration(TextDecoration.ITALIC,false));
            if (animal()) {
                lore.add(Component.text("右键放养或入住 · 饲料右键喂食",NamedTextColor.GREEN).decoration(TextDecoration.ITALIC,false));
                lore.add(Component.text(this==DOG ? "潜行空手右键收回" : "空手右键领取 · 潜行空手收回",NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC,false));
            }
            meta.lore(lore);
            meta.getPersistentDataContainer().set(KEY,PersistentDataType.STRING,name());
        });
        return item;
    }

    static FarmSupply of(ItemStack item) {
        if (item==null || item.getType()!=Material.PAPER || !item.hasItemMeta()) return null;
        String id=item.getItemMeta().getPersistentDataContainer().get(KEY,PersistentDataType.STRING);
        for (var s:values()) if (s.name().equals(id)) return s;
        return null;
    }
}
