package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

public class EdgeDetector {

    private final Map<BlockPos, BlockState> volume;

    public EdgeDetector(Map<BlockPos, BlockState> volume) {
        this.volume = volume;
    }

    public Map<BlockPos, EdgeProfile> detect() {
        Map<BlockPos, EdgeProfile> result = new HashMap<>();

        for (Map.Entry<BlockPos, BlockState> entry : volume.entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isOf(Blocks.AIR)) continue;

            BlockPos pos = entry.getKey();
            EnumSet<Direction> exposed = EnumSet.noneOf(Direction.class);

            for (Direction dir : Direction.values()) {
                BlockState neighbour = volume.get(pos.offset(dir));
                if (neighbour == null || neighbour.isOf(Blocks.AIR)) {
                    exposed.add(dir);
                }
            }

            if (!exposed.isEmpty()) {
                result.put(pos, new EdgeProfile(exposed));
            }
        }

        return result;
    }
}
