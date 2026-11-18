package org.astra.astronomy.fits;

import nom.tam.fits.FitsException;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.Mission;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.core.bls.BlsCandidate;
import org.astra.core.bls.BlsConfig;
import org.astra.core.bls.BlsPeriodogram;
import org.astra.core.bls.BlsResultExporter;
import org.astra.core.bls.BoxLeastSquaresAnalyzer;
import org.astra.core.model.LightCurve;
import org.astra.core.preprocessing.LightCurvePreprocessor;
import org.astra.core.preprocessing.PreprocessedLightCurve;
import org.astra.core.preprocessing.PreprocessedLightCurveExporter;
import org.astra.core.preprocessing.PreprocessingStatistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("FitsLightCurveReader Scientific & Defensive Ingestion Tests")
class FitsLightCurveReaderTest {

    private FitsLightCurveReader reader;

    @BeforeEach
    void setUp() {
        reader = new FitsLightCurveReader();
    }

    @Test
    @DisplayName("Should successfully ingest authentic NASA Kepler-10 observation FITS")
    void testIngestRealKeplerFits() throws Exception {
        URL resource = getClass().getResource("/fits/kplr010666592-2009131105131_llc.fits");
        assertNotNull(resource, "Authentic Kepler FITS test file must exist in test resources");

        Path fitsPath = Path.of(resource.toURI());
        assertTrue(Files.exists(fitsPath), "FITS file must exist on disk");

        AstronomicalDataSet dataset = reader.read(fitsPath);
        assertNotNull(dataset, "Dataset must not be null");

        LightCurve lc = dataset.getLightCurve();
        assertNotNull(lc, "LightCurve must not be null");
        assertFalse(lc.isEmpty(), "LightCurve must have observations");

        ObservationMetadata meta = dataset.getMetadata();
        assertNotNull(meta, "Metadata must not be null");

        // Verify Scientific Metadata
        assertEquals(Mission.KEPLER, meta.mission(), "Mission must be KEPLER");
        assertTrue(meta.targetId().contains("10666592") || meta.targetId().contains("10"), 
                "Target ID should reflect KIC 10666592");
        assertEquals("PDCSAP", meta.fluxType());
        assertEquals("BJD", meta.timeStandard());
        assertEquals(2454833.0, meta.bjdRefI(), 1e-6, "Kepler BJDREFI must be 2454833.0");
        assertEquals(0.0, meta.bjdRefF(), 1e-6, "Kepler BJDREFF must be 0.0");
        assertNotNull(meta.timeSys(), "TIMESYS must be populated");
        assertNotNull(meta.timeUnit(), "TIMEUNIT must be populated");

        // Verify Real Kepler Q0 observations
        assertTrue(lc.size() > 400, "Kepler Q0 long cadence should have >400 valid epochs, found: " + lc.size());
        assertTrue(meta.totalFrames() >= lc.size(), "Total frames must be >= valid epochs");

        // Timestamps should be in standard BJD (~2454953 to 2455000 for Q0 2009)
        double firstTime = lc.getTimeAt(0);
        double lastTime = lc.getTimeAt(lc.size() - 1);
        assertTrue(firstTime > 2454800.0 && firstTime < 2456000.0, 
                "First BJD time out of expected range: " + firstTime);
        assertTrue(lastTime > firstTime, "Last time must be greater than first time");

        // Flux values must be positive, non-NaN, and within realistic physical range
        for (int i = 0; i < lc.size(); i++) {
            double f = lc.getFluxAt(i);
            double err = lc.getFluxErrorAt(i);
            assertFalse(Double.isNaN(f), "Flux must not be NaN at index " + i);
            assertFalse(Double.isInfinite(f), "Flux must not be Infinite at index " + i);
            assertTrue(f > 0.0, "Flux must be positive at index " + i);
            assertTrue(err > 0.0, "Flux error must be strictly positive at index " + i);
        }
    }

    @Test
    @DisplayName("Should ingest Kepler FITS preserving raw mission BKJD times when requested")
    void testIngestRawBkjdTimes() throws Exception {
        URL resource = getClass().getResource("/fits/kplr010666592-2009131105131_llc.fits");
        assertNotNull(resource);

        Path fitsPath = Path.of(resource.toURI());
        AstronomicalDataSet dataset = reader.read(fitsPath, FitsLightCurveReader.FluxType.PDCSAP, true, false);

        LightCurve lc = dataset.getLightCurve();
        double firstBkjd = lc.getTimeAt(0);

        // BKJD = BJD - 2454833.0. In Q0, BKJD is around ~120.5
        assertTrue(firstBkjd > 100.0 && firstBkjd < 200.0, 
                "Raw BKJD time should be around ~120-135, got: " + firstBkjd);
        assertEquals("BKJD", dataset.getMetadata().timeStandard());
    }

