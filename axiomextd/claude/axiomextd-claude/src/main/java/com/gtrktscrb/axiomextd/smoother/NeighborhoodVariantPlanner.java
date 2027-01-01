package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chooses smoothing variants by looking at each candidate block in context of
 * its wall-plane neighbors instead of blindly mapping span intents to one fixed
 * Conquest piece. The goal is to make adjacent blocks "communicate" so they
 * form a coherent wrapped surface instead of isolated ribs or mismatched depth
 * tiers.
 */
public final class NeighborhoodVariantPlanner {

    private static final int REFINE_PASSES = 2;

    private NeighborhoodVariantPlanner() {
    }

    public static Plan plan(
            Map<BlockPos, BlockState> volume,
            Collection<WallSurfaceAnalyzer.ShapePlacement> placements,
            Direction dominantFace,
            Float preferredYaw
    ) {
        if (dominantFace == null || placements.isEmpty()) {
            return Plan.empty();
        }

        Map<BlockPos, CandidateSeed> seeds = new HashMap<>();
        for (WallSurfaceAnalyzer.ShapePlacement placement : placements) {
            seeds.put(placement.sourcePos(), new CandidateSeed(placement.choice()));
        }

        Set<BlockPos> candidatePositions = new HashSet<>(seeds.keySet());
        Map<BlockPos, EdgeProfile> profiles = new EdgeDetector(volume).detect();
        double rotationOffset = rotationOffsetDegrees(preferredYaw);

        Map<BlockPos, Decision> decisions = new HashMap<>();
        for (BlockPos pos : candidatePositions) {
            decisions.put(pos, chooseBestDecision(pos, volume, profiles, seeds, candidatePositions, dominantFace, rotationOffset, decisions));
        }

        for (int pass = 0; pass < REFINE_PASSES; pass++) {
            Map<BlockPos, Decision> refined = new HashMap<>();
            for (BlockPos pos : candidatePositions) {
                refined.put(pos, chooseBestDecision(pos, volume, profiles, seeds, candidatePositions, dominantFace, rotationOffset, decisions));
            }
            decisions = refined;
        }

        Map<BlockPos, Decision> stabilized = smoothLayerBands(decisions, candidatePositions, dominantFace);

        Map<BlockPos, BlockState> replacements = new HashMap<>();
        Map<String, Integer> formCounts = new HashMap<>();
        Map<Integer, Integer> layerCounts = new HashMap<>();
        int candidateCount = 0;

        for (Map.Entry<BlockPos, CandidateSeed> entry : seeds.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState original = volume.get(pos);
            if (original == null) {
                continue;
            }
            candidateCount++;

            Decision decision = stabilized.get(pos);
            if (decision == null || decision.form() == ConquestBlockResolver.VariantForm.KEEP) {
                continue;
            }

            BlockState resolved = ConquestBlockResolver.resolveVariant(original, decision.form(), decision.facing(), decision.layer());
            if (resolved == null || resolved.equals(original)) {
                continue;
            }

            replacements.put(pos, resolved);
            formCounts.merge(decision.form().name().toLowerCase(), 1, Integer::sum);
            layerCounts.merge(decision.layer(), 1, Integer::sum);
        }

        return new Plan(replacements, candidateCount, formCounts, layerCounts, rotationOffset);
    }

