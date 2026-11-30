package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.astra.desktop.AstraVersion;
import org.astra.desktop.brand.ElysianBrand;
import org.astra.desktop.orbital.ProceduralPlanetRenderer;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;

/**
 * ASTRA Settings &amp; Application Information (Phase 6G AETHER).
 * Organized into Appearance, Graphics, Scientific Visualization, Data &amp; Storage,
 * Security &amp; Provenance, and Application / Runtime Information.
 */
public class SettingsView extends ScrollPane {

    public SettingsView(AstraState state) {
        setFitToWidth(true);
        setStyle("-fx-background-color: #05070D; -fx-background: #05070D;");

        VBox page = new VBox(16);
        page.setPadding(new Insets(20, 24, 24, 24));
        page.setStyle("-fx-background-color: #05070D;");

        // 1. APPEARANCE
        ComboBox<String> bgModeBox = new ComboBox<>();
        bgModeBox.getItems().setAll("Midnight Black Simplified (Default)", "Cinematic Deep-Space");
        bgModeBox.setValue("Midnight Black Simplified (Default)");

        CheckBox reducedMotionCheck = new CheckBox("Reduced Motion (disable workspace fade transitions and ambient animations)");
        reducedMotionCheck.setSelected(state.isReducedMotion());
        reducedMotionCheck.setOnAction(e -> state.setReducedMotion(reducedMotionCheck.isSelected()));

        HBox bgRow = new HBox(12, new Label("Background Mode:"), bgModeBox);
        bgRow.setAlignment(Pos.CENTER_LEFT);
        VBox appearanceCard = AstraComponents.sectionCard(
                "APPEARANCE & ACCESSIBILITY",
                AstraComponents.keyValueRow("Theme Canvas", new Label("Midnight Black (#05070D) — ELYSIAN Approved Palette")),
                bgRow,
                reducedMotionCheck
        );

        // 2. GRAPHICS (ORBITAL 3D)
        ComboBox<ProceduralPlanetRenderer.GraphicsPreset> gfxPresetBox = new ComboBox<>();
        gfxPresetBox.getItems().setAll(ProceduralPlanetRenderer.GraphicsPreset.values());
        gfxPresetBox.setValue(ProceduralPlanetRenderer.GraphicsPreset.MEDIUM);
        HBox presetRow = new HBox(12, new Label("Default Graphics Preset:"), gfxPresetBox);
        presetRow.setAlignment(Pos.CENTER_LEFT);

        VBox graphicsCard = AstraComponents.sectionCard(
                "GRAPHICS & 3D PLANETARY ENGINE (ORBITAL)",
                presetRow,
                AstraComponents.keyValueRow("Texture Cache Policy", new Label("Bounded LRU Cache (Max 250 MB, Tangent-Space Normal Maps)")),
                AstraComponents.keyValueRow("Texture Classes", new Label("LOW: 512px (64 div)  •  MEDIUM: 1024px (128 div)  •  HIGH: 2048px (160 div)")),
                AstraComponents.keyValueRow("Atmospheric Effects", new Label("Controlled rim haze + optional procedural cloud shell (explicitly labeled)"))
        );

        // 3. SCIENTIFIC VISUALIZATION
        CheckBox showSymbolsCheck = new CheckBox("Show data point markers on time-series light curves");
        showSymbolsCheck.setSelected(state.isShowChartSymbols());
        showSymbolsCheck.setOnAction(e -> state.setShowChartSymbols(showSymbolsCheck.isSelected()));

        VBox sciVizCard = AstraComponents.sectionCard(
                "SCIENTIFIC VISUALIZATION",
                showSymbolsCheck,
                AstraComponents.keyValueRow("Phase-Folded Plots", new Label("Scatter observations + phase-binned means + BLS box / physical model")),
                AstraComponents.keyValueRow("BLS Periodogram", new Label("Peak-preserving continuum + discrete candidate markers (no polygonal joins)")),
                AstraComponents.keyValueRow("SPECTRA Plotting", new Label("Measured points + reported ±1σ error bars (missing errors never invented)"))
        );

        // 4. DATA, STORAGE & SECURITY
        VBox dataSecCard = AstraComponents.sectionCard(
                "DATA, STORAGE SAFEGUARDS & SECURITY",
                AstraComponents.keyValueRow("PostgreSQL Budget", new Label("9.00 GiB Authorized DB Budget  •  25.00 GiB Cumulative Ceiling")),
                AstraComponents.keyValueRow("SSD Safety Reserve", new Label("Minimum 15.0 GiB Free Space Guard Active")),
                AstraComponents.keyValueRow("Network Policy", new Label("Read-Only HTTPS Whitelist (NASA MAST, Caltech IPAC TAP, DSS2)")),
                AstraComponents.keyValueRow("File Validation", new Label("SecurePathValidator (.fits, .fits.gz, .csv, max 100 MB)")),
                AstraComponents.keyValueRow("Numerical Integrity", new Label("NaN/Inf Rejection, Monotonic BJD, Formal Fisher J^T W J Disclosure"))
        );

        // 5. ABOUT ASTRA & RUNTIME
        HBox brandBox = new HBox(16);
        brandBox.setAlignment(Pos.CENTER_LEFT);
        brandBox.getChildren().addAll(
                ElysianBrand.createWordmark(ElysianBrand.Division.GENERAL, 175),
                new VBox(3,
                        new Label(AstraVersion.APP_NAME + " v" + AstraVersion.SEMANTIC_VERSION + " (" + AstraVersion.BUILD_EDITION + ")"),
                        new Label(AstraVersion.FORMAL_NAME)
                )
        );
        VBox runtimeCard = AstraComponents.sectionCard(
                "ABOUT ASTRA & RUNTIME ENVIRONMENT",
                brandBox,
                AstraComponents.keyValueRow("Application Build", new Label(AstraVersion.SIDEBAR_VERSION_BADGE)),
                AstraComponents.keyValueRow("Java Runtime", new Label(System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")")),
                AstraComponents.keyValueRow("JavaFX Version", new Label(System.getProperty("javafx.runtime.version", "21.0.2"))),
                AstraComponents.keyValueRow("Operating System", new Label(System.getProperty("os.name") + " " + System.getProperty("os.arch"))),
                AstraComponents.keyValueRow("Supported Missions", new Label("Kepler · K2 · TESS · Gaia · JWST · Hubble (HST) · DSS2"))
        );

        page.getChildren().addAll(appearanceCard, graphicsCard, sciVizCard, dataSecCard, runtimeCard);
        setContent(page);
    }
}
