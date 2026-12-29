package com.koracan.tea.craft.vanilla;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import org.junit.Test;

public class VanillaRecipeSourceTest {

    private static final class PlainItem extends Item {
    }

    private static final class ContainerToolItem extends Item {

        @Override
        public boolean hasContainerItem(ItemStack stack) {
            return true;
        }

        @Override
        public ItemStack getContainerItem(ItemStack stack) {
            return stack.copy();
        }
    }

    private static final class ThrowingItem extends Item {

        @Override
        public boolean hasContainerItem(ItemStack stack) {
            throw new IllegalStateException("broken tool metadata");
        }
    }

    @Test
    public void detectsVanillaDamageableTools() {
        Item tool = new PlainItem().setMaxDamage(64);
        assertTrue(VanillaRecipeSource.isToolOrContainerItem(new ItemStack(tool)));
    }

    @Test
    public void detectsModdedToolsUsingContainerItemHook() {
        Item tool = new ContainerToolItem();
        assertTrue(VanillaRecipeSource.isToolOrContainerItem(new ItemStack(tool)));
    }

    @Test
    public void ignoresPlainItems() {
        Item item = new PlainItem();
        assertFalse(VanillaRecipeSource.isToolOrContainerItem(new ItemStack(item)));
        assertFalse(VanillaRecipeSource.containsToolOrContainerItem(new Object[] { null, item }));
    }

    @Test
    public void recursesIntoListsAndArraysAndFailsClosed() {
        Item tool = new ContainerToolItem();
        assertTrue(
            "object[]",
            VanillaRecipeSource.containsToolOrContainerItem(new Object[] { null, new ItemStack(tool) }));
        assertTrue("list", VanillaRecipeSource.containsToolOrContainerItem(Arrays.asList(null, new ItemStack(tool))));
        assertTrue("throw", VanillaRecipeSource.isToolOrContainerItem(new ItemStack(new ThrowingItem())));
    }
}
