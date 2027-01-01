package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;

public class ConquestBlockResolver {

    public enum ShapeIntent {
        FLAT_SHAVE,
        PARTIAL_SHAVE,
        STEP_TRANSITION_LEFT,
        STEP_TRANSITION_RIGHT
    }

    public enum VariantForm {
        KEEP,
        SLAB,
        QUARTER,
        CORNER,
        STAIRS,
        HORIZONTAL_QUARTER_SLAB
    }

    public static final int DEFAULT_VERTICAL_LAYER = 3;
    public static final int DEFAULT_HORIZONTAL_QUARTER_SLAB_LAYER = 2;

    public static BlockState resolveFallback(BlockState original, EdgeProfile profile, Direction dominantFace) {
        Identifier id = Registries.BLOCK.getId(original.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }

        String basePath = normalizeBasePath(id.getPath());
        if (basePath == null) {
            return null;
        }

        EnumSet<Direction> horizontalFaces = profile.horizontalFaces();

        return switch (profile.classify()) {
            case FLAT_FACE -> profile.isExposed(dominantFace)
                    ? createVerticalSlab(original, basePath, dominantFace, null)
                    : null;
            case OUTER_CORNER_2 -> horizontalFaces.size() == 2 && areAdjacent(horizontalFaces)
                    ? createVerticalCorner(original, basePath, fallbackCornerFacing(horizontalFaces, dominantFace), null)
                    : null;
            case THROUGH_PIECE, CONVEX_CORNER, EXPOSED_MULTI, INTERIOR -> null;
        };
    }

    public static BlockState resolveIntent(BlockState original, ShapeIntent intent, Direction facing, int layerHint) {
        Identifier id = Registries.BLOCK.getId(original.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }

        String basePath = normalizeBasePath(id.getPath());
        if (basePath == null) {
            return null;
        }

        return switch (intent) {
            case FLAT_SHAVE -> resolveVariant(original, VariantForm.SLAB, facing, layerHint);
            case PARTIAL_SHAVE -> {
                BlockState quarter = resolveVariant(original, VariantForm.QUARTER, facing, layerHint);
                yield quarter != null ? quarter : resolveVariant(original, VariantForm.SLAB, facing, layerHint);
            }
            case STEP_TRANSITION_LEFT, STEP_TRANSITION_RIGHT -> {
                BlockState quarter = resolveVariant(original, VariantForm.QUARTER, facing, layerHint);
                yield quarter != null ? quarter : resolveVariant(original, VariantForm.SLAB, facing, layerHint);
            }
        };
    }

    public static BlockState resolveVariant(BlockState original, VariantForm form, Direction facing, Integer layerHint) {
        Identifier id = Registries.BLOCK.getId(original.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }

        String basePath = normalizeBasePath(id.getPath());
        if (basePath == null) {
            return null;
        }

        return switch (form) {
            case KEEP -> original;
            case SLAB -> createVerticalSlab(original, basePath, facing, layerHint);
            case QUARTER -> {
                BlockState quarter = createVerticalQuarter(original, basePath, facing, layerHint);
                yield quarter != null ? quarter : createVerticalSlab(original, basePath, facing, layerHint);
            }
            case CORNER -> {
                BlockState corner = createVerticalCorner(original, basePath, facing, layerHint);
                yield corner != null ? corner : createVerticalQuarter(original, basePath, facing, layerHint);
            }
            case STAIRS -> {
                BlockState stairs = createStairs(original, basePath, facing, false, false);
                yield stairs != null ? stairs : createVerticalSlab(original, basePath, facing, layerHint);
            }
            case HORIZONTAL_QUARTER_SLAB -> {
                BlockState quarterSlab = createHorizontalQuarterSlab(original, basePath, facing);
                yield quarterSlab != null ? quarterSlab : createVerticalSlab(original, basePath, facing, layerHint);
            }
        };
    }

    public static BlockState resolveStairs(BlockState original, Direction facing, boolean topHalf, boolean inner) {
        Identifier id = Registries.BLOCK.getId(original.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }
        String basePath = normalizeBasePath(id.getPath());
        if (basePath == null) {
            return null;
        }
        return createStairs(original, basePath, facing, topHalf, inner);
    }

    public static BlockState resolveHorizontalQuarterSlab(BlockState original, Direction facing) {
        Identifier id = Registries.BLOCK.getId(original.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }
        String basePath = normalizeBasePath(id.getPath());
        if (basePath == null) {
            return null;
        }
        return createHorizontalQuarterSlab(original, basePath, facing);
    }

