package com.mlc.network;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.BlockUtil;
import net.minecraft.world.level.block.NetherPortalBlock;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

final class PortalRules {
    record Cell(UUID world, int x, int y, int z) {}
    record Door(UUID world, int x, int y, int z, boolean alongX, int width, int height) {
        Door {
            if (width < 1 || width > 21 || height < 1 || height > 21)
                throw new IllegalArgumentException("传送门尺寸超出范围");
        }

        static Door detect(Block block) {
            var level = ((CraftWorld) block.getWorld()).getHandle();
            var pos = new BlockPos(block.getX(), block.getY(), block.getZ());
            var state = level.getBlockState(pos);
            var axis = state.getValue(NetherPortalBlock.AXIS);
            var rect = BlockUtil.getLargestRectangleAround(pos, axis, 21, Direction.Axis.Y, 21,
                p -> level.getBlockState(p) == state);
            var min = rect.minCorner;
            return new Door(block.getWorld().getUID(), min.getX(), min.getY(), min.getZ(),
                axis == Direction.Axis.X, rect.axis1Size, rect.axis2Size);
        }

        List<Cell> cells() {
            var cells = new ArrayList<Cell>(width * height);
            for (int i = 0; i < width; i++) {
                for (int j = 0; j < height; j++)
                    cells.add(new Cell(world, x + (alongX ? i : 0), y + j, z + (alongX ? 0 : i)));
            }
            return cells;
        }

        String key() {
            return world + "_" + x + "_" + y + "_" + z + "_" + (alongX ? "X" : "Z") + "_" + width + "_" + height;
        }

