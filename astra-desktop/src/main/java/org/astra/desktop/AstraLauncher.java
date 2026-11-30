package org.astra.desktop;

/**
 * Non-Application bootstrap entry point for self-contained jpackage Windows packaging (Phase 7).
 */
public final class AstraLauncher {

    private AstraLauncher() {
    }

    public static void main(String[] args) {
        AstraDesktopApp.main(args);
    }
}
