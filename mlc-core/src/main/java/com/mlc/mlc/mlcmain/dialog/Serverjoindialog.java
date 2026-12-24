package com.mlc.mlc.mlcmain.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput.OptionEntry;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

import java.util.List;
import java.util.Map;

import static com.mlc.mlc.Mlc.fileConfiguration;
import static com.mlc.mlc.Mlc.miniMessage;

public final class Serverjoindialog {
    public static final String TESTING = "testing";
    public static final String OPT_OUT = "opt_out";
    public static final String OPT_IN = "opt_in";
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
        var testing = DialogInput.singleOption(TESTING, Component.text("功能测试"), List.of(
                OptionEntry.create(OPT_IN, Component.text("我愿意参与测试", TextColor.color(0xB8FFDE)), !technical),
                OptionEntry.create(OPT_OUT, Component.text("我不想参与功能测试", TextColor.color(0xD8E3DC)), technical)
        )).labelVisible(false).width(200).build();
        return Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("MLC 公告", TextColor.color(0xEDC7FF)))
                        .canCloseWithEscape(false)
                        .afterAction(DialogBase.DialogAfterAction.WAIT_FOR_RESPONSE)
                        .body(List.of(DialogBody.plainMessage(announcement),
                                DialogBody.plainMessage(Component.text("功能测试 · 点击切换，进入后记住选择", TextColor.color(0xFFD166)), 310),
                                DialogBody.plainMessage(Component.text("不参与时隐藏快捷菜单第四栏和 MLC 物品分类，禁用刷怪蛋。",
                                        TextColor.color(0xD8E3DC)), 310)))
                        .inputs(List.of(testing))
                        .build())
                .type(DialogType.confirmation(
                        button(AGREE, "好的喵！进入服务器", 0xEDC7FF),
                        button(EXIT, "暂时还不想进…", 0xFF8B8E)
                )));
    }

    private static ActionButton button(Key key, String label, int color) {
        return ActionButton.builder(Component.text(label, TextColor.color(color)))
                .action(DialogAction.customClick(key, null)).build();
    }
}
