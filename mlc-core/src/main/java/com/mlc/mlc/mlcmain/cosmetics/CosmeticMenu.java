package com.mlc.mlc.mlcmain.cosmetics;

import com.mlc.mlc.mlcmain.dialog.ExperienceMode;

import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.AuraCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.BackCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.SlotType;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticCatalog.TrailCosmetic;
import com.mlc.mlc.mlcmain.cosmetics.CosmeticStore.Profile;
import com.mlc.mlc.mlcmain.menu.Mlcmenu;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DyedItemColor;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.Mlc.miniMessage;

/**
 * 时装中心菜单（背饰、光环、脚步 + 调色器）。
 */
public final class CosmeticMenu implements Listener {
    private static final int SIZE = 54;
    private static final int CONTENT_START = 9;
    private static final int CONTENT_SLOTS = 36;

    private static final int SLOT_SUMMARY = 0;
    private static final int SLOT_TAB_BACK = 2;
    private static final int SLOT_TAB_AURA = 3;
    private static final int SLOT_TAB_TRAIL = 4;
    private static final int SLOT_COLOR_TOP = 6;
    private static final int SLOT_SELF_VISIBLE = 7;
    private static final int SLOT_CLEAR = 8;

    private static final int SLOT_BACK_MAIN = 45;
    private static final int SLOT_PREV_PAGE = 47;
    private static final int SLOT_PAGE_INFO = 49;
    private static final int SLOT_NEXT_PAGE = 51;
    private static final int SLOT_COLOR_BOTTOM = 53;

    private static final int SLOT_COLOR_DIALOG = 7;
    private static final int SLOT_COLOR_RESET = 8;
    private static final int SLOT_R_MINUS = 27;
    private static final int SLOT_R_PLUS = 28;
    private static final int SLOT_G_MINUS = 30;
    private static final int SLOT_G_PLUS = 31;
    private static final int SLOT_B_MINUS = 33;
    private static final int SLOT_B_PLUS = 34;
    private static final int SLOT_COLOR_STATUS = 35;

    private record ColorPreset(String name, Material icon, int rgb) {
        Color color() {
            return Color.fromRGB(rgb);
        }
    }

    private static final List<ColorPreset> COLOR_PRESETS = List.of(
            new ColorPreset("纯白", Material.WHITE_CONCRETE, 0xFFFFFF),
            new ColorPreset("银灰", Material.LIGHT_GRAY_CONCRETE, 0xC8D0D8),
            new ColorPreset("曜石黑", Material.BLACK_CONCRETE, 0x1A1B22),
            new ColorPreset("绯红", Material.RED_CONCRETE, 0xFF3344),
            new ColorPreset("珊瑚粉", Material.PINK_CONCRETE, 0xFF6B8B),
            new ColorPreset("落日橙", Material.ORANGE_CONCRETE, 0xFF8C24),
            new ColorPreset("琥珀金", Material.YELLOW_CONCRETE, 0xFFD166),
            new ColorPreset("青柠", Material.LIME_CONCRETE, 0x80FF44),
            new ColorPreset("翡翠绿", Material.GREEN_CONCRETE, 0x2EE59D),
            new ColorPreset("薄荷青", Material.LIGHT_BLUE_CONCRETE, 0xB8FFDE),
            new ColorPreset("冰川青", Material.CYAN_CONCRETE, 0x22E5FF),
            new ColorPreset("天蓝", Material.BLUE_CONCRETE, 0x4EA8FF),
            new ColorPreset("深海蓝", Material.LAPIS_BLOCK, 0x3355FF),
            new ColorPreset("靛紫", Material.PURPLE_CONCRETE, 0x7C4DFF),
            new ColorPreset("霓虹紫", Material.MAGENTA_CONCRETE, 0xC77DFF),
            new ColorPreset("品红", Material.MAGENTA_DYE, 0xFF4FD8),
            new ColorPreset("赤铜", Material.BROWN_CONCRETE, 0xB86B43),
            new ColorPreset("霜银", Material.QUARTZ_BLOCK, 0xE6EEF8)
    );

    private enum Mode {
        BROWSE,
        COLOR
    }

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        private Mode mode = Mode.BROWSE;
        private SlotType tab = SlotType.BACK;
        private int page = 0;

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    public static void open(Player player) {
        open(player, SlotType.BACK, 0);
    }

    public static void open(Player player, SlotType tab, int page) {
        if (!ExperienceMode.allowsPersonalEffects(player.getUniqueId())) {
            player.sendMessage(line("<#ffb4a8>纯生电模式下无法使用装扮，重新登录可切换体验。"));
            return;
        }
        Holder holder = new Holder();
        holder.tab = tab != null ? tab : SlotType.BACK;
        holder.page = Math.max(0, page);
        holder.inventory = Bukkit.createInventory(holder, SIZE, line("<#ff9ef5>时装中心"));
        render(player, holder);
        player.openInventory(holder.inventory);
    }

