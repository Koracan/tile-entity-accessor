package com.koracan.tea;

import java.io.File;

import com.koracan.tea.ae.AeApi;
import com.koracan.tea.ae.AeNetworkIndex;
import com.koracan.tea.ae.config.AePartConfigApi;
import com.koracan.tea.ae.craft.AeCraftApi;
import com.koracan.tea.ae.patterns.AePatternsApi;
import com.koracan.tea.ae.storage.AeStorageApi;
import com.koracan.tea.chat.ChatApi;
import com.koracan.tea.chat.ChatService;
import com.koracan.tea.core.ContainerApi;
import com.koracan.tea.core.ItemApi;
import com.koracan.tea.core.MachineCircuitApi;
import com.koracan.tea.craft.CompositeRecipeCatalog;
import com.koracan.tea.craft.CraftApi;
import com.koracan.tea.craft.CraftJobEngine;
import com.koracan.tea.craft.JobApi;
import com.koracan.tea.craft.RecipeApi;
import com.koracan.tea.craft.RecipeCatalog;
import com.koracan.tea.craft.RecipePool;
import com.koracan.tea.craft.ToolApi;
import com.koracan.tea.craft.ToolRedemptionService;
import com.koracan.tea.craft.gt.GtRecipeSource;
import com.koracan.tea.craft.vanilla.VanillaRecipeSource;
import com.koracan.tea.events.EventLog;
import com.koracan.tea.events.EventSinkAdapter;
import com.koracan.tea.events.EventsApi;
import com.koracan.tea.events.MachineWatcher;
import com.koracan.tea.mc.DebugApi;
import com.koracan.tea.mc.DebugChunkLoader;
import com.koracan.tea.mc.McItemRegistryLookup;
import com.koracan.tea.mc.McOreDictionaryLookup;
import com.koracan.tea.mc.McWorldGateway;
import com.koracan.tea.model.EventSink;
import com.koracan.tea.model.ItemLookup;
import com.koracan.tea.model.ItemNameIndex;
import com.koracan.tea.rpc.HelpApi;
import com.koracan.tea.rpc.RpcDispatcher;
import com.koracan.tea.rpc.ServerTickQueue;
import com.koracan.tea.rpc.SessionApi;
import com.koracan.tea.rpc.WebSocketRpcServer;

public final class TeaRuntime {

    private final TeaSettings settings;
    private final ItemLookup itemLookup;
    private final DebugChunkLoader debugChunkLoader;
    private final ServerTickQueue tickQueue;
    private final RpcDispatcher dispatcher;
    private final McWorldGateway gateway;
    private final EventLog eventLog;
    private final EventsApi eventsApi;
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
    private boolean started;

    public TeaRuntime(TeaSettings settings, File configDirectory, Object mod) {
        this.settings = settings == null ? TeaSettings.defaults() : settings;
        this.itemLookup = new ItemLookup(
            loadItemNameIndex(configDirectory, this.settings),
            McOreDictionaryLookup.INSTANCE,
            McItemRegistryLookup.INSTANCE);
        this.debugChunkLoader = new DebugChunkLoader(mod);
        this.tickQueue = new ServerTickQueue();
        this.dispatcher = new RpcDispatcher(tickQueue, this.settings);
        this.gateway = new McWorldGateway();
        this.eventLog = new EventLog(gateway::gameTime);
        this.eventsApi = new EventsApi(eventLog, tickQueue);
        this.chatService = new ChatService(
            gateway,
            tickQueue,
            gateway::gameTime,
            System::currentTimeMillis,
            this.settings);
        this.machineWatcher = new MachineWatcher(gateway, eventLog);
        tickQueue.addTickTask(machineWatcher::onTick);
        EventSink eventSink = new EventSinkAdapter(eventLog);

        RecipeCatalog catalog = new CompositeRecipeCatalog(
            new VanillaRecipeSource(itemLookup),
            new GtRecipeSource(itemLookup));
        File poolFile = configDirectory == null ? null : new File(configDirectory, "tea-pool.json");
        RecipePool pool = new RecipePool(catalog, poolFile, itemLookup);
        this.craftEngine = new CraftJobEngine(gateway, eventSink, pool, itemLookup);
        tickQueue.addTickTask(craftEngine::onTick);

        this.aeIndex = new AeNetworkIndex(net.minecraft.server.MinecraftServer::getServer);
        this.aeApi = new AeApi(aeIndex, itemLookup);
        this.aeStorageApi = new AeStorageApi(aeIndex, gateway, itemLookup);
        this.aePatternsApi = new AePatternsApi(aeIndex, gateway, itemLookup);
        this.aePartConfigApi = new AePartConfigApi(aeIndex, itemLookup);
        this.aeCraftApi = new AeCraftApi(aeIndex, eventSink, gateway::gameTime, itemLookup);
        tickQueue.addTickTask(aeCraftApi::onTick);

        dispatcher.registerModule(new SessionApi(gateway::gameTime, dispatcher::connectionCount, this.settings));
        dispatcher.registerModule(new HelpApi(dispatcher.contract()));
        dispatcher.registerModule(eventsApi);
        dispatcher.registerModule(new ChatApi(chatService));
        dispatcher.registerModule(new ContainerApi(gateway, itemLookup));
        dispatcher.registerModule(new MachineCircuitApi(gateway));
        dispatcher.registerModule(new ItemApi(itemLookup));
        dispatcher.registerModule(new RecipeApi(catalog, pool, itemLookup));
        dispatcher.registerModule(new CraftApi(craftEngine, itemLookup));
        dispatcher.registerModule(new JobApi(craftEngine, itemLookup));
        dispatcher.registerModule(new ToolApi(new ToolRedemptionService(gateway), itemLookup));
        dispatcher.registerModule(aeApi);
        dispatcher.registerModule(aeStorageApi);
        dispatcher.registerModule(aePatternsApi);
        dispatcher.registerModule(aePartConfigApi);
        dispatcher.registerModule(aeCraftApi);
        dispatcher.registerModule(new DebugApi(this.settings));

        this.rpcServer = new WebSocketRpcServer(this.settings, dispatcher);
    }

    public synchronized void start() {
        if (started) return;
        tickQueue.attach();
        rpcServer.start();
        started = true;
        TeaMod.LOG.info("Tile Entity Accessor control server listening on {}:{}", settings.bindAddress, settings.port);
    }

    public synchronized void stop() {
        if (!started) return;
        started = false;
        try {
            rpcServer.stop();
        } catch (Exception e) {
            TeaMod.LOG.warn("Error stopping control server", e);
        }
        try {
            tickQueue.detach();
        } catch (Exception e) {
            TeaMod.LOG.warn("Error detaching tick queue", e);
        }
        try {
            dispatcher.close();
        } catch (Exception e) {
            TeaMod.LOG.warn("Error closing RPC dispatcher", e);
        }
        debugChunkLoader.clear();
    }

    public TeaSettings settings() {
        return settings;
    }

    public ItemLookup itemLookup() {
        return itemLookup;
    }

    public DebugChunkLoader debugChunkLoader() {
        return debugChunkLoader;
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

    private static ItemNameIndex loadItemNameIndex(File configDirectory, TeaSettings settings) {
        String configured = settings.itemPanelCsv;
        if (configured == null || configured.trim()
            .isEmpty()) {
            TeaMod.LOG.info("Item panel CSV disabled (itemNames.itemPanelCsv is empty)");
            return ItemNameIndex.empty();
        }
        File file = new File(configured.trim());
        if (!file.isAbsolute() && configDirectory != null) {
            file = new File(configDirectory, configured.trim());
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
