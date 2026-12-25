package com.mlc.mlc.mlcmain.mlcworld.farm;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.function.operation.Operation;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.session.ClipboardHolder;
import org.bukkit.World;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 使用 FastAsyncWorldEdit 将初始农场原理图粘贴到玩家地皮位置（需在异步线程调用）。
 */
final class FarmSchematicPaster {
    private FarmSchematicPaster() {
    }

    static boolean pasteIfPresent(World bukkitWorld, File schematicFile, BlockVector3 origin)
            throws IOException, WorldEditException {
        if (schematicFile == null || !schematicFile.isFile()) {
            return false;
        }
        ClipboardFormat format = ClipboardFormats.findByFile(schematicFile);
        if (format == null) {
            throw new IOException("无法识别农场模板原理图格式：" + schematicFile.getName());
        }

        Clipboard clipboard;
        try (InputStream input = new FileInputStream(schematicFile);
             ClipboardReader reader = format.getReader(input)) {
            clipboard = reader.read();
        }

        com.sk89q.worldedit.world.World weWorld = BukkitAdapter.adapt(bukkitWorld);
        try (ClipboardHolder holder = new ClipboardHolder(clipboard);
             EditSession editSession = WorldEdit.getInstance()
                     .newEditSessionBuilder()
                     .world(weWorld)
                     .build()) {
            Operation operation = holder.createPaste(editSession)
                    .to(origin)
                    .ignoreAirBlocks(false)
                    .build();
            Operations.complete(operation);
        }
        return true;
    }
}
