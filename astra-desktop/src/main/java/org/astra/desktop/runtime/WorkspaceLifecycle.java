package org.astra.desktop.runtime;

/**
 * Explicit lifecycle contract for ASTRA workspaces and 3D viewports (Phase 6H NOCTIS).
 * Ensures hidden workspaces pause AnimationTimers, Timelines, and non-essential rendering.
 */
public interface WorkspaceLifecycle {

    default void onActivate() {}

    default void onDeactivate() {}

    default void onPause() {}

    default void onResume() {}

    default void dispose() {}
}
