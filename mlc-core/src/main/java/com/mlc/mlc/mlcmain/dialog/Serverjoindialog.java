package com.mlc.mlc.mlcmain.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

import java.util.List;
import java.util.Map;

import static com.mlc.mlc.Mlc.fileConfiguration;
import static com.mlc.mlc.Mlc.miniMessage;

public final class Serverjoindialog {
    public static final Key TECH = Key.key("mlc:gonggao/technical");
    public static final Key PLUGIN = Key.key("mlc:gonggao/plugin");
    public static final Key AGREE = Key.key("mlc:gonggao/agree");
    public static final Key EXIT = Key.key("mlc:gonggao/disagree");
    private static volatile Map<ExperienceMode, Dialog> dialogs = Map.of();

    public static void initserverjoindialog() {
        Component announcement = miniMessage.deserialize(fileConfiguration.getString("gonggao", ""));
        dialogs = Map.of(ExperienceMode.TECHNICAL, build(announcement, true),
                ExperienceMode.PLUGIN, build(announcement, false));
    }

    public static Dialog forMode(ExperienceMode mode) {
        return dialogs.get(mode);
    }

    private static Dialog build(Component announcement, boolean technical) {
        return Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("MLC 公告", TextColor.color(0xEDC7FF)))
                        .canCloseWithEscape(false)
                        .afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE)
                        .body(List.of(DialogBody.plainMessage(announcement),
                                DialogBody.plainMessage(Component.text("选择体验 · 确认进入后记住选择", TextColor.color(0xFFD166))),
                                DialogBody.plainMessage(Component.text(technical
                                        ? "纯生电 · 保留假人管理，停用聊天特效和装扮"
                                        : "插件生存 · 显示完整快捷菜单，包括商店、总力战等", TextColor.color(0xD8E3DC)), 310)))
                        .build())
                .type(DialogType.multiAction(List.of(
                        choice(TECH, "我想体验纯生电", technical),
                        choice(PLUGIN, "我想体验插件生存", !technical),
                        button(AGREE, "好的喵！进入服务器", 0xEDC7FF),
                        button(EXIT, "暂时还不想进…", 0xFF8B8E)
                )).columns(2).build()));
    }

    private static ActionButton choice(Key key, String text, boolean selected) {
        return button(key, (selected ? "[✓] " : "[  ] ") + text, selected ? 0xB8FFDE : 0xAAB8B0);
    }

    private static ActionButton button(Key key, String label, int color) {
        return ActionButton.builder(Component.text(label, TextColor.color(color)))
                .action(DialogAction.customClick(key, null)).build();
    }
}
