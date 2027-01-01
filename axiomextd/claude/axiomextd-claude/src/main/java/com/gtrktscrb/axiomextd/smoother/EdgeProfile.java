package com.gtrktscrb.axiomextd.smoother;

import java.util.EnumSet;
import net.minecraft.util.math.Direction;

/**
 * Describes which faces of a block are exposed (outside the paste volume or air).
 * Used to select the correct Conquest directional variant.
 */
public record EdgeProfile(EnumSet<Direction> exposedFaces) {

    public boolean isExposed(Direction d) {
        return exposedFaces.contains(d);
    }

    public int exposedCount() {
        return exposedFaces.size();
    }

    public EnumSet<Direction> horizontalFaces() {
        EnumSet<Direction> horizontal = EnumSet.noneOf(Direction.class);
        for (Direction direction : exposedFaces) {
            if (direction.getAxis().isHorizontal()) {
                horizontal.add(direction);
            }
        }
        return horizontal;
    }

    public EdgeType classify() {
        return switch (exposedCount()) {
            case 0 -> EdgeType.INTERIOR;
            case 1 -> EdgeType.FLAT_FACE;
            case 2 -> {
                boolean hasOpposite = exposedFaces.stream().anyMatch(d ->
                    exposedFaces.contains(d.getOpposite())
                );
                yield hasOpposite ? EdgeType.THROUGH_PIECE : EdgeType.OUTER_CORNER_2;
            }
            case 3 -> EdgeType.CONVEX_CORNER;
            default -> EdgeType.EXPOSED_MULTI;
        };
    }

    public enum EdgeType {
        INTERIOR,       // no exposed faces — internal block, no substitution needed
        FLAT_FACE,      // one face exposed — slab/cap variant
        OUTER_CORNER_2, // two adjacent faces exposed — corner trim
        THROUGH_PIECE,  // two opposite faces exposed — column/beam
        CONVEX_CORNER,  // three faces — convex corner piece
        EXPOSED_MULTI   // 4+ faces — pillar end or isolated block
    }
}
