package com.gtrktscrb.axiomextd.mixin;

import com.gtrktscrb.axiomextd.AxiomExtdMod;
import com.gtrktscrb.axiomextd.smoother.ConquestFamily;
import net.minecraft.block.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Teaches Axiom's Magic Select tool to recognise Conquest Reforged directional
 * variants as members of the same block family.
 *
 * Without this, clicking a `conquest:light_gray_plaster` block propagates only
 * to identical blocks — every `_vertical_slab`, `_vertical_corner`, etc. in the
 * same wall is silently skipped because Axiom's FamilyMap has no entries for
 * Conquest namespaces.
 */
@Mixin(targets = "com.moulberry.axiom.tools.magic_select.MagicSelectionTask", remap = false, priority = 1001)
public class MagicSelectionTaskMixin {

    @Shadow
    private int compareMode;

    @Shadow
    protected BlockState originalBlockState;

    private static boolean axiomextd$warnedOnce = false;

    @Inject(method = "matches", at = @At("RETURN"), cancellable = true, remap = false)
    private void axiomextd$conquestFamilyMatch(BlockState candidate, CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue())) {
            return;
        }
        if (originalBlockState == null || candidate == null) {
            return;
        }
        if (compareMode != 0 && compareMode != 3) {
            return;
        }
        if (!ConquestFamily.isConquest(originalBlockState) || !ConquestFamily.isConquest(candidate)) {
            return;
        }
        if (!ConquestFamily.sameFamily(originalBlockState, candidate)) {
            return;
        }
        if (!axiomextd$warnedOnce) {
            axiomextd$warnedOnce = true;
            AxiomExtdMod.LOGGER.info(
                    "Magic Select: recognising Conquest family match — mode={}, base={}",
                    compareMode,
                    ConquestFamily.baseKey(originalBlockState)
            );
        }
        cir.setReturnValue(true);
    }
}
