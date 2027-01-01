package com.gtrktscrb.axiomextd.mixin;

import com.gtrktscrb.axiomextd.AxiomExtdMod;
import com.gtrktscrb.axiomextd.smoother.ClipboardAccessor;
import com.moulberry.axiom.clipboard.ClipboardObject;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/**
 * Intercepts Axiom's Clipboard.setClipboard(ClipboardObject) to snapshot blocks
 * into ClipboardAccessor whenever the user copies/pastes something.
 *
 * We use Object/reflection to avoid importing ChunkedBlockRegion (which exposes
 * intermediary-named interfaces that break compile-time resolution).
 */
@Mixin(targets = "com.moulberry.axiom.clipboard.Clipboard", remap = false, priority = 1001)
public class ClipboardMixin {

    @Inject(method = "setClipboard(Lcom/moulberry/axiom/clipboard/ClipboardObject;)I",
            at = @At("HEAD"), remap = false)
    private void onSetClipboard(ClipboardObject clipboardObject, CallbackInfoReturnable<Integer> cir) {
        if (clipboardObject == null) return;
        try {
            // ClipboardObject.blockRegion() -> ChunkedBlockRegion
            Method blockRegionMethod = clipboardObject.getClass().getMethod("blockRegion");
            Object region = blockRegionMethod.invoke(clipboardObject);
            if (region == null) return;

            Map<BlockPos, BlockState> blocks = new HashMap<>();

            // ChunkedBlockRegion.forEachEntry(PositionConsumer<BlockState>)
            // PositionConsumer is a functional interface: accept(int, int, int, T)
            Class<?> consumerClass = Class.forName("com.moulberry.axiom.collections.PositionConsumer");
            Method forEachEntry = region.getClass().getMethod("forEachEntry", consumerClass);

            // Create a dynamic proxy that captures the blocks
            Object consumer = java.lang.reflect.Proxy.newProxyInstance(
                    consumerClass.getClassLoader(),
                    new Class[]{consumerClass},
                    (proxy, method, args) -> {
                        if ("accept".equals(method.getName()) && args != null && args.length == 4) {
                            int x = (int) args[0];
                            int y = (int) args[1];
                            int z = (int) args[2];
                            Object state = args[3];
                            if (state instanceof BlockState bs) {
                                blocks.put(new BlockPos(x, y, z), bs);
                            }
                        }
                        return null;
                    }
            );

            forEachEntry.invoke(region, consumer);
            ClipboardAccessor.setBlocks(blocks);
            AxiomExtdMod.LOGGER.info("Captured {} clipboard blocks from Axiom clipboard", blocks.size());

        } catch (Exception e) {
            AxiomExtdMod.LOGGER.warn("Failed to snapshot Axiom clipboard contents", e);
        }
    }
}
