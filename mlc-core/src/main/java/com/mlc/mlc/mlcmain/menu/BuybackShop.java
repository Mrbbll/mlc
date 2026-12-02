package com.mlc.mlc.mlcmain.menu;

import com.mlc.mlc.mlcmain.hook.economy.Moneyfilemanager;
import com.mlc.mlc.mlcmain.items.itemmannager.Mlcitems;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.mlc.mlc.Mlc.instance;
import static com.mlc.mlc.Mlc.miniMessage;

/** 按玩家和物品分别计算每日原价收购额度。 */
public final class BuybackShop implements Listener {
    private static final int PAGE_SIZE = 28;
    private static final int BACK = 45;
    private static List<Product> products = List.of();
    private static long generation;

    private record Product(String type, String id, double price, int limit, double reducedPrice) {
        String key() { return type + ":" + id; }
    }

    private static final class Holder implements InventoryHolder {
        final List<Product> entries;
        final int page;
        final long version;
        Inventory inventory;
        Holder(List<Product> entries, int page) { this.entries = entries; this.page = page; this.version = generation; }
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    public static void initConfig() {
        if (!new File(instance.getDataFolder(), "menu/buyback.yml").exists()) instance.saveResource("menu/buyback.yml", false);
    }

    public static boolean reload() {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(new File(instance.getDataFolder(), "menu/buyback.yml"));
            ConfigurationSection section = config.getConfigurationSection("products");
            if (section == null) throw new IllegalArgumentException("缺少 products 配置");
            List<Product> loaded = new ArrayList<>();
            Set<String> keys = new HashSet<>();
            for (String name : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(name);
                if (entry == null) throw new IllegalArgumentException("商品 " + name + " 必须是配置节点");
                String type = entry.getString("type", "").toLowerCase(Locale.ROOT);
                String id = entry.getString("id", "");
                if (type.equals("material")) id = id.toUpperCase(Locale.ROOT);
                if (type.equals("mlcitem")) {
                    try { id = Integer.toString(Integer.parseInt(id)); } catch (NumberFormatException e) { throw new IllegalArgumentException("MLC 物品编号无效: " + name); }
                }
                double price = entry.getDouble("price", -1), reduced = entry.getDouble("over-limit-price", -1);
                int limit = entry.getInt("daily-limit", -1);
                Product product = new Product(type, id, price, limit, reduced);
                if (!Set.of("material", "mlcitem", "craftengine").contains(type) || id.isBlank()
                        || (type.equals("craftengine") && !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                        || !validPrice(price) || !validPrice(reduced) || limit < 0 || !entry.isInt("daily-limit")
                        || reduced > price || !keys.add(product.key())) {
                    throw new IllegalArgumentException("商品配置无效或物品重复: " + name);
                }
                loaded.add(product);
            }
            products = List.copyOf(loaded);
            generation++;
            return true;
        } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
            instance.getLogger().severe("无法加载收购商店配置，保留原有配置: " + e.getMessage());
            return false;
        }
    }

    private static boolean validPrice(double price) {
        return Double.isFinite(price) && price >= 0 && price <= 1000000
                && java.math.BigDecimal.valueOf(price).stripTrailingZeros().scale() <= 2;
    }

    private static Class<?> craftEngineApi() throws ClassNotFoundException {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("CraftEngine");
        if (plugin == null || !plugin.isEnabled()) return null;
        return Class.forName("net.momirealms.craftengine.bukkit.api.CraftEngineItems", true, plugin.getClass().getClassLoader());
    }

    private static ItemStack template(Product product, Player player) {
        try {
            return switch (product.type) {
                case "material" -> {
                    Material material = Material.matchMaterial(product.id);
                    yield material != null && material.isItem() && !material.isAir() ? new ItemStack(material) : null;
                }
                case "mlcitem" -> {
                    ItemStack item = Mlcitems.itemsmap.get(Integer.parseInt(product.id));
                    yield item == null ? null : item.clone();
                }
                case "craftengine" -> {
                    Class<?> api = craftEngineApi();
                    if (api == null) yield null;
                    Object definition = api.getMethod("byId", String.class).invoke(null, product.id);
                    yield definition == null ? null : (ItemStack) definition.getClass().getMethod("buildBukkitItem", Player.class).invoke(definition, player);
                }
                default -> null;
            };
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            instance.getLogger().warning("无法解析收购物品 " + product.key() + ": " + e.getMessage());
            return null;
        }
    }

    private static boolean matches(Product product, ItemStack template, ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        if (!product.type.equals("craftengine")) return item.isSimilar(template);
        try {
            Class<?> api = craftEngineApi();
            if (api == null) return false;
            Object id = api.getMethod("getCustomItemId", ItemStack.class).invoke(null, item);
            return id != null && id.toString().equals(product.id);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            instance.getLogger().warning("无法识别 CraftEngine 物品: " + e.getMessage());
            return false;
        }
    }

    public static void open(Player player) { open(player, 0); }

