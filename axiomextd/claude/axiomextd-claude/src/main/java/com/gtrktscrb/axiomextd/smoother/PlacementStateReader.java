package com.gtrktscrb.axiomextd.smoother;

import com.moulberry.axiom.clipboard.Placement;
import net.minecraft.util.math.BlockPos;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class PlacementStateReader {

    private PlacementStateReader() {
    }

    public static PlacementSnapshot snapshot() {
        Placement placement = Placement.INSTANCE;
        BlockPos lastTarget = getField(placement, "lastTargetPosition", BlockPos.class);
        Object gizmo = getFieldRaw(placement, "gizmo");
        Object partialRotation = getFieldRaw(placement, "partialRotationMatrix");

        String gizmoTarget = invokeToString(gizmo, "getTargetVec");
        Object localRotation = gizmo != null ? getFieldRaw(gizmo, "localRotation") : null;
        String gizmoRotation = invokeToString(gizmo, "peekGizmoRotation");
        if (gizmoRotation == null) {
            gizmoRotation = localRotation != null ? localRotation.toString() : invokeToString(gizmo, "peekRotation");
        }

        return new PlacementSnapshot(
                placement.isPlacing(),
                lastTarget,
                gizmoTarget,
                gizmoRotation,
                partialRotation != null ? partialRotation.toString() : null
        );
    }

    @SuppressWarnings("unchecked")
    private static <T> T getField(Object target, String name, Class<T> expectedType) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            Object value = field.get(target);
            if (expectedType.isInstance(value)) {
                return (T) value;
            }
        } catch (ReflectiveOperationException ignored) {
        }
        return null;
    }

    private static Object getFieldRaw(Object target, String name) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static String invokeToString(Object target, String methodName) {
        if (target == null) {
            return null;
        }
        try {
            Method method = target.getClass().getMethod(methodName);
            Object value = method.invoke(target);
            return value != null ? value.toString() : null;
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }
}
