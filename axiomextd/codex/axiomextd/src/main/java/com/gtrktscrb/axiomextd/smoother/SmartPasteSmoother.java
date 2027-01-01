package com.gtrktscrb.axiomextd.smoother;

import com.gtrktscrb.axiomextd.AxiomExtdMod;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import com.moulberry.axiom.clipboard.Clipboard;
import com.moulberry.axiom.clipboard.ClipboardObject;
import com.moulberry.axiomclientapi.regions.BlockRegion;
import com.moulberry.axiomclientapi.service.RegionProvider;
import com.moulberry.axiomclientapi.service.ToolService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;

public final class SmartPasteSmoother {

    private static final double HALF_STEP_COLUMN_MIN_DISCOVERY_COVERAGE = 0.55;
    private static final double HALF_STEP_COLUMN_MIN_INTERIOR_RATIO = 0.60;
    private static final double HALF_STEP_COLUMN_MAX_TERMINAL_RATIO = 0.35;
    private static final int HALF_STEP_COLUMN_MIN_RUN = 6;
    private static final int HALF_STEP_COLUMN_GAP_FILL_LIMIT = 1;
    private static final int HALF_STEP_COLUMN_EXTENSION_GAP_LIMIT = 1;
    private static final int HALF_STEP_COLUMN_MAX_EXTENSION_ROWS = 14;
    private static final double HALF_STEP_COLUMN_MAX_PROTECTED_RATIO = 0.20;
    private static final int HALF_STEP_COLUMN_INFERRED_MIN_ROWS = 12;
    private static final int HALF_STEP_COLUMN_MAX_INFERRED_PER_GAP = 3;

    private SmartPasteSmoother() {
    }

    public static boolean smoothActivePlacementIfArmed() {
        if (!SmartPasteSession.beginApply()) {
            return false;
        }

        try {
            PlacementSnapshot placementSnapshot = PlacementStateReader.snapshot();
            ClipboardObject clipboard = Clipboard.INSTANCE.getClipboard();
            AxiomExtdMod.LOGGER.info(
                    "Placement snapshot: placing={}, lastTarget={}, gizmoTarget={}, gizmoRotation={}, partialRotationMatrix={}, clipboardPreferredYaw={}",
                    placementSnapshot.placing(),
                    placementSnapshot.lastTargetPosition(),
                    placementSnapshot.gizmoTargetVec(),
                    placementSnapshot.gizmoRotation(),
                    placementSnapshot.partialRotationMatrix(),
                    clipboard != null ? Float.toString(clipboard.preferredYaw()) : "n/a"
            );

            Object region = PlacementBridge.getBlockRegion();
            if (region == null) {
                AxiomExtdMod.LOGGER.warn("Smart Paste hook found no active placement region");
                return false;
            }

            Map<BlockPos, BlockState> blocks = RegionExtraction.extract(region);
            Map<BlockPos, BlockState> clipboardBlocks = ClipboardAccessor.getBlocks();
            if (blocks.isEmpty()) {
                AxiomExtdMod.LOGGER.warn("Smart Paste hook extracted no transformed placement blocks");
                return false;
            }
            AxiomExtdMod.LOGGER.info("Smart Paste hook extracted {} transformed placement blocks", blocks.size());

            SmoothedResult smoothedResult = buildSmoothedRegion(blocks, clipboardBlocks);
            if (smoothedResult.axisAlignedPlacement() && smoothedResult.replacements() == 0) {
                logAxisAlignedClipboardDiff(clipboardBlocks, blocks);
                AxiomExtdMod.LOGGER.info(
                        "Smart Paste replacing axis-aligned placement with an exact rebuilt region because smoothing produced no substitutions"
                );
            }
            Object smoothed = smoothedResult.region();
            if (smoothed == null) {
                AxiomExtdMod.LOGGER.warn("Smart Paste hook could not build a replacement placement region");
                return false;
            }
            logRebuiltRegionDiff(blocks, smoothed);

            if (pushDirectBlockRegionChange(smoothedResult.blocks(), placementSnapshot)) {
                AxiomExtdMod.LOGGER.info(
                        "Smart Paste hook direct-committed the smoothed region and is canceling Axiom's normal paste"
                );
                return true;
            }

            AxiomExtdMod.LOGGER.warn(
                    "Smart Paste direct commit was unavailable; falling back to replacing the active placement before Axiom commits"
            );
            if (!PlacementBridge.replacePlacement(smoothed, "Smart Paste")) {
                AxiomExtdMod.LOGGER.warn("Smart Paste hook could not replace the active Axiom placement");
                return false;
            }
            logPostReplaceActiveRegionDiff(blocks);

            AxiomExtdMod.LOGGER.info(
                    "Smart Paste hook replaced the active placement with a smoothed region (letting Axiom commit the world write)"
            );
            return false;
        } finally {
            SmartPasteSession.endApply();
        }
    }

