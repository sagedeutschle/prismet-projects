package com.gtrktscrb.axiomextd;

import com.gtrktscrb.axiomextd.smoother.SmartPasteTool;
import com.moulberry.axiomclientapi.service.ToolRegistryService;
import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ServiceLoader;

public class AxiomExtdMod implements ClientModInitializer {

    public static final String MOD_ID = "axiomextd";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitializeClient() {
        LOGGER.info("Initializing Axiom Conquest Smoother");
        ServiceLoader.load(ToolRegistryService.class).findFirst().ifPresentOrElse(registry -> {
            registry.register(new SmartPasteTool());
            LOGGER.info("Registered Smart Paste tool with Axiom");
        }, () -> LOGGER.warn("Axiom ToolRegistryService not found; Smart Paste tool was not registered"));
    }
}
