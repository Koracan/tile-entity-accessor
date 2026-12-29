package com.koracan.tea.craft.vanilla;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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

    private static final class SimpleContainerItem extends Item {

        private final Item returned;

        SimpleContainerItem(Item returned) {
            this.returned = returned;
        }

        @Override
        public boolean hasContainerItem(ItemStack stack) {
            return true;
        }

        @Override
        public ItemStack getContainerItem(ItemStack stack) {
            return new ItemStack(returned);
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
        assertTrue(VanillaRecipeSource.isToolItem(new ItemStack(tool)));
        assertNull(VanillaRecipeSource.containerReturn(new ItemStack(tool)));
    }

    @Test
    public void distinguishesSimpleContainerItemsFromTools() {
        Item returned = new PlainItem();
        Item container = new SimpleContainerItem(returned);
        ItemStack bucket = new ItemStack(container);
        assertFalse(VanillaRecipeSource.isToolItem(bucket));
        assertTrue(VanillaRecipeSource.isToolOrContainerItem(bucket));
        ItemStack back = VanillaRecipeSource.containerReturn(bucket);
        assertNotNull(back);
        assertTrue(back.getItem() == returned);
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

    @Test
    public void filtersToolAlternativesButKeepsSafeAlternatives() {
        Item tool = new ContainerToolItem();
        Item safe = new PlainItem();
        List<ItemStack> out = new ArrayList<ItemStack>();
        assertTrue(
            VanillaRecipeSource.collectRawOptions(Arrays.asList(new ItemStack(tool), new ItemStack(safe)), out, false));
        assertTrue(out.size() == 1);
        assertTrue(
            out.get(0)
                .getItem() == safe);
    }

    @Test
    public void rejectsExplicitToolCellAndDropsListWithOnlyTools() {
        Item tool = new ContainerToolItem();
        List<ItemStack> out = new ArrayList<ItemStack>();
        assertFalse(VanillaRecipeSource.collectRawOptions(new ItemStack(tool), out, true));
        assertTrue(out.isEmpty());
        List<ItemStack> list = new ArrayList<ItemStack>();
        assertTrue(VanillaRecipeSource.collectRawOptions(Arrays.asList(new ItemStack(tool)), list, false));
        assertTrue(list.isEmpty());
    }
}