    private static void open(Player player, int requestedPage) {
        List<Product> available = new ArrayList<>();
        List<ItemStack> icons = new ArrayList<>();
        for (Product product : products) {
            ItemStack icon = template(product, player);
            if (icon != null && !icon.getType().isAir()) { available.add(product); icons.add(icon); }
        }
        int pages = Math.max(1, (available.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.min(requestedPage, pages - 1);
        Holder holder = new Holder(List.copyOf(available), page);
        Inventory inventory = Bukkit.createInventory(holder, 54, line("<#b8ffde>收购商店 <#8a9a91>· " + (page + 1) + "/" + pages));
        holder.inventory = inventory;
        for (int slot = 0; slot < 54; slot++) {
            if (slot < 9 || slot >= 45 || slot % 9 == 0 || slot % 9 == 8) inventory.setItem(slot, button(Material.GRAY_STAINED_GLASS_PANE, " "));
        }
        for (int i = 0; i < PAGE_SIZE && page * PAGE_SIZE + i < available.size(); i++) {
            int index = page * PAGE_SIZE + i;
            Product product = available.get(index);
            ItemStack icon = icons.get(index).clone();
            icon.setAmount(1);
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            int count;
            try { count = Moneyfilemanager.buybackCount(player.getUniqueId(), product.key(), LocalDate.now().toString()); }
            catch (SQLException e) { instance.getLogger().severe("读取收购额度失败: " + e.getMessage()); player.sendMessage(line("<#ff8a80>收购商店暂时不可用。")); return; }
            lore.add(line(" "));
            lore.add(line("<#aab8b0>普通单价 <#ffd166>" + product.price));
            lore.add(line("<#aab8b0>今日普通额度 <#ffd166>" + Math.max(0, product.limit - count) + "/" + product.limit));
            lore.add(line("<#aab8b0>超额单价 <#ffd166>" + product.reducedPrice));
            lore.add(line("<#b8ffde>左键出售 1 个，Shift + 左键出售背包内全部"));
            meta.lore(lore); icon.setItemMeta(meta);
            inventory.setItem(slot(i), icon);
        }
        inventory.setItem(BACK, button(Material.ARROW, "<#b8ffde>« 返回快捷菜单", "<#aab8b0>返回 MLC 主菜单"));
        if (page > 0) inventory.setItem(46, button(Material.SPECTRAL_ARROW, "<#b8ffde>上一页"));
        if (page + 1 < pages) inventory.setItem(52, button(Material.SPECTRAL_ARROW, "<#b8ffde>下一页"));
        player.openInventory(inventory);
    }

    private static int slot(int index) { return 10 + index / 7 * 9 + index % 7; }
    private static Component line(String text) { return miniMessage.deserialize("<!i>" + text); }
    private static ItemStack button(Material material, String name, String... loreLines) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(line(name));
        if (loreLines.length > 0) {
            List<Component> lore = new ArrayList<>(loreLines.length);
            for (String s : loreLines) lore.add(line(s));
            meta.lore(lore);
        }
        item.setItemMeta(meta);
        return item;
    }

    @EventHandler public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (holder.version != generation) { refresh(player, holder, 0); return; }
        int raw = event.getRawSlot();
        if (raw == BACK) {
            Bukkit.getScheduler().runTask(instance, () -> {
                if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(holder.inventory)) Mlcmenu.open(player);
            });
            return;
        }
        if (raw == 46 && holder.page > 0) { refresh(player, holder, holder.page - 1); return; }
        if (raw == 52 && (holder.page + 1) * PAGE_SIZE < holder.entries.size()) { refresh(player, holder, holder.page + 1); return; }
        if (event.getClick() != ClickType.LEFT && event.getClick() != ClickType.SHIFT_LEFT) return;
        int index = -1;
        for (int i = 0; i < PAGE_SIZE; i++) if (slot(i) == raw) { index = holder.page * PAGE_SIZE + i; break; }
        if (index < 0 || index >= holder.entries.size()) return;
        Product product = holder.entries.get(index);
        ItemStack expected = template(product, player);
        if (expected == null) { player.sendMessage(line("<#ff8a80>该物品当前不可收购。")); return; }
        ItemStack[] storage = player.getInventory().getStorageContents();
        int amount = 0;
        List<Integer> matchingSlots = new ArrayList<>();
        for (int i = 0; i < storage.length; i++) if (matches(product, expected, storage[i])) {
            matchingSlots.add(i);
            amount += storage[i].getAmount();
        }
        if (amount == 0) { player.sendMessage(line("<#ff8a80>背包中没有可出售的物品。")); return; }
        if (event.getClick() == ClickType.LEFT) amount = 1;
        Moneyfilemanager.getPlayerMoney(player.getUniqueId());
        try {
            Moneyfilemanager.BuybackResult result = Moneyfilemanager.buyback(player.getUniqueId(), product.key(), LocalDate.now().toString(), amount, product.limit, product.price, product.reducedPrice);
            int remaining = amount;
            for (int i : matchingSlots) {
                if (remaining == 0) break;
                ItemStack item = storage[i];
                int removed = Math.min(remaining, item.getAmount());
                remaining -= removed;
                if (removed == item.getAmount()) storage[i] = null; else item.setAmount(item.getAmount() - removed);
            }
            player.getInventory().setStorageContents(storage);
            player.sendMessage(line("<#b8ffde>出售成功：普通价 " + result.regularAmount() + " 个，超额价 " + result.reducedAmount() + " 个，获得 " + result.payment() + " 水晶币。"));
            refresh(player, holder, holder.page);
        } catch (SQLException e) {
            instance.getLogger().severe("收购交易失败: " + e.getMessage());
            player.sendMessage(line("<#ff8a80>出售失败，请稍后重试。"));
        }
    }

    private static void refresh(Player player, Holder holder, int page) {
        Bukkit.getScheduler().runTask(instance, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().equals(holder.inventory)) open(player, page);
        });
    }
    @EventHandler public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }
}
