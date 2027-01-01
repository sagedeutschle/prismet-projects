package com.gtrktscrb.axiomextd.smoother;

import com.moulberry.axiom.clipboard.Placement;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;

public final class PlacementBridge {

    private PlacementBridge() {
    }

    public static Integer startPlacement(BlockPos anchor, Object clipboard, String description) {
        try {
            Method method = Placement.class.getMethod(
                    "startPlacement",
                    BlockPos.class,
                    Class.forName("com.moulberry.axiom.render.regions.ChunkedBlockRegion"),
                    Class.forName("it.unimi.dsi.fastutil.longs.Long2ObjectMap"),
                    java.util.List.class,
                    boolean.class,
                    String.class
            );
            Object blockRegion = invokeClipboard(clipboard, "blockRegion");
            Object blockEntities = invokeClipboard(clipboard, "blockEntities");
            Object entities = invokeClipboard(clipboard, "entities");
            Object containsAir = invokeClipboard(clipboard, "containsAir");
            return (Integer) method.invoke(
                    Placement.INSTANCE,
                    anchor,
                    blockRegion,
                    blockEntities,
                    entities,
                    containsAir,
                    description
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    public static Object getBlockRegion() {
        try {
            Method method = Placement.class.getMethod("getBlockRegion");
            return method.invoke(Placement.INSTANCE);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean replacePlacement(Object region, String description) {
        try {
            Method method = Placement.class.getMethod(
                    "replacePlacement",
                    Class.forName("com.moulberry.axiom.render.regions.ChunkedBlockRegion"),
                    String.class
            );
            method.invoke(Placement.INSTANCE, region, description);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean pastePlacement() {
        try {
            Method method = Placement.class.getMethod("pastePlacement");
            method.invoke(Placement.INSTANCE);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static Object createChunkedBlockRegion(Map<BlockPos, BlockState> blocks) {
        try {
            Class<?> regionClass = Class.forName("com.moulberry.axiom.render.regions.ChunkedBlockRegion");
            Constructor<?> constructor = regionClass.getConstructor();
            Object region = constructor.newInstance();
            Method addBlock = regionClass.getMethod(
                    "addBlock",
                    int.class,
                    int.class,
                    int.class,
                    BlockState.class
            );
            for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
                BlockPos pos = entry.getKey();
                addBlock.invoke(region, pos.getX(), pos.getY(), pos.getZ(), entry.getValue());
            }
            return region;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Object invokeClipboard(Object clipboard, String methodName) throws Exception {
        Method method = clipboard.getClass().getMethod(methodName);
        return method.invoke(clipboard);
    }
}