    private static SmoothedResult buildSmoothedRegion(Map<BlockPos, BlockState> blocks, Map<BlockPos, BlockState> clipboardBlocks) {
        Map<BlockPos, BlockState> working = new HashMap<>(blocks);
        WallSurfaceAnalyzer surfaceAnalyzer = new WallSurfaceAnalyzer(working);
        ClipboardObject clipboard = Clipboard.INSTANCE.getClipboard();
        Float preferredYaw = clipboard != null ? clipboard.preferredYaw() : null;
        boolean axisAlignedPlacement = isNearAxisAlignedPlacement(working, clipboardBlocks);
        int replacements = 0;
        int contourCandidates = 0;
        Map<String, Integer> replacementBlockCounts = new HashMap<>();

        int loggedSpans = 0;
        for (String spanSummary : surfaceAnalyzer.spanSummaries()) {
            if (loggedSpans >= 40) {
                AxiomExtdMod.LOGGER.info("Smart Paste span reconstruction log truncated after {} spans", loggedSpans);
                break;
            }
            AxiomExtdMod.LOGGER.info("Smart Paste span reconstruction: {}", spanSummary);
            loggedSpans++;
        }

        NeighborhoodVariantPlanner.Plan neighborhoodPlan = NeighborhoodVariantPlanner.plan(
                working,
                surfaceAnalyzer.shapePlacements().values(),
                surfaceAnalyzer.dominantFace(),
                preferredYaw
        );
        contourCandidates = neighborhoodPlan.candidateCount();
        for (Map.Entry<BlockPos, BlockState> entry : neighborhoodPlan.replacements().entrySet()) {
            BlockPos sourcePos = entry.getKey();
            BlockState original = working.get(sourcePos);
            BlockState smoothed = entry.getValue();
            if (original == null || smoothed == null || smoothed.equals(original)) {
                continue;
            }
            // Keep the existing rotated shell position and only swap the block
            // state. Moving blocks to the target depth was creating cavities
            // and floating fragments instead of wrapping the current surface.
            working.put(sourcePos, smoothed);
            recordReplacement(replacementBlockCounts, smoothed);
            replacements++;
        }
        if (contourCandidates > 0) {
            AxiomExtdMod.LOGGER.info(
                    "Smart Paste neighborhood plan: rotationOffset={}deg, geometryOffset={}deg, yawOffset={}deg, candidates={}, replacements={}, modeCounts={}, formCounts={}, layerCounts={}",
                    String.format(java.util.Locale.ROOT, "%.2f", neighborhoodPlan.rotationOffset()),
                    String.format(java.util.Locale.ROOT, "%.2f", neighborhoodPlan.geometryOffset()),
                    String.format(java.util.Locale.ROOT, "%.2f", neighborhoodPlan.yawOffset()),
                    neighborhoodPlan.candidateCount(),
                    replacements,
                    neighborhoodPlan.modeCounts(),
                    neighborhoodPlan.formCounts(),
                    neighborhoodPlan.layerCounts()
            );
        }

        if (!axisAlignedPlacement && surfaceAnalyzer.dominantFace() != null) {
            HalfStepBandResult halfStepBandResult = applyVerticalHalfStepBandPass(
                    working,
                    surfaceAnalyzer,
                    replacementBlockCounts
            );
            AxiomExtdMod.LOGGER.info(
                    "Smart Paste vertical half-step band pass added {} layer-3 face slabs across {} faces (yBand={}, candidates={}, columns={}/{}, inferredColumns={}, inferredRows={}, gapFilled={}, extendedDown={}, skippedExisting={}, skippedUnsupported={}, skippedProtected={}, skippedYBand={}, rejectedShortColumn={}, rejectedTerminalColumn={}, rejectedWeakLateral={}, rejectedProtectedColumn={})",
                    halfStepBandResult.added(),
                    halfStepBandResult.faces(),
                    surfaceAnalyzer.halfStepBandYRangeSummary(),
                    halfStepBandResult.candidates(),
                    halfStepBandResult.acceptedColumns(),
                    halfStepBandResult.candidateColumns(),
                    halfStepBandResult.inferredColumns(),
                    halfStepBandResult.inferredRows(),
                    halfStepBandResult.gapFilled(),
                    halfStepBandResult.extendedDown(),
                    halfStepBandResult.skippedExisting(),
                    halfStepBandResult.skippedUnsupported(),
                    halfStepBandResult.skippedProtected(),
                    halfStepBandResult.skippedYBand(),
                    halfStepBandResult.rejectedShortColumn(),
                    halfStepBandResult.rejectedTerminalColumn(),
                    halfStepBandResult.rejectedWeakLateral(),
                    halfStepBandResult.rejectedProtectedColumn()
            );
            if (halfStepBandResult.added() > 0) {
                replacements += halfStepBandResult.added();
            }
        }

        if (contourCandidates == 0) {
            int fallbackCandidates = 0;
            int fallbackReplacements = 0;
            int rejectedIsolatedStep = 0;
            int rejectedNonConquest = 0;
            Direction dominantFace = surfaceAnalyzer.dominantFace();
            if (!axisAlignedPlacement) {
                Map<BlockPos, EdgeProfile> edgeProfiles = new EdgeDetector(working).detect();
                for (Map.Entry<BlockPos, EdgeProfile> entry : edgeProfiles.entrySet()) {
                    BlockPos pos = entry.getKey();
                    BlockState original = working.get(pos);
                    if (original == null) {
                        continue;
                    }
                    EdgeProfile profile = entry.getValue();
                    if (!isFallbackWallSkinCandidate(profile, dominantFace)) {
                        continue;
                    }
                    if (!surfaceAnalyzer.isFallbackEligible(pos)) {
                        continue;
                    }
                    if (!ConquestFamily.isConquest(original)) {
                        rejectedNonConquest++;
                        continue;
                    }
                    if (!hasWallSurfaceContinuity(working, edgeProfiles, pos, dominantFace)) {
                        rejectedIsolatedStep++;
                        continue;
                    }
                    fallbackCandidates++;
                    BlockState smoothed = ConquestBlockResolver.resolveFallback(original, profile, dominantFace);
                    if (smoothed != null) {
                        working.put(pos, smoothed);
                        recordReplacement(replacementBlockCounts, smoothed);
                        fallbackReplacements++;
                    }
                }
            }
            AxiomExtdMod.LOGGER.info(
                    "Smart Paste exposed-edge fallback saw {} edge candidates and applied {} substitutions (preferredYaw={}, axisAlignedSkip={}, rejectedIsolatedStep={}, rejectedNonConquest={})",
                    fallbackCandidates,
                    fallbackReplacements,
                    preferredYaw,
                    axisAlignedPlacement,
                    rejectedIsolatedStep,
                    rejectedNonConquest
            );
            replacements += fallbackReplacements;
            contourCandidates += fallbackCandidates;
        }

        AxiomExtdMod.LOGGER.info(
                "Smart Paste detected dominantFace={}, bandCounts={}, anchorCounts={}, spanWidths={}, verticalCoverage={}, targetAdjustedRows={}, shapeIntentCounts={}, {} contour candidates, and applied {} smoothing substitutions",
                surfaceAnalyzer.dominantFace(),
                surfaceAnalyzer.bandCounts(),
                surfaceAnalyzer.anchorCounts(),
                surfaceAnalyzer.spanWidthSummary(),
                surfaceAnalyzer.verticalCoverageSummary(),
                surfaceAnalyzer.targetAdjustedRows(),
                surfaceAnalyzer.shapeIntentCounts(),
                contourCandidates,
                replacements
        );
        AxiomExtdMod.LOGGER.info("Smart Paste span rejection breakdown: {}", surfaceAnalyzer.spanRejectionSummary());
        if (!replacementBlockCounts.isEmpty()) {
            AxiomExtdMod.LOGGER.info("Smart Paste replacement block summary: {}", summarizeReplacementCounts(replacementBlockCounts));
        }

        return new SmoothedResult(PlacementBridge.createChunkedBlockRegion(working), working, replacements, axisAlignedPlacement);
    }