    public static VariantForm detectVariantForm(BlockState state) {
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return VariantForm.KEEP;
        }
        String path = id.getPath();
        if (path.endsWith("_vertical_corner")) {
            return VariantForm.CORNER;
        }
        if (path.endsWith("_vertical_quarter")) {
            return VariantForm.QUARTER;
        }
        if (path.endsWith("_vertical_slab")) {
            return VariantForm.SLAB;
        }
        if (path.endsWith("_stairs")) {
            return VariantForm.STAIRS;
        }
        if (path.endsWith("_quarter_slab")) {
            return VariantForm.HORIZONTAL_QUARTER_SLAB;
        }
        return VariantForm.KEEP;
    }

    /**
     * True when the block is a full plaster/base cube of a Conquest family —
     * the base material that forms the wall body. Used by the synthesis pass
     * to locate surfaces that need trim.
     */
    public static boolean isBaseCube(BlockState state) {
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return false;
        }
        String path = id.getPath();
        for (String suffix : ConquestFamily.SHAPE_SUFFIXES) {
            if (path.endsWith(suffix)) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("rawtypes")
    public static Integer detectLayer(BlockState state) {
        Property property = findProperty(state, "layer");
        if (property == null) {
            return null;
        }
        Object value = state.get(property);
        return value instanceof Integer integer ? integer : null;
    }

    private static Direction fallbackCornerFacing(EnumSet<Direction> horizontalFaces, Direction dominantFace) {
        if (!horizontalFaces.contains(dominantFace)) {
            return dominantFace;
        }
        for (Direction direction : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            if (direction != dominantFace && horizontalFaces.contains(direction)) {
                return direction;
            }
        }
        return dominantFace;
    }

    private static String normalizeBasePath(String path) {
        return ConquestFamily.normalizeBasePath(path);
    }

    private static BlockState createVerticalCorner(BlockState original, String basePath, Direction exposedFace, Integer layerHint) {
        BlockState state = lookupBlockState(basePath + "_vertical_corner");
        if (state == null) {
            return null;
        }

        state = copyCompatibleProperties(original, state, layerHint);
        return setFacing(state, exposedFace);
    }

    private static BlockState createVerticalSlab(BlockState original, String basePath, Direction exposedFace, Integer layerHint) {
        BlockState state = lookupBlockState(basePath + "_vertical_slab");
        if (state == null) {
            return null;
        }

        state = copyCompatibleProperties(original, state, layerHint);
        return setFacing(state, exposedFace);
    }

    private static BlockState createVerticalQuarter(BlockState original, String basePath, Direction exposedFace, Integer layerHint) {
        BlockState state = lookupBlockState(basePath + "_vertical_quarter");
        if (state == null) {
            return null;
        }

        state = copyCompatibleProperties(original, state, layerHint);
        return setFacing(state, exposedFace);
    }

    private static BlockState createStairs(BlockState original, String basePath, Direction exposedFace, boolean topHalf, boolean inner) {
        BlockState state = lookupBlockState(basePath + "_stairs");
        if (state == null) {
            return null;
        }
        state = setStringProperty(state, "half", topHalf ? "top" : "bottom");
        state = setStringProperty(state, "shape", inner ? "inner_right" : "straight");
        state = setStringProperty(state, "waterlogged", "false");
        return setFacing(state, exposedFace);
    }

    private static BlockState createHorizontalQuarterSlab(BlockState original, String basePath, Direction exposedFace) {
        BlockState state = lookupBlockState(basePath + "_quarter_slab");
        if (state == null) {
            return null;
        }
        state = setLayerValue(state, DEFAULT_HORIZONTAL_QUARTER_SLAB_LAYER);
        state = setStringProperty(state, "type", "bottom");
        state = setStringProperty(state, "waterlogged", "false");
        return setFacing(state, exposedFace);
    }

    private static BlockState lookupBlockState(String path) {
        Optional<Block> block = Registries.BLOCK.getOrEmpty(new Identifier("conquest", path));
        if (block.isEmpty() || block.get() == Blocks.AIR) {
            return null;
        }
        return block.get().getDefaultState();
    }

    private static BlockState setFacing(BlockState state, Direction facing) {
        for (Property<?> property : state.getProperties()) {
            if (property instanceof DirectionProperty directionProperty && "facing".equals(property.getName())) {
                Direction horizontal = facing.getAxis().isHorizontal() ? facing : Direction.NORTH;
                return state.with(directionProperty, horizontal);
            }
        }
        return state;
    }

    private static boolean areAdjacent(EnumSet<Direction> faces) {
        if (faces.size() != 2) {
            return false;
        }
        Direction[] dirs = faces.toArray(Direction[]::new);
        return dirs[0].getAxis() != dirs[1].getAxis();
    }

    private static BlockState copyCompatibleProperties(BlockState original, BlockState target, Integer layerHint) {
        target = copyLayerWithHint(original, target, layerHint);
        target = setStringProperty(target, "extension_toggle", "false");
        target = setStringProperty(target, "waterlogged", "false");
        return target;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState copyLayerWithHint(BlockState original, BlockState target, Integer layerHint) {
        Property sourceProperty = findProperty(original, "layer");
        Property targetProperty = findProperty(target, "layer");
        if (targetProperty == null) {
            return target;
        }
        Integer resolvedHint = layerHint != null ? layerHint : DEFAULT_VERTICAL_LAYER;
        if (sourceProperty != null) {
            Comparable value = (Comparable) original.get(sourceProperty);
            if (value instanceof Integer intValue) {
                if (targetProperty.getValues().contains(intValue)) {
                    return target.with(targetProperty, intValue);
                }
            }
        }
        if (targetProperty.getValues().contains(resolvedHint)) {
            return target.with(targetProperty, resolvedHint);
        }
        if (targetProperty.getValues().contains(DEFAULT_VERTICAL_LAYER)) {
            return target.with(targetProperty, DEFAULT_VERTICAL_LAYER);
        }
        return target;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState setLayerValue(BlockState state, int layerValue) {
        Property property = findProperty(state, "layer");
        if (property == null || !property.getValues().contains(layerValue)) {
            return state;
        }
        return state.with(property, layerValue);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState setStringProperty(BlockState state, String propertyName, String stringValue) {
        Property property = findProperty(state, propertyName);
        if (property == null) {
            return state;
        }
        for (Object allowed : property.getValues()) {
            if (allowed != null && allowed.toString().equals(stringValue)) {
                return state.with(property, (Comparable) allowed);
            }
        }
        return state;
    }

    private static Property<?> findProperty(BlockState state, String propertyName) {
        for (Property<?> property : state.getProperties()) {
            if (propertyName.equals(property.getName())) {
                return property;
            }
        }
        return null;
    }
}
