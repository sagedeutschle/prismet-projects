package com.gtrktscrb.axiomextd.mixin;

import com.gtrktscrb.axiomextd.smoother.SmartPasteSmoother;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks the real Axiom placement commit path so Smart Paste smoothing runs
 * against the transformed placement region after the user has rotated/moved it.
 */
@Mixin(targets = "com.moulberry.axiom.clipboard.Placement", remap = false, priority = 1001)
public class PlacementMixin {

    @Inject(method = "pastePlacement()V", at = @At("HEAD"), remap = false, cancellable = true)
    private void axiomextd$beforePastePlacement(CallbackInfo ci) {
        if (SmartPasteSmoother.smoothActivePlacementIfArmed()) {
            ci.cancel();
        }
    }

    @Inject(method = "pastePlacement(Z)V", at = @At("HEAD"), remap = false, cancellable = true)
    private void axiomextd$beforePastePlacementWithFlag(boolean keepPlacing, CallbackInfo ci) {
        if (SmartPasteSmoother.smoothActivePlacementIfArmed()) {
            ci.cancel();
        }
    }
}