    /**
     * The hand-built references do not make the 5/10/15 degree cadence by
     * shaving the backing full block. They leave the inward column intact and
     * add a thin outward-facing vertical slab into the empty outer gap between
     * adjacent depth columns on each exposed face. That creates a real
     * half-step band instead of a hidden side-facing substitution.
     */
    private static HalfStepBandResult applyVerticalHalfStepBandPass(
            Map<BlockPos, BlockState> working,
            WallSurfaceAnalyzer surfaceAnalyzer,
            Map<String, Integer> replacementBlockCounts
    ) {
        Direction dominantFace = surfaceAnalyzer.dominantFace();
        if (dominantFace == null || !dominantFace.getAxis().isHorizontal()) {
            return HalfStepBandResult.empty();
        }

        int added = 0;
        int candidateCount = 0;
        int skippedExisting = 0;
        int skippedUnsupported = 0;
        int skippedProtected = 0;
        int skippedYBand = 0;
        int faces = 0;
        int candidateColumns = 0;
        int acceptedColumns = 0;
        int rejectedShortColumn = 0;
        int rejectedTerminalColumn = 0;
        int rejectedWeakLateral = 0;
        int rejectedProtectedColumn = 0;
        int gapFilled = 0;
        int extendedDown = 0;
        int inferredColumns = 0;
        int inferredRows = 0;
        Set<BlockPos> filled = new HashSet<>();
        for (Direction face : new Direction[]{dominantFace, dominantFace.getOpposite()}) {
            Map<Integer, TreeMap<Integer, Integer>> contourByY = frontContourByY(working, face);
            Map<StepColumnKey, TreeMap<Integer, StepBandCandidate>> allColumns = new HashMap<>();
            Map<StepColumnKey, TreeMap<Integer, StepBandCandidate>> discoveryColumns = new HashMap<>();
            Set<Integer> discoveryRows = new HashSet<>();
            int faceSkippedYBand = 0;
            int faceRawCandidates = 0;
            for (Map.Entry<Integer, TreeMap<Integer, Integer>> yEntry : contourByY.entrySet()) {
                int y = yEntry.getKey();
                TreeMap<Integer, Integer> contour = yEntry.getValue();
                boolean discoveryRow = surfaceAnalyzer.isHalfStepBandY(y);
                if (discoveryRow) {
                    discoveryRows.add(y);
                }
                Integer previousTangent = null;
                Integer previousDepth = null;
                for (Map.Entry<Integer, Integer> rowEntry : contour.entrySet()) {
                    int tangent = rowEntry.getKey();
                    int depth = rowEntry.getValue();
                    if (previousTangent != null
                            && tangent == previousTangent + 1
                            && previousDepth != null
                            && previousDepth.intValue() != depth) {
                        StepBandCandidate candidate = buildStepBandCandidate(
                                y,
                                previousTangent,
                                previousDepth,
                                tangent,
                                depth,
                                face
                        );
                        if (candidate != null) {
                            StepColumnKey columnKey = candidate.columnKey();
                            allColumns.computeIfAbsent(columnKey, ignored -> new TreeMap<>()).put(y, candidate);
                            if (!discoveryRow) {
                                skippedYBand++;
                                faceSkippedYBand++;
                            } else if (surfaceAnalyzer.isFallbackEligible(candidate.fillerPos())) {
                                discoveryColumns.computeIfAbsent(columnKey, ignored -> new TreeMap<>()).put(y, candidate);
                                faceRawCandidates++;
                            }
                        }
                    }
                    previousTangent = tangent;
                    previousDepth = depth;
                }
            }

            FaceHalfStepStats stats = new FaceHalfStepStats();
            List<AcceptedStepColumn> acceptedStepColumns = new ArrayList<>();
            int minDiscoveryRows = Math.max(
                    HALF_STEP_COLUMN_MIN_RUN,
                    (int) Math.ceil(discoveryRows.size() * HALF_STEP_COLUMN_MIN_DISCOVERY_COVERAGE)
            );
            for (Map.Entry<StepColumnKey, TreeMap<Integer, StepBandCandidate>> columnEntry : discoveryColumns.entrySet()) {
                StepColumnKey columnKey = columnEntry.getKey();
                TreeMap<Integer, StepBandCandidate> discoveryByY = columnEntry.getValue();
                StepColumnEvaluation evaluation = evaluateStepColumn(working, columnKey, discoveryByY, contourByY);
                stats.candidateColumns++;
                String decision = "accepted";
                if (evaluation.candidateCount() < minDiscoveryRows || evaluation.longestRun() < HALF_STEP_COLUMN_MIN_RUN) {
                    stats.rejectedShortColumn++;
                    decision = "rejected_short";
                    logStepColumnDecision(face, columnKey, discoveryByY, evaluation, decision);
                    continue;
                }
                if (evaluation.terminalRatio() > HALF_STEP_COLUMN_MAX_TERMINAL_RATIO) {
                    stats.rejectedTerminalColumn++;
                    decision = "rejected_terminal";
                    logStepColumnDecision(face, columnKey, discoveryByY, evaluation, decision);
                    continue;
                }
                if (evaluation.interiorRatio() < HALF_STEP_COLUMN_MIN_INTERIOR_RATIO) {
                    stats.rejectedWeakLateral++;
                    decision = "rejected_weak_lateral";
                    logStepColumnDecision(face, columnKey, discoveryByY, evaluation, decision);
                    continue;
                }
                if (evaluation.protectedRatio() > HALF_STEP_COLUMN_MAX_PROTECTED_RATIO) {
                    stats.rejectedProtectedColumn++;
                    decision = "rejected_protected";
                    logStepColumnDecision(face, columnKey, discoveryByY, evaluation, decision);
                    continue;
                }

                stats.acceptedColumns++;
                acceptedStepColumns.add(new AcceptedStepColumn(columnKey, discoveryByY));
                logStepColumnDecision(face, columnKey, discoveryByY, evaluation, decision);
                for (StepBandCandidate candidate : discoveryByY.values()) {
                    StepPlacementOutcome outcome = placeStepBandCandidate(
                            working,
                            candidate,
                            replacementBlockCounts,
                            filled,
                            true
                    );
                    stats.record(outcome);
                }

                fillSmallColumnGaps(
                        working,
                        columnKey,
                        discoveryByY,
                        contourByY,
                        replacementBlockCounts,
                        filled,
                        stats
                );

                extendColumnDownward(
                        working,
                        columnKey,
                        allColumns.getOrDefault(columnKey, new TreeMap<>()),
                        discoveryByY,
                        contourByY,
                        surfaceAnalyzer,
                        replacementBlockCounts,
                        filled,
                        stats
                );
            }

            inferMissingHalfStepColumns(
                    working,
                    face,
                    acceptedStepColumns,
                    contourByY,
                    discoveryRows,
                    surfaceAnalyzer,
                    replacementBlockCounts,
                    filled,
                    stats
            );

            added += stats.added;
            skippedExisting += stats.skippedExisting;
            skippedUnsupported += stats.skippedUnsupported;
            skippedProtected += stats.skippedProtected;
            faces++;
            candidateCount += faceRawCandidates;
            if (!discoveryColumns.isEmpty() || faceSkippedYBand > 0) {
                AxiomExtdMod.LOGGER.info(
                        "Smart Paste vertical half-step face pass: face={}, added={}, candidates={}, columns={}/{}, inferredColumns={}, inferredRows={}, discoveryRows={}, minRows={}, gapFilled={}, extendedDown={}, skippedExisting={}, skippedUnsupported={}, skippedProtected={}, skippedYBand={}, rejectedShortColumn={}, rejectedTerminalColumn={}, rejectedWeakLateral={}, rejectedProtectedColumn={}",
                        face,
                        stats.added,
                        faceRawCandidates,
                        stats.acceptedColumns,
                        stats.candidateColumns,
                        stats.inferredColumns,
                        stats.inferredRows,
                        discoveryRows.size(),
                        minDiscoveryRows,
                        stats.gapFilled,
                        stats.extendedDown,
                        stats.skippedExisting,
                        stats.skippedUnsupported,
                        stats.skippedProtected,
                        faceSkippedYBand,
                        stats.rejectedShortColumn,
                        stats.rejectedTerminalColumn,
                        stats.rejectedWeakLateral,
                        stats.rejectedProtectedColumn
                );
            }
            candidateColumns += stats.candidateColumns;
            acceptedColumns += stats.acceptedColumns;
            rejectedShortColumn += stats.rejectedShortColumn;
            rejectedTerminalColumn += stats.rejectedTerminalColumn;
            rejectedWeakLateral += stats.rejectedWeakLateral;
            rejectedProtectedColumn += stats.rejectedProtectedColumn;
            gapFilled += stats.gapFilled;
            extendedDown += stats.extendedDown;
            inferredColumns += stats.inferredColumns;
            inferredRows += stats.inferredRows;
        }
        return new HalfStepBandResult(
                added,
                candidateCount,
                skippedExisting,
                skippedUnsupported,
                skippedProtected,
                skippedYBand,
                faces,
                candidateColumns,
                acceptedColumns,
                rejectedShortColumn,
                rejectedTerminalColumn,
                rejectedWeakLateral,
                rejectedProtectedColumn,
                gapFilled,
                extendedDown,
                inferredColumns,
                inferredRows
        );
    }