        static Door parse(String key) {
            String[] v = key.split("_");
            if (v.length != 7 || !(v[4].equals("X") || v[4].equals("Z")))
                throw new IllegalArgumentException("无效传送门位置 " + key);
            return new Door(UUID.fromString(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2]),
                Integer.parseInt(v[3]), v[4].equals("X"), Integer.parseInt(v[5]), Integer.parseInt(v[6]));
        }
    }

    record Rule(String name, boolean disable, Set<EntityType> excluded) {}
    private final Logger logger;
    private final File file;
    private final boolean enabled;
    private final boolean defaultDisable;
    private final Map<Door, Rule> rules = new LinkedHashMap<>();
    private final Map<Cell, Door> entries = new HashMap<>();
    private int revision;
    private boolean closed;

    PortalRules(File file, Logger logger, boolean enabled) throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        this.logger = logger;
        this.enabled = enabled;
        this.file = file;
        var yaml = new YamlConfiguration();
        if (file.isFile()) yaml.load(file);
        defaultDisable = yaml.getBoolean("default-disable-ai", true);
        var doors = yaml.getConfigurationSection("portals");
        if (doors == null) return;
        for (String key : doors.getKeys(false)) {
            Door door = Door.parse(key);
            Rule rule = new Rule(doors.getString(key + ".name", ""), doors.getBoolean(key + ".disable-ai"),
                parseTypes(doors.getString(key + ".excluded", "")));
            rules.put(door, rule);
            for (Cell cell : door.cells()) {
                if (entries.put(cell, door) != null) throw new IllegalArgumentException("重叠的传送门规则 " + key);
            }
        }
    }

    private static Set<EntityType> parseTypes(String input) {
        return Arrays.stream(input.toLowerCase(Locale.ROOT).split("[,，\\s]+"))
            .filter(s -> !s.isBlank()).map(NetworkSettings::entityType).collect(Collectors.toUnmodifiableSet());
    }

    private static String types(Rule rule) {
        return rule.excluded.stream().map(t -> t.getKey().getKey()).sorted().collect(Collectors.joining(", "));
    }

    boolean shouldDisableAi(Entity entity) {
        if (entries.isEmpty()) return defaultDisable;
        // The entity centre may be outside the portal, especially for large mobs.
        var process = ((CraftEntity) entity).getHandle().portalProcess;
        if (process == null) return defaultDisable;
        var pos = process.getEntryPosition();
        return shouldDisableAi(new Cell(entity.getWorld().getUID(), pos.getX(), pos.getY(), pos.getZ()), entity.getType());
    }

    boolean shouldDisableAi(Cell cell, EntityType type) {
        Door door = entries.get(cell);
        if (door == null) return defaultDisable;
        Rule rule = rules.get(door);
        return rule.disable && !rule.excluded.contains(type);
    }

    void interact(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || block.getType() != Material.NETHER_PORTAL) return;
        Player player = event.getPlayer();
        if (!player.isSneaking() || !player.hasPermission("mlc.op")) return;
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!enabled) {
            player.sendMessage("传送门 AI 总开关已关闭，请先启用 portal-mob-ai.enabled。");
            return;
        }
        Door door = Door.detect(block);
        Door saved = entries.get(new Cell(door.world, block.getX(), block.getY(), block.getZ()));
        if (saved != null && !saved.equals(door)) {
            player.sendMessage("门面范围已改变，正在编辑原范围。删除旧规则后可重新选择。");
            door = saved;
        }
        show(player, door);
    }

    private ActionButton ruleButton(Player player, Door door, boolean delete) {
        UUID owner = player.getUniqueId();
        int opened = revision;
        var options = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(3)).build();
        return ActionButton.builder(delete ? Component.text("删除此门规则", NamedTextColor.RED) : Component.text("保存设置"))
            .action(DialogAction.customClick((response, audience) -> {
                if (closed || !(audience instanceof Player p) || !owner.equals(p.getUniqueId())
                        || !p.hasPermission("mlc.op")) return;
                if (opened != revision) {
                    p.sendMessage("传送门设置已更新，请重新打开菜单。");
                    return;
                }
                try {
                    if (delete) {
                        update(door, null);
                        p.sendMessage("已删除此门规则，此门将跟随全服默认设置。");
                        return;
                    }
                    String name = response.getText("name");
                    String excluded = response.getText("excluded");
                    Boolean disable = response.getBoolean("disable");
                    if (name == null || excluded == null || disable == null
                            || name.length() > 32 || excluded.length() > 512) return;
                    update(door, new Rule(name.strip(), disable, parseTypes(excluded)));
                    p.sendMessage("已保存入口规则，此门将"
                        + (disable ? "关闭符合条件的生物 AI。" : "保留生物 AI。"));
                } catch (IllegalArgumentException error) {
                    p.sendMessage("未保存：" + error.getMessage());
                } catch (IOException error) {
                    logger.log(Level.WARNING, "无法保存传送门规则", error);
                    p.sendMessage("保存失败，原设置未更改。");
                }
            }, options)).build();
    }

    private void show(Player player, Door door) {
        Rule current = rules.getOrDefault(door, new Rule("", defaultDisable, Set.of()));
        var save = ruleButton(player, door, false);
        var cancel = ActionButton.builder(Component.text("取消")).build();
        DialogType actions = rules.containsKey(door)
            ? DialogType.multiAction(List.of(save, ruleButton(player, door, true))).columns(2).exitAction(cancel).build()
            : DialogType.confirmation(save, cancel);
        String location = player.getWorld().getName() + "  " + door.x + ", " + door.y + ", " + door.z
            + "  ·  " + door.width + " × " + door.height + (rules.containsKey(door) ? "  ·  独立规则" : "  ·  跟随默认");
        player.showDialog(Dialog.create(factory -> factory.empty()
            .base(DialogBase.builder(Component.text("下界传送门管理")).pause(false).canCloseWithEscape(true)
                .afterAction(DialogBase.DialogAfterAction.CLOSE)
                .body(List.of(DialogBody.plainMessage(Component.text(location), 310),
                    DialogBody.plainMessage(Component.text("仅影响从此门进入的敌对生物。全局排除仍有效。"), 310)))
                .inputs(List.of(
                    DialogInput.text("name", Component.text("名称")).initial(current.name).maxLength(32).build(),
                    DialogInput.bool("disable", Component.text("此门关闭生物 AI")).initial(current.disable).build(),
                    DialogInput.text("excluded", Component.text("额外排除（如 zombie, skeleton）"))
                        .initial(types(current)).maxLength(512).width(280).build()))
                .build())
            .type(actions)));
    }

    void update(Door door, Rule rule) throws IOException {
        List<Cell> cells = door.cells();
        for (Cell cell : cells) {
            Door existing = entries.get(cell);
            if (existing != null && !existing.equals(door))
                throw new IllegalArgumentException("门面与旧规则重叠，请先移除旧规则。");
        }
        var next = new LinkedHashMap<>(rules);
        if (rule == null) next.remove(door);
        else next.put(door, rule);
        var yaml = new YamlConfiguration();
        yaml.set("default-disable-ai", defaultDisable);
        next.forEach((key, value) -> {
            String path = "portals." + key.key();
            yaml.set(path + ".name", value.name);
            yaml.set(path + ".disable-ai", value.disable);
            yaml.set(path + ".excluded", types(value));
        });
        var temp = Files.createTempFile(file.getParentFile().toPath(), "mlc-portals", ".tmp");
        try {
            yaml.save(temp.toFile());
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
        rules.clear();
        rules.putAll(next);
        for (Cell cell : cells) {
            if (rule == null) entries.remove(cell);
            else entries.put(cell, door);
        }
        revision++;
    }

    void close() {
        closed = true;
    }
}
