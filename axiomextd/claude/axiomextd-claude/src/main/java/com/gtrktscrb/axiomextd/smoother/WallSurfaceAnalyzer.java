package com.gtrktscrb.axiomextd.smoother;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Reconstructs wall panels span-by-span between structural anchors.
 *
 * <p>The algorithm:
 * 1. Finds the dominant wall face.
 * 2. Classifies tangents as buttress / rib / infill.
 * 3. For each Y slice, rebuilds every infill span between neighboring anchors.
 * 4. Assigns a target step index and smoothing profile per infill column.</p>
 */
public class WallSurfaceAnalyzer {

    private static final int RIB_RUN_THRESHOLD = 6;
    private static final int RIB_COVERAGE_THRESHOLD = 12;
    private static final int RIB_PROMINENCE_THRESHOLD = 8;
    private static final int BUTTRESS_PROMINENCE_THRESHOLD = 14;
    private static final int MAJOR_RIB_STRONG_ROWS_THRESHOLD = 5;
    private static final int STRUCTURAL_ANCHOR_GROUP_GAP = 2;
    private static final int MIN_PANEL_WIDTH = 3;
    private static final int TARGET_STEP_BAND_WIDTH = 3;
    private static final int MIN_Y_SLICE_COVERAGE = 8;
    private static final int MAX_ANCHOR_PAIR_DEPTH_DELTA = 4;
    private static final int Y_QUANTIZATION_BAND = 5;
    private static final double GLOBAL_RIB_MIN_RATIO = 0.30;
    private static final int MAX_SOFT_WRAP_PAIR_DELTA = 2;
    private static final int HALF_STEP_PANEL_MIN_HEIGHT = 48;
    private static final double HALF_STEP_PANEL_BOTTOM_RATIO = 0.56;
    private static final int HALF_STEP_PANEL_TOP_MARGIN = 2;

    private final OuterShellAnalyzer shellAnalyzer;
    private final Direction dominantFace;
    private final Map<RowKey, Integer> contourDepth = new HashMap<>();
    private final Map<Integer, Integer> tangentCoverage = new HashMap<>();
    private final Map<Integer, Integer> maxRunByTangent = new HashMap<>();
    private final Map<Integer, Integer> prominentRowsByTangent = new HashMap<>();
    private final Map<Integer, Integer> strongProminentRowsByTangent = new HashMap<>();
    private final Map<Integer, TreeMap<Integer, Integer>> rowsByY = new HashMap<>();
    private final List<Integer> structuralAnchors = new ArrayList<>();
    private final List<Integer> globalRibTangents = new ArrayList<>();
    private final Map<Integer, BandType> bandTypeByTangent = new HashMap<>();
    private final Map<RowKey, Integer> targetDepth = new HashMap<>();
    private final Map<RowKey, Integer> targetDelta = new HashMap<>();
    private final Map<RowKey, Integer> targetStepIndex = new HashMap<>();
    private final Map<RowKey, Integer> pairDepthDelta = new HashMap<>();
    private final Map<BlockPos, ShapePlacement> shapePlacements = new HashMap<>();
    private final List<SpanReconstruction> spanReconstructions = new ArrayList<>();
    private int rejectedSlicesTooThin = 0;
    private int candidateSlices = 0;
    private int rejectedPairsNarrow = 0;
    private int rejectedPairsFlat = 0;
    private int rejectedSlicesNoAnchors = 0;
    private int rejectedSlicesSingleAnchor = 0;
    private int evaluatedAnchorPairs = 0;
    private int perSliceAnchorTotal = 0;
    private int perSliceAnchorMax = 0;
    private int perSliceAnchorMin = Integer.MAX_VALUE;

    public WallSurfaceAnalyzer(Map<BlockPos, BlockState> volume) {
        this(volume, null);
    }

    public WallSurfaceAnalyzer(Map<BlockPos, BlockState> volume, Direction dominantFaceOverride) {
        this.shellAnalyzer = new OuterShellAnalyzer(volume);
        this.dominantFace = dominantFaceOverride != null ? dominantFaceOverride : determineDominantFace(volume);
        if (dominantFace != null) {
            buildContour(volume);
            classifyBands();
            buildStructuralAnchors();
            findGlobalRibTangents();
            rebuildSpans(volume);
            refineTransitionNeighborhoods();
        }
    }

    public Direction dominantFace() {
        return dominantFace;
    }

    public Map<BlockPos, ShapePlacement> shapePlacements() {
        return shapePlacements;
    }

    public int targetAdjustedRows() {
        return shapePlacements.size();
    }

