package com.gtrktscrb.axiomextd.config;

public class SmootherConfig {

    private boolean smoothingEnabled = true;

    public boolean isSmoothing() {
        return smoothingEnabled;
    }

    /**
     * Called from SmartPasteTool.displayImguiOptions() — renders the ImGui panel.
     * Requires imgui-java or Axiom's bundled ImGui binding; stubbed until that dependency is confirmed.
     */
    public void render() {
        // TODO: ImGui.checkbox("Enable Edge Smoothing", smoothingEnabled)
        // TODO: ImGui.separator()
        // TODO: material whitelist / blacklist
    }
}
