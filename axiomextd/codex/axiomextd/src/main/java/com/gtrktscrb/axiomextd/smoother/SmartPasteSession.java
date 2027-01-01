package com.gtrktscrb.axiomextd.smoother;

public final class SmartPasteSession {

    private static boolean armed;
    private static boolean applying;

    private SmartPasteSession() {
    }

    public static void arm() {
        armed = true;
    }

    public static void disarm() {
        armed = false;
    }

    public static boolean isArmed() {
        return armed;
    }

    public static boolean beginApply() {
        if (!armed || applying) {
            return false;
        }
        applying = true;
        return true;
    }

    public static void endApply() {
        applying = false;
        armed = false;
    }
}