    public static void openColor(Player player, SlotType tab) {
        if (!ExperienceMode.allowsPersonalEffects(player.getUniqueId())) return;
        if (!canColorSlot(player, tab)) {
            player.sendMessage(line("<#ffb4a8>请先装备一个可调色的" + tab.displayName() + "。"));
            open(player, tab, 0);
            return;
        }
        Holder holder = new Holder();
        holder.mode = Mode.COLOR;
        holder.tab = tab;
        holder.inventory = Bukkit.createInventory(holder, SIZE, line("<#ffd166>时装调色器"));
        render(player, holder);
        player.openInventory(holder.inventory);
    }

    private static void reopenWithTitle(Player player, Holder holder, String title) {
        Inventory next = Bukkit.createInventory(holder, SIZE, line(title));
        holder.inventory = next;
        render(player, holder);
        player.openInventory(next);
    }

    private static void render(Player player, Holder holder) {
        if (holder.mode == Mode.BROWSE) renderBrowse(player, holder);
        else renderColor(player, holder);
    }

    private static void renderBrowse(Player player, Holder holder) {
        Inventory inv = holder.inventory;
        inv.clear();
        ItemStack border = icon(Material.BLACK_STAINED_GLASS_PANE, " ", false);
        for (int i = 0; i < 9; i++) inv.setItem(i, border);
        for (int i = SIZE - 9; i < SIZE; i++) inv.setItem(i, border);

        Profile profile = CosmeticStore.get(player);
        List<BackCosmetic> backs = visibleBacks(player);
        List<AuraCosmetic> auras = visibleAuras(player);
        List<TrailCosmetic> trails = visibleTrails(player);

        BackCosmetic equippedBack = CosmeticCatalog.findBack(profile.backId());
        if (equippedBack != null && !CosmeticStore.isUnlocked(player, SlotType.BACK, equippedBack.id())) equippedBack = null;
        AuraCosmetic equippedAura = CosmeticCatalog.findAura(profile.auraId());
        if (equippedAura != null && !CosmeticStore.isUnlocked(player, SlotType.AURA, equippedAura.id())) equippedAura = null;
        TrailCosmetic equippedTrail = CosmeticCatalog.findTrail(profile.trailId());
        if (equippedTrail != null && !CosmeticStore.isUnlocked(player, SlotType.TRAIL, equippedTrail.id())) equippedTrail = null;

        inv.setItem(SLOT_SUMMARY, icon(Material.ARMOR_STAND, "<#b8ffde>当前时装配置", false,
                "<#aab8b0>背饰：<#ffffff>" + (equippedBack != null ? equippedBack.displayName() : "未穿戴"),
                "<#aab8b0>光环：<#ffffff>" + (equippedAura != null ? equippedAura.displayName() : "未穿戴"),
                "<#aab8b0>脚步：<#ffffff>" + (equippedTrail != null ? equippedTrail.displayName() : "未穿戴"),
                CosmeticStore.hasAllAccess(player)
                        ? "<#ffd166>管理员模式：已解锁全部时装"
                        : "<#71877a>仅显示已解锁的时装"));

        inv.setItem(SLOT_TAB_BACK, tabIcon(Material.ELYTRA, SlotType.BACK, holder.tab == SlotType.BACK, backs.size()));
        inv.setItem(SLOT_TAB_AURA, tabIcon(Material.NETHER_STAR, SlotType.AURA, holder.tab == SlotType.AURA, auras.size()));
        inv.setItem(SLOT_TAB_TRAIL, tabIcon(Material.LEATHER_BOOTS, SlotType.TRAIL, holder.tab == SlotType.TRAIL, trails.size()));

        boolean colorable = canColorSlot(player, holder.tab);
        inv.setItem(SLOT_COLOR_TOP, icon(Material.BRUSH,
                colorable ? "<#ffd166>背饰调色器" : "<#71877a>背饰调色器",
                false,
                colorable ? "<#aab8b0>调整当前已穿戴背饰的颜色"
                        : "<#ffb4a8>请先穿戴可染色的背饰",
                "<#71877a>光环与脚步使用原版粒子，无需调色"));

        inv.setItem(SLOT_SELF_VISIBLE, icon(profile.selfBackVisible() ? Material.ENDER_EYE : Material.ENDER_PEARL,
                "<#b8ffde>本人背饰可见：" + (profile.selfBackVisible() ? "<#53ff24>开启" : "<#ffb4a8>关闭"),
                false,
                "<#aab8b0>关闭后自己视角不再显示自己的背饰，",
                "<#aab8b0>其他玩家仍能正常看到。",
                "<#ffff55>» 点击切换"));

        inv.setItem(SLOT_CLEAR, icon(Material.BARRIER, "<#ffb4a8>卸下时装", false,
                "<#ffff55>» 左键卸下当前「" + holder.tab.displayName() + "」",
                "<#ffb4a8>» 右键一键卸下全部时装"));

        int totalItems = switch (holder.tab) {
            case BACK -> backs.size();
            case AURA -> auras.size();
            case TRAIL -> trails.size();
        };
        int totalPages = Math.max(1, (totalItems + CONTENT_SLOTS - 1) / CONTENT_SLOTS);
        holder.page = Math.max(0, Math.min(holder.page, totalPages - 1));
        int offset = holder.page * CONTENT_SLOTS;

        if (totalItems == 0) {
            inv.setItem(CONTENT_START + 13, icon(Material.IRON_BARS,
                    "<#ffb4a8>暂未解锁任何" + holder.tab.displayName(),
                    false,
                    "<#aab8b0>未解锁的时装不会在此显示",
                    "<#71877a>请联系管理员授予对应时装权限"));
        } else {
            for (int i = 0; i < CONTENT_SLOTS && offset + i < totalItems; i++) {
                int idx = offset + i;
                inv.setItem(CONTENT_START + i, switch (holder.tab) {
                    case BACK -> backButton(backs.get(idx), profile);
                    case AURA -> auraButton(auras.get(idx), profile);
                    case TRAIL -> trailButton(trails.get(idx), profile);
                });
            }
        }

        inv.setItem(SLOT_BACK_MAIN, icon(Material.ARROW, "<#b8ffde>« 返回快捷菜单", false));
        if (holder.page > 0) inv.setItem(SLOT_PREV_PAGE, icon(Material.SPECTRAL_ARROW, "<#b8ffde>上一页", false));
        if (holder.page + 1 < totalPages) inv.setItem(SLOT_NEXT_PAGE, icon(Material.SPECTRAL_ARROW, "<#b8ffde>下一页", false));
        inv.setItem(SLOT_PAGE_INFO, icon(Material.BOOK,
                "<#b8ffde>" + holder.tab.displayName() + " · 第 " + (holder.page + 1) + " / " + totalPages + " 页",
                false,
                "<#aab8b0>左键点击穿戴 / 再次点击卸下",
                holder.tab == SlotType.BACK ? "<#aab8b0>右键可直接穿戴可染色背饰并调色" : "<#aab8b0>使用原版精选粒子特效"));
        inv.setItem(SLOT_COLOR_BOTTOM, icon(Material.CAULDRON,
                colorable ? "<#ffd166>打开调色器" : "<#71877a>打开调色器",
                false,
                "<#aab8b0>仅可染色背饰支持 18 种预设与 RGB/HEX 调色"));
    }

