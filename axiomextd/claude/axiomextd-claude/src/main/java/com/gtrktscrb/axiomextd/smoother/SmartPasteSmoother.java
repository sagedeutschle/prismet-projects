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

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;

public final class SmartPasteSmoother {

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
        int skippedAlreadyShaped = 0;
        for (Map.Entry<BlockPos, BlockState> entry : neighborhoodPlan.replacements().entrySet()) {
            BlockPos sourcePos = entry.getKey();
            BlockState original = working.get(sourcePos);
            BlockState smoothed = entry.getValue();
            if (original == null || smoothed == null || smoothed.equals(original)) {
                continue;
            }
            // Preserve any source position that already holds a shaped Conquest
            // variant (stairs, slab, quarter, corner, horizontal quarter slab).
            // The hand-built reference treats these as intentional trim and
            // leaves them in place; overwriting them with vertical_slab was
            // producing the stairs→slab regressions visible in earlier diffs.
            if (ConquestBlockResolver.detectVariantForm(original) != ConquestBlockResolver.VariantForm.KEEP) {
                skippedAlreadyShaped++;
                continue;
            }
            working.put(sourcePos, smoothed);
            recordReplacement(replacementBlockCounts, smoothed);
            replacements++;
        }
        if (contourCandidates > 0) {
            AxiomExtdMod.LOGGER.info(
                    "Smart Paste neighborhood plan: rotationOffset={}deg, candidates={}, replacements={}, skippedAlreadyShaped={}, formCounts={}, layerCounts={}",
                    String.format(java.util.Locale.ROOT, "%.2f", neighborhoodPlan.rotationOffset()),
                    neighborhoodPlan.candidateCount(),
                    replacements,
                    skippedAlreadyShaped,
                    neighborhoodPlan.formCounts(),
                    neighborhoodPlan.layerCounts()
            );
        }

        Direction primaryFace = surfaceAnalyzer.dominantFace();
        // Back-face NeighborhoodVariantPlanner pass removed 2026-04-25:
        // Codex's working build doesn't run one, the half-step band pass below
        // already iterates both `face0` and `face0.getOpposite()`, and the
        // back-face plan was adding ~860-1280 spurious slab replacements per
        // paste (per logs from the 01:50 test).

