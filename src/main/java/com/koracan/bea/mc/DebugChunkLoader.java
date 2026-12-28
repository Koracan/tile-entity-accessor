package com.koracan.bea.mc;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.common.ForgeChunkManager.Ticket;

import com.koracan.bea.BeaMod;

/**
 * Keeps debug/e2e test areas loaded with Forge chunk loading tickets. Used only by the debug test commands; normal
 * operation relies on chunks already being loaded by the server (player loaders, admin anchors).
 */
public final class DebugChunkLoader {

    private static final Map<Integer, Ticket> TICKETS = new HashMap<Integer, Ticket>();

    private DebugChunkLoader() {}

    /** Drops cached tickets on server stop. */
    public static void clear() {
        TICKETS.clear();
    }

    /**
     * Forces and immediately loads all chunks covering the inclusive block area. Returns false when not a server world.
     */
    public static boolean forceArea(World world, int minX, int minZ, int maxX, int maxZ) {
        if (!(world instanceof WorldServer)) {
            return false;
        }
        WorldServer ws = (WorldServer) world;
        int dim = world.provider.dimensionId;
        Ticket ticket = TICKETS.get(dim);
        if (ticket == null || ticket.world != world) {
            ticket = ForgeChunkManager.requestTicket(BeaMod.instance(), world, ForgeChunkManager.Type.NORMAL);
            if (ticket == null) {
                BeaMod.LOG.warn("Could not request a chunk loading ticket for dimension {}", dim);
                return false;
            }
            TICKETS.put(dim, ticket);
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