    public Map<String, Integer> bandCounts() {
        EnumMap<BandType, Integer> counts = new EnumMap<>(BandType.class);
        for (BandType type : bandTypeByTangent.values()) {
            counts.merge(type, 1, Integer::sum);
        }
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<BandType, Integer> entry : counts.entrySet()) {
            result.put(entry.getKey().name().toLowerCase(), entry.getValue());
        }
        return result;
    }

    public Map<String, Integer> anchorCounts() {
        int rawRibs = 0;
        int majorAnchors = 0;
        int minorRibs = 0;
        int buttresses = 0;
        for (BandType type : bandTypeByTangent.values()) {
            switch (type) {
                case BUTTRESS -> buttresses++;
                case MAJOR_RIB -> {
                    rawRibs++;
                    majorAnchors++;
                }
                case MINOR_RIB -> {
                    rawRibs++;
                    minorRibs++;
                }
                case INFILL -> {
                }
            }
        }
        Map<String, Integer> result = new HashMap<>();
        result.put("raw_ribs", rawRibs);
        result.put("major_anchors", majorAnchors + buttresses);
        result.put("minor_ribs", minorRibs);
        result.put("buttresses", buttresses);
        return result;
    }

    public String spanWidthSummary() {
        if (spanReconstructions.isEmpty()) {
            return "none";
        }
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        int total = 0;
        for (SpanReconstruction span : spanReconstructions) {
            min = Math.min(min, span.width());
            max = Math.max(max, span.width());
            total += span.width();
        }
        double avg = total / (double) spanReconstructions.size();
        return "count=" + spanReconstructions.size()
                + ",min=" + min
                + ",avg=" + String.format(java.util.Locale.ROOT, "%.2f", avg)
                + ",max=" + max;
    }

    public String verticalCoverageSummary() {
        if (spanReconstructions.isEmpty()) {
            return "none";
        }
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        java.util.Set<Integer> ys = new java.util.HashSet<>();
        for (SpanReconstruction span : spanReconstructions) {
            minY = Math.min(minY, span.y());
            maxY = Math.max(maxY, span.y());
            ys.add(span.y());
        }
        return "sliceCount=" + ys.size() + ",minY=" + minY + ",maxY=" + maxY;
    }

    public boolean isHalfStepBandY(int y) {
        int[] range = spanYRange();
        if (range == null) {
            return true;
        }
        int height = range[1] - range[0] + 1;
        if (height < HALF_STEP_PANEL_MIN_HEIGHT) {
            return true;
        }
        int minY = range[0] + (int) Math.ceil(height * HALF_STEP_PANEL_BOTTOM_RATIO);
        int maxY = range[1] - HALF_STEP_PANEL_TOP_MARGIN;
        return y >= minY && y <= maxY;
    }

    public String halfStepBandYRangeSummary() {
        int[] range = spanYRange();
        if (range == null) {
            return "all";
        }
        int height = range[1] - range[0] + 1;
        if (height < HALF_STEP_PANEL_MIN_HEIGHT) {
            return "all(height=" + height + ")";
        }
        int minY = range[0] + (int) Math.ceil(height * HALF_STEP_PANEL_BOTTOM_RATIO);
        int maxY = range[1] - HALF_STEP_PANEL_TOP_MARGIN;
        return minY + ".." + maxY + "(coverage=" + range[0] + ".." + range[1] + ")";
    }

    private int[] spanYRange() {
        if (spanReconstructions.isEmpty()) {
            return null;
        }
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (SpanReconstruction span : spanReconstructions) {
            min = Math.min(min, span.y());
            max = Math.max(max, span.y());
        }
        return new int[]{min, max};
    }

    public List<String> spanSummaries() {
        List<String> summaries = new ArrayList<>();
        for (SpanReconstruction span : spanReconstructions) {
            summaries.add(
                    "y=" + span.y()
                            + " tangents=" + span.leftAnchor() + "->" + span.rightAnchor()
                            + " width=" + span.width()
                            + " depths=" + span.leftDepth() + "->" + span.rightDepth()
                            + " stepBands=" + span.stepBands()
                            + " activeColumns=" + span.activeColumns()
                            + " intents={flat=" + span.flatShaves()
                            + ",left=" + span.leftTransitions()
                            + ",right=" + span.rightTransitions() + "}"
                            + " adjusted=" + span.adjustedColumns()
            );
        }
        return summaries;
    }

    public Map<String, Integer> shapeIntentCounts() {
        Map<String, Integer> counts = new HashMap<>();
        for (ShapePlacement placement : shapePlacements.values()) {
            counts.merge(placement.choice().intent().name().toLowerCase(), 1, Integer::sum);
        }
        return counts;
    }

    public String spanRejectionSummary() {
        double avgPerSlice = candidateSlices == 0 ? 0 : perSliceAnchorTotal / (double) candidateSlices;
        String anchorRange = perSliceAnchorMin == Integer.MAX_VALUE
                ? "n/a"
                : perSliceAnchorMin + "-" + perSliceAnchorMax;
        return "totalYSlices=" + rowsByY.size()
                + ",candidateSlices=" + candidateSlices
                + ",thinSlices=" + rejectedSlicesTooThin
                + ",noAnchorSlices=" + rejectedSlicesNoAnchors
                + ",singleAnchorSlices=" + rejectedSlicesSingleAnchor
                + ",structuralAnchorCount=" + structuralAnchors.size()
                + ",globalRibTangents=" + globalRibTangents
                + ",perSliceAnchorsAvg=" + String.format(java.util.Locale.ROOT, "%.2f", avgPerSlice)
                + ",perSliceAnchorsRange=" + anchorRange
                + ",evaluatedPairs=" + evaluatedAnchorPairs
                + ",narrowPairs=" + rejectedPairsNarrow
                + ",flatDepthPairs=" + rejectedPairsFlat
                + ",minSliceCoverage=" + MIN_Y_SLICE_COVERAGE
                + ",minPanelWidth=" + MIN_PANEL_WIDTH
                + ",yQuantBand=" + Y_QUANTIZATION_BAND
                + ",maxPairDepthDelta=" + MAX_ANCHOR_PAIR_DEPTH_DELTA;
    }

    public boolean isFallbackEligible(BlockPos pos) {
        if (dominantFace == null) {
            return false;
        }
        return isPanelDetailBand(rowKey(pos).tangent());
    }

    public boolean requiresSmoothing(BlockPos pos) {
        if (dominantFace == null) {
            return false;
        }
        return shapePlacements.values().stream().anyMatch(placement -> placement.sourcePos().equals(pos));
    }

    private Direction determineDominantFace(Map<BlockPos, BlockState> volume) {
        EnumMap<Direction, Integer> counts = new EnumMap<>(Direction.class);
        for (Direction direction : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            counts.put(direction, 0);
        }

        for (Map.Entry<BlockPos, BlockState> entry : volume.entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isOf(Blocks.AIR)) continue;
            for (Direction face : shellAnalyzer.shellFaces(entry.getKey())) {
                if (face.getAxis().isHorizontal()) {
                    counts.merge(face, 1, Integer::sum);
                }
            }
        }

        return counts.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .filter(e -> e.getValue() > 0)
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    private void buildContour(Map<BlockPos, BlockState> volume) {
        Map<Integer, TreeMap<Integer, Integer>> depthByTangentAndY = new HashMap<>();

        for (Map.Entry<BlockPos, BlockState> entry : volume.entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isOf(Blocks.AIR)) continue;

            BlockPos pos = entry.getKey();
            if (!shellAnalyzer.shellFaces(pos).contains(dominantFace)) {
                continue;
            }

            RowKey row = rowKey(pos);
            int depth = depthFor(pos);
            contourDepth.merge(row, depth, this::pickMoreOutward);
        }

        for (Map.Entry<RowKey, Integer> entry : contourDepth.entrySet()) {
            RowKey row = entry.getKey();
            int depth = entry.getValue();
            rowsByY.computeIfAbsent(row.y(), ignored -> new TreeMap<>()).put(row.tangent(), depth);
            tangentCoverage.merge(row.tangent(), 1, Integer::sum);
            depthByTangentAndY.computeIfAbsent(row.tangent(), ignored -> new TreeMap<>()).put(row.y(), depth);
        }

        for (Map.Entry<Integer, TreeMap<Integer, Integer>> tangentEntry : depthByTangentAndY.entrySet()) {
            Integer tangent = tangentEntry.getKey();
            TreeMap<Integer, Integer> byY = tangentEntry.getValue();

            Integer runStartY = null;
            Integer lastY = null;
            Integer lastDepth = null;

            for (Map.Entry<Integer, Integer> yEntry : byY.entrySet()) {
                int y = yEntry.getKey();
                int depth = yEntry.getValue();

                boolean continuesRun = runStartY != null
                        && lastY != null
                        && y == lastY + 1
                        && lastDepth != null
                        && depth == lastDepth;

                if (!continuesRun) {
                    flushRun(tangent, runStartY, lastY);
                    runStartY = y;
                }

                lastY = y;
                lastDepth = depth;
            }

            flushRun(tangent, runStartY, lastY);
        }
    }

    private void classifyBands() {
        analyzeBandProminence();

        for (Map.Entry<Integer, Integer> entry : tangentCoverage.entrySet()) {
            int tangent = entry.getKey();
            int coverage = entry.getValue();
            int maxRun = maxRunByTangent.getOrDefault(tangent, 0);
            int prominentRows = prominentRowsByTangent.getOrDefault(tangent, 0);
            int strongProminentRows = strongProminentRowsByTangent.getOrDefault(tangent, 0);

            if (strongProminentRows >= BUTTRESS_PROMINENCE_THRESHOLD && maxRun >= RIB_RUN_THRESHOLD * 2) {
                bandTypeByTangent.put(tangent, BandType.BUTTRESS);
            } else if (prominentRows >= RIB_PROMINENCE_THRESHOLD
                    && maxRun >= RIB_RUN_THRESHOLD
                    && coverage >= RIB_COVERAGE_THRESHOLD) {
                if (strongProminentRows >= MAJOR_RIB_STRONG_ROWS_THRESHOLD || maxRun >= RIB_RUN_THRESHOLD * 2) {
                    bandTypeByTangent.put(tangent, BandType.MAJOR_RIB);
                } else {
                    bandTypeByTangent.put(tangent, BandType.MINOR_RIB);
                }
            } else {
                bandTypeByTangent.put(tangent, BandType.INFILL);
            }
        }
    }

    private void analyzeBandProminence() {
        for (TreeMap<Integer, Integer> slice : rowsByY.values()) {
            for (Map.Entry<Integer, Integer> rowEntry : slice.entrySet()) {
                int tangent = rowEntry.getKey();
                Integer left = slice.get(tangent - 1);
                Integer right = slice.get(tangent + 1);
                if (left == null || right == null) {
                    continue;
                }

                int current = rowEntry.getValue();
                int neighborMid = Math.round((left + right) / 2.0f);
                int prominence = outwardDistance(current, neighborMid);
                if (prominence >= 1) {
                    prominentRowsByTangent.merge(tangent, 1, Integer::sum);
                }
                if (prominence >= 2) {
                    strongProminentRowsByTangent.merge(tangent, 1, Integer::sum);
                }
            }
        }
    }

    private void rebuildSpans(Map<BlockPos, BlockState> volume) {
        Map<RowKey, BlockPos> shellPositions = new HashMap<>();
        for (Map.Entry<RowKey, Integer> entry : contourDepth.entrySet()) {
            shellPositions.put(entry.getKey(), blockPosFor(entry.getKey(), entry.getValue()));
        }

        for (Map.Entry<Integer, TreeMap<Integer, Integer>> yEntry : rowsByY.entrySet()) {
            int y = yEntry.getKey();
            TreeMap<Integer, Integer> slice = yEntry.getValue();
            if (slice.size() < MIN_Y_SLICE_COVERAGE) {
                rejectedSlicesTooThin++;
                continue;
            }
            candidateSlices++;
            List<Integer> anchors = findSliceAnchors(slice);
            perSliceAnchorTotal += anchors.size();
            perSliceAnchorMax = Math.max(perSliceAnchorMax, anchors.size());
            perSliceAnchorMin = Math.min(perSliceAnchorMin, anchors.size());
            if (anchors.isEmpty()) {
                rejectedSlicesNoAnchors++;
                continue;
            }
            if (anchors.size() == 1) {
                rejectedSlicesSingleAnchor++;
                continue;
            }

            for (int i = 0; i < anchors.size() - 1; i++) {
                evaluatedAnchorPairs++;
                int leftAnchor = anchors.get(i);
                int rightAnchor = anchors.get(i + 1);
                int width = rightAnchor - leftAnchor - 1;
                if (width < MIN_PANEL_WIDTH) {
                    rejectedPairsNarrow++;
                    continue;
                }

                int leftDepth = medianAnchorDepthAcrossYBand(leftAnchor, y);
                int rightDepth = medianAnchorDepthAcrossYBand(rightAnchor, y);
                if (leftDepth == rightDepth) {
                    rejectedPairsFlat++;
                    continue;
                }
                int pairDelta = Math.abs(leftDepth - rightDepth);
                if (pairDelta > MAX_ANCHOR_PAIR_DEPTH_DELTA) {
                    rejectedPairsNarrow++;
                    continue;
                }
                int activeColumns = 0;
                int adjustedColumns = 0;
                int flatShaves = 0;
                int leftTransitions = 0;
                int rightTransitions = 0;

                for (int tangent = leftAnchor + 1; tangent < rightAnchor; tangent++) {
                    Integer actualDepth = resolveActualDepth(slice, tangent);
                    if (actualDepth == null) {
                        continue;
                    }

                    int target = steppedTargetDepth(leftAnchor, rightAnchor, leftDepth, rightDepth, tangent);
                    RowKey row = new RowKey(y, tangent);
                    int delta = Math.max(0, inwardDelta(actualDepth, target));
                    targetDepth.put(row, target);
                    targetDelta.put(row, delta);
                    targetStepIndex.put(row, stepIndex(leftAnchor, rightAnchor, tangent, leftDepth, rightDepth));
                    pairDepthDelta.put(row, pairDelta);

                    BlockPos pos = shellPositions.get(row);
                    if (pos == null || !volume.containsKey(pos)) {
                        continue;
                    }
                    activeColumns++;

                    ShapeChoice choice = buildShapeChoice(row);
                    if (choice == null) {
                        continue;
                    }

                    BlockPos targetPos = blockPosFor(row, target);
                    shapePlacements.put(pos, new ShapePlacement(pos, targetPos, choice));
                    adjustedColumns++;
                    switch (choice.intent()) {
                        case FLAT_SHAVE, PARTIAL_SHAVE -> flatShaves++;
                        case STEP_TRANSITION_LEFT -> leftTransitions++;
                        case STEP_TRANSITION_RIGHT -> rightTransitions++;
                    }
                }

                int stepBands = Math.max(2, (int) Math.ceil(width / (double) TARGET_STEP_BAND_WIDTH));
                spanReconstructions.add(new SpanReconstruction(
                        y, leftAnchor, rightAnchor, width, leftDepth, rightDepth,
                        stepBands, activeColumns, flatShaves, leftTransitions, rightTransitions, adjustedColumns
                ));
            }
        }
    }

    private ShapeChoice buildShapeChoice(RowKey row) {
        int tangent = row.tangent();
        int delta = targetDelta.getOrDefault(row, 0);
        int layerHint = inferLayerHint(row);
        if (delta <= 0) {
            return new ShapeChoice(ConquestBlockResolver.ShapeIntent.FLAT_SHAVE, dominantFace, layerHint);
        }
        int rowPairDepthDelta = pairDepthDelta.getOrDefault(row, 0);
        if (rowPairDepthDelta <= MAX_SOFT_WRAP_PAIR_DELTA) {
            return new ShapeChoice(ConquestBlockResolver.ShapeIntent.PARTIAL_SHAVE, dominantFace, layerHint);
        }
        Integer currentStep = targetStepIndex.get(row);
        if (currentStep == null) {
            return null;
        }
        Integer leftStepIndex = targetStepIndex.get(new RowKey(row.y(), tangent - 1));
        Integer rightStepIndex = targetStepIndex.get(new RowKey(row.y(), tangent + 1));

        boolean leftStep = leftStepIndex != null && !leftStepIndex.equals(currentStep);
        boolean rightStep = rightStepIndex != null && !rightStepIndex.equals(currentStep);

        if (leftStep && !rightStep) {
            return new ShapeChoice(ConquestBlockResolver.ShapeIntent.STEP_TRANSITION_LEFT, dominantFace, layerHint);
        }
        if (rightStep && !leftStep) {
            return new ShapeChoice(ConquestBlockResolver.ShapeIntent.STEP_TRANSITION_RIGHT, dominantFace, layerHint);
        }
        if (delta == 1) {
            return new ShapeChoice(ConquestBlockResolver.ShapeIntent.PARTIAL_SHAVE, dominantFace, layerHint);
        }
        return new ShapeChoice(ConquestBlockResolver.ShapeIntent.FLAT_SHAVE, dominantFace, layerHint);
    }

    /**
     * Transition seams should only survive when they are part of a coherent
     * vertical run. A single hard seam inside otherwise soft-wrapped rows reads
     * as a false rib. This pass demotes unsupported transitions to partial
     * shaves, which is closer to the intended "wrap the rotated surface"
     * behavior than introducing a new rib line.
     */
    private void refineTransitionNeighborhoods() {
        Map<RowKey, ShapePlacement> placementsByRow = new HashMap<>();
        for (ShapePlacement placement : shapePlacements.values()) {
            placementsByRow.put(rowKey(placement.sourcePos()), placement);
        }

        List<Map.Entry<BlockPos, ShapePlacement>> entries = new ArrayList<>(shapePlacements.entrySet());
        for (Map.Entry<BlockPos, ShapePlacement> entry : entries) {
            ShapePlacement placement = entry.getValue();
            ShapeChoice choice = placement.choice();
            if (!isTransitionIntent(choice.intent())) {
                continue;
            }

            RowKey row = rowKey(placement.sourcePos());
            int rowPairDepthDelta = pairDepthDelta.getOrDefault(row, 0);
            boolean verticalSupport = hasVerticalTransitionSupport(placementsByRow, row);
            if (rowPairDepthDelta <= MAX_SOFT_WRAP_PAIR_DELTA || !verticalSupport) {
                ShapeChoice softened = softenChoice(row, choice.layerHint());
                ShapePlacement softenedPlacement = new ShapePlacement(placement.sourcePos(), placement.targetPos(), softened);
                shapePlacements.put(entry.getKey(), softenedPlacement);
                placementsByRow.put(row, softenedPlacement);
            }
        }
    }

    private boolean isTransitionIntent(ConquestBlockResolver.ShapeIntent intent) {
        return intent == ConquestBlockResolver.ShapeIntent.STEP_TRANSITION_LEFT
                || intent == ConquestBlockResolver.ShapeIntent.STEP_TRANSITION_RIGHT;
    }

    private boolean hasVerticalTransitionSupport(Map<RowKey, ShapePlacement> placementsByRow, RowKey row) {
        boolean topEdge = !rowsByY.containsKey(row.y() + 1);
        boolean bottomEdge = !rowsByY.containsKey(row.y() - 1);
        if (topEdge || bottomEdge) {
            return true;
        }
        ShapePlacement above = placementsByRow.get(new RowKey(row.y() + 1, row.tangent()));
        if (above != null && isTransitionIntent(above.choice().intent())) {
            return true;
        }
        ShapePlacement below = placementsByRow.get(new RowKey(row.y() - 1, row.tangent()));
        return below != null && isTransitionIntent(below.choice().intent());
    }

    private ShapeChoice softenChoice(RowKey row, int layerHint) {
        int delta = targetDelta.getOrDefault(row, 0);
        if (delta <= 0) {
            return new ShapeChoice(ConquestBlockResolver.ShapeIntent.FLAT_SHAVE, dominantFace, layerHint);
        }
        return new ShapeChoice(ConquestBlockResolver.ShapeIntent.PARTIAL_SHAVE, dominantFace, layerHint);
    }

    /**
     * Layer 3 is the hand-built reference's dominant thickness — every
     * vertical_slab and vertical_quarter in the 0°/5°/10° blueprint variants
     * uses layer=3 with extension_toggle=false. Default every placement there;
     * the old layer-4 default was an assumption that decoding the blueprint
     * palette disproved.
     */
    private int inferLayerHint(RowKey row) {
        return ConquestBlockResolver.DEFAULT_VERTICAL_LAYER;
    }

    private List<Integer> groupedStructuralAnchors(TreeMap<Integer, Integer> slice) {
        List<Integer> rawAnchors = slice.keySet().stream()
                .filter(this::isStructuralAnchorBand)
                .toList();
        List<Integer> grouped = new ArrayList<>();
        if (rawAnchors.isEmpty()) {
            return grouped;
        }

        List<Integer> cluster = new ArrayList<>();
        Integer last = null;
        for (Integer anchor : rawAnchors) {
            if (last == null || anchor - last <= STRUCTURAL_ANCHOR_GROUP_GAP) {
                cluster.add(anchor);
            } else {
                grouped.add(selectClusterRepresentative(cluster));
                cluster = new ArrayList<>();
                cluster.add(anchor);
            }
            last = anchor;
        }
        if (!cluster.isEmpty()) {
            grouped.add(selectClusterRepresentative(cluster));
        }
        return grouped;
    }

    private void buildStructuralAnchors() {
        structuralAnchors.clear();
        TreeMap<Integer, Integer> aggregate = new TreeMap<>();
        for (Map.Entry<Integer, Integer> entry : tangentCoverage.entrySet()) {
            if (isStructuralAnchorBand(entry.getKey())) {
                aggregate.put(entry.getKey(), entry.getValue());
            }
        }
        if (aggregate.isEmpty()) {
            return;
        }

        structuralAnchors.addAll(groupedStructuralAnchors(aggregate));
    }

    /**
     * Discovers tangent columns that appear as local rib peaks across many Y
     * slices. Using these globally-stable positions (instead of per-slice local
     * peaks) keeps anchors aligned vertically, so rotation-induced depth steps
     * land at the same X for every row — eliminating the horizontal stripe
     * artifact caused by per-row anchor drift.
     */
    private void findGlobalRibTangents() {
        globalRibTangents.clear();
        Map<Integer, Integer> peakCountByTangent = new HashMap<>();
        int validSliceCount = 0;
        for (TreeMap<Integer, Integer> slice : rowsByY.values()) {
            if (slice.size() < MIN_Y_SLICE_COVERAGE) continue;
            validSliceCount++;
            int first = slice.firstKey();
            int last = slice.lastKey();
            for (Map.Entry<Integer, Integer> entry : slice.entrySet()) {
                int tangent = entry.getKey();
                if (tangent == first || tangent == last) continue;
                int depth = entry.getValue();
                Integer leftKey = slice.lowerKey(tangent);
                Integer rightKey = slice.higherKey(tangent);
                if (leftKey == null || rightKey == null) continue;
                if (tangent - leftKey > 2 || rightKey - tangent > 2) continue;
                int leftP = outwardDistance(depth, slice.get(leftKey));
                int rightP = outwardDistance(depth, slice.get(rightKey));
                if ((leftP > 0 && rightP >= 0) || (rightP > 0 && leftP >= 0)) {
                    peakCountByTangent.merge(tangent, 1, Integer::sum);
                }
            }
        }
        if (validSliceCount == 0) return;
        int threshold = Math.max(3, (int) Math.ceil(validSliceCount * GLOBAL_RIB_MIN_RATIO));
        List<Integer> candidates = new ArrayList<>();
        for (Map.Entry<Integer, Integer> entry : peakCountByTangent.entrySet()) {
            if (entry.getValue() >= threshold) {
                candidates.add(entry.getKey());
            }
        }
        Collections.sort(candidates);
        if (candidates.isEmpty()) return;

        List<Integer> cluster = new ArrayList<>();
        Integer previous = null;
        for (int tangent : candidates) {
            if (previous == null || tangent - previous <= STRUCTURAL_ANCHOR_GROUP_GAP) {
                cluster.add(tangent);
            } else {
                globalRibTangents.add(selectGlobalRibRepresentative(cluster, peakCountByTangent));
                cluster = new ArrayList<>();
                cluster.add(tangent);
            }
            previous = tangent;
        }
        if (!cluster.isEmpty()) {
            globalRibTangents.add(selectGlobalRibRepresentative(cluster, peakCountByTangent));
        }
    }

    private int selectGlobalRibRepresentative(List<Integer> cluster, Map<Integer, Integer> counts) {
        int best = cluster.get(0);
        int bestCount = counts.getOrDefault(best, 0);
        for (int tangent : cluster) {
            int count = counts.getOrDefault(tangent, 0);
            if (count > bestCount) {
                best = tangent;
                bestCount = count;
            }
        }
        return best;
    }

    /**
     * Anchors for a Y slice = the global rib tangents that exist in this slice,
     * bracketed by the slice's first and last tangent. Because global rib
     * tangents are stable across slices, the same rib columns recur at the
     * same X for every row, making depth transitions form clean vertical lines
     * instead of zigzag stripes.
     */
    private List<Integer> findSliceAnchors(TreeMap<Integer, Integer> slice) {
        if (slice.isEmpty()) {
            return List.of();
        }

        List<Integer> anchors = new ArrayList<>();
        int first = slice.firstKey();
        int last = slice.lastKey();
        anchors.add(first);
        for (int tangent : globalRibTangents) {
            if (tangent > first && tangent < last && slice.containsKey(tangent)) {
                anchors.add(tangent);
            }
        }
        if (last != first) {
            anchors.add(last);
        }
        Collections.sort(anchors);
        List<Integer> deduped = new ArrayList<>();
        Integer previous = null;
        for (int anchor : anchors) {
            if (previous == null || anchor != previous) {
                deduped.add(anchor);
                previous = anchor;
            }
        }
        return deduped;
    }

    /**
     * Median depth at a given anchor tangent across ±(Y_QUANTIZATION_BAND/2)
     * neighboring Y rows. Smooths row-to-row depth flicker so target depths are
     * stable across a 3-row Y band — same rows that zigzag between transition
     * and flat now land on one consistent target.
     */
    private int medianAnchorDepthAcrossYBand(int tangent, int y) {
        int halfBand = Y_QUANTIZATION_BAND / 2;
        List<Integer> depths = new ArrayList<>();
        for (int dy = -halfBand; dy <= halfBand; dy++) {
            TreeMap<Integer, Integer> neighbor = rowsByY.get(y + dy);
            if (neighbor == null) continue;
            Integer depth = neighbor.get(tangent);
            if (depth != null) depths.add(depth);
        }
        if (depths.isEmpty()) {
            TreeMap<Integer, Integer> current = rowsByY.get(y);
            Integer fallback = current != null ? current.get(tangent) : null;
            return fallback != null ? fallback : 0;
        }
        Collections.sort(depths);
        return depths.get(depths.size() / 2);
    }

    private Integer resolveActualDepth(TreeMap<Integer, Integer> slice, int tangent) {
        Integer direct = slice.get(tangent);
        if (direct != null) {
            return direct;
        }

        Map.Entry<Integer, Integer> floor = slice.floorEntry(tangent);
        Map.Entry<Integer, Integer> ceil = slice.ceilingEntry(tangent);
        if (floor == null && ceil == null) {
            return null;
        }
        if (floor == null) {
            return ceil.getValue();
        }
        if (ceil == null) {
            return floor.getValue();
        }
        return Math.abs(tangent - floor.getKey()) <= Math.abs(ceil.getKey() - tangent)
                ? floor.getValue()
                : ceil.getValue();
    }

    private int selectClusterRepresentative(List<Integer> cluster) {
        int best = cluster.get(0);
        int bestScore = Integer.MIN_VALUE;
        for (int tangent : cluster) {
            BandType type = bandTypeByTangent.getOrDefault(tangent, BandType.INFILL);
            int score = switch (type) {
                case BUTTRESS -> 1000;
                case MAJOR_RIB -> 100;
                case MINOR_RIB, INFILL -> 0;
            };
            score += strongProminentRowsByTangent.getOrDefault(tangent, 0) * 10;
            score += prominentRowsByTangent.getOrDefault(tangent, 0);
            score += maxRunByTangent.getOrDefault(tangent, 0);
            if (score > bestScore) {
                best = tangent;
                bestScore = score;
            }
        }
        return best;
    }

    private boolean isStructuralAnchorBand(int tangent) {
        BandType type = bandTypeByTangent.getOrDefault(tangent, BandType.INFILL);
        return type == BandType.BUTTRESS || type == BandType.MAJOR_RIB;
    }

    private boolean isPanelDetailBand(int tangent) {
        BandType type = bandTypeByTangent.getOrDefault(tangent, BandType.INFILL);
        return type == BandType.INFILL || type == BandType.MINOR_RIB;
    }

    /**
     * Target depth for a given infill tangent — linearly interpolates from
     * leftAnchor's depth to rightAnchor's depth and rounds to the nearest
     * integer. This guarantees that the staircase between two anchors fully
     * traverses their depth delta, so rotated walls get clean per-rib steps
     * instead of a squashed staircase that never reaches the far anchor.
     */
    private int steppedTargetDepth(int leftAnchor, int rightAnchor, int leftDepth, int rightDepth, int tangent) {
        if (leftDepth == rightDepth) {
            return leftDepth;
        }
        int fullWidth = rightAnchor - leftAnchor;
        if (fullWidth <= 0) {
            return leftDepth;
        }
        int offset = tangent - leftAnchor;
        double t = offset / (double) fullWidth;
        return (int) Math.round(leftDepth + t * (rightDepth - leftDepth));
    }

    /**
     * Step index is just the target depth itself — buildShapeChoice only
     * compares adjacent tangent's indices for equality, so any monotonic
     * function of depth works.
     */
    private int stepIndex(int leftAnchor, int rightAnchor, int tangent, int leftDepth, int rightDepth) {
        return steppedTargetDepth(leftAnchor, rightAnchor, leftDepth, rightDepth, tangent);
    }

    private RowKey rowKey(BlockPos pos) {
        return switch (dominantFace) {
            case NORTH, SOUTH -> new RowKey(pos.getY(), pos.getX());
            case EAST, WEST -> new RowKey(pos.getY(), pos.getZ());
            default -> throw new IllegalStateException("Unexpected dominant face: " + dominantFace);
        };
    }

    private BlockPos blockPosFor(RowKey row, int depth) {
        return switch (dominantFace) {
            case NORTH, SOUTH -> new BlockPos(row.tangent(), row.y(), depth);
            case EAST, WEST -> new BlockPos(depth, row.y(), row.tangent());
            default -> throw new IllegalStateException("Unexpected dominant face: " + dominantFace);
        };
    }

    private int depthFor(BlockPos pos) {
        return switch (dominantFace) {
            case NORTH, SOUTH -> pos.getZ();
            case EAST, WEST -> pos.getX();
            default -> throw new IllegalStateException("Unexpected dominant face: " + dominantFace);
        };
    }

    private int pickMoreOutward(int a, int b) {
        return isMoreOutward(a, b) ? a : b;
    }

    private boolean isMoreOutward(int candidate, int reference) {
        return switch (dominantFace) {
            case NORTH, WEST -> candidate < reference;
            case SOUTH, EAST -> candidate > reference;
            default -> false;
        };
    }

    private int inwardDelta(int actual, int target) {
        return switch (dominantFace) {
            case NORTH, WEST -> actual - target;
            case SOUTH, EAST -> target - actual;
            default -> 0;
        };
    }

    private int outwardDistance(int current, int reference) {
        return switch (dominantFace) {
            case NORTH, WEST -> reference - current;
            case SOUTH, EAST -> current - reference;
            default -> 0;
        };
    }

    private Direction negativeTangent() {
        return switch (dominantFace) {
            case NORTH, SOUTH -> Direction.WEST;
            case EAST, WEST -> Direction.NORTH;
            default -> Direction.NORTH;
        };
    }

    private Direction positiveTangent() {
        return switch (dominantFace) {
            case NORTH, SOUTH -> Direction.EAST;
            case EAST, WEST -> Direction.SOUTH;
            default -> Direction.SOUTH;
        };
    }

    private void flushRun(Integer tangent, Integer runStartY, Integer runEndY) {
        if (tangent == null || runStartY == null || runEndY == null) {
            return;
        }
        int runLength = runEndY - runStartY + 1;
        maxRunByTangent.merge(tangent, runLength, Math::max);
    }

    private record RowKey(int y, int tangent) {
    }

    private record SpanReconstruction(
            int y,
            int leftAnchor,
            int rightAnchor,
            int width,
            int leftDepth,
            int rightDepth,
            int stepBands,
            int activeColumns,
            int flatShaves,
            int leftTransitions,
            int rightTransitions,
            int adjustedColumns
    ) {
    }

    public record ShapeChoice(ConquestBlockResolver.ShapeIntent intent, Direction facing, int layerHint) {
    }

    public record ShapePlacement(BlockPos sourcePos, BlockPos targetPos, ShapeChoice choice) {
    }

    private enum BandType {
        MAJOR_RIB,
        MINOR_RIB,
        INFILL,
        BUTTRESS
    }
}
