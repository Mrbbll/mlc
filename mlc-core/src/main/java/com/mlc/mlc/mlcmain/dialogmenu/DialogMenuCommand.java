package com.mlc.mlc.mlcmain.dialogmenu;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/** Configurable native dialog menus. Commands in the configuration run as the clicking player. */
public final class DialogMenuCommand implements BasicCommand {
    private static final MiniMessage TEXT = MiniMessage.miniMessage();
    private static final String DIRECTORY = "dialog-menus";
    private final JavaPlugin plugin;

    private DialogMenuCommand(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public static void init(JavaPlugin plugin) {
        File example = new File(plugin.getDataFolder(), DIRECTORY + "/example.yml");
        if (!example.exists()) plugin.saveResource(DIRECTORY + "/example.yml", false);
        plugin.registerCommand("dialogmenu", "打开配置的对话框菜单", new DialogMenuCommand(plugin));
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        if (!(source.getSender() instanceof Player player)) {
            source.getSender().sendMessage("只有玩家可以打开对话框菜单。");
            return;
        }
        if (args.length != 1 || !args[0].matches("[a-zA-Z0-9_-]+")) {
            player.sendMessage("用法：/dialogmenu <菜单名>");
            return;
        }
        File file = new File(plugin.getDataFolder(), DIRECTORY + "/" + args[0] + ".yml");
        if (!file.isFile()) {
            player.sendMessage("菜单不存在：" + args[0]);
            return;
        }
        try {
            YamlConfiguration config = new YamlConfiguration();
            config.load(file);
            String permission = config.getString("permission", "");
            if (permission != null && !permission.isBlank() && !player.hasPermission(permission)) {
                player.sendMessage("你没有打开此菜单的权限。");
                return;
            }
            player.showDialog(build(config, player));
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "无法加载对话框菜单 " + file.getName(), e);
            player.sendMessage("菜单配置有误，请联系管理员查看日志。");
        }
    }

    private Dialog build(YamlConfiguration config, Player player) {
        Component title = text(config.getString("title", "菜单"));
        Component body = text(String.join("\n", config.getStringList("body")));
        int columns = config.getInt("columns", 1);
        int width = config.getInt("width", 300);
        if (columns < 1 || columns > 10 || width < 1 || width > 1024) {
            throw new IllegalArgumentException("columns 必须为 1–10，width 必须为 1–1024");
        }
        List<ActionButton> actions = new ArrayList<>();
        ConfigurationSection buttons = config.getConfigurationSection("buttons");
        if (buttons != null) {
            for (String key : buttons.getKeys(false)) {
                ConfigurationSection button = buttons.getConfigurationSection(key);
                if (button == null) throw new IllegalArgumentException("无效按钮：" + key);
                String command = button.getString("command", "").strip();
                if (command.startsWith("/")) command = command.substring(1);
                if (command.isBlank() || command.contains("\n") || command.contains("\r")) {
                    throw new IllegalArgumentException("按钮必须指定单条玩家命令：" + key);
                }
                String playerCommand = command;
                var action = ActionButton.builder(text(button.getString("label", key)))
                        .action(DialogAction.customClick((response, audience) -> {
                            if (audience instanceof Player clicker && clicker.getUniqueId().equals(player.getUniqueId())) {
                                clicker.performCommand(playerCommand);
                            }
                        }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build()));
                if (button.isString("tooltip")) action.tooltip(text(button.getString("tooltip")));
                actions.add(action.build());
            }
        }
        if (actions.isEmpty()) throw new IllegalArgumentException("菜单至少需要一个按钮");
        return Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(DialogBody.plainMessage(body, width))).build())
                .type(DialogType.multiAction(actions).columns(columns).build()));
    }

    private static Component text(String value) {
        return TEXT.deserialize(value == null ? "" : value);
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        if (args.length != 1) return List.of();
        File directory = new File(plugin.getDataFolder(), DIRECTORY);
        String[] files = directory.list((dir, name) -> name.endsWith(".yml"));
        if (files == null) return List.of();
        String prefix = args[0].toLowerCase(Locale.ROOT);
        return java.util.Arrays.stream(files).map(name -> name.substring(0, name.length() - 4))
                .filter(name -> name.matches("[a-zA-Z0-9_-]+"))
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix)).sorted().toList();
    }
}
