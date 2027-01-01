package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Chooses smoothing patches from local motifs rather than single-cell
 * substitutions.
 *
 * <p>The core change is that a source shell block can now decide to patch the
 * inward target block instead of shaving itself in place. That lets Smart Paste
 * produce the "full block + half slab/quarter slab" translations seen in the
 * hand-built references, instead of carving a partial block out of the visible
 * shell and leaving a hollow behind it.</p>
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
            BlockPos sourcePos = placement.sourcePos();
            BlockPos targetPos = placement.targetPos();
            int depthShift = depthShiftAlongFace(sourcePos, targetPos, dominantFace);
            seeds.put(sourcePos, new CandidateSeed(sourcePos, targetPos, placement.choice(), depthShift));
        }

        Map<BlockPos, EdgeProfile> profiles = new EdgeDetector(volume).detect();
        double yawOffset = yawOffsetDegrees(preferredYaw);
        double geometryOffset = geometryOffsetDegrees(seeds.values(), dominantFace);
        double averageDepthShift = seeds.values().stream().mapToInt(CandidateSeed::depthShift).average().orElse(0);
        double rotationOffset = effectiveRotationOffset(geometryOffset, yawOffset, averageDepthShift);
        SeverityBand severityBand = SeverityBand.from(rotationOffset, averageDepthShift);

        Map<BlockPos, PatchDecision> decisions = new HashMap<>();
        for (CandidateSeed seed : seeds.values()) {
            decisions.put(seed.sourcePos(), chooseBestDecision(seed, volume, profiles, seeds, severityBand, rotationOffset, decisions));
        }

        for (int pass = 0; pass < REFINE_PASSES; pass++) {
            Map<BlockPos, PatchDecision> refined = new HashMap<>();
            for (CandidateSeed seed : seeds.values()) {
                refined.put(seed.sourcePos(), chooseBestDecision(seed, volume, profiles, seeds, severityBand, rotationOffset, decisions));
            }
            decisions = refined;
        }

        Map<BlockPos, PatchDecision> stabilized = smoothDecisionBands(decisions, seeds, dominantFace);

        Map<BlockPos, AppliedDecision> winningByPos = new HashMap<>();
        Map<String, Integer> formCounts = new HashMap<>();
        Map<Integer, Integer> layerCounts = new HashMap<>();
        Map<String, Integer> modeCounts = new HashMap<>();

        for (CandidateSeed seed : seeds.values()) {
            PatchDecision decision = stabilized.get(seed.sourcePos());
            if (decision == null || decision.mode() == PatchMode.KEEP) {
                continue;
            }

            BlockPos applyPos = decision.mode() == PatchMode.SOURCE ? seed.sourcePos() : seed.targetPos();
            if (applyPos == null) {
                continue;
            }

            BlockState applyOriginal = volume.get(applyPos);
            if (applyOriginal == null || applyOriginal.isOf(Blocks.AIR)) {
                continue;
            }

            BlockState familyReference = familyReference(seed, volume, applyOriginal);
            if (!ConquestFamily.isConquest(familyReference)) {
                continue;
            }

            AppliedDecision candidate = new AppliedDecision(seed, decision, applyPos);
            AppliedDecision existing = winningByPos.get(applyPos);
            if (existing == null || candidate.decision().score() > existing.decision().score()) {
                winningByPos.put(applyPos, candidate);
            }
        }

        Map<BlockPos, BlockState> replacements = new HashMap<>();
        for (AppliedDecision applied : winningByPos.values()) {
            CandidateSeed seed = applied.seed();
            PatchDecision decision = applied.decision();
            BlockPos applyPos = applied.applyPos();
            BlockState applyOriginal = volume.get(applyPos);
            BlockState familyReference = familyReference(seed, volume, applyOriginal);
            if (applyOriginal == null || familyReference == null) {
                continue;
            }

            BlockState resolved = ConquestBlockResolver.resolveMotifVariant(
                    familyReference,
                    applyOriginal,
                    decision.form(),
                    decision.facing(),
                    decision.layer(),
                    decision.topHalf()
            );
            if (resolved == null || resolved.equals(applyOriginal)) {
                continue;
            }

            replacements.put(applyPos, resolved);
            formCounts.merge(decision.form().name().toLowerCase(Locale.ROOT), 1, Integer::sum);
            if (usesLayer(decision.form())) {
                layerCounts.merge(decision.layer(), 1, Integer::sum);
            }
            modeCounts.merge(decision.mode().name().toLowerCase(Locale.ROOT), 1, Integer::sum);
        }

        return new Plan(replacements, seeds.size(), formCounts, layerCounts, modeCounts, rotationOffset, geometryOffset, yawOffset, averageDepthShift, severityBand.name().toLowerCase(Locale.ROOT));
    }

    private static PatchDecision chooseBestDecision(
            CandidateSeed seed,
            Map<BlockPos, BlockState> volume,
            Map<BlockPos, EdgeProfile> profiles,
            Map<BlockPos, CandidateSeed> seeds,
            SeverityBand severityBand,
            double rotationOffset,
            Map<BlockPos, PatchDecision> neighborDecisions
    ) {
        BlockState sourceOriginal = volume.get(seed.sourcePos());
        if (sourceOriginal == null || sourceOriginal.isOf(Blocks.AIR)) {
            return PatchDecision.keep(seed.choice().facing());
        }

        BlockState targetOriginal = seed.targetPos() != null ? volume.get(seed.targetPos()) : null;
        boolean targetAvailable = isPatchable(targetOriginal);
        boolean sourceConquest = ConquestFamily.isConquest(sourceOriginal);
        boolean targetConquest = ConquestFamily.isConquest(targetOriginal);

        EdgeProfile sourceProfile = profiles.get(seed.sourcePos());
        EdgeProfile targetProfile = targetAvailable ? profiles.get(seed.targetPos()) : null;
        boolean sourceStairs = ConquestFamily.isStairs(sourceOriginal);
        boolean topEdge = sourceProfile != null && sourceProfile.isExposed(Direction.UP);
        boolean bottomEdge = sourceProfile != null && sourceProfile.isExposed(Direction.DOWN);
        boolean topHalf = topEdge || ConquestBlockResolver.detectTopHalf(sourceOriginal);
        boolean bottomHalf = bottomEdge && !topHalf;
        Direction horizontalFacing = sourceStairs
                ? ConquestBlockResolver.detectFacing(sourceOriginal, seed.choice().facing())
                : seed.choice().facing();
        boolean horizontalFeatureNearby = hasHorizontalFeatureNearby(seed.sourcePos(), sourceOriginal, volume);

        int preferredLayer = preferredVerticalLayer(seed, severityBand, sourceStairs);
        List<PatchDecision> candidates = new ArrayList<>();
        candidates.add(PatchDecision.keep(seed.choice().facing()));

        if (sourceConquest) {
            addVerticalCandidates(candidates, PatchMode.SOURCE, seed, sourceProfile, preferredLayer, topHalf, bottomHalf, severityBand, sourceStairs);
            addHorizontalCandidates(candidates, PatchMode.SOURCE, seed, horizontalFacing, sourceProfile, severityBand, topHalf, bottomHalf, sourceStairs, horizontalFeatureNearby, false);
        }

        if (targetAvailable && (sourceConquest || targetConquest)) {
            addVerticalCandidates(candidates, PatchMode.TARGET, seed, targetProfile, preferredLayer, topHalf, bottomHalf, severityBand, sourceStairs);
            addHorizontalCandidates(candidates, PatchMode.TARGET, seed, horizontalFacing, targetProfile, severityBand, topHalf, bottomHalf, sourceStairs, horizontalFeatureNearby, true);
        }

        PatchDecision best = PatchDecision.keep(seed.choice().facing());
        int bestScore = Integer.MIN_VALUE;
        for (PatchDecision candidate : candidates) {
            int score = scoreCandidate(
                    candidate,
                    seed,
                    sourceOriginal,
                    targetOriginal,
                    sourceProfile,
                    targetProfile,
                    seeds,
                    severityBand,
                    rotationOffset,
                    neighborDecisions
            );
            PatchDecision scored = candidate.withScore(score);
            if (score > bestScore) {
                best = scored;
                bestScore = score;
            }
        }

        return best;
    }

    private static void addVerticalCandidates(
            List<PatchDecision> candidates,
            PatchMode mode,
            CandidateSeed seed,
            EdgeProfile profile,
            int preferredLayer,
            boolean topHalf,
            boolean bottomHalf,
            SeverityBand severityBand,
            boolean sourceStairs
    ) {
        for (int layer : verticalCandidateLayers(preferredLayer, severityBand, seed.depthShift())) {
            candidates.add(new PatchDecision(mode, ConquestBlockResolver.VariantForm.SLAB, seed.choice().facing(), layer, null, 0));
            candidates.add(new PatchDecision(mode, ConquestBlockResolver.VariantForm.QUARTER, seed.choice().facing(), layer, null, 0));
            if (isCornerEligible(profile, seed.choice().facing(), seed.depthShift(), sourceStairs, topHalf, bottomHalf)) {
                Direction cornerFacing = determineCornerFacing(profile, seed.choice().facing());
                candidates.add(new PatchDecision(mode, ConquestBlockResolver.VariantForm.CORNER, cornerFacing, layer, null, 0));
            }
        }
    }

    private static void addHorizontalCandidates(
            List<PatchDecision> candidates,
            PatchMode mode,
            CandidateSeed seed,
            Direction facing,
            EdgeProfile profile,
            SeverityBand severityBand,
            boolean topHalf,
            boolean bottomHalf,
            boolean sourceStairs,
            boolean horizontalFeatureNearby,
            boolean targetMode
    ) {
        boolean needsHorizontal = sourceStairs || topHalf || bottomHalf || horizontalFeatureNearby;
        if (!needsHorizontal) {
            return;
        }

        Boolean topSetting = topHalf ? Boolean.TRUE : bottomHalf ? Boolean.FALSE : null;
        for (int layer : horizontalCandidateLayers(severityBand, seed.depthShift(), sourceStairs, horizontalFeatureNearby)) {
            candidates.add(new PatchDecision(mode, ConquestBlockResolver.VariantForm.HORIZONTAL_SLAB, facing, layer, topSetting, 0));
            candidates.add(new PatchDecision(mode, ConquestBlockResolver.VariantForm.QUARTER_SLAB, facing, quarterSlabLayer(layer), topSetting, 0));
        }

        if (targetMode && isHorizontalCornerEligible(profile, seed.choice().facing(), sourceStairs)) {
            Direction cornerFacing = determineCornerFacing(profile, seed.choice().facing());
            candidates.add(new PatchDecision(mode, ConquestBlockResolver.VariantForm.CORNER_SLAB, cornerFacing, 0, topSetting, 0));
        }
    }

    private static int scoreCandidate(
            PatchDecision candidate,
            CandidateSeed seed,
            BlockState sourceOriginal,
            BlockState targetOriginal,
            EdgeProfile sourceProfile,
            EdgeProfile targetProfile,
            Map<BlockPos, CandidateSeed> seeds,
            SeverityBand severityBand,
            double rotationOffset,
            Map<BlockPos, PatchDecision> neighborDecisions
    ) {
        if (candidate.mode() == PatchMode.KEEP) {
            return scoreKeep(seed, sourceOriginal, rotationOffset);
        }

        boolean targetMode = candidate.mode() == PatchMode.TARGET;
        BlockState applyOriginal = targetMode ? targetOriginal : sourceOriginal;
        EdgeProfile applyProfile = targetMode ? targetProfile : sourceProfile;
        if (!isPatchable(applyOriginal)) {
            return Integer.MIN_VALUE / 4;
        }

        boolean sourceStairs = ConquestFamily.isStairs(sourceOriginal);
        boolean sourceFull = ConquestBlockResolver.detectVariantForm(sourceOriginal) == ConquestBlockResolver.VariantForm.KEEP
                && !sourceStairs;
        boolean topEdge = sourceProfile != null && sourceProfile.isExposed(Direction.UP);
        boolean bottomEdge = sourceProfile != null && sourceProfile.isExposed(Direction.DOWN);
        boolean horizontalForm = isHorizontal(candidate.form());
        boolean cornerForm = isCorner(candidate.form());
        boolean quarterForm = isQuarter(candidate.form());

        int score = 0;

        switch (seed.choice().intent()) {
            case FLAT_SHAVE -> {
                score += horizontalForm ? -4 : 18;
                if (candidate.form() == ConquestBlockResolver.VariantForm.SLAB) score += 12;
                if (candidate.form() == ConquestBlockResolver.VariantForm.QUARTER) score += 4;
            }
            case PARTIAL_SHAVE -> {
                score += quarterForm ? 18 : 8;
                if (horizontalForm) score += 2;
            }
            case STEP_TRANSITION_LEFT, STEP_TRANSITION_RIGHT -> {
                score += quarterForm ? 18 : 10;
                if (cornerForm) score -= 4;
            }
        }

        if (targetMode) {
            if (seed.depthShift() > 0) {
                score += 26;
                if (!horizontalForm) {
                    score += 8;
                }
            }
            if (sourceFull || sourceStairs) {
                score += 10;
            }
        } else {
            if (seed.depthShift() > 0 && !horizontalForm) {
                score -= sourceStairs ? 8 : 16;
            }
            if (seed.depthShift() > 0 && sourceFull) {
                score -= 6;
            }
        }

        if (sourceStairs || topEdge || bottomEdge) {
            if (horizontalForm) {
                score += 24;
                if (targetMode) {
                    score += 10;
                }
            } else {
                score -= 14;
            }
        } else if (horizontalForm) {
            score -= 18;
        }

        if (sourceStairs) {
            if (candidate.form() == ConquestBlockResolver.VariantForm.HORIZONTAL_SLAB) {
                score += 16;
            }
            if (candidate.form() == ConquestBlockResolver.VariantForm.QUARTER_SLAB) {
                score += 10;
            }
            if (targetMode && horizontalForm) {
                score += 10;
            }
        }

        if (severityBand == SeverityBand.MODERATE) {
            score -= Math.abs(candidate.layer() - moderateRotationPreferredLayer(candidate.form())) * 10;
        } else {
            score -= Math.abs(candidate.layer() - preferredLayerForForm(candidate.form(), seed.choice().layerHint(), rotationOffset)) * 5;
        }

        if (candidate.form() == ConquestBlockResolver.VariantForm.SLAB && candidate.layer() >= 3) {
            score += severityBand == SeverityBand.MODERATE ? 12 : 8;
        }
        if (candidate.form() == ConquestBlockResolver.VariantForm.QUARTER && candidate.layer() >= 3) {
            score += severityBand == SeverityBand.MODERATE ? 10 : 6;
        }
        if (candidate.form() == ConquestBlockResolver.VariantForm.HORIZONTAL_SLAB && candidate.layer() == 3) {
            score += 10;
        }
        if (candidate.form() == ConquestBlockResolver.VariantForm.QUARTER_SLAB && candidate.layer() == 2) {
            score += 14;
        }

        if (cornerForm && !isCornerEligible(applyProfile, seed.choice().facing(), seed.depthShift(), sourceStairs, topEdge, bottomEdge)) {
            score -= 30;
        }

        boolean flatFace = applyProfile == null || applyProfile.classify() == EdgeProfile.EdgeType.FLAT_FACE;
        boolean outerCorner = applyProfile != null
                && applyProfile.classify() == EdgeProfile.EdgeType.OUTER_CORNER_2
                && applyProfile.horizontalFaces().contains(seed.choice().facing());
        if (flatFace) {
            if (candidate.form() == ConquestBlockResolver.VariantForm.SLAB) score += 8;
            if (candidate.form() == ConquestBlockResolver.VariantForm.HORIZONTAL_SLAB) score += 4;
            if (cornerForm) score -= 20;
        }
        if (outerCorner) {
            if (cornerForm) score += 10;
            if (quarterForm) score += 6;
        }

        if (neighborDecisions != null && !neighborDecisions.isEmpty()) {
            List<PatchDecision> neighbors = decisionNeighbors(seed, seeds, neighborDecisions);
            long sameFormCount = neighbors.stream().filter(decision -> decision.form() == candidate.form()).count();
            long sameModeCount = neighbors.stream().filter(decision -> decision.mode() == candidate.mode()).count();
            if (sameFormCount >= 2) score += 8;
            if (sameModeCount >= 2) score += 6;
            if (cornerForm && sameFormCount == 0) score -= 10;

            for (PatchDecision neighbor : neighbors) {
                if (neighbor.form() == candidate.form()) {
                    score += 4;
                    if (usesLayer(candidate.form()) && usesLayer(neighbor.form())) {
                        score -= Math.abs(neighbor.layer() - candidate.layer()) * 5;
                    }
                }
            }
        }

        if (targetMode && targetOriginal != null && ConquestFamily.sameFamily(sourceOriginal, targetOriginal)) {
            score += 8;
        }
        if (!targetMode && targetOriginal != null && ConquestFamily.sameFamily(sourceOriginal, targetOriginal) && !horizontalForm) {
            score += 12;
        }

        return score;
    }

    private static int scoreKeep(CandidateSeed seed, BlockState sourceOriginal, double rotationOffset) {
        int score = -12;
        if (seed.depthShift() == 0) {
            score += 18;
        }
        if (rotationOffset < 8) {
            score += 16;
        }
        if (ConquestBlockResolver.detectVariantForm(sourceOriginal) != ConquestBlockResolver.VariantForm.KEEP) {
            score += 4;
        }
        if (ConquestFamily.isStairs(sourceOriginal)) {
            score -= 12;
        }
        return score;
    }

    private static Map<BlockPos, PatchDecision> smoothDecisionBands(
            Map<BlockPos, PatchDecision> decisions,
            Map<BlockPos, CandidateSeed> seeds,
            Direction dominantFace
    ) {
        Map<BlockPos, PatchDecision> result = new HashMap<>(decisions);
        for (Map.Entry<BlockPos, PatchDecision> entry : decisions.entrySet()) {
            PatchDecision decision = entry.getValue();
            if (decision.mode() == PatchMode.KEEP || !usesLayer(decision.form())) {
                continue;
            }

            CandidateSeed seed = seeds.get(entry.getKey());
            if (seed == null) {
                continue;
            }

            List<Integer> neighborLayers = new ArrayList<>();
            for (PatchDecision neighbor : decisionNeighbors(seed, seeds, decisions)) {
                if (neighbor.form() == decision.form() && usesLayer(neighbor.form())) {
                    neighborLayers.add(neighbor.layer());
                }
            }
            if (neighborLayers.size() < 2) {
                continue;
            }

            Collections.sort(neighborLayers);
            int median = neighborLayers.get(neighborLayers.size() / 2);
            if (Math.abs(median - decision.layer()) <= 1) {
                result.put(entry.getKey(), decision.withLayer(adjustLayerForForm(decision.form(), median)));
            }
        }
        return result;
    }

    private static List<PatchDecision> decisionNeighbors(
            CandidateSeed seed,
            Map<BlockPos, CandidateSeed> seeds,
            Map<BlockPos, PatchDecision> decisions
    ) {
        List<PatchDecision> neighbors = new ArrayList<>(4);
        addNeighborDecision(neighbors, decisions.get(neighborKey(seed, seeds, Direction.UP)));
        addNeighborDecision(neighbors, decisions.get(neighborKey(seed, seeds, Direction.DOWN)));
        addNeighborDecision(neighbors, decisions.get(neighborKey(seed, seeds, negativeTangent(seed.choice().facing()))));
        addNeighborDecision(neighbors, decisions.get(neighborKey(seed, seeds, positiveTangent(seed.choice().facing()))));
        return neighbors;
    }

    private static BlockPos neighborKey(CandidateSeed seed, Map<BlockPos, CandidateSeed> seeds, Direction direction) {
        BlockPos neighborPos = seed.sourcePos().offset(direction);
        return seeds.containsKey(neighborPos) ? neighborPos : null;
    }

    private static void addNeighborDecision(List<PatchDecision> neighbors, PatchDecision decision) {
        if (decision != null) {
            neighbors.add(decision);
        }
    }

    private static boolean isPatchable(BlockState state) {
        return state != null && !state.isOf(Blocks.AIR);
    }

    private static BlockState familyReference(CandidateSeed seed, Map<BlockPos, BlockState> volume, BlockState applyOriginal) {
        BlockState sourceOriginal = volume.get(seed.sourcePos());
        if (ConquestFamily.isConquest(sourceOriginal)) {
            return sourceOriginal;
        }
        if (ConquestFamily.isConquest(applyOriginal)) {
            return applyOriginal;
        }
        BlockState targetOriginal = seed.targetPos() != null ? volume.get(seed.targetPos()) : null;
        if (ConquestFamily.isConquest(targetOriginal)) {
            return targetOriginal;
        }
        return applyOriginal;
    }

    private static int preferredVerticalLayer(CandidateSeed seed, SeverityBand severityBand, boolean sourceStairs) {
        return 3;
    }

    private static int[] verticalCandidateLayers(int preferredLayer, SeverityBand severityBand, int depthShift) {
        return new int[]{3};
    }

    private static int[] horizontalCandidateLayers(
            SeverityBand severityBand,
            int depthShift,
            boolean sourceStairs,
            boolean horizontalFeatureNearby
    ) {
        return new int[]{3};
    }

    private static int quarterSlabLayer(int slabLayer) {
        if (slabLayer <= 2) {
            return 1;
        }
        if (slabLayer == 3) {
            return 2;
        }
        return 3;
    }

    private static int moderateRotationPreferredLayer(ConquestBlockResolver.VariantForm form) {
        return switch (form) {
            case SLAB, QUARTER -> 3;
            case HORIZONTAL_SLAB -> 3;
            case QUARTER_SLAB -> 2;
            case CORNER_SLAB -> 0;
            case KEEP -> 0;
            default -> 2;
        };
    }

    private static int preferredLayerForForm(ConquestBlockResolver.VariantForm form, int baseLayer, double rotationOffset) {
        return switch (form) {
            case QUARTER_SLAB -> quarterSlabLayer(rotationOffset > 22 ? 4 : baseLayer);
            case HORIZONTAL_SLAB -> clampHorizontalLayer(baseLayer);
            case CORNER_SLAB, KEEP -> 0;
            default -> clampVerticalLayer(baseLayer);
        };
    }

    private static boolean hasHorizontalFeatureNearby(
            BlockPos sourcePos,
            BlockState sourceOriginal,
            Map<BlockPos, BlockState> volume
    ) {
        if (ConquestFamily.isStairs(sourceOriginal) || ConquestBlockResolver.detectTopHalf(sourceOriginal)) {
            return true;
        }

        for (Direction direction : List.of(Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
            BlockState neighbor = volume.get(sourcePos.offset(direction));
            if (neighbor == null || neighbor.isOf(Blocks.AIR)) {
                continue;
            }
            if (ConquestFamily.isStairs(neighbor)) {
                return true;
            }
            ConquestBlockResolver.VariantForm form = ConquestBlockResolver.detectVariantForm(neighbor);
            if (form == ConquestBlockResolver.VariantForm.HORIZONTAL_SLAB
                    || form == ConquestBlockResolver.VariantForm.QUARTER_SLAB
                    || form == ConquestBlockResolver.VariantForm.CORNER_SLAB) {
                return true;
            }
            if (direction == Direction.UP || direction == Direction.DOWN) {
                if (ConquestBlockResolver.detectTopHalf(neighbor)) {
                    return true;
                }
                Integer layer = ConquestBlockResolver.detectLayer(neighbor);
                if (layer != null && layer <= 2) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int adjustLayerForForm(ConquestBlockResolver.VariantForm form, int layer) {
        return switch (form) {
            case QUARTER_SLAB -> clampQuarterSlabLayer(layer);
            case CORNER_SLAB, KEEP -> 0;
            case HORIZONTAL_SLAB -> clampHorizontalLayer(layer);
            default -> clampVerticalLayer(layer);
        };
    }

    private static boolean usesLayer(ConquestBlockResolver.VariantForm form) {
        return switch (form) {
            case KEEP, CORNER_SLAB -> false;
            default -> true;
        };
    }

    private static boolean isHorizontal(ConquestBlockResolver.VariantForm form) {
        return form == ConquestBlockResolver.VariantForm.HORIZONTAL_SLAB
                || form == ConquestBlockResolver.VariantForm.QUARTER_SLAB
                || form == ConquestBlockResolver.VariantForm.CORNER_SLAB;
    }

    private static boolean isQuarter(ConquestBlockResolver.VariantForm form) {
        return form == ConquestBlockResolver.VariantForm.QUARTER
                || form == ConquestBlockResolver.VariantForm.QUARTER_SLAB;
    }

    private static boolean isCorner(ConquestBlockResolver.VariantForm form) {
        return form == ConquestBlockResolver.VariantForm.CORNER
                || form == ConquestBlockResolver.VariantForm.CORNER_SLAB;
    }

    private static boolean isCornerEligible(
            EdgeProfile profile,
            Direction dominantFace,
            int depthShift,
            boolean sourceStairs,
            boolean topEdge,
            boolean bottomEdge
    ) {
        if (profile == null) {
            return false;
        }
        if (sourceStairs || topEdge || bottomEdge) {
            return false;
        }
        if (profile.classify() != EdgeProfile.EdgeType.OUTER_CORNER_2) {
            return false;
        }
        return profile.horizontalFaces().contains(dominantFace) && depthShift <= 1;
    }

    private static boolean isHorizontalCornerEligible(EdgeProfile profile, Direction dominantFace, boolean sourceStairs) {
        if (profile == null) {
            return false;
        }
        if (!sourceStairs) {
            return false;
        }
        return profile.classify() == EdgeProfile.EdgeType.OUTER_CORNER_2
                && profile.horizontalFaces().contains(dominantFace);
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

    private static int depthShiftAlongFace(BlockPos sourcePos, BlockPos targetPos, Direction dominantFace) {
        if (sourcePos == null || targetPos == null) {
            return 0;
        }
        return switch (dominantFace.getAxis()) {
            case X -> Math.abs(targetPos.getX() - sourcePos.getX());
            case Y -> Math.abs(targetPos.getY() - sourcePos.getY());
            case Z -> Math.abs(targetPos.getZ() - sourcePos.getZ());
        };
    }

    private static double geometryOffsetDegrees(Collection<CandidateSeed> seeds, Direction dominantFace) {
        if (seeds.size() < 8) {
            return 0;
        }

        Map<Integer, List<CandidateSeed>> seedsByY = new HashMap<>();
        for (CandidateSeed seed : seeds) {
            seedsByY.computeIfAbsent(seed.sourcePos().getY(), ignored -> new ArrayList<>()).add(seed);
        }

        List<Double> rowAngles = new ArrayList<>();
        for (List<CandidateSeed> rowSeeds : seedsByY.values()) {
            if (rowSeeds.size() < 8) {
                continue;
            }

            double meanTangent = 0;
            double meanDepth = 0;
            for (CandidateSeed seed : rowSeeds) {
                meanTangent += tangentCoordinate(seed.sourcePos(), dominantFace);
                meanDepth += depthCoordinate(seed.sourcePos(), dominantFace);
            }
            meanTangent /= rowSeeds.size();
            meanDepth /= rowSeeds.size();

            double variance = 0;
            double covariance = 0;
            for (CandidateSeed seed : rowSeeds) {
                double tangent = tangentCoordinate(seed.sourcePos(), dominantFace) - meanTangent;
                double depth = depthCoordinate(seed.sourcePos(), dominantFace) - meanDepth;
                variance += tangent * tangent;
                covariance += tangent * depth;
            }
            if (variance < 1.0) {
                continue;
            }

            double slope = covariance / variance;
            double angle = Math.toDegrees(Math.atan(Math.abs(slope)));
            if (angle >= 1.0 && angle <= 45.0) {
                rowAngles.add(angle);
            }
        }

        if (rowAngles.isEmpty()) {
            return 0;
        }
        Collections.sort(rowAngles);
        return rowAngles.get(rowAngles.size() / 2);
    }

    private static int tangentCoordinate(BlockPos pos, Direction dominantFace) {
        return dominantFace.getAxis() == Direction.Axis.X ? pos.getZ() : pos.getX();
    }

    private static int depthCoordinate(BlockPos pos, Direction dominantFace) {
        return dominantFace.getAxis() == Direction.Axis.X ? pos.getX() : pos.getZ();
    }

    private static double effectiveRotationOffset(double geometryOffset, double yawOffset, double averageDepthShift) {
        if (geometryOffset >= 1.0 && geometryOffset <= 45.0) {
            return geometryOffset;
        }
        // Clipboard preferred yaw is thumbnail/view metadata in current logs,
        // not a reliable placement rotation. Keep it in diagnostics, but do
        // not let it drive variant severity.
        return SeverityBand.from(0, averageDepthShift).effectiveDegrees();
    }

    private static double yawOffsetDegrees(Float preferredYaw) {
        if (preferredYaw == null) {
            return 0;
        }
        return nearestAxisOffset(preferredYaw);
    }

    private static double nearestAxisOffset(double degrees) {
        double normalized = ((degrees % 180) + 180) % 180;
        double best = 180;
        for (int axis = 0; axis < 180; axis += 90) {
            double diff = Math.abs(normalized - axis);
            best = Math.min(best, diff);
        }
        return best;
    }

    private static int clampVerticalLayer(int layer) {
        return Math.max(1, Math.min(4, layer));
    }

    private static int clampHorizontalLayer(int layer) {
        return Math.max(1, Math.min(4, layer));
    }

    private static int clampQuarterSlabLayer(int layer) {
        return Math.max(1, Math.min(3, layer));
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

    private enum SeverityBand {
        MILD(5),
        MODERATE(10),
        STEEP(15);

        private final double effectiveDegrees;

        SeverityBand(double effectiveDegrees) {
            this.effectiveDegrees = effectiveDegrees;
        }

        private double effectiveDegrees() {
            return effectiveDegrees;
        }

        private static SeverityBand from(double rotationOffset, double averageDepthShift) {
            if (rotationOffset >= 1.0) {
                if (rotationOffset <= 7.5) {
                    return MILD;
                }
                if (rotationOffset <= 12.5) {
                    return MODERATE;
                }
                return STEEP;
            }
            if (averageDepthShift <= 0.65) {
                return MILD;
            }
            if (averageDepthShift <= 1.45) {
                return MODERATE;
            }
            return STEEP;
        }
    }

    private record CandidateSeed(BlockPos sourcePos, BlockPos targetPos, WallSurfaceAnalyzer.ShapeChoice choice, int depthShift) {
    }

    private record AppliedDecision(CandidateSeed seed, PatchDecision decision, BlockPos applyPos) {
    }

    private enum PatchMode {
        KEEP,
        SOURCE,
        TARGET
    }

    private record PatchDecision(
            PatchMode mode,
            ConquestBlockResolver.VariantForm form,
            Direction facing,
            int layer,
            Boolean topHalf,
            int score
    ) {
        private static PatchDecision keep(Direction facing) {
            return new PatchDecision(PatchMode.KEEP, ConquestBlockResolver.VariantForm.KEEP, facing, 0, null, 0);
        }

        private PatchDecision withScore(int score) {
            return new PatchDecision(mode, form, facing, layer, topHalf, score);
        }

        private PatchDecision withLayer(int layer) {
            return new PatchDecision(mode, form, facing, layer, topHalf, score);
        }
    }

    public record Plan(
            Map<BlockPos, BlockState> replacements,
            int candidateCount,
            Map<String, Integer> formCounts,
            Map<Integer, Integer> layerCounts,
            Map<String, Integer> modeCounts,
            double rotationOffset,
            double geometryOffset,
            double yawOffset,
            double averageDepthShift,
            String severityBand
    ) {
        private static Plan empty() {
            return new Plan(Map.of(), 0, Map.of(), Map.of(), Map.of(), 0, 0, 0, 0, "mild");
        }

        public int replacementCount() {
            return replacements.size();
        }
    }
}
