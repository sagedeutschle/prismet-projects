package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.util.math.BlockPos;

public record PlacementSnapshot(
        boolean placing,
        BlockPos lastTargetPosition,
        String gizmoTargetVec,
        String gizmoRotation,
        String partialRotationMatrix
) {
}
