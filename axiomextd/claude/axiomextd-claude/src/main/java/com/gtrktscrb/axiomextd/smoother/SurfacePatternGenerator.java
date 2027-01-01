package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Generates Conquest trim pieces at air positions adjacent to the rotated
 * plaster surface. This is the synthesis pass that complements the
 * neighborhood retype pass.
 *
 * <p>Motivation: when the user copies a 0° wall with its trim and rotates
 * it, the rotated input has plaster cubes at the new angle but very few
 * trim pieces (the 0° wall mostly has plain plaster body with roof-edge
 * slabs). The hand-built 5°/10° references decode to roughly 9× more trim
 * than the 0° source — which means the smoother must <i>create</i> new
 * trim at positions the input left empty, not just retype what's there.</p>
 *
 * <p>The rotated plaster geometry (after Axiom applies the rotation matrix)
 * forms a stepped surface along the tangent axis: flat columns punctuated
 * by Z-step events as the rotation brings the far end of the wall forward
 * or backward. The hand-built pattern places:
 * <ul>
 *   <li><b>vertical_slab</b> flush against flat plaster columns as face
 *       cladding (the dominant piece at ~66% of trim).</li>
 *   <li><b>vertical_quarter</b> at "half-shift" columns where the rotated
 *       face lies between two integer Z positions.</li>
 *   <li><b>stairs</b> at step transitions (heavier at 10°+ rotation).</li>
 *   <li><b>quarter_slab</b> (horizontal, layer=2) at the foundation row.</li>
 * </ul>
 * This generator reproduces that placement rule by walking plaster columns
 * and emitting one trim piece per exposed face cell.</p>
 */
public final class SurfacePatternGenerator {

    private SurfacePatternGenerator() {
    }

    public static Result generate(
            Map<BlockPos, BlockState> volume,
            Direction dominantFace,
            double rotationOffset,
            Set<BlockPos> skipPositions
    ) {
        Map<BlockPos, BlockState> placements = new HashMap<>();
        if (dominantFace == null || !dominantFace.getAxis().isHorizontal()) {
            return new Result(placements, 0, 0, 0, 0, 0);
        }
        // Skip synthesis for axis-aligned pastes — at 0° (or 90°/180°/270°)
        // Axiom's default paste already places trim correctly; smoothing
        // would just add stray cladding to a correct copy.
        if (rotationOffset < 2) {
            return new Result(placements, 0, 0, 0, 0, 0);
        }

        // Group plaster cubes by (Y, tangent) and record the outermost
        // depth at that row. "Tangent" is the axis perpendicular to
        // dominantFace (X for N/S, Z for E/W). "Depth" is the axis parallel
        // to dominantFace itself.
        Map<YTangent, Integer> outermostDepth = new HashMap<>();
        Map<YTangent, BlockState> templateByRow = new HashMap<>();
        Map<YTangent, BlockPos> plasterAtRow = new HashMap<>();

        for (Map.Entry<BlockPos, BlockState> entry : volume.entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isOf(Blocks.AIR)) continue;
            if (!ConquestBlockResolver.isBaseCube(state)) continue;

            BlockPos pos = entry.getKey();
            YTangent key = rowKey(pos, dominantFace);
            int depth = depthFor(pos, dominantFace);
            Integer prev = outermostDepth.get(key);
            if (prev == null || isMoreOutward(depth, prev, dominantFace)) {
                outermostDepth.put(key, depth);
                templateByRow.put(key, state);
                plasterAtRow.put(key, pos);
            }
        }

        // For each plaster row, walk its Y-slice and examine tangent
        // neighbors to detect step transitions vs flat columns. Emit trim
        // at the adjacent face cell.
        Map<Integer, TreeMap<Integer, Integer>> depthByYBand = new HashMap<>();
        for (Map.Entry<YTangent, Integer> entry : outermostDepth.entrySet()) {
            YTangent key = entry.getKey();
            depthByYBand.computeIfAbsent(key.y(), k -> new TreeMap<>()).put(key.tangent(), entry.getValue());
        }

        int flatCladding = 0;
        int stepTransitions = 0;
        int topCaps = 0;
        int foundation = 0;

