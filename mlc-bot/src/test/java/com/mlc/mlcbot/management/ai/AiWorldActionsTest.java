package com.mlc.mlcbot.management.ai;

import java.lang.reflect.Method;
import java.util.HashMap;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AiWorldActionsTest {
    @Test void withdrawsFromLastSlotOfDoubleChest() throws Exception {
        Inventory chest = mock(Inventory.class);
        Inventory destination = mock(Inventory.class);
        ItemStack item = mock(ItemStack.class);
        ItemStack copy = mock(ItemStack.class);
        Material material = mock(Material.class);
        when(chest.getSize()).thenReturn(54);
        when(chest.getItem(53)).thenReturn(item);
        when(item.getType()).thenReturn(material);
        when(item.getAmount()).thenReturn(3);
        when(item.clone()).thenReturn(copy);
        when(destination.addItem(any(ItemStack.class))).thenReturn(new HashMap<>());
        Method transfer = AiWorldActions.class.getDeclaredMethod("transferItems", Inventory.class, Inventory.class, Material.class, int.class, boolean.class);
        transfer.setAccessible(true);
        assertEquals(3, transfer.invoke(null, chest, destination, material, 3, false));
        verify(chest).setItem(53, null);
    }
}

