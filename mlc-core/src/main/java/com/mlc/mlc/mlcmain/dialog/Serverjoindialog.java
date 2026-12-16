package com.mlc.mlc.mlcmain.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextDecoration;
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
        Component choices = choice(TECH, "我不想参与功能测试", technical)
                .append(Component.text("     "))
                .append(choice(PLUGIN, "我愿意参与测试", !technical));
        return Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("MLC 公告", TextColor.color(0xEDC7FF)))
                        .canCloseWithEscape(false)
                        .afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE)
                        .body(List.of(DialogBody.plainMessage(announcement),
                                DialogBody.plainMessage(Component.text("功能测试 · 确认进入后记住选择", TextColor.color(0xFFD166))),
                                DialogBody.plainMessage(Component.text(technical
                                        ? "隐藏快捷菜单第四栏和 MLC 物品分类，禁用刷怪蛋"
                                        : "显示完整快捷菜单和全部商店分类", TextColor.color(0xD8E3DC)), 310),
                                DialogBody.plainMessage(choices, 310)))
                        .build())
                .type(DialogType.confirmation(
                        button(AGREE, "好的喵！进入服务器", 0xEDC7FF),
                        button(EXIT, "暂时还不想进…", 0xFF8B8E)
                )));
    }

    private static Component choice(Key key, String text, boolean selected) {
        return Component.empty().append(Component.text((selected ? "[✓] " : "[  ] ") + text,
                        TextColor.color(selected ? 0xB8FFDE : 0xD8E3DC))
                .decoration(TextDecoration.UNDERLINED, !selected)
                .hoverEvent(Component.text(selected ? "当前选择" : "点击切换"))
                .clickEvent(ClickEvent.custom(key)));
    }

    private static ActionButton button(Key key, String label, int color) {
        return ActionButton.builder(Component.text(label, TextColor.color(color)))
                .action(DialogAction.customClick(key, null)).build();
    }
}
