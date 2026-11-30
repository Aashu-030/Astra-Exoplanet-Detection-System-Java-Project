package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.astra.desktop.AstraVersion;
import org.astra.desktop.brand.ElysianBrand;
import org.astra.desktop.orbital.ProceduralPlanetRenderer;
import org.astra.desktop.runtime.AdaptivePerformanceController;
import org.astra.desktop.runtime.AstraTaskManager;
import org.astra.desktop.runtime.UiResponsivenessWatchdog;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;
import org.astra.desktop.ui.CosmicBackgroundPane;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * ASTRA Settings, Performance Controls &amp; Live Application Diagnostics (Phase 6H NOCTIS).
 */
public class SettingsView extends ScrollPane {

    private final CosmicBackgroundPane backgroundPane;
    private final AdaptivePerformanceController perfController;
    private final UiResponsivenessWatchdog watchdog;
    private final Supplier<String> workspaceSupplier;

    private final Label uptimeLbl = new Label("—");
    private final Label workspaceLbl = new Label("—");
    private final Label heapLbl = new Label("—");
    private final Label heartbeatLbl = new Label("—");
    private final Label stallsLbl = new Label("—");
    private final Label tasksLbl = new Label("—");
    private final Label texCacheLbl = new Label("—");
    private final Label bgStateLbl = new Label("—");
    private final Label adaptiveLbl = new Label("—");
    private final TextArea recentEventsArea = new TextArea();

    public SettingsView(AstraState state) {
        this(state, null, new AdaptivePerformanceController(), null, () -> "Settings");
    }