    private static ItemStack tabIcon(Material material, SlotType type, boolean selected, int count) {
        return icon(material,
                (selected ? "<#ffd166>" : "<#d8e3dc>") + type.displayName(),
                selected,
                "<#aab8b0>共 <#ffffff>" + count + " <#aab8b0>款",
                selected ? "<#b8ffde>» 当前浏览" : "<#ffff55>» 点击切换");
    }

    private static ItemStack backButton(BackCosmetic back, Profile profile) {
        boolean active = back.id().equals(profile.backId());
        List<String> lore = new ArrayList<>();
        lore.add(back.dyeable() ? "<#b8ffde>支持自定义染色" : "<#71877a>固定配色（不支持染色）");
        if (active) {
            lore.add("<#53ff24>✔ 当前已穿戴");
            lore.add("<#ffb4a8>» 左键卸下");
        } else {
            lore.add("<#ffff55>» 左键穿戴");
        }
        if (back.dyeable()) lore.add("<#b8ffde>» 右键穿戴并调色");

        ItemStack item = icon(Material.LEATHER_HORSE_ARMOR,
                (active ? "<#53ff24>✔ " : "<#ffd166>") + back.displayName(),
                active, lore.toArray(String[]::new));
        item.setData(DataComponentTypes.ITEM_MODEL, back.modelKey(false));
        if (back.dyeable()) {
            item.setData(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(profile.effectiveBackColor()));
        }
        return item;
    }

