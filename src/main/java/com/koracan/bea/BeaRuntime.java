package com.koracan.bea;

import java.io.File;

import com.koracan.bea.ae.AeApi;
import com.koracan.bea.ae.AeNetworkIndex;
import com.koracan.bea.ae.config.AePartConfigApi;
import com.koracan.bea.ae.craft.AeCraftApi;
import com.koracan.bea.ae.patterns.AePatternsApi;
import com.koracan.bea.ae.storage.AeStorageApi;
import com.koracan.bea.chat.ChatService;
import com.koracan.bea.core.ContainerApi;
import com.koracan.bea.craft.CraftJobEngine;
import com.koracan.bea.craft.RecipeCatalog;
import com.koracan.bea.craft.RecipePool;
import com.koracan.bea.craft.vanilla.VanillaRecipeSource;
import com.koracan.bea.events.EventLog;
import com.koracan.bea.events.EventService;
import com.koracan.bea.events.MachineWatcher;
import com.koracan.bea.mc.DebugApi;
import com.koracan.bea.mc.McWorldGateway;
import com.koracan.bea.rpc.RpcDispatcher;
import com.koracan.bea.rpc.ServerTickQueue;
import com.koracan.bea.rpc.SessionApi;
import com.koracan.bea.rpc.WebSocketRpcServer;

/**
 * Owns the per-server runtime of the mod. One instance exists while a server is running; all world access runs on the
 * server tick thread via the tick queue.
 */
public final class BeaRuntime {

    private static BeaRuntime current;

    private final ServerTickQueue tickQueue;
    private final RpcDispatcher dispatcher;
    private final McWorldGateway gateway;
    private final EventLog eventLog;
    private final EventService eventService;
    private final ChatService chatService;
    private final MachineWatcher machineWatcher;
    private final CraftJobEngine craftEngine;
    private final AeNetworkIndex aeIndex;
    private final AeApi aeApi;
    private final AeStorageApi aeStorageApi;
    private final AePatternsApi aePatternsApi;
    private final AePartConfigApi aePartConfigApi;
    private final AeCraftApi aeCraftApi;
    private final WebSocketRpcServer rpcServer;

    private BeaRuntime() {
        this.tickQueue = new ServerTickQueue();
        this.dispatcher = new RpcDispatcher(tickQueue);
        this.gateway = new McWorldGateway();
        this.eventLog = new EventLog(gateway::gameTime);
        this.eventService = new EventService(eventLog, tickQueue);
        this.chatService = new ChatService(gateway, tickQueue, gateway::gameTime, System::currentTimeMillis);
        this.machineWatcher = new MachineWatcher(gateway, eventLog);
        tickQueue.addTickTask(machineWatcher::onTick);

        // Recursive crafting only uses crafting-table recipes explicitly favorited in bea-pool.json.
        RecipeCatalog catalog = new VanillaRecipeSource();
        RecipePool pool = new RecipePool(catalog, new File(BeaMod.configDirectory(), "bea-pool.json"));
        this.craftEngine = new CraftJobEngine(gateway, eventLog, catalog, pool);
        tickQueue.addTickTask(craftEngine::onTick);

        this.aeIndex = new AeNetworkIndex(net.minecraft.server.MinecraftServer::getServer);
        this.aeApi = new AeApi(aeIndex);
        this.aeStorageApi = new AeStorageApi(aeIndex, gateway);
        this.aePatternsApi = new AePatternsApi(aeIndex, gateway);
        this.aePartConfigApi = new AePartConfigApi(aeIndex);
        this.aeCraftApi = new AeCraftApi(aeIndex, eventLog, gateway::gameTime);
        tickQueue.addTickTask(aeCraftApi::onTick);

        dispatcher.registerModule(new SessionApi(gateway::gameTime, dispatcher::connectionCount));
        dispatcher.registerModule(eventService);
        dispatcher.registerModule(chatService);
        dispatcher.registerModule(new ContainerApi(gateway));
        dispatcher.registerModule(craftEngine);
        dispatcher.registerModule(aeApi);
        dispatcher.registerModule(aeStorageApi);
        dispatcher.registerModule(aePatternsApi);
        dispatcher.registerModule(aePartConfigApi);
        dispatcher.registerModule(aeCraftApi);
        dispatcher.registerModule(new DebugApi());

        this.rpcServer = new WebSocketRpcServer(BeaConfig.bindAddress, BeaConfig.port, BeaConfig.token, dispatcher);
    }

    public static synchronized void start() {
        if (current != null) {
            stop();
        }
        BeaRuntime runtime = new BeaRuntime();
        runtime.tickQueue.attach();
        runtime.rpcServer.start();
        current = runtime;
        BeaMod.LOG
            .info("Block Entity Accessor control server listening on {}:{}", BeaConfig.bindAddress, BeaConfig.port);
    }

    public static synchronized void stop() {
        if (current == null) {
            return;
        }
        BeaRuntime runtime = current;
        current = null;
        try {
            runtime.rpcServer.stop();
        } catch (Exception e) {
            BeaMod.LOG.warn("Error stopping control server", e);
        }
        try {
            runtime.tickQueue.detach();
        } catch (Exception e) {
            BeaMod.LOG.warn("Error detaching tick queue", e);
        }
        com.koracan.bea.mc.DebugChunkLoader.clear();
    }

    public static BeaRuntime get() {
        return current;
    }

    public CraftJobEngine craftEngine() {
        return craftEngine;
    }

    public McWorldGateway gateway() {
        return gateway;
    }

    public ChatService chatService() {
        return chatService;
    }
}