        for (Map.Entry<Integer, TreeMap<Integer, Integer>> sliceEntry : depthByYBand.entrySet()) {
            int y = sliceEntry.getKey();
            TreeMap<Integer, Integer> slice = sliceEntry.getValue();
            boolean isBottomRow = !depthByYBand.containsKey(y - 1);
            boolean isTopRow = !depthByYBand.containsKey(y + 1);

            for (Map.Entry<Integer, Integer> rowEntry : slice.entrySet()) {
                int tangent = rowEntry.getKey();
                int depth = rowEntry.getValue();
                YTangent key = new YTangent(y, tangent);
                BlockState template = templateByRow.get(key);
                BlockPos plasterPos = plasterAtRow.get(key);
                if (template == null || plasterPos == null) continue;

                BlockPos facePos = plasterPos.offset(dominantFace);
                if (skipPositions != null && skipPositions.contains(facePos)) continue;
                BlockState existingFace = volume.get(facePos);
                if (existingFace != null && !existingFace.isOf(Blocks.AIR)) continue;

                Integer leftDepth = slice.get(tangent - 1);
                Integer rightDepth = slice.get(tangent + 1);
                boolean stepLeft = leftDepth != null && !leftDepth.equals(depth);
                boolean stepRight = rightDepth != null && !rightDepth.equals(depth);

                BlockState generated;
                if (stepLeft || stepRight) {
                    // Step transition — ALWAYS emit quarter. Stairs are
                    // face-cladding only at specific top-row/corner positions
                    // in the hand-built reference; emitting them at every
                    // tangent step produces a wall riddled with stair-holes
                    // (the 15° bug). Let stairs come from retyping input
                    // pieces where appropriate, not from synthesis.
                    generated = ConquestBlockResolver.resolveVariant(
                            template,
                            ConquestBlockResolver.VariantForm.QUARTER,
                            dominantFace,
                            ConquestBlockResolver.DEFAULT_VERTICAL_LAYER
                    );
                    if (generated != null) stepTransitions++;
                } else {
                    // Flat face column — place vertical_slab cladding.
                    generated = ConquestBlockResolver.resolveVariant(
                            template,
                            ConquestBlockResolver.VariantForm.SLAB,
                            dominantFace,
                            ConquestBlockResolver.DEFAULT_VERTICAL_LAYER
                    );
                    if (generated != null) flatCladding++;
                }

                if (generated != null && !generated.equals(existingFace)) {
                    placements.put(facePos, generated);
                }

                // Roof cap — the top row of plaster gets a slab on top
                // (matches the 0° wall's 200-slab roof trim).
                if (isTopRow) {
                    BlockPos abovePos = plasterPos.up();
                    if (volume.get(abovePos) == null || volume.get(abovePos).isOf(Blocks.AIR)) {
                        if (skipPositions == null || !skipPositions.contains(abovePos)) {
                            BlockState cap = ConquestBlockResolver.resolveVariant(
                                    template,
                                    ConquestBlockResolver.VariantForm.SLAB,
                                    dominantFace,
                                    ConquestBlockResolver.DEFAULT_VERTICAL_LAYER
                            );
                            if (cap != null && !placements.containsKey(abovePos)) {
                                placements.put(abovePos, cap);
                                topCaps++;
                            }
                        }
                    }
                }

                // Foundation — bottom plaster row at a step gets a
                // horizontal quarter_slab on the face to ramp the base.
                if (isBottomRow && (stepLeft || stepRight)) {
                    BlockState foundationPiece = ConquestBlockResolver.resolveHorizontalQuarterSlab(template, dominantFace);
                    if (foundationPiece != null) {
                        BlockPos foundPos = plasterPos.offset(dominantFace);
                        if (!placements.containsKey(foundPos)) {
                            placements.put(foundPos, foundationPiece);
                            foundation++;
                        }
                    }
                }
            }
        }

        return new Result(placements, flatCladding, stepTransitions, topCaps, foundation, outermostDepth.size());
    }

    private static YTangent rowKey(BlockPos pos, Direction face) {
        return switch (face) {
            case NORTH, SOUTH -> new YTangent(pos.getY(), pos.getX());
            case EAST, WEST -> new YTangent(pos.getY(), pos.getZ());
            default -> throw new IllegalStateException("Unexpected dominant face: " + face);
        };
    }

    private static int depthFor(BlockPos pos, Direction face) {
        return switch (face) {
            case NORTH, SOUTH -> pos.getZ();
            case EAST, WEST -> pos.getX();
            default -> throw new IllegalStateException("Unexpected dominant face: " + face);
        };
    }

    private static boolean isMoreOutward(int candidate, int reference, Direction face) {
        return switch (face) {
            case NORTH, WEST -> candidate < reference;
            case SOUTH, EAST -> candidate > reference;
            default -> false;
        };
    }

    private record YTangent(int y, int tangent) {
    }

    public record Result(
            Map<BlockPos, BlockState> placements,
            int flatCladding,
            int stepTransitions,
            int topCaps,
            int foundation,
            int plasterRowsConsidered
    ) {
        public int totalPlaced() {
            return placements.size();
        }

        public String summary() {
            return "flatCladding=" + flatCladding
                    + ",stepTransitions=" + stepTransitions
                    + ",topCaps=" + topCaps
                    + ",foundation=" + foundation
                    + ",plasterRows=" + plasterRowsConsidered
                    + ",totalPlaced=" + totalPlaced();
        }
    }
}