    public SettingsView(
            AstraState state,
            CosmicBackgroundPane backgroundPane,
            AdaptivePerformanceController perfController,
            UiResponsivenessWatchdog watchdog,
            Supplier<String> workspaceSupplier
    ) {
        this.backgroundPane = backgroundPane;
        this.perfController = perfController != null ? perfController : new AdaptivePerformanceController();
        this.watchdog = watchdog;
        this.workspaceSupplier = workspaceSupplier != null ? workspaceSupplier : () -> "Settings";

        setFitToWidth(true);
        setStyle("-fx-background-color: transparent; -fx-background: transparent;");

        VBox page = new VBox(16);
        page.setPadding(new Insets(20, 24, 24, 24));
        page.setStyle("-fx-background-color: transparent;");

        // 1. MIDNIGHT-SKY BACKGROUND & APPEARANCE
        ComboBox<CosmicBackgroundPane.BackgroundMode> bgModeBox = new ComboBox<>();
        bgModeBox.getItems().setAll(CosmicBackgroundPane.BackgroundMode.values());
        bgModeBox.setValue(backgroundPane != null ? backgroundPane.getMode() : CosmicBackgroundPane.BackgroundMode.DEPTH_SKY);
        bgModeBox.setOnAction(e -> {
            if (backgroundPane != null && bgModeBox.getValue() != null) {
                backgroundPane.setMode(bgModeBox.getValue());
                refreshDiagnostics();
            }
        });

        Slider densitySlider = new Slider(0.25, 1.0, backgroundPane != null ? backgroundPane.getDensityScale() : 1.0);
        densitySlider.setPrefWidth(180);
        densitySlider.valueProperty().addListener((o, a, b) -> {
            if (backgroundPane != null) backgroundPane.setDensityScale(b.doubleValue());
        });

        Slider intensitySlider = new Slider(0.25, 1.0, backgroundPane != null ? backgroundPane.getIntensity() : 0.85);
        intensitySlider.setPrefWidth(180);
        intensitySlider.valueProperty().addListener((o, a, b) -> {
            if (backgroundPane != null) backgroundPane.setIntensity(b.doubleValue());
        });

        CheckBox reducedMotionCheck = new CheckBox("Reduced Motion (pause decorative starfield drift and workspace transitions)");
        reducedMotionCheck.setSelected(state.isReducedMotion());
        reducedMotionCheck.setOnAction(e -> {
            state.setReducedMotion(reducedMotionCheck.isSelected());
            if (backgroundPane != null) backgroundPane.setReducedMotion(reducedMotionCheck.isSelected());
            refreshDiagnostics();
        });

        HBox bgRow = new HBox(12, new Label("Midnight Sky Mode:"), bgModeBox, new Label("Star Density:"), densitySlider, new Label("Intensity:"), intensitySlider);
        bgRow.setAlignment(Pos.CENTER_LEFT);

        VBox appearanceCard = AstraComponents.sectionCard(
                "MIDNIGHT-SKY ENVIRONMENT & ACCESSIBILITY",
                AstraComponents.keyValueRow("Theme Canvas", new Label("True Midnight Black (#05070D) — Zero Blue Fog")),
                bgRow,
                reducedMotionCheck
        );

        // 2. ADAPTIVE PERFORMANCE & GRAPHICS
        ComboBox<AdaptivePerformanceController.PerformanceMode> perfModeBox = new ComboBox<>();
        perfModeBox.getItems().setAll(AdaptivePerformanceController.PerformanceMode.values());
        perfModeBox.setValue(this.perfController.getMode());
        perfModeBox.setOnAction(e -> {
            if (perfModeBox.getValue() != null) {
                this.perfController.setMode(perfModeBox.getValue());
                refreshDiagnostics();
            }
        });

        ComboBox<ProceduralPlanetRenderer.GraphicsPreset> gfxPresetBox = new ComboBox<>();
        gfxPresetBox.getItems().setAll(ProceduralPlanetRenderer.GraphicsPreset.values());
        gfxPresetBox.setValue(ProceduralPlanetRenderer.GraphicsPreset.MEDIUM);

        Button resetRecBtn = new Button("Reset to Recommended Settings");
        resetRecBtn.getStyleClass().add("btn-secondary");
        resetRecBtn.setOnAction(e -> {
            bgModeBox.setValue(CosmicBackgroundPane.BackgroundMode.DEPTH_SKY);
            densitySlider.setValue(1.0);
            intensitySlider.setValue(0.85);
            reducedMotionCheck.setSelected(false);
            perfModeBox.setValue(AdaptivePerformanceController.PerformanceMode.AUTO);
            gfxPresetBox.setValue(ProceduralPlanetRenderer.GraphicsPreset.MEDIUM);
            refreshDiagnostics();
        });

        HBox perfRow = new HBox(12, new Label("Adaptive Performance Mode:"), perfModeBox, new Label("Default 3D Preset:"), gfxPresetBox, resetRecBtn);
        perfRow.setAlignment(Pos.CENTER_LEFT);

        VBox graphicsCard = AstraComponents.sectionCard(
                "ADAPTIVE PERFORMANCE & ORBITAL 3D ENGINE",
                perfRow,
                AstraComponents.keyValueRow("Texture Classes", new Label("LOW: 512px (64 div)  •  MEDIUM: 1024px (128 div)  •  HIGH: 2048px (160 div)")),
                AstraComponents.keyValueRow("Resource Policy", new Label("Bounded 250 MB LRU Texture Cache • Lifecycle-Paused Hidden 3D SubScenes"))
        );

        // 3. LIVE APPLICATION DIAGNOSTICS (NO FABRICATED FPS/GPU)
        Button refreshDiagBtn = new Button("Refresh Diagnostics");
        refreshDiagBtn.getStyleClass().add("btn-primary");
        refreshDiagBtn.setOnAction(e -> refreshDiagnostics());

        recentEventsArea.setEditable(false);
        recentEventsArea.setPrefRowCount(4);
        recentEventsArea.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11px;");

        VBox diagCard = AstraComponents.featuredCard(
                "APPLICATION DIAGNOSTICS & RESPONSIVENESS MONITOR (LOCAL ONLY)",
                new HBox(10, refreshDiagBtn),
                AstraComponents.keyValueRow("Application Uptime", uptimeLbl),
                AstraComponents.keyValueRow("Active Workspace", workspaceLbl),
                AstraComponents.keyValueRow("JVM Heap Used / Max", heapLbl),
                AstraComponents.keyValueRow("JavaFX Heartbeat (Last / P95 / Max)", heartbeatLbl),
                AstraComponents.keyValueRow("Recorded UI Stalls (>500 ms)", stallsLbl),
                AstraComponents.keyValueRow("Bounded Task Manager", tasksLbl),
                AstraComponents.keyValueRow("ORBITAL Texture Cache", texCacheLbl),
                AstraComponents.keyValueRow("Midnight Sky Engine", bgStateLbl),
                AstraComponents.keyValueRow("Adaptive Performance State", adaptiveLbl),
                AstraComponents.keyValueRow("GPU Utilization / Native VRAM", new Label("Unavailable via Standard JVM API (Not Fabricated)")),
                recentEventsArea
        );

        // 4. SCIENTIFIC VISUALIZATION & SECURITY
        CheckBox showSymbolsCheck = new CheckBox("Show data point markers on time-series light curves");
        showSymbolsCheck.setSelected(state.isShowChartSymbols());
        showSymbolsCheck.setOnAction(e -> state.setShowChartSymbols(showSymbolsCheck.isSelected()));

        VBox sciSecCard = AstraComponents.sectionCard(
                "SCIENTIFIC VISUALIZATION, STORAGE & SECURITY",
                showSymbolsCheck,
                AstraComponents.keyValueRow("Storage Policy", new Label("25.00 GiB Cumulative Ceiling • 15.0 GiB SSD Safety Reserve")),
                AstraComponents.keyValueRow("Network & SQL Safety", new Label("Read-Only HTTPS Whitelist • Parameterized SQL • 5s Interactive Query Timeout")),
                AstraComponents.keyValueRow("Telemetry Privacy", new Label("100% Local Diagnostics (Zero External Uploads)"))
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
                AstraComponents.keyValueRow("Logical CPU Cores", new Label(Runtime.getRuntime().availableProcessors() + " cores (" + System.getProperty("os.name") + ")"))
        );

        page.getChildren().addAll(appearanceCard, graphicsCard, diagCard, sciSecCard, runtimeCard);
        setContent(page);
        refreshDiagnostics();
    }