    private static StepColumnEvaluation evaluateStepColumn(
            Map<BlockPos, BlockState> working,
            StepColumnKey columnKey,
            TreeMap<Integer, StepBandCandidate> candidatesByY,
            Map<Integer, TreeMap<Integer, Integer>> contourByY
    ) {
        int interiorRows = 0;
        int terminalRows = 0;
        int protectedRows = 0;
        int longestRun = 0;
        int currentRun = 0;
        Integer previousY = null;
        for (Map.Entry<Integer, StepBandCandidate> entry : candidatesByY.entrySet()) {
            Integer y = entry.getKey();
            StepBandCandidate candidate = entry.getValue();
            TreeMap<Integer, Integer> row = contourByY.get(y);
            if (hasLateralSupport(row, columnKey.tangent())) {
                interiorRows++;
            }
            if (isTerminalColumn(row, columnKey.tangent())) {
                terminalRows++;
            }
            if (isProtectedMotifZone(working, candidate)) {
                protectedRows++;
            }
            if (previousY != null && y == previousY + 1) {
                currentRun++;
            } else {
                currentRun = 1;
            }
            longestRun = Math.max(longestRun, currentRun);
            previousY = y;
        }

        int count = candidatesByY.size();
        double interiorRatio = count == 0 ? 0 : interiorRows / (double) count;
        double terminalRatio = count == 0 ? 1 : terminalRows / (double) count;
        double protectedRatio = count == 0 ? 1 : protectedRows / (double) count;
        return new StepColumnEvaluation(count, longestRun, interiorRatio, terminalRatio, protectedRatio);
    }

    private static void fillSmallColumnGaps(
            Map<BlockPos, BlockState> working,
            StepColumnKey columnKey,
            TreeMap<Integer, StepBandCandidate> discoveryByY,
            Map<Integer, TreeMap<Integer, Integer>> contourByY,
            Map<String, Integer> replacementBlockCounts,
            Set<BlockPos> filled,
            FaceHalfStepStats stats
    ) {
        if (discoveryByY.size() < 2) {
            return;
        }

        int minY = discoveryByY.firstKey();
        int maxY = discoveryByY.lastKey();
        int missingRun = 0;
        for (int y = minY; y <= maxY; y++) {
            if (discoveryByY.containsKey(y)) {
                missingRun = 0;
                continue;
            }
            missingRun++;
            if (missingRun > HALF_STEP_COLUMN_GAP_FILL_LIMIT) {
                continue;
            }

            TreeMap<Integer, Integer> row = contourByY.get(y);
            if (!hasLateralSupport(row, columnKey.tangent())) {
                continue;
            }
            if (!discoveryByY.containsKey(y - 1) || !discoveryByY.containsKey(y + 1)) {
                continue;
            }

            StepPlacementOutcome outcome = placeStepBandCandidate(
                    working,
                    buildColumnCandidateForY(columnKey, y),
                    replacementBlockCounts,
                    filled,
                    true
            );
            stats.record(outcome);
            if (outcome == StepPlacementOutcome.PLACED) {
                stats.gapFilled++;
            }
        }
    }

    private static void extendColumnDownward(
            Map<BlockPos, BlockState> working,
            StepColumnKey columnKey,
            TreeMap<Integer, StepBandCandidate> allByY,
            TreeMap<Integer, StepBandCandidate> discoveryByY,
            Map<Integer, TreeMap<Integer, Integer>> contourByY,
            WallSurfaceAnalyzer surfaceAnalyzer,
            Map<String, Integer> replacementBlockCounts,
            Set<BlockPos> filled,
            FaceHalfStepStats stats
    ) {
        if (discoveryByY.isEmpty()) {
            return;
        }

        int gapRun = 0;
        int extendedRows = 0;
        int y = discoveryByY.firstKey() - 1;
        while (extendedRows < HALF_STEP_COLUMN_MAX_EXTENSION_ROWS) {
            TreeMap<Integer, Integer> row = contourByY.get(y);
            if (row == null) {
                break;
            }
            StepBandCandidate candidate = allByY.get(y);
            if (candidate == null) {
                if (gapRun >= HALF_STEP_COLUMN_EXTENSION_GAP_LIMIT || !hasLateralSupport(row, columnKey.tangent())) {
                    break;
                }
                candidate = buildColumnCandidateForY(columnKey, y);
                gapRun++;
            } else {
                gapRun = 0;
            }

            if (!surfaceAnalyzer.isFallbackEligible(candidate.fillerPos())) {
                break;
            }
            if (!hasLateralSupport(row, columnKey.tangent()) || isTerminalColumn(row, columnKey.tangent())) {
                break;
            }

            StepPlacementOutcome outcome = placeStepBandCandidate(
                    working,
                    candidate,
                    replacementBlockCounts,
                    filled,
                    true
            );
            stats.record(outcome);
            if (outcome == StepPlacementOutcome.PLACED) {
                stats.extendedDown++;
                extendedRows++;
                y--;
                continue;
            }
            break;
        }
    }

