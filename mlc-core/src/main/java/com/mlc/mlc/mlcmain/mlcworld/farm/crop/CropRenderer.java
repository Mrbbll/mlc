package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import org.bukkit.World;

/**
 * 作物世界表现渲染接口，便于后续在自定义渲染实现间自由切换。
 */
public interface CropRenderer {
    void spawnOrUpdate(World world, CropInstance crop, CropDefinition definition);

    void remove(World world, int x, int y, int z);
}
