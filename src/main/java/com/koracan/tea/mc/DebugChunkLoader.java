package com.koracan.tea.mc;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.Ticket;

import com.koracan.tea.TeaMod;

public final class DebugChunkLoader {

    private final Map<Integer, Ticket> tickets = new HashMap<Integer, Ticket>();
    private final Object mod;

    public DebugChunkLoader(Object mod) {
        this.mod = mod;
    }

    public void clear() {
        tickets.clear();
    }

    public boolean forceArea(World world, int minX, int minZ, int maxX, int maxZ) {
        if (!(world instanceof WorldServer)) {
            return false;
        }
        WorldServer ws = (WorldServer) world;
        int dim = world.provider.dimensionId;
        Ticket ticket = tickets.get(dim);
        if (ticket == null || ticket.world != world) {
            ticket = ForgeChunkManager.requestTicket(mod, world, ForgeChunkManager.Type.NORMAL);
            if (ticket == null) {
                TeaMod.LOG.warn("Could not request a chunk loading ticket for dimension {}", dim);
                return false;
            }
            tickets.put(dim, ticket);
        }
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                ChunkCoordIntPair pair = new ChunkCoordIntPair(cx, cz);
                ForgeChunkManager.forceChunk(ticket, pair);
                if (!ws.getChunkProvider()
                    .chunkExists(cx, cz)) {
                    ws.getChunkProvider()
                        .loadChunk(cx, cz);
                }
            }
        }
        return true;
    }
}
