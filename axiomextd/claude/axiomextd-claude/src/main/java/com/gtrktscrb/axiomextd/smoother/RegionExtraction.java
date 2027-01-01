package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

public final class RegionExtraction {

    private RegionExtraction() {
    }

    public static Map<BlockPos, BlockState> extract(Object region) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        if (region == null) {
            return blocks;
        }

        try {
            Class<?> consumerClass = Class.forName("com.moulberry.axiom.collections.PositionConsumer");
            Method forEachEntry = region.getClass().getMethod("forEachEntry", consumerClass);

            Object consumer = java.lang.reflect.Proxy.newProxyInstance(
                    consumerClass.getClassLoader(),
                    new Class[]{consumerClass},
                    (proxy, method, args) -> {
                        if ("accept".equals(method.getName()) && args != null && args.length == 4) {
                            int x = (int) args[0];
                            int y = (int) args[1];
                            int z = (int) args[2];
                            Object state = args[3];
                            if (state instanceof BlockState blockState) {
                                blocks.put(new BlockPos(x, y, z), blockState);
                            }
                        }
                        return null;
                    }
            );

            forEachEntry.invoke(region, consumer);
        } catch (Exception ignored) {
        }

        return blocks;
    }
}