        if (!axisAlignedPlacement && primaryFace != null && primaryFace.getAxis().isHorizontal()) {
            HalfStepBandResult bandResult = applyVerticalHalfStepBandPass(
                    working,
                    surfaceAnalyzer,
                    replacementBlockCounts
            );
            AxiomExtdMod.LOGGER.info(
                    "Smart Paste vertical half-step band pass added {} layer-3 face slabs across {} faces (yBand={}, candidates={}, skippedExisting={}, skippedUnsupported={}, skippedYBand={})",
                    bandResult.added(),
                    bandResult.faces(),
                    surfaceAnalyzer.halfStepBandYRangeSummary(),
                    bandResult.candidates(),
                    bandResult.skippedExisting(),
                    bandResult.skippedUnsupported(),
                    bandResult.skippedYBand()
            );
            if (bandResult.added() > 0) {
                replacements += bandResult.added();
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

    /**
     * Vertical half-step band: hand-built rotated walls smooth their stepped
     * silhouette by inserting a thin outward vertical slab into the empty
     * outer-gap cell wherever an inward depth column meets a more outward
     * neighbor. We rebuild that pattern by walking each Y-row's front contour
     * and detecting adjacent-tangent depth deltas, then placing a layer-3
     * vertical slab at the inward column's outward neighbor cell. A vertical
     * neighbor at y±1 must also be a candidate so single isolated steps
     * (typical 15° rotation noise) don't get a floating slab.
     */
    private static HalfStepBandResult applyVerticalHalfStepBandPass(
            Map<BlockPos, BlockState> working,
            WallSurfaceAnalyzer surfaceAnalyzer,
            Map<String, Integer> replacementBlockCounts
    ) {
        Direction face0 = surfaceAnalyzer.dominantFace();
        if (face0 == null || !face0.getAxis().isHorizontal()) {
            return HalfStepBandResult.empty();
        }

        int totalAdded = 0;
        int totalCandidates = 0;
        int totalSkippedExisting = 0;
        int totalSkippedUnsupported = 0;
        int totalSkippedYBand = 0;
        int facesProcessed = 0;
        Set<BlockPos> alreadyFilled = new HashSet<>();

        for (Direction face : new Direction[]{face0, face0.getOpposite()}) {
            Map<Integer, TreeMap<Integer, Integer>> contourByY = buildFrontContourByY(working, face);
            Map<BandKey, BandCandidate> candidates = collectBandCandidates(contourByY, face, surfaceAnalyzer);

            int faceAdded = 0;
            int faceSkippedExisting = 0;
            int faceSkippedUnsupported = 0;
            for (BandCandidate candidate : candidates.values()) {
                if (!hasVerticalSupport(candidates, candidate)) {
                    totalSkippedUnsupported++;
                    faceSkippedUnsupported++;
                    continue;
                }
                if (alreadyFilled.contains(candidate.fillerPos)) {
                    totalSkippedExisting++;
                    faceSkippedExisting++;
                    continue;
                }
                BlockState existing = working.get(candidate.fillerPos);
                if (existing != null && !existing.isAir()) {
                    totalSkippedExisting++;
                    faceSkippedExisting++;
                    continue;
                }
                BlockState backing = working.get(candidate.backingPos);
                if (!ConquestFamily.isConquest(backing)) {
                    totalSkippedUnsupported++;
                    faceSkippedUnsupported++;
                    continue;
                }
                BlockState filler = ConquestBlockResolver.resolveVariant(
                        backing, ConquestBlockResolver.VariantForm.SLAB, face,
                        ConquestBlockResolver.DEFAULT_VERTICAL_LAYER
                );
                if (filler == null) {
                    totalSkippedUnsupported++;
                    faceSkippedUnsupported++;
                    continue;
                }

                working.put(candidate.fillerPos, filler);
                alreadyFilled.add(candidate.fillerPos);
                recordReplacement(replacementBlockCounts, filler);
                totalAdded++;
                faceAdded++;
            }

            facesProcessed++;
            totalCandidates += candidates.size();
            int faceSkippedYBand = 0;
            for (BandCandidate c : candidates.values()) {
                if (c == null) faceSkippedYBand++;
            }
            if (!candidates.isEmpty()) {
                AxiomExtdMod.LOGGER.info(
                        "Smart Paste vertical half-step face pass: face={}, added={}, candidates={}, skippedExisting={}, skippedUnsupported={}, skippedYBand={}",
                        face,
                        faceAdded,
                        candidates.size(),
                        faceSkippedExisting,
                        faceSkippedUnsupported,
                        faceSkippedYBand
                );
            }
        }
        return new HalfStepBandResult(totalAdded, totalCandidates, totalSkippedExisting, totalSkippedUnsupported, totalSkippedYBand, facesProcessed);
    }

    private static Map<Integer, TreeMap<Integer, Integer>> buildFrontContourByY(
            Map<BlockPos, BlockState> working, Direction face
    ) {
        Map<Integer, TreeMap<Integer, Integer>> contourByY = new HashMap<>();
        for (Map.Entry<BlockPos, BlockState> entry : working.entrySet()) {
            BlockState state = entry.getValue();
            if (state == null || state.isAir()) continue;
            BlockPos pos = entry.getKey();
            int y = pos.getY();
            int tangent = tangentCoord(pos, face);
            int depth = depthCoord(pos, face);
            TreeMap<Integer, Integer> row = contourByY.computeIfAbsent(y, ignored -> new TreeMap<>());
            row.merge(tangent, depth, (curr, next) -> isMoreOutward(next, curr, face) ? next : curr);
        }
        return contourByY;
    }

    private static Map<BandKey, BandCandidate> collectBandCandidates(
            Map<Integer, TreeMap<Integer, Integer>> contourByY,
            Direction face,
            WallSurfaceAnalyzer surfaceAnalyzer
    ) {
        Map<BandKey, BandCandidate> candidates = new HashMap<>();
        for (Map.Entry<Integer, TreeMap<Integer, Integer>> yEntry : contourByY.entrySet()) {
            int y = yEntry.getKey();
            if (!surfaceAnalyzer.isHalfStepBandY(y)) {
                continue;
            }
            TreeMap<Integer, Integer> row = yEntry.getValue();
            Integer prevTangent = null;
            Integer prevDepth = null;
            for (Map.Entry<Integer, Integer> rowEntry : row.entrySet()) {
                int tangent = rowEntry.getKey();
                int depth = rowEntry.getValue();
                if (prevTangent != null && prevDepth != null
                        && tangent == prevTangent + 1
                        && prevDepth.intValue() != depth) {
                    BandCandidate candidate = makeCandidate(y, prevTangent, prevDepth, tangent, depth, face, surfaceAnalyzer);
                    if (candidate != null) {
                        candidates.put(candidate.key, candidate);
                    }
                }
                prevTangent = tangent;
                prevDepth = depth;
            }
        }
        return candidates;
    }

    private static BandCandidate makeCandidate(
            int y, int leftTangent, int leftDepth, int rightTangent, int rightDepth,
            Direction face, WallSurfaceAnalyzer surfaceAnalyzer
    ) {
        int inwardTangent;
        int inwardDepth;
        int outwardDepth;
        if (isMoreOutward(leftDepth, rightDepth, face)) {
            inwardTangent = rightTangent;
            inwardDepth = rightDepth;
            outwardDepth = leftDepth;
        } else {
            inwardTangent = leftTangent;
            inwardDepth = leftDepth;
            outwardDepth = rightDepth;
        }
        int delta = Math.abs(inwardDepth - outwardDepth);
        if (delta < 1 || delta > 4) return null;

        int fillerDepth = stepOutward(inwardDepth, face);
        BlockPos fillerPos = posFor(y, inwardTangent, fillerDepth, face);
        if (!surfaceAnalyzer.isFallbackEligible(fillerPos)) return null;
        BlockPos backingPos = posFor(y, inwardTangent, inwardDepth, face);
        return new BandCandidate(new BandKey(face, y, inwardTangent, fillerDepth), fillerPos, backingPos);
    }

    private static boolean hasVerticalSupport(Map<BandKey, BandCandidate> candidates, BandCandidate c) {
        BandKey k = c.key;
        return candidates.containsKey(new BandKey(k.face, k.y + 1, k.tangent, k.fillerDepth))
                || candidates.containsKey(new BandKey(k.face, k.y - 1, k.tangent, k.fillerDepth));
    }

    private static int tangentCoord(BlockPos pos, Direction face) {
        return face.getAxis() == Direction.Axis.X ? pos.getZ() : pos.getX();
    }

    private static int depthCoord(BlockPos pos, Direction face) {
        return face.getAxis() == Direction.Axis.X ? pos.getX() : pos.getZ();
    }

    private static BlockPos posFor(int y, int tangent, int depth, Direction face) {
        return face.getAxis() == Direction.Axis.X
                ? new BlockPos(depth, y, tangent)
                : new BlockPos(tangent, y, depth);
    }

    private static boolean isMoreOutward(int candidate, int reference, Direction face) {
        return switch (face) {
            case NORTH, WEST -> candidate < reference;
            case SOUTH, EAST -> candidate > reference;
            default -> false;
        };
    }

    private static int stepOutward(int depth, Direction face) {
        return switch (face) {
            case NORTH, WEST -> depth - 1;
            case SOUTH, EAST -> depth + 1;
            default -> depth;
        };
    }

    private record BandKey(Direction face, int y, int tangent, int fillerDepth) {}

    private record BandCandidate(BandKey key, BlockPos fillerPos, BlockPos backingPos) {}

    private record HalfStepBandResult(
            int added, int candidates, int skippedExisting, int skippedUnsupported, int skippedYBand, int faces
    ) {
        static HalfStepBandResult empty() {
            return new HalfStepBandResult(0, 0, 0, 0, 0, 0);
        }
    }

    private record SmoothedResult(Object region, Map<BlockPos, BlockState> blocks, int replacements, boolean axisAlignedPlacement) {
    }
}
