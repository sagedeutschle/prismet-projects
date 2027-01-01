package com.gtrktscrb.axiomextd.smoother;

import com.gtrktscrb.axiomextd.AxiomExtdMod;
import com.gtrktscrb.axiomextd.config.SmootherConfig;
import com.moulberry.axiom.clipboard.Clipboard;
import com.moulberry.axiom.clipboard.ClipboardObject;
import com.moulberry.axiom.clipboard.Placement;
import com.moulberry.axiomclientapi.CustomTool;
import com.moulberry.axiomclientapi.service.ToolService;
import net.minecraft.block.BlockState;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;

public class SmartPasteTool implements CustomTool {

    private final SmootherConfig config = new SmootherConfig();

    @Override
    public String name() {
        return "Smart Paste";
    }

    @Override
    public boolean callUseTool() {
        ClipboardObject clipboard = Clipboard.INSTANCE.getClipboard();
        if (clipboard == null || !ClipboardAccessor.hasClipboard()) {
            AxiomExtdMod.LOGGER.warn("Smart Paste invoked with an empty clipboard cache/object");
            return false;
        }

        ToolService toolService = ServiceLoader.load(ToolService.class).findFirst().orElse(null);
        if (toolService == null) {
            AxiomExtdMod.LOGGER.warn("Smart Paste could not find required Axiom ToolService");
            return false;
        }

        if (Placement.INSTANCE.isPlacing()) {
            AxiomExtdMod.LOGGER.info("Smart Paste placement already active; waiting for confirm");
            return true;
        }

        BlockHitResult hit = toolService.raycastBlock();
        if (hit == null) {
            AxiomExtdMod.LOGGER.warn("Smart Paste could not determine a target block from the current view");
            return false;
        }

        BlockPos hitPos = hit.getBlockPos();
        Direction side = hit.getSide();
        BlockPos anchor = hitPos.offset(side);
        Integer placementId = PlacementBridge.startPlacement(anchor, clipboard, "Smart Paste");
        if (placementId == null) {
            AxiomExtdMod.LOGGER.warn("Smart Paste failed to start an Axiom placement session");
            return false;
        }
        AxiomExtdMod.LOGGER.info(
                "Smart Paste started Axiom placement id {} at {} from target {} side {}",
                placementId, anchor, hitPos, side
        );
        SmartPasteSession.arm();
        return true;
    }

    @Override
    public boolean callConfirm() {
        AxiomExtdMod.LOGGER.info("Smart Paste confirm requested; awaiting Axiom placement paste hook");
        return true;
    }

    @Override
    public void displayImguiOptions() {
        config.render();
    }
}