    private static ItemStack auraButton(AuraCosmetic aura, Profile profile) {
        boolean active = aura.id().equals(profile.auraId());
        List<String> lore = new ArrayList<>();
        lore.add(aura.rising()
                ? "<#b8ffde>原版粒子光环 · 周身随机生成并上升"
                : "<#b8ffde>原版粒子光环 · 周身随机生成并飘落");
        if (active) {
            lore.add("<#53ff24>✔ 当前已穿戴");
            lore.add("<#ffb4a8>» 点击卸下");
        } else {
            lore.add("<#ffff55>» 点击穿戴");
        }
        return icon(aura.icon(), (active ? "<#53ff24>✔ " : "<#d8b9ff>") + aura.displayName(),
                active, lore.toArray(String[]::new));
    }

    private static ItemStack trailButton(TrailCosmetic trail, Profile profile) {
        boolean active = trail.id().equals(profile.trailId());
        List<String> lore = new ArrayList<>();
        lore.add("<#b8ffde>原版粒子脚步 · 移动时生成专属尾迹");
        if (active) {
            lore.add("<#53ff24>✔ 当前已穿戴");
            lore.add("<#ffb4a8>» 点击卸下");
        } else {
            lore.add("<#ffff55>» 点击穿戴");
        }
        return icon(trail.icon(), (active ? "<#53ff24>✔ " : "<#6ee7ff>") + trail.displayName(),
                active, lore.toArray(String[]::new));
    }

    private static void renderColor(Player player, Holder holder) {
        Inventory inv = holder.inventory;
        inv.clear();
        ItemStack border = icon(Material.BLACK_STAINED_GLASS_PANE, " ", false);
        for (int i = 0; i < SIZE; i++) inv.setItem(i, border);

        Profile profile = CosmeticStore.get(player);
        Color activeColor = profile.colorFor(holder.tab);

        inv.setItem(SLOT_SUMMARY, currentColorPreview(profile, holder.tab));
        for (SlotType type : SlotType.values()) {
            int slot = switch (type) {
                case BACK -> SLOT_TAB_BACK;
                case AURA -> SLOT_TAB_AURA;
                case TRAIL -> SLOT_TAB_TRAIL;
            };
            boolean selected = type == holder.tab;
            boolean ok = canColorSlot(player, type);
            Color c = profile.colorFor(type);
            if (type == SlotType.BACK) {
                inv.setItem(slot, dyedArmorIcon(
                        (selected ? "<#ffd166>" : (ok ? "<#d8e3dc>" : "<#71877a>")) + type.displayName() + "颜色",
                        c, selected,
                        "<#aab8b0>当前颜色：<#ffffff>" + toHex(c),
                        ok ? (selected ? "<#b8ffde>» 正在调色" : "<#ffff55>» 点击切换")
                                : "<#ffb4a8>未穿戴可染色背饰"));
            } else {
                inv.setItem(slot, icon(Material.GRAY_DYE,
                        "<#71877a>" + type.displayName() + "（原生粒子）",
                        false,
                        "<#71877a>原版粒子效果暂不支持调色"));
            }
        }

        inv.setItem(SLOT_COLOR_DIALOG, icon(Material.WRITABLE_BOOK, "<#b8ffde>精确调色 (HEX / 滑块)", false,
                "<#aab8b0>打开原生输入弹窗",
                "<#aab8b0>可输入 <#ffffff>#RRGGBB <#aab8b0>或拖动 RGB 滑块",
                "<#ffff55>» 点击打开"));
        inv.setItem(SLOT_COLOR_RESET, icon(Material.MILK_BUCKET, "<#ffb4a8>恢复默认颜色", false,
                "<#aab8b0>将当前「" + holder.tab.displayName() + "」恢复预设默认色"));

        for (int i = 0; i < COLOR_PRESETS.size(); i++) {
            ColorPreset preset = COLOR_PRESETS.get(i);
            String hex = toHex(preset.color());
            boolean matched = preset.color().asRGB() == activeColor.asRGB();
            inv.setItem(9 + i, icon(preset.icon(),
                    (matched ? "<#b8ffde>✔ " : "<#ffffff>") + preset.name() + " <#aab8b0>(" + hex + ")",
                    matched,
                    "<#ffff55>» 点击设为" + holder.tab.displayName() + "颜色"));
        }

        inv.setItem(SLOT_R_MINUS, rgbStepIcon("红色 R 减少", Material.RED_DYE, activeColor.getRed(), false));
        inv.setItem(SLOT_R_PLUS, rgbStepIcon("红色 R 增加", Material.RED_STAINED_GLASS, activeColor.getRed(), true));
        inv.setItem(SLOT_G_MINUS, rgbStepIcon("绿色 G 减少", Material.GREEN_DYE, activeColor.getGreen(), false));
        inv.setItem(SLOT_G_PLUS, rgbStepIcon("绿色 G 增加", Material.LIME_STAINED_GLASS, activeColor.getGreen(), true));
        inv.setItem(SLOT_B_MINUS, rgbStepIcon("蓝色 B 减少", Material.BLUE_DYE, activeColor.getBlue(), false));
        inv.setItem(SLOT_B_PLUS, rgbStepIcon("蓝色 B 增加", Material.BLUE_STAINED_GLASS, activeColor.getBlue(), true));

        inv.setItem(SLOT_COLOR_STATUS, dyedArmorIcon(
                "<#ffd166>当前颜色：" + toHex(activeColor),
                activeColor, false,
                "<#aab8b0>RGB：<#ffffff>" + activeColor.getRed() + " / " + activeColor.getGreen() + " / " + activeColor.getBlue()));

        inv.setItem(SLOT_BACK_MAIN, icon(Material.ARROW, "<#b8ffde>« 返回时装列表", false));
        inv.setItem(SLOT_COLOR_BOTTOM, icon(Material.COMPASS, "<#b8ffde>返回快捷菜单", false));
    }