    private static void inferMissingHalfStepColumns(
            Map<BlockPos, BlockState> working,
            Direction face,
            List<AcceptedStepColumn> acceptedColumns,
            Map<Integer, TreeMap<Integer, Integer>> contourByY,
            Set<Integer> discoveryRows,
            WallSurfaceAnalyzer surfaceAnalyzer,
            Map<String, Integer> replacementBlockCounts,
            Set<BlockPos> filled,
            FaceHalfStepStats stats
    ) {
        if (acceptedColumns.size() < 2 || discoveryRows.isEmpty()) {
            return;
        }

        List<AcceptedStepColumn> sorted = new ArrayList<>(acceptedColumns);
        sorted.sort(Comparator.comparingInt(column -> column.key().tangent()));
        int spacing = typicalColumnSpacing(sorted);
        if (spacing < 3) {
            return;
        }

        int minRows = Math.max(HALF_STEP_COLUMN_INFERRED_MIN_ROWS, (int) Math.ceil(discoveryRows.size() * 0.45));
        for (int i = 0; i < sorted.size() - 1; i++) {
            int leftTangent = sorted.get(i).key().tangent();
            int rightTangent = sorted.get(i + 1).key().tangent();
            int gap = rightTangent - leftTangent;
            if (gap < spacing * 2 - 1) {
                continue;
            }

            int inferredInGap = 0;
            for (int tangent = leftTangent + spacing; tangent < rightTangent; tangent += spacing) {
                if (inferredInGap >= HALF_STEP_COLUMN_MAX_INFERRED_PER_GAP) {
                    break;
                }
                if (hasAcceptedColumnNear(sorted, tangent)) {
                    continue;
                }

                TreeMap<Integer, StepBandCandidate> inferredByY = buildInferredColumnCandidates(
                        face,
                        tangent,
                        discoveryRows,
                        contourByY,
                        surfaceAnalyzer
                );
                if (inferredByY.size() < minRows) {
                    continue;
                }
                StepColumnKey inferredKey = inferredByY.firstEntry().getValue().columnKey();
                StepColumnEvaluation evaluation = evaluateStepColumn(working, inferredKey, inferredByY, contourByY);
                if (evaluation.longestRun() < HALF_STEP_COLUMN_MIN_RUN
                        || evaluation.interiorRatio() < HALF_STEP_COLUMN_MIN_INTERIOR_RATIO
                        || evaluation.terminalRatio() > HALF_STEP_COLUMN_MAX_TERMINAL_RATIO
                        || evaluation.protectedRatio() > HALF_STEP_COLUMN_MAX_PROTECTED_RATIO) {
                    logStepColumnDecision(face, inferredKey, inferredByY, evaluation, "inferred_rejected");
                    continue;
                }

                int placed = 0;
                for (StepBandCandidate candidate : inferredByY.values()) {
                    StepPlacementOutcome outcome = placeStepBandCandidate(
                            working,
                            candidate,
                            replacementBlockCounts,
                            filled,
                            true
                    );
                    stats.record(outcome);
                    if (outcome == StepPlacementOutcome.PLACED) {
                        placed++;
                    }
                }
                if (placed > 0) {
                    stats.inferredColumns++;
                    stats.inferredRows += placed;
                    inferredInGap++;
                    logStepColumnDecision(face, inferredKey, inferredByY, evaluation, "inferred_accepted");
                }
            }
        }
    }

    private static TreeMap<Integer, StepBandCandidate> buildInferredColumnCandidates(
            Direction face,
            int tangent,
            Set<Integer> discoveryRows,
            Map<Integer, TreeMap<Integer, Integer>> contourByY,
            WallSurfaceAnalyzer surfaceAnalyzer
    ) {
        Map<StepColumnKey, TreeMap<Integer, StepBandCandidate>> grouped = new HashMap<>();
        List<Integer> rows = new ArrayList<>(discoveryRows);
        Collections.sort(rows);
        for (Integer y : rows) {
            TreeMap<Integer, Integer> row = contourByY.get(y);
            if (row == null || !hasLateralSupport(row, tangent) || isTerminalColumn(row, tangent)) {
                continue;
            }
            Integer backingDepth = row.get(tangent);
            if (backingDepth == null) {
                continue;
            }
            int fillerDepth = stepDepthTowardOutward(backingDepth, face);
            StepColumnKey key = new StepColumnKey(face, tangent, fillerDepth);
            StepBandCandidate candidate = new StepBandCandidate(
                    key,
                    y,
                    blockPosFor(y, tangent, fillerDepth, face),
                    blockPosFor(y, tangent, backingDepth, face)
            );
            if (!surfaceAnalyzer.isFallbackEligible(candidate.fillerPos())) {
                continue;
            }
            grouped.computeIfAbsent(key, ignored -> new TreeMap<>()).put(y, candidate);
        }

        TreeMap<Integer, StepBandCandidate> best = new TreeMap<>();
        for (TreeMap<Integer, StepBandCandidate> candidateGroup : grouped.values()) {
            if (candidateGroup.size() > best.size()) {
                best = candidateGroup;
            }
        }
        return best;
    }

    private static int typicalColumnSpacing(List<AcceptedStepColumn> acceptedColumns) {
        List<Integer> gaps = new ArrayList<>();
        Integer previous = null;
        for (AcceptedStepColumn column : acceptedColumns) {
            int tangent = column.key().tangent();
            if (previous != null && tangent > previous) {
                gaps.add(tangent - previous);
            }
            previous = tangent;
        }
        if (gaps.isEmpty()) {
            return 0;
        }
        Collections.sort(gaps);
        int median = gaps.get(gaps.size() / 2);
        return Math.max(3, Math.min(5, median));
    }

    private static boolean hasAcceptedColumnNear(List<AcceptedStepColumn> acceptedColumns, int tangent) {
        for (AcceptedStepColumn column : acceptedColumns) {
            if (Math.abs(column.key().tangent() - tangent) <= 1) {
                return true;
            }
        }
        return false;
    }

    private static void logStepColumnDecision(
            Direction face,
            StepColumnKey columnKey,
            TreeMap<Integer, StepBandCandidate> candidatesByY,
            StepColumnEvaluation evaluation,
            String decision
    ) {
        if (candidatesByY.isEmpty()) {
            return;
        }
        AxiomExtdMod.LOGGER.info(
                "Smart Paste half-step column: face={}, tangent={}, fillerDepth={}, y={}..{}, count={}, longestRun={}, interior={}, terminal={}, protected={}, decision={}",
                face,
                columnKey.tangent(),
                columnKey.fillerDepth(),
                candidatesByY.firstKey(),
                candidatesByY.lastKey(),
                evaluation.candidateCount(),
                evaluation.longestRun(),
                String.format(java.util.Locale.ROOT, "%.2f", evaluation.interiorRatio()),
                String.format(java.util.Locale.ROOT, "%.2f", evaluation.terminalRatio()),
                String.format(java.util.Locale.ROOT, "%.2f", evaluation.protectedRatio()),
                decision
        );
    }

