package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

/**
 * Computes a conservative outer shell for the pasted mass.
 * A block is only considered part of the shell in a horizontal direction if it is
 * the outermost occupied block on that row for the current Y slice.
 */
public class OuterShellAnalyzer {

    private final Map<YRowKey, Integer> minXByYZ = new HashMap<>();
    private final Map<YRowKey, Integer> maxXByYZ = new HashMap<>();
    private final Map<YRowKey, Integer> minZByYX = new HashMap<>();
    private final Map<YRowKey, Integer> maxZByYX = new HashMap<>();

    public OuterShellAnalyzer(Map<BlockPos, BlockState> volume) {
        for (Map.Entry<BlockPos, BlockState> entry : volume.entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isOf(Blocks.AIR)) continue;

            BlockPos pos = entry.getKey();

            YRowKey yz = new YRowKey(pos.getY(), pos.getZ());
            minXByYZ.merge(yz, pos.getX(), Math::min);
            maxXByYZ.merge(yz, pos.getX(), Math::max);

            YRowKey yx = new YRowKey(pos.getY(), pos.getX());
            minZByYX.merge(yx, pos.getZ(), Math::min);
            maxZByYX.merge(yx, pos.getZ(), Math::max);
        }
    }

    public EnumSet<Direction> shellFaces(BlockPos pos) {
        EnumSet<Direction> result = EnumSet.noneOf(Direction.class);

        YRowKey yz = new YRowKey(pos.getY(), pos.getZ());
        if (pos.getX() == minXByYZ.getOrDefault(yz, Integer.MIN_VALUE)) {
            result.add(Direction.WEST);
        }
        if (pos.getX() == maxXByYZ.getOrDefault(yz, Integer.MAX_VALUE)) {
            result.add(Direction.EAST);
        }

        YRowKey yx = new YRowKey(pos.getY(), pos.getX());
        if (pos.getZ() == minZByYX.getOrDefault(yx, Integer.MIN_VALUE)) {
            result.add(Direction.NORTH);
        }
        if (pos.getZ() == maxZByYX.getOrDefault(yx, Integer.MAX_VALUE)) {
            result.add(Direction.SOUTH);
        }

        return result;
    }

    private record YRowKey(int y, int row) {
    }
}
