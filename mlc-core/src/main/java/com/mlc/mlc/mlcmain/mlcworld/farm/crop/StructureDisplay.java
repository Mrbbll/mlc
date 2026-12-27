package com.mlc.mlc.mlcmain.mlcworld.farm.crop;

import org.bukkit.*;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class StructureDisplay {
    final FarmStructure building;
    private final ItemDisplay body, moving;
    private long liftUntil;
    private int step;
    private final boolean mill;
    private final float yaw;

    StructureDisplay(JavaPlugin plugin, CropItemFactory items, World world, FarmStructure s, Player preview) {
        building = s;
        mill = s.kind() == FarmStructure.Kind.WINDMILL;
        yaw = (float)(s.turn() * Math.PI / 2);
        Location origin = new Location(world, s.x()+.5, s.y()+s.kind().height*.5, s.z()+.5);
        body = spawn(plugin, items, origin, s.kind().id, preview, transform(false,0,0));
        try {
            moving = s.kind().recipe != null || s.kind().housing() ? null : spawn(plugin, items, origin, mill ? "sails" : "bucket", preview, transform(true,0,0));
        } catch (RuntimeException ex) {
            body.remove();
            throw ex;
        }
    }

    private ItemDisplay spawn(JavaPlugin plugin, CropItemFactory items, Location at, String model,
                              Player preview, Transformation transform) {
        var stack = items.createDisplayModelItem("mlc:crops/structure_" + model);
        ItemDisplay display = at.getWorld().spawn(at, ItemDisplay.class, e -> {
            e.setVisibleByDefault(preview == null);
            e.setPersistent(false);
            e.setInvulnerable(true);
            e.setGravity(false);
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setItemStack(stack);
            e.setTransformation(transform);
            e.setViewRange(1.5f);
            e.setGlowing(preview != null);
        });
        if (preview != null) preview.showEntity(plugin,display);
        return display;
    }

    private Transformation transform(boolean part,float angle,float lift) {
        Quaternionf facing = new Quaternionf().rotateY(yaw);
        Vector3f offset = new Vector3f();
        if (part) {
            if (mill) offset.set(0,20/16f,2).rotate(facing);
            else offset.set(0,-3/16f+lift,0);
        }
        // ItemDisplayRenderer rotates the item around Y by PI after applying our transform.
        return new Transformation(offset,facing,new Vector3f(mill ? 4 : 2),new Quaternionf().rotateZ(angle).rotateY((float)Math.PI));
    }

    void tint(Color color) {
        body.setGlowColorOverride(color);
        if (moving != null) moving.setGlowColorOverride(color);
    }

    void lift(long now) { liftUntil = now + 32; }

    void animate(long tick) {
        if (moving == null) return;
        if (!mill && (liftUntil == 0 || tick > liftUntil)) return;
        float lift = mill ? 0 : -(float)Math.sin(Math.PI * (liftUntil-tick)/32) * (7f/16);
        moving.setInterpolationDelay(0);
        moving.setInterpolationDuration(4);
        moving.setTransformation(transform(true,mill ? ++step * .105f : 0,lift));
    }

    boolean valid() { return body.isValid() && (moving == null || moving.isValid()); }
    void remove() { body.remove(); if (moving != null) moving.remove(); }
}