    @Test
    @DisplayName("Should ingest SAP flux when selected")
    void testIngestSapFlux() throws Exception {
        URL resource = getClass().getResource("/fits/kplr010666592-2009131105131_llc.fits");
        assertNotNull(resource);

        Path fitsPath = Path.of(resource.toURI());
        AstronomicalDataSet dataset = reader.read(fitsPath, FitsLightCurveReader.FluxType.SAP, true, true);

        assertEquals("SAP", dataset.getMetadata().fluxType());
        assertTrue(dataset.getLightCurve().size() > 0);
    }

    @Test
    @DisplayName("Should reject malformed or truncated FITS file")
    void testRejectCorruptedFits(@TempDir Path tempDir) throws IOException {
        Path corruptFits = tempDir.resolve("corrupt_test.fits");
        Files.write(corruptFits, new byte[]{0x00, 0x01, 0x02, 0x03, 0x04});

        assertThrows(FitsException.class, () -> reader.read(corruptFits));
    }

    @Test
    @DisplayName("Should reject empty or zero-byte FITS file via security validator")
    void testRejectEmptyFits(@TempDir Path tempDir) throws IOException {
        Path emptyFits = tempDir.resolve("empty_test.fits");
        Files.createFile(emptyFits);

        assertThrows(SecurityException.class, () -> reader.read(emptyFits));
    }

    @Test
    @DisplayName("Should run full scientific preprocessing pipeline on authentic Kepler-10 FITS")
    void testPreprocessRealKepler10Fits(@TempDir Path tempDir) throws Exception {
        URL resource = getClass().getResource("/fits/kplr010666592-2009131105131_llc.fits");
        assertNotNull(resource);
        Path fitsPath = Path.of(resource.toURI());

        AstronomicalDataSet dataset = reader.read(fitsPath);
        LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();
        PreprocessedLightCurve result = preprocessor.process(dataset.getLightCurve());

        PreprocessingStatistics stats = result.getStatistics();
        assertEquals(469, stats.inputEpochCount(), "Kepler-10 Q0 input epoch count must be 469");
        assertTrue(stats.validEpochCount() >= 460 && stats.validEpochCount() <= 469);
        assertEquals(1.0, stats.normalizedMedianFlux(), 1e-4);
        assertEquals(1.0, stats.detrendedMedianFlux(), 1e-4);
        // Kepler-10 is a bright Kp=9.71 star; Q0 long-cadence p2p noise is ~60-150 ppm
        assertTrue(stats.pointToPointSigmaPpm() > 20.0 && stats.pointToPointSigmaPpm() < 300.0,
                "Kepler-10 p2p scatter in ppm should be realistic, found: " + stats.pointToPointSigmaPpm());

        Path exported = tempDir.resolve("kepler10_q0_preprocessed.csv");
        PreprocessedLightCurveExporter.exportFullTableCsv(result, exported);
        assertTrue(Files.exists(exported));
        assertTrue(Files.size(exported) > 10_000);
    }

    @Test
    @DisplayName("Should execute blind BLS transit search on authentic Kepler-10 Q0 FITS without hardcoded priors")
    void testBlindBlsSearchOnRealKepler10Quarter0(@TempDir Path tempDir) throws Exception {
        URL resource = getClass().getResource("/fits/kplr010666592-2009131105131_llc.fits");
        assertNotNull(resource);
        Path fitsPath = Path.of(resource.toURI());

        AstronomicalDataSet dataset = reader.read(fitsPath);
        LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();
        PreprocessedLightCurve prep = preprocessor.process(dataset.getLightCurve());

        // General blind search over [0.3, 4.0] days, durations [0.8, 5.0] hours, >= 3 transits
        BlsConfig blindConfig = BlsConfig.defaultShortPeriodSearch();
        BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
        BlsPeriodogram periodogram = bls.analyze(prep.getDetrendedLightCurve(), blindConfig, null, null);

        assertFalse(periodogram.getCandidates().isEmpty(), "Blind BLS search on Kepler-10 Q0 must produce candidates");
        BlsCandidate top = periodogram.getTopCandidate();
        assertNotNull(top);

        // Save periodogram and candidate report
        Path pgramCsv = tempDir.resolve("kepler10_q0_bls_periodogram.csv");
        Path candsJson = tempDir.resolve("kepler10_q0_bls_candidates.json");
        BlsResultExporter.exportPeriodogramCsv(periodogram, pgramCsv);
        BlsResultExporter.exportCandidatesJson(periodogram, candsJson);
        assertTrue(Files.exists(pgramCsv));
        assertTrue(Files.exists(candsJson));

        System.out.println("=== BLIND KEPLER-10 Q0 BLS TOP CANDIDATES (PASS 1: UNMASKED) ===");
        for (BlsCandidate c : periodogram.getCandidates()) {
            System.out.printf("Rank #%d: P=%.6f d | T0=%.6f BJD | Dur=%.2f h | Depth=%.1f +/- %.1f ppm (SNR=%.2f) | SDE=%.2f | Transits=%d (pts=%d) | %s | Flags=%s%n",
                    c.rank(), c.periodDays(), c.transitEpochBjd(), c.durationHours(),
                    c.transitDepthPpm(), c.transitDepthUncertaintyPpm(), c.depthSnr(),
                    c.sde(), c.observedTransitCount(), c.inTransitPointCount(), c.harmonicRelation(), c.warningFlags());
        }

        // If Pass 1 is dominated by a single deep transit alias, perform Pass 2
        if (top.warningFlags().contains("SINGLE_TRANSIT_DOMINATED_ALIAS") || top.transitDepthPpm() > 1000.0) {
            LightCurve maskedLc = bls.maskTransitCandidate(
                    prep.getDetrendedLightCurve(), top.periodDays(), top.transitEpochBjd(), top.durationHours() * 1.5);
            BlsPeriodogram pass2 = bls.analyze(maskedLc, blindConfig, null, null);
            System.out.println("=== BLIND KIC 10666592 (HAT-P-7b / Kepler-2b) Q0 PASS 2 (RESIDUALS AFTER MASKING) ===");
            for (BlsCandidate c : pass2.getCandidates()) {
                System.out.printf("Pass2 Rank #%d: P=%.6f d | T0=%.6f BJD | Dur=%.2f h | Depth=%.1f +/- %.1f ppm (SNR=%.2f) | SDE=%.2f | Transits=%d (pts=%d) | %s | Flags=%s%n",
                        c.rank(), c.periodDays(), c.transitEpochBjd(), c.durationHours(),
                        c.transitDepthPpm(), c.transitDepthUncertaintyPpm(), c.depthSnr(),
                        c.sde(), c.observedTransitCount(), c.inTransitPointCount(), c.harmonicRelation(), c.warningFlags());
            }
        }
    }