    private static StepPlacementOutcome placeStepBandCandidate(
            Map<BlockPos, BlockState> working,
            StepBandCandidate candidate,
            Map<String, Integer> replacementBlockCounts,
            Set<BlockPos> filled,
            boolean stopAtRidge
    ) {
        if (filled.contains(candidate.fillerPos())) {
            return StepPlacementOutcome.EXISTING;
        }
        BlockState existing = working.get(candidate.fillerPos());
        if (existing != null && !existing.isAir()) {
            return StepPlacementOutcome.EXISTING;
        }

        BlockState backing = working.get(candidate.backingPos());
        if (!ConquestFamily.isConquest(backing)) {
            return StepPlacementOutcome.UNSUPPORTED;
        }
        if (stopAtRidge && isProtectedMotifZone(working, candidate)) {
            return StepPlacementOutcome.PROTECTED;
        }

        BlockState filler = ConquestBlockResolver.resolveVariant(
                backing,
                ConquestBlockResolver.VariantForm.SLAB,
                candidate.columnKey().face(),
                3
        );
        if (filler == null) {
            return StepPlacementOutcome.UNSUPPORTED;
        }
        filler = ConquestBlockResolver.withLayer(filler, 3);

        working.put(candidate.fillerPos(), filler);
        filled.add(candidate.fillerPos());
        recordReplacement(replacementBlockCounts, filler);
        return StepPlacementOutcome.PLACED;
    }

    private static StepBandCandidate buildColumnCandidateForY(StepColumnKey columnKey, int y) {
        int backingDepth = stepDepthAwayFromOutward(columnKey.fillerDepth(), columnKey.face());
        return new StepBandCandidate(
                columnKey,
                y,
                blockPosFor(y, columnKey.tangent(), columnKey.fillerDepth(), columnKey.face()),
                blockPosFor(y, columnKey.tangent(), backingDepth, columnKey.face())
        );
    }

    private static boolean hasLateralSupport(TreeMap<Integer, Integer> row, int tangent) {
        if (row == null || row.isEmpty()) {
            return false;
        }
        Integer lower = row.lowerKey(tangent);
        Integer higher = row.higherKey(tangent);
        return lower != null && higher != null && tangent - lower <= 2 && higher - tangent <= 2;
    }

    private static boolean isTerminalColumn(TreeMap<Integer, Integer> row, int tangent) {
        if (row == null || row.isEmpty()) {
            return true;
        }
        Integer lower = row.lowerKey(tangent);
        Integer higher = row.higherKey(tangent);
        return lower == null || higher == null || tangent - row.firstKey() <= 1 || row.lastKey() - tangent <= 1;
    }

    private static boolean isProtectedMotifZone(Map<BlockPos, BlockState> working, StepBandCandidate candidate) {
        return isHorizontalRidgeZone(working, candidate.backingPos())
                || isHorizontalRidgeZone(working, candidate.fillerPos())
                || isHorizontalRidgeZone(working, candidate.backingPos().up())
                || isHorizontalRidgeZone(working, candidate.backingPos().down());
    }

