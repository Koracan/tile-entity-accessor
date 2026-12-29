package com.koracan.bea;

import java.io.File;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;

@Mod(
    modid = BeaMod.MODID,
    version = Tags.VERSION,
    name = "Block Entity Accessor",
    acceptedMinecraftVersions = "[1.7.10]",
    acceptableRemoteVersions = "*",
    dependencies = "required-after:gregtech;required-after:appliedenergistics2;")
public class BeaMod {

    public static final String MODID = "bea";
    public static final Logger LOG = LogManager.getLogger(MODID);

    private static BeaMod instance;
    private static File configDirectory;

    public static BeaMod instance() {
        return instance;
    }

    public static File configDirectory() {
        return configDirectory;
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        instance = this;
        configDirectory = event.getModConfigurationDirectory();
        BeaConfig.synchronizeConfiguration(new File(event.getModConfigurationDirectory(), "bea.cfg"));
        net.minecraftforge.common.ForgeChunkManager
            .setForcedChunkLoadingCallback(this, new net.minecraftforge.common.ForgeChunkManager.LoadingCallback() {

                @Override
                public void ticketsLoaded(java.util.List<net.minecraftforge.common.ForgeChunkManager.Ticket> tickets,
                    net.minecraft.world.World world) {
                    // Debug tickets are re-created on demand by the debug commands.
                }
            });
        LOG.info("Block Entity Accessor loaded (control server port {})", BeaConfig.port);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new com.koracan.bea.mc.BeaDebugCommand());
        event.registerServerCommand(new com.koracan.bea.ae.AeDebugCommand());
        event.registerServerCommand(new com.koracan.bea.chat.BeaBotCommand());
        BeaRuntime.start();
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        BeaRuntime.stop();
    }
}
