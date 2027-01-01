package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Bridge between our code and Axiom's internal Clipboard singleton.
 * The Mixin (ClipboardMixin) calls setBlocks() whenever Axiom's clipboard is updated.
 * We store a plain Map because the public BlockRegion API is write-only.
 */
public class ClipboardAccessor {

    private static Map<BlockPos, BlockState> cachedBlocks = Collections.emptyMap();

    public static void setBlocks(Map<BlockPos, BlockState> blocks) {
        cachedBlocks = new HashMap<>(blocks);
    }

    public static Map<BlockPos, BlockState> getBlocks() {
        return cachedBlocks;
    }

    public static boolean hasClipboard() {
        return !cachedBlocks.isEmpty();
    }
}