    private static boolean isHorizontalRidgeZone(Map<BlockPos, BlockState> working, BlockPos backingPos) {
        if (isProtectedHorizontalFeature(working.get(backingPos))) {
            return true;
        }
        for (Direction direction : List.of(Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
            if (isProtectedHorizontalFeature(working.get(backingPos.offset(direction)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isProtectedHorizontalFeature(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        ConquestBlockResolver.VariantForm form = ConquestBlockResolver.detectVariantForm(state);
        return form == ConquestBlockResolver.VariantForm.HORIZONTAL_SLAB
                || form == ConquestBlockResolver.VariantForm.QUARTER_SLAB
                || form == ConquestBlockResolver.VariantForm.CORNER_SLAB
                || ConquestFamily.isStairs(state)
                || ConquestBlockResolver.detectTopHalf(state);
    }

    private static Map<Integer, TreeMap<Integer, Integer>> frontContourByY(
            Map<BlockPos, BlockState> working,
            Direction dominantFace
    ) {
        Map<Integer, TreeMap<Integer, Integer>> contourByY = new HashMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : working.entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isAir()) {
                continue;
            }

            BlockPos pos = entry.getKey();
            int y = pos.getY();
            int tangent = tangentCoordinate(pos, dominantFace);
            int depth = depthCoordinate(pos, dominantFace);
            TreeMap<Integer, Integer> row = contourByY.computeIfAbsent(y, ignored -> new TreeMap<>());
            row.merge(tangent, depth, (left, right) -> isMoreOutward(right, left, dominantFace) ? right : left);
        }
        return contourByY;
    }

    private static StepBandCandidate buildStepBandCandidate(
            int y,
            int leftTangent,
            int leftDepth,
            int rightTangent,
            int rightDepth,
            Direction dominantFace
    ) {
        int inwardTangent;
        int inwardDepth;
        int outwardDepth;
        if (isMoreOutward(leftDepth, rightDepth, dominantFace)) {
            inwardTangent = rightTangent;
            inwardDepth = rightDepth;
            outwardDepth = leftDepth;
        } else {
            inwardTangent = leftTangent;
            inwardDepth = leftDepth;
            outwardDepth = rightDepth;
        }

        int depthDelta = Math.abs(inwardDepth - outwardDepth);
        if (depthDelta < 1 || depthDelta > 4) {
            return null;
        }

        int fillerDepth = stepDepthTowardOutward(inwardDepth, dominantFace);
        BlockPos fillerPos = blockPosFor(y, inwardTangent, fillerDepth, dominantFace);
        BlockPos backingPos = blockPosFor(y, inwardTangent, inwardDepth, dominantFace);
        return new StepBandCandidate(
                new StepColumnKey(dominantFace, inwardTangent, fillerDepth),
                y,
                fillerPos,
                backingPos
        );
    }

    private static int tangentCoordinate(BlockPos pos, Direction dominantFace) {
        return dominantFace.getAxis() == Direction.Axis.X ? pos.getZ() : pos.getX();
    }

    private static int depthCoordinate(BlockPos pos, Direction dominantFace) {
        return dominantFace.getAxis() == Direction.Axis.X ? pos.getX() : pos.getZ();
    }

    private static BlockPos blockPosFor(int y, int tangent, int depth, Direction dominantFace) {
        return dominantFace.getAxis() == Direction.Axis.X
                ? new BlockPos(depth, y, tangent)
                : new BlockPos(tangent, y, depth);
    }

    private static boolean isMoreOutward(int candidate, int reference, Direction dominantFace) {
        return switch (dominantFace) {
            case NORTH, WEST -> candidate < reference;
            case SOUTH, EAST -> candidate > reference;
            default -> false;
        };
    }

    private static int stepDepthTowardOutward(int depth, Direction dominantFace) {
        return switch (dominantFace) {
            case NORTH, WEST -> depth - 1;
            case SOUTH, EAST -> depth + 1;
            default -> depth;
        };
    }

    private static int stepDepthAwayFromOutward(int depth, Direction dominantFace) {
        return switch (dominantFace) {
            case NORTH, WEST -> depth + 1;
            case SOUTH, EAST -> depth - 1;
            default -> depth;
        };
    }

    /**
     * A fallback candidate is kept only when it looks like a real wall surface
     * rather than an isolated stairstep produced by a rotated paste.
     *
     * Requirement: at least one vertical neighbor (up/down) AND at least one
     * horizontal tangent neighbor must also be exposed wall-skin candidates.
     * Isolated exposed blocks (the usual 15–30 degree rotation artifact) are
     * rejected so we do not place floating slab fragments.
     */
    private static boolean hasWallSurfaceContinuity(
            Map<BlockPos, BlockState> working,
            Map<BlockPos, EdgeProfile> edgeProfiles,
            BlockPos pos,
            Direction dominantFace
    ) {
        boolean verticalNeighbor = isWallSkinAt(working, edgeProfiles, pos.up(), dominantFace)
                || isWallSkinAt(working, edgeProfiles, pos.down(), dominantFace);
        if (!verticalNeighbor) {
            return false;
        }

        Direction tangentA;
        Direction tangentB;
        if (dominantFace.getAxis() == Direction.Axis.X) {
            tangentA = Direction.NORTH;
            tangentB = Direction.SOUTH;
        } else {
            tangentA = Direction.EAST;
            tangentB = Direction.WEST;
        }
        return isWallSkinAt(working, edgeProfiles, pos.offset(tangentA), dominantFace)
                || isWallSkinAt(working, edgeProfiles, pos.offset(tangentB), dominantFace);
    }

    private static boolean isWallSkinAt(
            Map<BlockPos, BlockState> working,
            Map<BlockPos, EdgeProfile> edgeProfiles,
            BlockPos pos,
            Direction dominantFace
    ) {
        BlockState state = working.get(pos);
        if (state == null || state.isAir()) return false;
        EdgeProfile profile = edgeProfiles.get(pos);
        if (profile == null) return false;
        return isFallbackWallSkinCandidate(profile, dominantFace);
    }

    private static boolean isFallbackWallSkinCandidate(EdgeProfile profile, Direction dominantFace) {
        if (dominantFace == null || !dominantFace.getAxis().isHorizontal()) {
            return false;
        }
        if (!profile.isExposed(dominantFace)) {
            return false;
        }
        if (profile.isExposed(Direction.UP) || profile.isExposed(Direction.DOWN)) {
            return false;
        }
        return switch (profile.classify()) {
            case FLAT_FACE -> true;
            case OUTER_CORNER_2 -> {
                int horizontalExposedCount = profile.horizontalFaces().size();
                yield horizontalExposedCount == 2 && profile.horizontalFaces().contains(dominantFace);
            }
            case THROUGH_PIECE, CONVEX_CORNER, EXPOSED_MULTI, INTERIOR -> false;
        };
    }

    private static boolean isNearAxisAlignedPlacement(Map<BlockPos, BlockState> placedBlocks, Map<BlockPos, BlockState> clipboardBlocks) {
        if (clipboardBlocks.isEmpty() || placedBlocks.isEmpty()) {
            return false;
        }

        int[] placed = horizontalBounds(placedBlocks);
        int[] clipboard = horizontalBounds(clipboardBlocks);
        int placedWidth = placed[1] - placed[0] + 1;
        int placedDepth = placed[3] - placed[2] + 1;
        int clipboardWidth = clipboard[1] - clipboard[0] + 1;
        int clipboardDepth = clipboard[3] - clipboard[2] + 1;

        boolean sameOrientation = placedWidth == clipboardWidth && placedDepth == clipboardDepth;
        boolean swappedOrientation = placedWidth == clipboardDepth && placedDepth == clipboardWidth;
        return sameOrientation || swappedOrientation;
    }

    private static int[] horizontalBounds(Map<BlockPos, BlockState> blocks) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (BlockPos pos : blocks.keySet()) {
            minX = Math.min(minX, pos.getX());
            maxX = Math.max(maxX, pos.getX());
            minZ = Math.min(minZ, pos.getZ());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        return new int[]{minX, maxX, minZ, maxZ};
    }

    private static void logAxisAlignedClipboardDiff(Map<BlockPos, BlockState> clipboardBlocks, Map<BlockPos, BlockState> placedBlocks) {
        if (clipboardBlocks.isEmpty() || placedBlocks.isEmpty()) {
            AxiomExtdMod.LOGGER.info("Smart Paste axis-aligned diff skipped because clipboard or placement blocks were empty");
            return;
        }

        int[] clipboardBounds = horizontalBounds(clipboardBlocks);
        int[] placedBounds = horizontalBounds(placedBlocks);
        int offsetX = placedBounds[0] - clipboardBounds[0];
        int offsetZ = placedBounds[2] - clipboardBounds[2];

        int conquestClipboard = 0;
        int conquestMatches = 0;
        int conquestMismatches = 0;
        int conquestMissing = 0;
        StringBuilder samples = new StringBuilder();

        for (Map.Entry<BlockPos, BlockState> entry : clipboardBlocks.entrySet()) {
            Identifier id = Registries.BLOCK.getId(entry.getValue().getBlock());
            if (id == null || !"conquest".equals(id.getNamespace())) {
                continue;
            }
            conquestClipboard++;
            BlockPos sourcePos = entry.getKey();
            BlockPos placedPos = new BlockPos(sourcePos.getX() + offsetX, sourcePos.getY(), sourcePos.getZ() + offsetZ);
            BlockState placedState = placedBlocks.get(placedPos);
            if (placedState == null) {
                conquestMissing++;
                appendDiffSample(samples, "missing", sourcePos, entry.getValue(), null);
                continue;
            }
            if (placedState.equals(entry.getValue())) {
                conquestMatches++;
            } else {
                conquestMismatches++;
                appendDiffSample(samples, "mismatch", sourcePos, entry.getValue(), placedState);
            }
        }

        AxiomExtdMod.LOGGER.info(
                "Smart Paste axis-aligned clipboard diff: conquestClipboard={}, matches={}, mismatches={}, missing={}, offsetX={}, offsetZ={}, samples=[{}]",
                conquestClipboard,
                conquestMatches,
                conquestMismatches,
                conquestMissing,
                offsetX,
                offsetZ,
                samples
        );
    }

    private static void logRebuiltRegionDiff(Map<BlockPos, BlockState> originalBlocks, Object rebuiltRegion) {
        if (rebuiltRegion == null) {
            AxiomExtdMod.LOGGER.info("Smart Paste rebuilt-region diff skipped because rebuilt region was null");
            return;
        }
        Map<BlockPos, BlockState> rebuiltBlocks = RegionExtraction.extract(rebuiltRegion);
        if (rebuiltBlocks.isEmpty()) {
            AxiomExtdMod.LOGGER.info("Smart Paste rebuilt-region diff found no blocks after re-extraction");
            return;
        }

        int conquestOriginal = 0;
        int conquestMatches = 0;
        int conquestMismatches = 0;
        int conquestMissing = 0;
        StringBuilder samples = new StringBuilder();

        for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet()) {
            Identifier id = Registries.BLOCK.getId(entry.getValue().getBlock());
            if (id == null || !"conquest".equals(id.getNamespace())) {
                continue;
            }
            conquestOriginal++;
            BlockState rebuiltState = rebuiltBlocks.get(entry.getKey());
            if (rebuiltState == null) {
                conquestMissing++;
                appendDiffSample(samples, "missing", entry.getKey(), entry.getValue(), null);
                continue;
            }
            if (rebuiltState.equals(entry.getValue())) {
                conquestMatches++;
            } else {
                conquestMismatches++;
                appendDiffSample(samples, "mismatch", entry.getKey(), entry.getValue(), rebuiltState);
            }
        }

        AxiomExtdMod.LOGGER.info(
                "Smart Paste rebuilt-region diff: conquestOriginal={}, matches={}, mismatches={}, missing={}, rebuiltSize={}, samples=[{}]",
                conquestOriginal,
                conquestMatches,
                conquestMismatches,
                conquestMissing,
                rebuiltBlocks.size(),
                samples
        );
    }

    private static void logPostReplaceActiveRegionDiff(Map<BlockPos, BlockState> originalBlocks) {
        Object activeRegion = PlacementBridge.getBlockRegion();
        if (activeRegion == null) {
            AxiomExtdMod.LOGGER.info("Smart Paste post-replace diff skipped because active placement region was null");
            return;
        }

        Map<BlockPos, BlockState> activeBlocks = RegionExtraction.extract(activeRegion);
        if (activeBlocks.isEmpty()) {
            AxiomExtdMod.LOGGER.info("Smart Paste post-replace diff found no blocks in the active placement region");
            return;
        }

        int conquestOriginal = 0;
        int conquestMatches = 0;
        int conquestMismatches = 0;
        int conquestMissing = 0;
        StringBuilder samples = new StringBuilder();

        for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet()) {
            Identifier id = Registries.BLOCK.getId(entry.getValue().getBlock());
            if (id == null || !"conquest".equals(id.getNamespace())) {
                continue;
            }
            conquestOriginal++;
            BlockState activeState = activeBlocks.get(entry.getKey());
            if (activeState == null) {
                conquestMissing++;
                appendDiffSample(samples, "missing", entry.getKey(), entry.getValue(), null);
                continue;
            }
            if (activeState.equals(entry.getValue())) {
                conquestMatches++;
            } else {
                conquestMismatches++;
                appendDiffSample(samples, "mismatch", entry.getKey(), entry.getValue(), activeState);
            }
        }

        AxiomExtdMod.LOGGER.info(
                "Smart Paste post-replace active-region diff: conquestOriginal={}, matches={}, mismatches={}, missing={}, activeSize={}, samples=[{}]",
                conquestOriginal,
                conquestMatches,
                conquestMismatches,
                conquestMissing,
                activeBlocks.size(),
                samples
        );
    }

    private static void appendDiffSample(StringBuilder samples, String kind, BlockPos sourcePos, BlockState clipboardState, BlockState placedState) {
        if (samples.length() > 0) {
            samples.append(" | ");
        }
        if (samples.length() > 600) {
            return;
        }
        samples.append(kind)
                .append("@")
                .append(sourcePos)
                .append(": clipboard=")
                .append(describeState(clipboardState))
                .append(", placed=")
                .append(describeState(placedState));
    }

    private static String describeState(BlockState state) {
        if (state == null) {
            return "<missing>";
        }
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        return id + state.getEntries().toString();
    }

    private static void recordReplacement(Map<String, Integer> replacementBlockCounts, BlockState state) {
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        replacementBlockCounts.merge(id != null ? id.toString() : "<unknown>", 1, Integer::sum);
    }

    private static String summarizeReplacementCounts(Map<String, Integer> replacementBlockCounts) {
        return replacementBlockCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(8)
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .reduce((left, right) -> left + ", " + right)
                .orElse("none");
    }

    private static boolean pushDirectBlockRegionChange(Map<BlockPos, BlockState> blocks, PlacementSnapshot placementSnapshot) {
        BlockPos placementOrigin = placementSnapshot.lastTargetPosition();
        if (placementOrigin == null) {
            AxiomExtdMod.LOGGER.warn("Smart Paste direct commit skipped because Axiom lastTargetPosition was unavailable");
            return false;
        }

        ToolService toolService = ServiceLoader.load(ToolService.class).findFirst().orElse(null);
        RegionProvider regionProvider = ServiceLoader.load(RegionProvider.class).findFirst().orElse(null);
        if (toolService == null || regionProvider == null) {
            AxiomExtdMod.LOGGER.warn("Smart Paste direct commit could not find ToolService or RegionProvider");
            return false;
        }

        BlockRegion blockRegion = regionProvider.createBlock();
        if (blockRegion == null) {
            AxiomExtdMod.LOGGER.warn("Smart Paste direct commit could not create a BlockRegion");
            return false;
        }

        for (Map.Entry<BlockPos, BlockState> entry : blocks.entrySet()) {
            BlockPos pos = entry.getKey().add(placementOrigin);
            blockRegion.addBlock(pos.getX(), pos.getY(), pos.getZ(), entry.getValue());
        }

        toolService.pushBlockRegionChange(blockRegion);
        AxiomExtdMod.LOGGER.info(
                "Smart Paste direct commit pushed {} blocks via ToolService at placementOrigin={}",
                blockRegion.count(),
                placementOrigin
        );
        return true;
    }

    private enum StepPlacementOutcome {
        PLACED,
        EXISTING,
        UNSUPPORTED,
        PROTECTED
    }

    private static final class FaceHalfStepStats {
        private int added;
        private int skippedExisting;
        private int skippedUnsupported;
        private int skippedProtected;
        private int candidateColumns;
        private int acceptedColumns;
        private int rejectedShortColumn;
        private int rejectedTerminalColumn;
        private int rejectedWeakLateral;
        private int rejectedProtectedColumn;
        private int gapFilled;
        private int extendedDown;
        private int inferredColumns;
        private int inferredRows;

        private void record(StepPlacementOutcome outcome) {
            switch (outcome) {
                case PLACED -> added++;
                case EXISTING -> skippedExisting++;
                case UNSUPPORTED -> skippedUnsupported++;
                case PROTECTED -> skippedProtected++;
            }
        }
    }

    private record StepColumnEvaluation(
            int candidateCount,
            int longestRun,
            double interiorRatio,
            double terminalRatio,
            double protectedRatio
    ) {
    }

    private record AcceptedStepColumn(StepColumnKey key, TreeMap<Integer, StepBandCandidate> candidatesByY) {
    }

    private record StepColumnKey(Direction face, int tangent, int fillerDepth) {
    }

    private record StepBandCandidate(StepColumnKey columnKey, int y, BlockPos fillerPos, BlockPos backingPos) {
    }

    private record HalfStepBandResult(
            int added,
            int candidates,
            int skippedExisting,
            int skippedUnsupported,
            int skippedProtected,
            int skippedYBand,
            int faces,
            int candidateColumns,
            int acceptedColumns,
            int rejectedShortColumn,
            int rejectedTerminalColumn,
            int rejectedWeakLateral,
            int rejectedProtectedColumn,
            int gapFilled,
            int extendedDown,
            int inferredColumns,
            int inferredRows
    ) {
        private static HalfStepBandResult empty() {
            return new HalfStepBandResult(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
    }

    private record SmoothedResult(Object region, Map<BlockPos, BlockState> blocks, int replacements, boolean axisAlignedPlacement) {
    }
}
