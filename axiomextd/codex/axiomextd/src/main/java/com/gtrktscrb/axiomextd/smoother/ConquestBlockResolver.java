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
        HORIZONTAL_SLAB,
        QUARTER_SLAB,
        CORNER_SLAB
    }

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
        return resolveMotifVariant(original, original, form, facing, layerHint, null);
    }

    public static BlockState resolveMotifVariant(
            BlockState familyReference,
            BlockState propertySource,
            VariantForm form,
            Direction facing,
            Integer layerHint,
            Boolean topHalf
    ) {
        Identifier id = Registries.BLOCK.getId(familyReference.getBlock());
        if (id == null || !"conquest".equals(id.getNamespace())) {
            return null;
        }

        String basePath = normalizeBasePath(id.getPath());
        if (basePath == null) {
            return null;
        }

        return switch (form) {
            case KEEP -> propertySource;
            case SLAB -> createVerticalSlab(propertySource, basePath, facing, layerHint);
            case QUARTER -> {
                BlockState quarter = createVerticalQuarter(propertySource, basePath, facing, layerHint);
                yield quarter != null ? quarter : createVerticalSlab(propertySource, basePath, facing, layerHint);
            }
            case CORNER -> {
                BlockState corner = createVerticalCorner(propertySource, basePath, facing, layerHint);
                yield corner != null ? corner : createVerticalQuarter(propertySource, basePath, facing, layerHint);
            }
            case HORIZONTAL_SLAB -> createHorizontalSlab(propertySource, basePath, layerHint, topHalf);
            case QUARTER_SLAB -> {
                BlockState quarterSlab = createQuarterSlab(propertySource, basePath, facing, layerHint, topHalf);
                yield quarterSlab != null ? quarterSlab : createHorizontalSlab(propertySource, basePath, layerHint, topHalf);
            }
            case CORNER_SLAB -> {
                BlockState cornerSlab = createCornerSlab(propertySource, basePath, facing, topHalf);
                yield cornerSlab != null ? cornerSlab : createQuarterSlab(propertySource, basePath, facing, layerHint, topHalf);
            }
        };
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
        if (path.endsWith("_corner_slab")) {
            return VariantForm.CORNER_SLAB;
        }
        if (path.endsWith("_quarter_slab")) {
            return VariantForm.QUARTER_SLAB;
        }
        if (path.endsWith("_vertical_quarter")) {
            return VariantForm.QUARTER;
        }
        if (path.endsWith("_vertical_slab")) {
            return VariantForm.SLAB;
        }
        if (path.endsWith("_slab")) {
            return VariantForm.HORIZONTAL_SLAB;
        }
        return VariantForm.KEEP;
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

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static BlockState withLayer(BlockState state, int layer) {
        Property property = findProperty(state, "layer");
        if (property == null || !property.getValues().contains(layer)) {
            return state;
        }
        return state.with(property, (Comparable) layer);
    }

    @SuppressWarnings("rawtypes")
    public static Direction detectFacing(BlockState state, Direction fallback) {
        Property property = findProperty(state, "facing");
        if (property == null) {
            return fallback;
        }
        Object value = state.get(property);
        return value instanceof Direction direction ? direction : fallback;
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

    private static BlockState createHorizontalSlab(BlockState original, String basePath, Integer layerHint, Boolean topHalf) {
        BlockState state = lookupBlockState(basePath + "_slab");
        if (state == null) {
            return null;
        }

        state = copyCompatibleProperties(original, state, layerHint);
        return setTopBottomType(state, resolveTopHalf(original, topHalf));
    }

    private static BlockState createQuarterSlab(BlockState original, String basePath, Direction facing, Integer layerHint, Boolean topHalf) {
        BlockState state = lookupBlockState(basePath + "_quarter_slab");
        if (state == null) {
            return null;
        }

        state = copyCompatibleProperties(original, state, quarterSlabLayerHint(layerHint));
        state = setFacing(state, facing);
        return setTopBottomType(state, resolveTopHalf(original, topHalf));
    }

    private static BlockState createCornerSlab(BlockState original, String basePath, Direction facing, Boolean topHalf) {
        BlockState state = lookupBlockState(basePath + "_vertical_corner_slab");
        if (state == null) {
            state = lookupBlockState(basePath + "_corner_slab");
        }
        if (state == null) {
            return null;
        }

        state = copyCompatibleProperties(original, state, null);
        state = setFacing(state, facing);
        return setTopBottomType(state, resolveTopHalf(original, topHalf));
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
        target = copyPropertyIfCompatible(original, target, "layers");
        target = copyPropertyIfCompatible(original, target, "type");
        target = setBooleanPropertyIfPresent(target, "extension_toggle", false);
        return target;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState copyLayerWithHint(BlockState original, BlockState target, Integer layerHint) {
        Property sourceProperty = findProperty(original, "layer");
        Property targetProperty = findProperty(target, "layer");
        if (targetProperty == null) {
            return target;
        }
        if (layerHint != null && targetProperty.getValues().contains(layerHint)) {
            return target.with(targetProperty, layerHint);
        }
        if (sourceProperty != null) {
            Comparable value = (Comparable) original.get(sourceProperty);
            if (value != null && targetProperty.getValues().contains(value)) {
                return target.with(targetProperty, value);
            }
        }
        return target;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState copyPropertyIfCompatible(BlockState original, BlockState target, String propertyName) {
        Property sourceProperty = findProperty(original, propertyName);
        Property targetProperty = findProperty(target, propertyName);
        if (sourceProperty == null || targetProperty == null) {
            return target;
        }
        Comparable value = (Comparable) original.get(sourceProperty);
        if (value == null || !targetProperty.getValues().contains(value)) {
            return target;
        }
        return target.with(targetProperty, value);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState setBooleanPropertyIfPresent(BlockState target, String propertyName, boolean propertyValue) {
        Property targetProperty = findProperty(target, propertyName);
        Boolean value = propertyValue;
        if (targetProperty == null || !targetProperty.getValues().contains(value)) {
            return target;
        }
        return target.with(targetProperty, (Comparable) value);
    }

    private static Property<?> findProperty(BlockState state, String propertyName) {
        for (Property<?> property : state.getProperties()) {
            if (propertyName.equals(property.getName())) {
                return property;
            }
        }
        return null;
    }

    private static int quarterSlabLayerHint(Integer layerHint) {
        if (layerHint == null) {
            return 2;
        }
        if (layerHint <= 2) {
            return 1;
        }
        if (layerHint == 3) {
            return 2;
        }
        return 3;
    }

    private static boolean resolveTopHalf(BlockState original, Boolean topHalfOverride) {
        if (topHalfOverride != null) {
            return topHalfOverride;
        }
        return detectTopHalf(original);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState setTopBottomType(BlockState state, boolean topHalf) {
        Property typeProperty = findProperty(state, "type");
        if (typeProperty == null) {
            return state;
        }
        String desired = topHalf ? "top" : "bottom";
        for (Object value : typeProperty.getValues()) {
            if (desired.equals(String.valueOf(value))) {
                return state.with(typeProperty, (Comparable) value);
            }
        }
        return state;
    }

    @SuppressWarnings("rawtypes")
    public static boolean detectTopHalf(BlockState state) {
        if (state == null) {
            return false;
        }
        Property halfProperty = findProperty(state, "half");
        if (halfProperty != null) {
            Object value = state.get(halfProperty);
            if (value != null) {
                return "top".equals(String.valueOf(value));
            }
        }
        Property typeProperty = findProperty(state, "type");
        if (typeProperty != null) {
            Object value = state.get(typeProperty);
            if (value != null) {
                return "top".equals(String.valueOf(value));
            }
        }
        return false;
    }
}
