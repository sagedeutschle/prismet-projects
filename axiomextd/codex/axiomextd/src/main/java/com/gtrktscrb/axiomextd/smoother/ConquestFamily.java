package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;

import java.util.List;

/**
 * Shared helpers for deciding when two Conquest Reforged blocks belong to the
 * same visual family (same base material, different directional variant).
 *
 * Used by the smoother to find variants, and by the Magic Select mixin to
 * include directional variants in a single contiguous selection.
 */
public final class ConquestFamily {

    static final List<String> SHAPE_SUFFIXES = List.of(
            "_vertical_corner_slab",
            "_vertical_corner",
            "_vertical_quarter",
            "_vertical_slab",
            "_quarter_slab",
            "_corner_slab",
            "_eighth_slab",
            "_stairs",
            "_pillar",
            "_lintel",
            "_sphere",
            "_posts",
            "_horizontal",
            "_vertical",
            "_wall",
            "_slab"
    );

    private ConquestFamily() {
    }

    public static boolean isConquest(BlockState state) {
        if (state == null) return false;
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        return id != null && "conquest".equals(id.getNamespace());
    }

    public static String path(BlockState state) {
        if (state == null) return null;
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }
        return id.getPath();
    }

    public static boolean hasShapeSuffix(BlockState state, String suffix) {
        String path = path(state);
        return path != null && path.endsWith(suffix);
    }

    public static boolean isStairs(BlockState state) {
        return hasShapeSuffix(state, "_stairs");
    }

    public static String baseKey(BlockState state) {
        if (state == null) return null;
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }
        return normalizeBasePath(id.getPath());
    }

    public static boolean sameFamily(BlockState a, BlockState b) {
        String keyA = baseKey(a);
        String keyB = baseKey(b);
        return keyA != null && keyA.equals(keyB);
    }

    public static String normalizeBasePath(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        for (String suffix : SHAPE_SUFFIXES) {
            if (path.endsWith(suffix)) {
                String basePath = path.substring(0, path.length() - suffix.length());
                return basePath.isBlank() ? null : basePath;
            }
        }
        return path;
    }
}
