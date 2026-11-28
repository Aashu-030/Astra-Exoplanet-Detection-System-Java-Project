package org.astra.desktop.state;

import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.characterization.PlanetaryCharacterizationResult;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.transit.TransitFitResult;
import org.astra.validation.vetting.TransitVettingReport;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Centralized reactive state container for the ASTRA desktop workstation.
 * Enforces strict downstream invalidation when upstream datasets or preprocessing parameters change.
 */
public class AstraState {

    public enum PipelineStep {
        IMPORT("1. Import"),
        PREPROCESS("2. Preprocess"),
        DETECT("3. BLS Search"),
        MODEL("4. Physical Fit"),
        CHARACTERIZE("5. Characterize"),
        VET("6. Vet Evidence"),
        EXPORT("7. Export");

        private final String label;

        PipelineStep(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    private AstronomicalDataSet dataset;
    private PreprocessedLightCurve preprocessed;
    private BlsPeriodogram periodogram;
    private BlsCandidate selectedCandidate;
    private TransitFitResult physicalFit;
    private PlanetaryCharacterizationResult boxCharacterization;
    private PlanetaryCharacterizationResult physicalCharacterization;
    private TransitVettingReport vettingReport;

    private String lastError;
    private java.nio.file.Path sourceFilePath;
    private boolean showChartSymbols = false;
    private boolean reducedMotion = false;

    public final AtomicBoolean blsRunning = new AtomicBoolean(false);
    public final AtomicBoolean blsCancelFlag = new AtomicBoolean(false);
    public final AtomicBoolean fitRunning = new AtomicBoolean(false);
    public final AtomicBoolean fitCancelFlag = new AtomicBoolean(false);

    private final List<Runnable> listeners = new ArrayList<>();

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    public void notifyListeners() {
        for (Runnable r : listeners) {
            r.run();
        }
    }

    public void setDataset(AstronomicalDataSet dataset) {
        this.dataset = dataset;
        this.preprocessed = null;
        this.lastError = null;
        invalidateFromDetection();
    }

    public void setPreprocessed(PreprocessedLightCurve preprocessed) {
        this.preprocessed = preprocessed;
        this.lastError = null;
        invalidateFromDetection();
    }

    public void invalidateFromDetection() {
        blsCancelFlag.set(true);
        fitCancelFlag.set(true);
        this.periodogram = null;
        this.selectedCandidate = null;
        invalidateFromModeling();
    }

    public void invalidateFromModeling() {
        fitCancelFlag.set(true);
        this.physicalFit = null;
        this.boxCharacterization = null;
        this.physicalCharacterization = null;
        this.vettingReport = null;
        notifyListeners();
    }

    public AstronomicalDataSet getDataset() { return dataset; }
    public PreprocessedLightCurve getPreprocessed() { return preprocessed; }
    public BlsPeriodogram getPeriodogram() { return periodogram; }
    public BlsCandidate getSelectedCandidate() { return selectedCandidate; }
    public TransitFitResult getPhysicalFit() { return physicalFit; }
    public PlanetaryCharacterizationResult getBoxCharacterization() { return boxCharacterization; }
    public PlanetaryCharacterizationResult getPhysicalCharacterization() { return physicalCharacterization; }
    public TransitVettingReport getVettingReport() { return vettingReport; }
    public String getLastError() { return lastError; }
    public java.nio.file.Path getSourceFilePath() { return sourceFilePath; }
    public void setSourceFilePath(java.nio.file.Path sourceFilePath) { this.sourceFilePath = sourceFilePath; }
    public boolean isShowChartSymbols() { return showChartSymbols; }
    public boolean isReducedMotion() { return reducedMotion; }

    public void setPeriodogram(BlsPeriodogram periodogram) {
        this.periodogram = periodogram;
        this.selectedCandidate = (periodogram != null) ? periodogram.getTopCandidate() : null;
        this.physicalFit = null;
        this.boxCharacterization = null;
        this.physicalCharacterization = null;
        this.vettingReport = null;
        this.lastError = null;
        notifyListeners();
    }

    public void setSelectedCandidate(BlsCandidate candidate) {
        this.selectedCandidate = candidate;
        invalidateFromModeling();
    }

    public void setModelingAndVettingResults(
            TransitFitResult fit,
            PlanetaryCharacterizationResult boxChar,
            PlanetaryCharacterizationResult physChar,
            TransitVettingReport vetting
    ) {
        this.physicalFit = fit;
        this.boxCharacterization = boxChar;
        this.physicalCharacterization = physChar;
        this.vettingReport = vetting;
        this.lastError = null;
        notifyListeners();
    }

    public void setLastError(String lastError) {
        this.lastError = lastError;
        notifyListeners();
    }

    public void setShowChartSymbols(boolean showChartSymbols) {
        this.showChartSymbols = showChartSymbols;
        notifyListeners();
    }

    public void setReducedMotion(boolean reducedMotion) {
        this.reducedMotion = reducedMotion;
        notifyListeners();
    }

    public boolean isStepCompleted(PipelineStep step) {
        return switch (step) {
            case IMPORT -> dataset != null;
            case PREPROCESS -> preprocessed != null;
            case DETECT -> periodogram != null && selectedCandidate != null;
            case MODEL -> physicalFit != null;
            case CHARACTERIZE -> physicalCharacterization != null || boxCharacterization != null;
            case VET -> vettingReport != null;
            case EXPORT -> preprocessed != null;
        };
    }
}
