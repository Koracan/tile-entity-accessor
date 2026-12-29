package com.koracan.tea;

import java.io.File;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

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

    private static TeaMod instance;
    private static File configDirectory;

    public static TeaMod instance() {
        return instance;
    }

    public static File configDirectory() {
        return configDirectory;
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        instance = this;
        configDirectory = event.getModConfigurationDirectory();
        TeaConfig.synchronizeConfiguration(new File(event.getModConfigurationDirectory(), "tea.cfg"));
        net.minecraftforge.common.ForgeChunkManager
            .setForcedChunkLoadingCallback(this, new net.minecraftforge.common.ForgeChunkManager.LoadingCallback() {

                @Override
                public void ticketsLoaded(java.util.List<net.minecraftforge.common.ForgeChunkManager.Ticket> tickets,
                    net.minecraft.world.World world) {
                    // Debug tickets are re-created on demand by the debug commands.
                }
            });
        LOG.info("Tile Entity Accessor loaded (control server port {})", TeaConfig.port);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new com.koracan.tea.mc.TeaDebugCommand());
        event.registerServerCommand(new com.koracan.tea.ae.AeDebugCommand());
        event.registerServerCommand(new com.koracan.tea.chat.TeaBotCommand());
        TeaRuntime.start();
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        TeaRuntime.stop();
    }
}