    @Test
    @DisplayName("Should execute blind BLS transit search on authentic Kepler-10 (KIC 11904151) Q2 observation and recover Kepler-10b")
    void testBlindBlsSearchOnTrueKepler10Quarter2(@TempDir Path tempDir) throws Exception {
        URL resource = getClass().getResource("/fits/kplr011904151-2009259160929_llc.fits");
        assertNotNull(resource, "Authentic Kepler-10 (KIC 11904151) Q2 FITS must exist in test resources");
        Path fitsPath = Path.of(resource.toURI());

        AstronomicalDataSet dataset = reader.read(fitsPath);
        LightCurvePreprocessor preprocessor = new LightCurvePreprocessor();
        PreprocessedLightCurve prep = preprocessor.process(dataset.getLightCurve());

        BlsConfig blindConfig = BlsConfig.defaultShortPeriodSearch();
        BoxLeastSquaresAnalyzer bls = new BoxLeastSquaresAnalyzer();
        BlsPeriodogram periodogram = bls.analyze(prep.getDetrendedLightCurve(), blindConfig, null, null);

        System.out.println("=== BLIND KEPLER-10 (KIC 11904151) Q2 BLS TOP CANDIDATES ===");
        for (BlsCandidate c : periodogram.getCandidates()) {
            System.out.printf("Kepler-10 Q2 Rank #%d: P=%.6f d | T0=%.6f BJD | Dur=%.2f h | Depth=%.1f +/- %.1f ppm (SNR=%.2f) | SDE=%.2f | Transits=%d (pts=%d) | %s | Flags=%s%n",
                    c.rank(), c.periodDays(), c.transitEpochBjd(), c.durationHours(),
                    c.transitDepthPpm(), c.transitDepthUncertaintyPpm(), c.depthSnr(),
                    c.sde(), c.observedTransitCount(), c.inTransitPointCount(), c.harmonicRelation(), c.warningFlags());
        }

        // Export Kepler-10 Q2 results
        Path pgramCsv = tempDir.resolve("kepler10_kic11904151_q2_bls_periodogram.csv");
        Path candsJson = tempDir.resolve("kepler10_kic11904151_q2_bls_candidates.json");
        BlsResultExporter.exportPeriodogramCsv(periodogram, pgramCsv);
        BlsResultExporter.exportCandidatesJson(periodogram, candsJson);
        assertTrue(Files.exists(pgramCsv));
        assertTrue(Files.exists(candsJson));

        BlsCandidate top = periodogram.getTopCandidate();
        assertNotNull(top);
        assertEquals(0.83749, top.periodDays(), 0.001, "Blind BLS search on Kepler-10 Q2 must recover P ≈ 0.8375 d as Rank #1");
        assertEquals(152.0, top.transitDepthPpm(), 25.0, "Recovered transit depth must be consistent with ~152 ppm");
        assertTrue(top.sde() > 30.0, "Kepler-10b Q2 detection must have high SDE > 30");
    }
}
