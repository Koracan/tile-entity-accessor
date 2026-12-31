package com.koracan.tea.craft;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;

import com.koracan.tea.TeaMod;
import com.koracan.tea.model.ItemStackData;
import com.koracan.tea.model.Pos;

/**
 * Default drop sink used only for the final delivery fallback: spawns EntityItems at the destination position.
 * Must run on the server tick thread.
 */
public final class WorldItemDropSink implements ItemDropSink {

    @Override
    public void drop(Pos pos, ItemStackData stack) {
        if (pos == null || stack == null || stack.count <= 0) return;
        MinecraftServer server = MinecraftServer.getServer();
        if (server == null) return;
        WorldServer world = server.worldServerForDimension(pos.dim);
        if (world == null) return;
        ItemStack base = McItemCodec.toStack(stack.withCount(1));
        if (base == null) return;
        int max = 64;
        try {
            max = Math.max(1, base.getMaxStackSize());
        } catch (Throwable e) {
            TeaMod.LOG.debug("item drop: failed to read item max stack size", e);
        }
        int remaining = stack.count;
        while (remaining > 0) {
            int chunk = Math.min(remaining, max);
            ItemStack drop = McItemCodec.toStack(stack.withCount(chunk));
            if (drop == null) return;
            EntityItem entity = new EntityItem(world, pos.x + 0.5, pos.y + 1.2, pos.z + 0.5, drop);
            world.spawnEntityInWorld(entity);
            remaining -= chunk;
        }
    }
}