    private static Decision chooseBestDecision(
            BlockPos pos,
            Map<BlockPos, BlockState> volume,
            Map<BlockPos, EdgeProfile> profiles,
            Map<BlockPos, CandidateSeed> seeds,
            Set<BlockPos> candidatePositions,
            Direction dominantFace,
            double rotationOffset,
            Map<BlockPos, Decision> neighborDecisions
    ) {
        CandidateSeed seed = seeds.get(pos);
        BlockState original = volume.get(pos);
        if (seed == null || original == null) {
            return Decision.keep(dominantFace, 1, Integer.MIN_VALUE);
        }

        EdgeProfile profile = profiles.get(pos);
        int preferredLayer = adjustedPreferredLayer(seed.choice().layerHint(), seed.choice().intent(), rotationOffset);
        List<Decision> candidates = new ArrayList<>();

        Integer currentLayer = ConquestBlockResolver.detectLayer(original);
        ConquestBlockResolver.VariantForm currentForm = ConquestBlockResolver.detectVariantForm(original);
        candidates.add(new Decision(
                currentForm,
                dominantFace,
                currentLayer != null ? currentLayer : preferredLayer,
                scoreCandidate(
                        currentForm,
                        currentLayer != null ? currentLayer : preferredLayer,
                        pos,
                        original,
                        profile,
                        seed,
                        candidatePositions,
                        dominantFace,
                        rotationOffset,
                        neighborDecisions
                )
        ));

        for (int layer : candidateLayers(preferredLayer)) {
            candidates.add(new Decision(
                    ConquestBlockResolver.VariantForm.SLAB,
                    dominantFace,
                    layer,
                    scoreCandidate(
                            ConquestBlockResolver.VariantForm.SLAB,
                            layer,
                            pos,
                            original,
                            profile,
                            seed,
                            candidatePositions,
                            dominantFace,
                            rotationOffset,
                            neighborDecisions
                    )
            ));
            candidates.add(new Decision(
                    ConquestBlockResolver.VariantForm.QUARTER,
                    dominantFace,
                    layer,
                    scoreCandidate(
                            ConquestBlockResolver.VariantForm.QUARTER,
                            layer,
                            pos,
                            original,
                            profile,
                            seed,
                            candidatePositions,
                            dominantFace,
                            rotationOffset,
                            neighborDecisions
                    )
            ));
            candidates.add(new Decision(
                    ConquestBlockResolver.VariantForm.STAIRS,
                    dominantFace,
                    layer,
                    scoreCandidate(
                            ConquestBlockResolver.VariantForm.STAIRS,
                            layer,
                            pos,
                            original,
                            profile,
                            seed,
                            candidatePositions,
                            dominantFace,
                            rotationOffset,
                            neighborDecisions
                    )
            ));
            if (isCornerEligible(profile, pos, candidatePositions, dominantFace)) {
                Direction cornerFacing = determineCornerFacing(profile, dominantFace);
                candidates.add(new Decision(
                        ConquestBlockResolver.VariantForm.CORNER,
                        cornerFacing,
                        layer,
                        scoreCandidate(
                                ConquestBlockResolver.VariantForm.CORNER,
                                layer,
                                pos,
                                original,
                                profile,
                                seed,
                                candidatePositions,
                                dominantFace,
                                rotationOffset,
                                neighborDecisions
                        )
                ));
            }
        }

        return Collections.max(candidates, java.util.Comparator.comparingInt(Decision::score));
    }