    private static ItemStack currentColorPreview(Profile profile, SlotType tab) {
        Color c = profile.colorFor(tab);
        return switch (tab) {
            case BACK -> {
                BackCosmetic back = CosmeticCatalog.findBack(profile.backId());
                if (back == null) yield icon(Material.BARRIER, "<#ffb4a8>未穿戴背饰", false);
                ItemStack item = icon(Material.LEATHER_HORSE_ARMOR, "<#ffd166>" + back.displayName(), false,
                        "<#aab8b0>当前颜色：<#ffffff>" + toHex(c));
                item.setData(DataComponentTypes.ITEM_MODEL, back.modelKey(false));
                if (back.dyeable()) item.setData(DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(c));
                yield item;
            }
            case AURA, TRAIL -> icon(Material.BARRIER, "<#ffb4a8>原生粒子不支持调色", false);
        };
    }

    private static ItemStack rgbStepIcon(String title, Material material, int value, boolean add) {
        return icon(material, (add ? "<#b8ffde>" : "<#ffb4a8>") + title + " <#ffffff>(" + value + ")", false,
                "<#aab8b0>左键 <#ffffff>" + (add ? "+16" : "-16"),
                "<#aab8b0>右键 <#ffffff>" + (add ? "+32" : "-32"),
                "<#aab8b0>Shift+点击 <#ffffff>" + (add ? "+1" : "-1"));
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;

        int slot = event.getRawSlot();
        if (slot < 0 || slot >= SIZE) return;

        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT
                && click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
            return;
        }

