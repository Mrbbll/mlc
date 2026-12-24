package com.mlc.client;

import com.mlc.common.CameraState;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;
import java.util.function.Supplier;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.*;

final class CameraCommands {
    static void register(Supplier<String> status) {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registries) -> {
            var root = literal("mlccam").then(literal("status").executes(ctx -> {
                var camera = CameraController.INSTANCE;
                ctx.getSource().sendFeedback(Component.literal("握手 " + status.get() + " | 目标 " + camera.getTarget()
                        + " | 当前 " + camera.getCameraPos() + " | yaw=" + camera.getCurrentYaw()
                        + " pitch=" + camera.getCurrentPitch() + " | 调整镜头 " + CameraDrag.adjusting()
                        + " | 鼠标落点 " + CursorAim.target()));
                return 1;
            }));
            for (String action : new String[]{"fixed", "normal"}) {
                root.then(literal(action).executes(ctx -> run(ctx.getSource(), action, new String[0]))
                        .then(argument("parameters", StringArgumentType.greedyString()).executes(ctx ->
                                run(ctx.getSource(), action, StringArgumentType.getString(ctx, "parameters").trim().split("\\s+")))));
            }
            dispatcher.register(root);
        });
    }

    private static int run(FabricClientCommandSource source, String action, String[] args) {
        var player = source.getPlayer();
        try {
            var state = CameraState.parse(action, args, player.getX(), player.getY(), player.getZ());
            CameraControls.apply(state);
            source.sendFeedback(Component.literal("镜头目标 " + state.mode()));
            return 1;
        } catch (IllegalArgumentException ex) {
            source.sendFeedback(Component.literal("/mlccam fixed <x> <y> <z> [pitch yaw distance fov lerpMs] 或 /mlccam normal [lerpMs]"));
            return 0;
        }
    }
}
