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
    dependencies = "required-after:gregtech;required-after:appliedenergistics2;")
public class BeaMod {

    public static final String MODID = "bea";
    public static final Logger LOG = LogManager.getLogger(MODID);

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        BeaConfig.synchronizeConfiguration(new File(event.getModConfigurationDirectory(), "bea.cfg"));
        LOG.info("Block Entity Accessor loaded (control server port {})", BeaConfig.port);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new com.koracan.bea.mc.BeaDebugCommand());
        event.registerServerCommand(new com.koracan.bea.ae.AeDebugCommand());
        BeaRuntime.start();
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        BeaRuntime.stop();
    }
}