        if (holder.mode == Mode.BROWSE) handleBrowseClick(player, holder, slot, click);
        else handleColorClick(player, holder, slot, click);
    }

    private static void handleBrowseClick(Player player, Holder holder, int slot, ClickType click) {
        switch (slot) {
            case SLOT_BACK_MAIN -> Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline()) Mlcmenu.open(player);
            });
            case SLOT_TAB_BACK -> switchTab(player, holder, SlotType.BACK);
            case SLOT_TAB_AURA -> switchTab(player, holder, SlotType.AURA);
            case SLOT_TAB_TRAIL -> switchTab(player, holder, SlotType.TRAIL);
            case SLOT_PREV_PAGE -> {
                if (holder.page > 0) {
                    holder.page--;
                    render(player, holder);
                }
            }
            case SLOT_NEXT_PAGE -> {
                int total = totalCount(player, holder.tab);
                if ((holder.page + 1) * CONTENT_SLOTS < total) {
                    holder.page++;
                    render(player, holder);
                }
            }
            case SLOT_SELF_VISIBLE -> {
                CosmeticStore.toggleSelfBackVisible(player);
                CosmeticService.refreshPlayer(player);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
                render(player, holder);
            }
            case SLOT_CLEAR -> {
                if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                    CosmeticStore.setBack(player, null);
                    CosmeticStore.setAura(player, null);
                    CosmeticStore.setTrail(player, null);
                    player.sendMessage(line("<#b8ffde>已卸下全部时装。"));
                } else {
                    switch (holder.tab) {
                        case BACK -> CosmeticStore.setBack(player, null);
                        case AURA -> CosmeticStore.setAura(player, null);
                        case TRAIL -> CosmeticStore.setTrail(player, null);
                    }
                    player.sendMessage(line("<#b8ffde>已卸下「" + holder.tab.displayName() + "」。"));
                }
                CosmeticService.refreshPlayer(player);
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.7f, 0.9f);
                render(player, holder);
            }
            case SLOT_COLOR_TOP, SLOT_COLOR_BOTTOM -> {
                if (!canColorSlot(player, holder.tab)) {
                    player.sendMessage(line(holder.tab == SlotType.BACK
                            ? "<#ffb4a8>请先穿戴一个可染色的背饰。"
                            : "<#ffb4a8>光环与脚步使用原版粒子，不支持调色。"));
                    return;
                }
                holder.mode = Mode.COLOR;
                reopenWithTitle(player, holder, "<#ffd166>背饰调色器");
            }
            default -> {
                if (slot >= CONTENT_START && slot < CONTENT_START + CONTENT_SLOTS) {
                    handleEquipClick(player, holder, holder.page * CONTENT_SLOTS + (slot - CONTENT_START), click);
                }
            }
        }
    }

    private static void handleEquipClick(Player player, Holder holder, int index, ClickType click) {
        if (index < 0 || index >= totalCount(player, holder.tab)) return;
        Profile profile = CosmeticStore.get(player);
        boolean rightClick = click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT;

        switch (holder.tab) {
            case BACK -> {
                List<BackCosmetic> list = visibleBacks(player);
                if (index >= list.size()) return;
                BackCosmetic back = list.get(index);
                if (!CosmeticStore.isUnlocked(player, SlotType.BACK, back.id())) {
                    player.sendMessage(line("<#ffb4a8>你尚未解锁该背饰。"));
                    render(player, holder);
                    return;
                }
                boolean already = back.id().equals(profile.backId());
                if (already && !rightClick) {
                    CosmeticStore.setBack(player, null);
                } else {
                    CosmeticStore.setBack(player, back);
                }
                CosmeticService.refreshPlayer(player);
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_ELYTRA, 0.8f, 1.15f);
                if (rightClick) {
                    if (!back.dyeable()) {
                        player.sendMessage(line("<#ffb4a8>该背饰为固定配色，不支持染色。"));
                        render(player, holder);
                        return;
                    }
                    holder.mode = Mode.COLOR;
                    reopenWithTitle(player, holder, "<#ffd166>背饰调色器");
                    return;
                }
            }
            case AURA -> {
                List<AuraCosmetic> list = visibleAuras(player);
                if (index >= list.size()) return;
                AuraCosmetic aura = list.get(index);
                if (!CosmeticStore.isUnlocked(player, SlotType.AURA, aura.id())) {
                    player.sendMessage(line("<#ffb4a8>你尚未解锁该光环。"));
                    render(player, holder);
                    return;
                }
                boolean already = aura.id().equals(profile.auraId());
                if (already) CosmeticStore.setAura(player, null);
                else CosmeticStore.setAura(player, aura);
                player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.25f);
            }
            case TRAIL -> {
                List<TrailCosmetic> list = visibleTrails(player);
                if (index >= list.size()) return;
                TrailCosmetic trail = list.get(index);
                if (!CosmeticStore.isUnlocked(player, SlotType.TRAIL, trail.id())) {
                    player.sendMessage(line("<#ffb4a8>你尚未解锁该脚步。"));
                    render(player, holder);
                    return;
                }
                boolean already = trail.id().equals(profile.trailId());
                if (already) CosmeticStore.setTrail(player, null);
                else CosmeticStore.setTrail(player, trail);
                player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.4f);
            }
        }
        render(player, holder);
    }

    private static void handleColorClick(Player player, Holder holder, int slot, ClickType click) {
        if (slot == SLOT_BACK_MAIN) {
            holder.mode = Mode.BROWSE;
            reopenWithTitle(player, holder, "<#ff9ef5>时装中心");
            return;
        }
        if (slot == SLOT_COLOR_BOTTOM) {
            Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline()) Mlcmenu.open(player);
            });
            return;
        }
        if (slot == SLOT_TAB_BACK || slot == SLOT_TAB_AURA || slot == SLOT_TAB_TRAIL) {
            SlotType target = slot == SLOT_TAB_BACK ? SlotType.BACK : (slot == SLOT_TAB_AURA ? SlotType.AURA : SlotType.TRAIL);
            if (!canColorSlot(player, target)) {
                player.sendMessage(line("<#ffb4a8>请先穿戴一个可染色的" + target.displayName() + "。"));
                return;
            }
            holder.tab = target;
            render(player, holder);
            return;
        }

        if (!canColorSlot(player, holder.tab)) {
            holder.mode = Mode.BROWSE;
            reopenWithTitle(player, holder, "<#ff9ef5>时装中心");
            return;
        }

        if (slot == SLOT_COLOR_DIALOG) {
            SlotType targetTab = holder.tab;
            Color current = CosmeticStore.get(player).colorFor(targetTab);
            Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline()) openColorDialog(player, targetTab, current);
            });
            return;
        }
        if (slot == SLOT_COLOR_RESET) {
            CosmeticStore.setColor(player, holder.tab, null);
            CosmeticService.refreshPlayer(player);
            player.playSound(player.getLocation(), Sound.ITEM_BUCKET_EMPTY, 0.7f, 1.2f);
            render(player, holder);
            return;
        }
        if (slot >= 9 && slot < 9 + COLOR_PRESETS.size()) {
            ColorPreset preset = COLOR_PRESETS.get(slot - 9);
            CosmeticStore.setColor(player, holder.tab, preset.color());
            CosmeticService.refreshPlayer(player);
            player.playSound(player.getLocation(), Sound.ITEM_DYE_USE, 0.8f, 1.2f);
            render(player, holder);
            return;
        }

        int delta = switch (click) {
            case RIGHT -> 32;
            case SHIFT_LEFT, SHIFT_RIGHT -> 1;
            default -> 16;
        };
        Color cur = CosmeticStore.get(player).colorFor(holder.tab);
        Color next = switch (slot) {
            case SLOT_R_MINUS -> Color.fromRGB(clamp255(cur.getRed() - delta), cur.getGreen(), cur.getBlue());
            case SLOT_R_PLUS -> Color.fromRGB(clamp255(cur.getRed() + delta), cur.getGreen(), cur.getBlue());
            case SLOT_G_MINUS -> Color.fromRGB(cur.getRed(), clamp255(cur.getGreen() - delta), cur.getBlue());
            case SLOT_G_PLUS -> Color.fromRGB(cur.getRed(), clamp255(cur.getGreen() + delta), cur.getBlue());
            case SLOT_B_MINUS -> Color.fromRGB(cur.getRed(), cur.getGreen(), clamp255(cur.getBlue() - delta));
            case SLOT_B_PLUS -> Color.fromRGB(cur.getRed(), cur.getGreen(), clamp255(cur.getBlue() + delta));
            default -> null;
        };
        if (next != null) {
            CosmeticStore.setColor(player, holder.tab, next);
            CosmeticService.refreshPlayer(player);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.4f);
            render(player, holder);
        }
    }

    private static void openColorDialog(Player player, SlotType tab, Color current) {
        String initialHex = toHex(current);
        ActionButton confirm = ActionButton.builder(line("<#b8ffde>应用颜色"))
                .action(DialogAction.customClick((response, audience) -> {
                    if (!(audience instanceof Player clicker) || !clicker.getUniqueId().equals(player.getUniqueId())) return;
                    String hexInput = response.getText("hex");
                    Color chosen = null;
                    if (hexInput != null && !hexInput.isBlank() && !hexInput.trim().equalsIgnoreCase(initialHex)) {
                        chosen = parseHex(hexInput);
                        if (chosen == null) {
                            clicker.sendMessage(line("<#ffb4a8>HEX 格式无效（应为 #RRGGBB 或 RRGGBB），已改用 RGB 滑块值。"));
                        }
                    }
                    if (chosen == null) {
                        int r = clamp255(Math.round(orDefault(response.getFloat("r"), current.getRed())));
                        int g = clamp255(Math.round(orDefault(response.getFloat("g"), current.getGreen())));
                        int b = clamp255(Math.round(orDefault(response.getFloat("b"), current.getBlue())));
                        chosen = Color.fromRGB(r, g, b);
                    }
                    if (canColorSlot(clicker, tab)) {
                        CosmeticStore.setColor(clicker, tab, chosen);
                        CosmeticService.refreshPlayer(clicker);
                        clicker.playSound(clicker.getLocation(), Sound.ITEM_DYE_USE, 0.8f, 1.2f);
                    }
                    openColor(clicker, tab);
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build()))
                .build();

        ActionButton cancel = ActionButton.builder(line("<#aab8b0>返回"))
                .action(DialogAction.customClick((response, audience) -> {
                    if (audience instanceof Player clicker && clicker.getUniqueId().equals(player.getUniqueId())) {
                        openColor(clicker, tab);
                    }
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build()))
                .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(line("<#ffd166>自定义颜色 - " + tab.displayName()))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(DialogBody.plainMessage(
                                line("<#d8e3dc>修改 HEX 文本将优先按 HEX 应用；若未改 HEX，则使用下方 RGB 滑块值。"), 280)))
                        .inputs(List.of(
                                DialogInput.text("hex", line("<#f2ecff>HEX 颜色 (#RRGGBB)"))
                                        .width(200).initial(initialHex).maxLength(7).build(),
                                DialogInput.numberRange("r", line("<#ff6b6b>红 (R)"), 0f, 255f)
                                        .width(200).labelFormat("%s: %s").initial((float) current.getRed()).step(1f).build(),
                                DialogInput.numberRange("g", line("<#80ff44>绿 (G)"), 0f, 255f)
                                        .width(200).labelFormat("%s: %s").initial((float) current.getGreen()).step(1f).build(),
                                DialogInput.numberRange("b", line("<#4ea8ff>蓝 (B)"), 0f, 255f)
                                        .width(200).labelFormat("%s: %s").initial((float) current.getBlue()).step(1f).build()
                        ))
                        .build())
                .type(DialogType.confirmation(confirm, cancel)));

        player.closeInventory();
        player.showDialog(dialog);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Holder
                && event.getRawSlots().stream().anyMatch(slot -> slot < SIZE)) {
            event.setCancelled(true);
        }
    }

    public static void refreshIfOpen(Player player) {
        if (player == null || !player.isOnline()) return;
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top.getHolder(false) instanceof Holder holder) {
            render(player, holder);
        }
    }

    private static void switchTab(Player player, Holder holder, SlotType tab) {
        if (holder.tab == tab) return;
        holder.tab = tab;
        holder.page = 0;
        render(player, holder);
    }

    private static List<BackCosmetic> visibleBacks(Player player) {
        if (CosmeticStore.hasAllAccess(player)) return CosmeticCatalog.BACKS;
        return CosmeticCatalog.BACKS.stream()
                .filter(back -> CosmeticStore.isUnlocked(player, SlotType.BACK, back.id()))
                .toList();
    }

    private static List<AuraCosmetic> visibleAuras(Player player) {
        if (CosmeticStore.hasAllAccess(player)) return CosmeticCatalog.AURAS;
        return CosmeticCatalog.AURAS.stream()
                .filter(aura -> CosmeticStore.isUnlocked(player, SlotType.AURA, aura.id()))
                .toList();
    }

    private static List<TrailCosmetic> visibleTrails(Player player) {
        if (CosmeticStore.hasAllAccess(player)) return CosmeticCatalog.TRAILS;
        return CosmeticCatalog.TRAILS.stream()
                .filter(trail -> CosmeticStore.isUnlocked(player, SlotType.TRAIL, trail.id()))
                .toList();
    }

    private static int totalCount(Player player, SlotType tab) {
        return switch (tab) {
            case BACK -> visibleBacks(player).size();
            case AURA -> visibleAuras(player).size();
            case TRAIL -> visibleTrails(player).size();
        };
    }

    private static boolean canColorSlot(Player player, SlotType tab) {
        if (tab != SlotType.BACK) return false;
        BackCosmetic back = CosmeticCatalog.findBack(CosmeticStore.get(player).backId());
        return back != null && back.dyeable() && CosmeticStore.isUnlocked(player, SlotType.BACK, back.id());
    }

    private static ItemStack icon(Material material, String name, boolean glint, String... lore) {
        ItemStack item = new ItemStack(material);
        item.editMeta(meta -> {
            meta.displayName(line(name));
            if (lore != null && lore.length > 0) {
                List<Component> lines = new ArrayList<>(lore.length);
                for (String s : lore) lines.add(line(s));
                meta.lore(lines);
            }
            if (glint) meta.setEnchantmentGlintOverride(true);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        });
        return item;
    }

    private static ItemStack dyedArmorIcon(String name, Color color, boolean glint, String... lore) {
        ItemStack item = new ItemStack(Material.LEATHER_CHESTPLATE);
        item.editMeta(LeatherArmorMeta.class, meta -> {
            meta.setColor(color);
            meta.displayName(line(name));
            if (lore != null && lore.length > 0) {
                List<Component> lines = new ArrayList<>(lore.length);
                for (String s : lore) lines.add(line(s));
                meta.lore(lines);
            }
            if (glint) meta.setEnchantmentGlintOverride(true);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_DYE);
        });
        return item;
    }

    private static Component line(String text) {
        return miniMessage.deserialize("<!i>" + text);
    }

    private static String toHex(Color color) {
        return String.format(Locale.ROOT, "#%02X%02X%02X", color.getRed(), color.getGreen(), color.getBlue());
    }

    private static Color parseHex(String input) {
        String cleaned = input.trim();
        if (cleaned.startsWith("#")) cleaned = cleaned.substring(1);
        if (!cleaned.matches("[0-9a-fA-F]{6}")) return null;
        return Color.fromRGB(Integer.parseInt(cleaned, 16));
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static float orDefault(Float value, int fallback) {
        return value != null ? value : (float) fallback;
    }
}
