package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;

/**
 * Workspace 8: Workstation Settings, Security Policy &amp; Runtime Environment.
 */
public class SettingsView extends VBox {

    public SettingsView(AstraState state) {
        setSpacing(14);
        setPadding(new Insets(16));

        CheckBox showSymbolsCheck = new CheckBox("Render data point markers on light-curve plots (increases GPU load on dense series)");
        showSymbolsCheck.setSelected(state.isShowChartSymbols());
        showSymbolsCheck.setOnAction(e -> state.setShowChartSymbols(showSymbolsCheck.isSelected()));

        CheckBox reducedMotionCheck = new CheckBox("Reduced Motion (disable workspace fade transitions and Sky Vision selection pulse)");
        reducedMotionCheck.setSelected(state.isReducedMotion());
        reducedMotionCheck.setOnAction(e -> state.setReducedMotion(reducedMotionCheck.isSelected()));

        VBox displayCard = AstraComponents.featuredCard(
                "Scientific Visualization & Accessibility Preferences",
                showSymbolsCheck,
                reducedMotionCheck,
                new Label("Peak-Preserving Min/Max Bucket Downsampling is always active to guarantee narrow 1-2 cadence transit dips remain visible.")
        );

        VBox secCard = AstraComponents.sectionCard(
                "Active Security & Provenance Controls (Read-Only)",
                AstraComponents.keyValueRow("Network Policy", new Label("HTTPS-Only Whitelist (NASA MAST & Caltech IPAC TAP)")),
                AstraComponents.keyValueRow("Host Identity Check", new Label("J2000 Coordinate Cone (<= 25 arcsec) + Conflict Guard")),
                AstraComponents.keyValueRow("File Ingestion", new Label("SecurePathValidator (.fits, .fits.gz, .csv, max 100 MB)")),
                AstraComponents.keyValueRow("Numerical Bounds", new Label("NaN/Inf Rejection, Monotonic BJD, Max 5M Points")),
                AstraComponents.keyValueRow("Uncertainty Notice", new Label("FORMAL / NOT FULLY CALIBRATED (Local Fisher J^T W J)"))
        );

        VBox runtimeCard = AstraComponents.sectionCard(
                "Runtime Environment",
                AstraComponents.keyValueRow("Java Runtime", new Label(System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")")),
                AstraComponents.keyValueRow("JavaFX Version", new Label(System.getProperty("javafx.runtime.version", "21.0.2"))),
                AstraComponents.keyValueRow("Operating System", new Label(System.getProperty("os.name") + " " + System.getProperty("os.arch")))
        );

        getChildren().addAll(displayCard, secCard, runtimeCard);
    }
}