    public void refreshDiagnostics() {
        long upSec = ManagementFactory.getRuntimeMXBean().getUptime() / 1000L;
        uptimeLbl.setText(String.format(Locale.US, "%dm %02ds", upSec / 60, upSec % 60));
        workspaceLbl.setText(workspaceSupplier.get());

        Runtime rt = Runtime.getRuntime();
        long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        long maxMb = rt.maxMemory() / (1024L * 1024L);
        heapLbl.setText(String.format(Locale.US, "%d MB / %d MB (%.1f%%)", usedMb, maxMb, (usedMb * 100.0) / Math.max(1, maxMb)));

        if (watchdog != null) {
            heartbeatLbl.setText(String.format(Locale.US, "%d ms / %d ms / %d ms",
                    watchdog.getLastLatencyMs(), watchdog.getP95LatencyMs(), watchdog.getMaxLatencyMs()));
            stallsLbl.setText(String.valueOf(watchdog.getStallCount()));
        } else {
            heartbeatLbl.setText("Unavailable");
            stallsLbl.setText("0");
        }

        AstraTaskManager tm = AstraTaskManager.getInstance();
        tasksLbl.setText(String.format(Locale.US, "Active: %d | Queued: %d | Completed: %d | Cancelled: %d | Failed: %d",
                tm.getActiveTaskCount(), tm.getQueuedTaskCount(), tm.getCompletedTaskCount(), tm.getCancelledTaskCount(), tm.getFailedTaskCount()));
        texCacheLbl.setText(String.format(Locale.US, "%.2f MB / 250.0 MB (%d cached planets)",
                ProceduralPlanetRenderer.getCachedBytes() / (1024.0 * 1024.0), ProceduralPlanetRenderer.getCachedCount()));
        bgStateLbl.setText(backgroundPane != null
                ? String.format(Locale.US, "%s (last draw %.2f ms)", backgroundPane.describeState(), backgroundPane.getLastRenderDurationMs())
                : "Unavailable");
        adaptiveLbl.setText(perfController.describeEffectiveState());

        StringBuilder sb = new StringBuilder();
        if (watchdog != null && !watchdog.getRecentStalls().isEmpty()) {
            for (var s : watchdog.getRecentStalls()) {
                sb.append("[STALL] ").append(s.timestamp()).append(" | ").append(s.latencyMs()).append("ms | ")
                        .append(s.workspace()).append(" | ").append(s.fxTopFrame()).append("\n");
            }
        }
        if (!tm.getRecentErrors().isEmpty()) {
            for (String err : tm.getRecentErrors()) {
                sb.append("[ERROR] ").append(err).append("\n");
            }
        }
        if (sb.isEmpty()) {
            sb.append("Zero UI stalls (>500 ms) and zero task errors recorded in current session.");
        }
        recentEventsArea.setText(sb.toString());
    }
}
