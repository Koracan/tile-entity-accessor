package com.koracan.tea;

import java.io.File;

import com.koracan.tea.ae.AeApi;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.config.AePartConfigApi;
import com.koracan.tea.ae.craft.AeCraftApi;
import com.koracan.tea.ae.patterns.AePatternsApi;
import com.koracan.tea.ae.storage.AeStorageApi;
import com.koracan.tea.chat.ChatService;
import com.koracan.tea.core.ContainerApi;
import com.koracan.tea.core.ItemApi;
import com.koracan.tea.core.MachineCircuitApi;
import com.koracan.tea.craft.CompositeRecipeCatalog;
import com.koracan.tea.craft.CraftJobEngine;
import com.koracan.tea.craft.RecipeCatalog;
import com.koracan.tea.craft.RecipePool;
import com.koracan.tea.craft.gt.GtRecipeSource;
import com.koracan.tea.craft.vanilla.VanillaRecipeSource;
import com.koracan.tea.events.EventLog;
import com.koracan.tea.events.EventService;
import com.koracan.tea.events.MachineWatcher;
import com.koracan.tea.mc.DebugApi;
import com.koracan.tea.mc.McItemRegistryLookup;
import com.koracan.tea.mc.McOreDictionaryLookup;
import com.koracan.tea.mc.McWorldGateway;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.model.OreDictionaryLookup;
import com.koracan.tea.rpc.RpcDispatcher;
import com.koracan.tea.rpc.ServerTickQueue;
import com.koracan.tea.rpc.SessionApi;
import com.koracan.tea.rpc.WebSocketRpcServer;

/**
 * Owns the per-server runtime of the mod. One instance exists while a server is running; all world access runs on the
 * server tick thread via the tick queue.
 */
public final class TeaRuntime {

    private static TeaRuntime current;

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

    private TeaRuntime() {
        ItemNameIndex.install(loadItemNameIndex());
        OreDictionaryLookup.install(McOreDictionaryLookup.INSTANCE);
        this.tickQueue = new ServerTickQueue();
        this.dispatcher = new RpcDispatcher(tickQueue);
        this.gateway = new McWorldGateway();
        this.eventLog = new EventLog(gateway::gameTime);
        this.eventService = new EventService(eventLog, tickQueue);
        this.chatService = new ChatService(gateway, tickQueue, gateway::gameTime, System::currentTimeMillis);
        this.machineWatcher = new MachineWatcher(gateway, eventLog);
        tickQueue.addTickTask(machineWatcher::onTick);

        // Recipe browsing covers crafting-table and GT machine recipes. Recursive crafting still only uses
        // crafting-table recipes explicitly favorited in tea-pool.json.
        RecipeCatalog catalog = new CompositeRecipeCatalog(new VanillaRecipeSource(), new GtRecipeSource());
        RecipePool pool = new RecipePool(catalog, new File(TeaMod.configDirectory(), "tea-pool.json"));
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
        dispatcher.registerModule(new MachineCircuitApi(gateway));
        dispatcher.registerModule(new ItemApi(McItemRegistryLookup.INSTANCE));
        dispatcher.registerModule(craftEngine);
        dispatcher.registerModule(aeApi);
        dispatcher.registerModule(aeStorageApi);
        dispatcher.registerModule(aePatternsApi);
        dispatcher.registerModule(aePartConfigApi);
        dispatcher.registerModule(aeCraftApi);
        dispatcher.registerModule(new DebugApi());

        this.rpcServer = new WebSocketRpcServer(TeaConfig.bindAddress, TeaConfig.port, TeaConfig.token, dispatcher);
    }

    public static synchronized void start() {
        if (current != null) {
            stop();
        }
        TeaRuntime runtime = new TeaRuntime();
        runtime.tickQueue.attach();
        runtime.rpcServer.start();
        current = runtime;
        TeaMod.LOG
            .info("Tile Entity Accessor control server listening on {}:{}", TeaConfig.bindAddress, TeaConfig.port);
    }

    public static synchronized void stop() {
        if (current == null) {
            return;
        }
        TeaRuntime runtime = current;
        current = null;
        ItemNameIndex.install(null);
        OreDictionaryLookup.install(null);
        try {
            runtime.rpcServer.stop();
        } catch (Exception e) {
            TeaMod.LOG.warn("Error stopping control server", e);
        }
        try {
            runtime.tickQueue.detach();
        } catch (Exception e) {
            TeaMod.LOG.warn("Error detaching tick queue", e);
        }
        com.koracan.tea.mc.DebugChunkLoader.clear();
    }

    public static TeaRuntime get() {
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

    private static ItemNameIndex loadItemNameIndex() {
        String configured = TeaConfig.itemPanelCsv;
        if (configured == null || configured.trim()
            .isEmpty()) {
            TeaMod.LOG.info("Item panel CSV disabled (itemNames.itemPanelCsv is empty)");
            return ItemNameIndex.empty();
        }
        File file = new File(configured.trim());
        if (!file.isAbsolute() && TeaMod.configDirectory() != null) {
            file = new File(TeaMod.configDirectory(), configured.trim());
        }
        if (!file.isFile()) {
            TeaMod.LOG.info("Item panel CSV not found at {}; Chinese item name queries disabled", file.getPath());
            return ItemNameIndex.empty();
        }
        try {
            ItemNameIndex index = ItemNameIndex.load(file);
            TeaMod.LOG.info("Loaded {} item panel entries from {}", Integer.valueOf(index.size()), file.getPath());
            return index;
        } catch (Exception e) {
            TeaMod.LOG.warn(
                "Could not load item panel CSV {}: {}; Chinese item name queries disabled",
                file.getPath(),
                e.getMessage());
            return ItemNameIndex.empty();
        }
    }
}
