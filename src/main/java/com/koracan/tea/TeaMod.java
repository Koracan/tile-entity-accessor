package com.koracan.tea;

import java.io.File;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.koracan.tea.ae.AeDebugCommand;
import com.koracan.tea.chat.TeaBotCommand;
import com.koracan.tea.mc.TeaDebugCommand;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;

@Mod(
    modid = TeaMod.MODID,
    version = Tags.VERSION,
    name = "Tile Entity Accessor",
    acceptedMinecraftVersions = "[1.7.10]",
    acceptableRemoteVersions = "*",
    dependencies = "required-after:gregtech;required-after:appliedenergistics2;")
public class TeaMod {

    public static final String MODID = "tea";
    public static final Logger LOG = LogManager.getLogger(MODID);

    private TeaSettings settings = TeaSettings.defaults();
    private File configDirectory;
    private TeaRuntime runtime;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        configDirectory = event.getModConfigurationDirectory();
        settings = TeaConfig.load(new File(configDirectory, "tea.cfg"));
        net.minecraftforge.common.ForgeChunkManager
            .setForcedChunkLoadingCallback(this, new net.minecraftforge.common.ForgeChunkManager.LoadingCallback() {

                @Override
                public void ticketsLoaded(java.util.List<net.minecraftforge.common.ForgeChunkManager.Ticket> tickets,
                    net.minecraft.world.World world) {}
            });
        LOG.info("Tile Entity Accessor loaded (control server port {})", settings.port);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        if (runtime != null) runtime.stop();
        runtime = new TeaRuntime(settings, configDirectory, this);
        runtime.start();
        event.registerServerCommand(new TeaDebugCommand(settings, runtime, runtime.debugChunkLoader()));
        event.registerServerCommand(new AeDebugCommand(settings, runtime, runtime.debugChunkLoader()));
        event.registerServerCommand(new TeaBotCommand(runtime));
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        if (runtime != null) {
            runtime.stop();
            runtime = null;
        }
    }
}