    private static int scoreCandidate(
            ConquestBlockResolver.VariantForm form,
            int layer,
            BlockPos pos,
            BlockState original,
            EdgeProfile profile,
            CandidateSeed seed,
            Set<BlockPos> candidatePositions,
            Direction dominantFace,
            double rotationOffset,
            Map<BlockPos, Decision> neighborDecisions
    ) {
        int score = 0;
        WallSurfaceAnalyzer.ShapeChoice choice = seed.choice();
        // Base intent weights tuned to match the hand-built 0/5/10° palette
        // distribution: slab ~55-70% depending on angle, quarter ~17-21%,
        // stairs ~4-26%. Stairs are expected to be RETAINED from input
        // (roof-trim/corners) rather than newly synthesized, so their
        // scores sit below slab/quarter across all intents — the KEEP
        // branch handles "stairs that were already stairs" via the
        // currentForm bonus further down.
        switch (choice.intent()) {
            case FLAT_SHAVE -> {
                score += switch (form) {
                    case KEEP -> rotationOffset < 8 ? 4 : -12;
                    case SLAB -> 42;
                    case QUARTER -> 10;
                    case STAIRS -> -12;
                    case CORNER -> -22;
                    case HORIZONTAL_QUARTER_SLAB -> -18;
                };
            }
            case PARTIAL_SHAVE -> {
                score += switch (form) {
                    case KEEP -> rotationOffset < 8 ? 2 : -10;
                    case SLAB -> 40;
                    case QUARTER -> 14;
                    case STAIRS -> -8;
                    case CORNER -> -16;
                    case HORIZONTAL_QUARTER_SLAB -> -14;
                };
            }
            case STEP_TRANSITION_LEFT, STEP_TRANSITION_RIGHT -> {
                // Slab dominates steps even at 10° (52% of that segment).
                // Quarter is the secondary. Stairs only win when they're
                // already stairs in the input (currentForm bonus handles it).
                score += switch (form) {
                    case KEEP -> -6;
                    case SLAB -> 30;
                    case QUARTER -> 24;
                    case STAIRS -> 10;
                    case CORNER -> 8;
                    case HORIZONTAL_QUARTER_SLAB -> -10;
                };
            }
        }

        boolean flatFace = profile == null || profile.classify() == EdgeProfile.EdgeType.FLAT_FACE;
        boolean outerCorner = profile != null
                && profile.classify() == EdgeProfile.EdgeType.OUTER_CORNER_2
                && profile.horizontalFaces().contains(dominantFace);
        if (flatFace) {
            if (form == ConquestBlockResolver.VariantForm.SLAB) score += 12;
            if (form == ConquestBlockResolver.VariantForm.QUARTER) score += 1;
            if (form == ConquestBlockResolver.VariantForm.STAIRS) score -= 6;
            if (form == ConquestBlockResolver.VariantForm.CORNER) score -= 20;
        }
        if (outerCorner) {
            if (form == ConquestBlockResolver.VariantForm.CORNER) score += 14;
            if (form == ConquestBlockResolver.VariantForm.QUARTER) score += 6;
            if (form == ConquestBlockResolver.VariantForm.STAIRS) score += 4;
            if (form == ConquestBlockResolver.VariantForm.SLAB) score -= 6;
        }

        if (rotationOffset >= 8) {
            if (form == ConquestBlockResolver.VariantForm.KEEP) score -= 6;
            if (form == ConquestBlockResolver.VariantForm.SLAB) score += 2;
        }

        int preferredLayer = choice.layerHint();
        score -= Math.abs(layer - preferredLayer) * 6;

        ConquestBlockResolver.VariantForm currentForm = ConquestBlockResolver.detectVariantForm(original);
        Integer currentLayer = ConquestBlockResolver.detectLayer(original);
        if (currentForm == form) {
            score += 6;
            if (currentLayer != null) {
                score += Math.max(0, 4 - Math.abs(currentLayer - layer) * 2);
            }
        }

        Direction negativeTangent = negativeTangent(dominantFace);
        Direction positiveTangent = positiveTangent(dominantFace);
        int horizontalCandidateNeighbors = 0;
        if (candidatePositions.contains(pos.offset(negativeTangent))) horizontalCandidateNeighbors++;
        if (candidatePositions.contains(pos.offset(positiveTangent))) horizontalCandidateNeighbors++;
        int verticalCandidateNeighbors = 0;
        if (candidatePositions.contains(pos.up())) verticalCandidateNeighbors++;
        if (candidatePositions.contains(pos.down())) verticalCandidateNeighbors++;

        if (horizontalCandidateNeighbors == 2) {
            if (form == ConquestBlockResolver.VariantForm.SLAB) score += 10;
            if (form == ConquestBlockResolver.VariantForm.QUARTER) score += 3;
            if (form == ConquestBlockResolver.VariantForm.CORNER) score -= 8;
        } else if (horizontalCandidateNeighbors == 1) {
            if (form == ConquestBlockResolver.VariantForm.QUARTER) score += 6;
            if (form == ConquestBlockResolver.VariantForm.SLAB) score += 2;
        }

        if (verticalCandidateNeighbors >= 1) {
            if (form == ConquestBlockResolver.VariantForm.SLAB) score += 4;
            if (form == ConquestBlockResolver.VariantForm.QUARTER) score += 4;
        } else {
            if (form == ConquestBlockResolver.VariantForm.CORNER) score -= 16;
            if (form == ConquestBlockResolver.VariantForm.QUARTER) score -= 4;
        }

        if (neighborDecisions != null && !neighborDecisions.isEmpty()) {
            List<Decision> neighbors = decisionNeighbors(pos, neighborDecisions, dominantFace);
            long sameFormCount = neighbors.stream().filter(decision -> decision.form() == form).count();
            if (sameFormCount >= 2) {
                score += 8;
            } else if (sameFormCount == 0 && form == ConquestBlockResolver.VariantForm.CORNER) {
                score -= 12;
            }

            for (Decision neighbor : neighbors) {
                if (neighbor.form() == form) {
                    score += 3;
                    score -= Math.abs(neighbor.layer() - layer) * 4;
                } else if (neighbor.form() != ConquestBlockResolver.VariantForm.KEEP && form == ConquestBlockResolver.VariantForm.KEEP) {
                    score -= 8;
                }
            }

            if (form == ConquestBlockResolver.VariantForm.QUARTER && sameFormCount == 0 && horizontalCandidateNeighbors == 2) {
                score -= 4;
            }
        }

        return score;
    }

    private static Map<BlockPos, Decision> smoothLayerBands(
            Map<BlockPos, Decision> decisions,
            Set<BlockPos> candidatePositions,
            Direction dominantFace
    ) {
        Map<BlockPos, Decision> result = new HashMap<>(decisions);
        for (Map.Entry<BlockPos, Decision> entry : decisions.entrySet()) {
            BlockPos pos = entry.getKey();
            Decision decision = entry.getValue();
            if (decision.form() == ConquestBlockResolver.VariantForm.KEEP) {
                continue;
            }

            List<Integer> sameFormNeighborLayers = new ArrayList<>();
            for (Decision neighbor : decisionNeighbors(pos, decisions, dominantFace)) {
                if (neighbor.form() == decision.form()) {
                    sameFormNeighborLayers.add(neighbor.layer());
                }
            }
            if (sameFormNeighborLayers.size() < 2) {
                continue;
            }

            Collections.sort(sameFormNeighborLayers);
            int median = sameFormNeighborLayers.get(sameFormNeighborLayers.size() / 2);
            if (Math.abs(median - decision.layer()) <= 1) {
                result.put(pos, new Decision(decision.form(), decision.facing(), median, decision.score()));
            }
        }
        return result;
    }

    private static List<Decision> decisionNeighbors(BlockPos pos, Map<BlockPos, Decision> decisions, Direction dominantFace) {
        List<Decision> neighbors = new ArrayList<>(4);
        addNeighborDecision(neighbors, decisions.get(pos.up()));
        addNeighborDecision(neighbors, decisions.get(pos.down()));
        addNeighborDecision(neighbors, decisions.get(pos.offset(negativeTangent(dominantFace))));
        addNeighborDecision(neighbors, decisions.get(pos.offset(positiveTangent(dominantFace))));
        return neighbors;
    }

    private static void addNeighborDecision(List<Decision> neighbors, Decision decision) {
        if (decision != null) {
            neighbors.add(decision);
        }
    }

    private static int adjustedPreferredLayer(int baseLayer, ConquestBlockResolver.ShapeIntent intent, double rotationOffset) {
        // The hand-built blueprint is emphatic: every vertical_slab and
        // vertical_quarter across 0°/5°/10° uses layer=3. Earlier versions
        // bumped the layer up at higher rotation under the assumption that a
        // steeper tilt wanted a thicker half-block — that assumption was wrong.
        // Always prefer the base layer (which WallSurfaceAnalyzer defaults to
        // DEFAULT_VERTICAL_LAYER = 3).
        return clampLayer(baseLayer);
    }

    private static int[] candidateLayers(int preferredLayer) {
        int low = clampLayer(preferredLayer - 1);
        int mid = clampLayer(preferredLayer);
        int high = clampLayer(preferredLayer + 1);
        if (low == mid && mid == high) {
            return new int[]{mid};
        }
        if (low == mid) {
            return new int[]{mid, high};
        }
        if (mid == high) {
            return new int[]{low, mid};
        }
        return new int[]{low, mid, high};
    }

    private static int clampLayer(int layer) {
        return Math.max(1, Math.min(4, layer));
    }

    private static boolean isCornerEligible(EdgeProfile profile, BlockPos pos, Set<BlockPos> candidatePositions, Direction dominantFace) {
        if (profile == null) {
            return false;
        }
        if (profile.classify() != EdgeProfile.EdgeType.OUTER_CORNER_2) {
            return false;
        }
        if (!profile.horizontalFaces().contains(dominantFace)) {
            return false;
        }
        int tangentNeighborCount = 0;
        if (candidatePositions.contains(pos.offset(negativeTangent(dominantFace)))) tangentNeighborCount++;
        if (candidatePositions.contains(pos.offset(positiveTangent(dominantFace)))) tangentNeighborCount++;
        return tangentNeighborCount <= 1;
    }

    private static Direction determineCornerFacing(EdgeProfile profile, Direction dominantFace) {
        if (profile == null) {
            return dominantFace;
        }
        if (!profile.horizontalFaces().contains(dominantFace)) {
            return dominantFace;
        }
        for (Direction direction : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            if (direction != dominantFace && profile.horizontalFaces().contains(direction)) {
                return direction;
            }
        }
        return dominantFace;
    }

    private static Direction negativeTangent(Direction dominantFace) {
        return switch (dominantFace) {
            case NORTH, SOUTH -> Direction.WEST;
            case EAST, WEST -> Direction.NORTH;
            default -> Direction.NORTH;
        };
    }

    private static Direction positiveTangent(Direction dominantFace) {
        return switch (dominantFace) {
            case NORTH, SOUTH -> Direction.EAST;
            case EAST, WEST -> Direction.SOUTH;
            default -> Direction.SOUTH;
        };
    }

    private static double rotationOffsetDegrees(Float preferredYaw) {
        if (preferredYaw == null) {
            return 0;
        }
        double yaw = preferredYaw;
        double best = 360;
        for (int axis = 0; axis < 360; axis += 90) {
            double diff = Math.abs(yaw - axis);
            best = Math.min(best, Math.min(diff, 360 - diff));
        }
        return best;
    }

    private record CandidateSeed(WallSurfaceAnalyzer.ShapeChoice choice) {
    }

    public record Decision(ConquestBlockResolver.VariantForm form, Direction facing, int layer, int score) {
        private static Decision keep(Direction facing, int layer, int score) {
            return new Decision(ConquestBlockResolver.VariantForm.KEEP, facing, layer, score);
        }
    }

    public record Plan(
            Map<BlockPos, BlockState> replacements,
            int candidateCount,
            Map<String, Integer> formCounts,
            Map<Integer, Integer> layerCounts,
            double rotationOffset
    ) {
        private static Plan empty() {
            return new Plan(Map.of(), 0, Map.of(), Map.of(), 0);
        }

        public int replacementCount() {
            return replacements.size();
        }
    }
}
