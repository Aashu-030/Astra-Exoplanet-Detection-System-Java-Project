package org.astra.astronomy.fits;

import nom.tam.fits.BasicHDU;
import nom.tam.fits.BinaryTableHDU;
import nom.tam.fits.Fits;
import nom.tam.fits.FitsException;
import nom.tam.fits.Header;
import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.Mission;
import org.astra.astronomy.model.ObservationMetadata;
import org.astra.astronomy.model.QualityFlags;
import org.astra.core.model.LightCurve;
import org.astra.core.security.NumericalBoundsValidator;
import org.astra.core.security.SecurePathValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Hardened Astronomical FITS Ingestion Engine.
 * Extracts light-curve time series from authentic NASA Kepler and TESS Light Curve Files (LCF).
 */
public class FitsLightCurveReader {

    private static final Logger log = LoggerFactory.getLogger(FitsLightCurveReader.class);
    private static final long MAX_SAFE_FITS_BYTES = 100_000_000L; // 100 MB max for single light-curve file

    public enum FluxType {
        PDCSAP, // Pre-search Data Conditioning SAP (systematics corrected, recommended for transit search)
        SAP     // Simple Aperture Photometry (raw aperture electron counts)
    }

    /**
     * Reads a NASA Kepler or TESS light curve FITS file with default quality masking and PDCSAP flux.
     *
     * @param fitsPath Path to the .fits file
     * @return Fully parsed AstronomicalDataSet
     * @throws IOException   if file I/O fails
     * @throws FitsException if FITS binary table structure is malformed
     */
    public AstronomicalDataSet read(Path fitsPath) throws IOException, FitsException {
        return read(fitsPath, FluxType.PDCSAP, true, true);
    }

    /**
     * Reads a NASA Kepler or TESS light curve FITS file with customizable parameters.
     *
     * @param fitsPath            path to FITS file
     * @param fluxType            SAP or PDCSAP flux
     * @param filterQuality       whether to exclude compromised epochs based on mission bitmasks
     * @param convertToAbsoluteBjd whether to shift BKJD/BTJD timestamps to standard Barycentric Julian Date (BJD)
     * @return AstronomicalDataSet
     */
    public AstronomicalDataSet read(Path fitsPath, FluxType fluxType, boolean filterQuality, boolean convertToAbsoluteBjd)
            throws IOException, FitsException {
        Objects.requireNonNull(fitsPath, "fitsPath must not be null");
        Objects.requireNonNull(fluxType, "fluxType must not be null");

        // Validate file security, existence, and size bounds
        SecurePathValidator.validateFileName(fitsPath.getFileName().toString(), Set.of("fits", "fits.gz"));
        SecurePathValidator.validateInputFile(fitsPath, MAX_SAFE_FITS_BYTES);

        File file = fitsPath.toFile();
        try (Fits fits = new Fits(file)) {
            BasicHDU<?>[] hdus = fits.read();
            if (hdus == null || hdus.length < 2) {
                throw new FitsException("Invalid Light Curve FITS: Expected at least 2 HDUs (Primary + Binary Table), found " +
                        (hdus == null ? 0 : hdus.length));
            }

            Header primaryHeader = hdus[0].getHeader();
            if (!(hdus[1] instanceof BinaryTableHDU tableHdu)) {
                throw new FitsException("Invalid Light Curve FITS: HDU 1 is not a Binary Table HDU (found " +
                        hdus[1].getClass().getSimpleName() + ")");
            }

            // Identify Mission
            String telescope = primaryHeader.getStringValue("TELESCOP");
            Mission mission = Mission.GENERIC;
            if (telescope != null) {
                if (telescope.toUpperCase().contains("KEPLER")) {
                    mission = Mission.KEPLER;
                } else if (telescope.toUpperCase().contains("TESS")) {
                    mission = Mission.TESS;
                }
            }

            String targetId = primaryHeader.getStringValue("OBJECT");
            if (targetId == null || targetId.isBlank()) {
                long keplerId = primaryHeader.getLongValue("KEPLERID", -1);
                if (keplerId != -1) {
                    targetId = "KIC-" + keplerId;
                } else {
                    long ticId = primaryHeader.getLongValue("TICID", -1);
                    if (ticId != -1) {
                        targetId = "TIC-" + ticId;
                    } else {
                        targetId = fitsPath.getFileName().toString();
                    }
                }
            }

            // Extract table columns
            int nRows = tableHdu.getNRows();
            NumericalBoundsValidator.checkArrayAllocation(nRows, NumericalBoundsValidator.MAX_TIME_SERIES_POINTS);

            String timeColName = "TIME";
            String fluxColName = (fluxType == FluxType.PDCSAP) ? "PDCSAP_FLUX" : "SAP_FLUX";
            String errColName = (fluxType == FluxType.PDCSAP) ? "PDCSAP_FLUX_ERR" : "SAP_FLUX_ERR";
            String qualityColName = "QUALITY";

            int timeCol = tableHdu.findColumn(timeColName);
            int fluxCol = tableHdu.findColumn(fluxColName);
            int errCol = tableHdu.findColumn(errColName);
            if (fluxCol < 0 && fluxType == FluxType.PDCSAP) {
                fluxCol = tableHdu.findColumn("SAP_FLUX");
                if (fluxCol >= 0) {
                    fluxColName = "SAP_FLUX";
                    errCol = tableHdu.findColumn("SAP_FLUX_ERR");
                }
            }
            if (fluxCol < 0) {
                fluxCol = tableHdu.findColumn("FLUX");
                if (fluxCol >= 0) {
                    fluxColName = "FLUX";
                    errCol = tableHdu.findColumn("FLUX_ERR");
                }
            }
            int qualityCol = tableHdu.findColumn(qualityColName);

            if (timeCol < 0) {
                throw new FitsException("Unsupported FITS light-curve product: required column '" + timeColName + "' not found");
            }
            if (fluxCol < 0) {
                throw new FitsException("Unsupported FITS light-curve product: missing PDCSAP_FLUX/SAP_FLUX/FLUX");
            }

            Object timeDataObj = tableHdu.getColumn(timeCol);
            Object fluxDataObj = tableHdu.getColumn(fluxCol);
            Object errDataObj = (errCol >= 0) ? tableHdu.getColumn(errCol) : null;
            Object qualityDataObj = (qualityCol >= 0) ? tableHdu.getColumn(qualityCol) : null;

            double[] rawTimes = toDoubleArray(timeDataObj, nRows);
            double[] rawFluxes = toDoubleArray(fluxDataObj, nRows);
            double[] rawErrors = (errDataObj != null) ? toDoubleArray(errDataObj, nRows) : new double[nRows];
            int[] rawQualities = (qualityDataObj != null) ? toIntArray(qualityDataObj, nRows) : new int[nRows];

            int activeMask = (mission == Mission.KEPLER) ? QualityFlags.KEPLER_DEFAULT_BITMASK :
                    (mission == Mission.TESS) ? QualityFlags.TESS_DEFAULT_BITMASK : 0;

            Header tableHeader = tableHdu.getHeader();
            double bjdRefI = tableHeader.getDoubleValue("BJDREFI",
                    primaryHeader.getDoubleValue("BJDREFI", mission.getBjdOffset()));
            double bjdRefF = tableHeader.getDoubleValue("BJDREFF",
                    primaryHeader.getDoubleValue("BJDREFF", 0.0));
            String timeSys = tableHeader.getStringValue("TIMESYS");
            if (timeSys == null) {
                timeSys = primaryHeader.getStringValue("TIMESYS");
            }
            if (timeSys == null) {
                timeSys = "TDB";
            }
            String timeUnit = tableHeader.getStringValue("TIMEUNIT");
            if (timeUnit == null) {
                timeUnit = tableHeader.getStringValue("TUNIT" + (timeCol + 1));
            }
            if (timeUnit == null) {
                timeUnit = "d";
            }

            double bjdOffset = convertToAbsoluteBjd ? (bjdRefI + bjdRefF) : 0.0;

            List<Double> cleanTimes = new ArrayList<>(nRows);
            List<Double> cleanFluxes = new ArrayList<>(nRows);
            List<Double> cleanErrors = new ArrayList<>(nRows);

            for (int i = 0; i < nRows; i++) {
                double t = rawTimes[i];
                double f = rawFluxes[i];
                double e = rawErrors[i];
                int q = rawQualities[i];

                // Filter NaNs, Inf, and non-positive error estimates
                if (Double.isNaN(t) || Double.isInfinite(t) ||
                    Double.isNaN(f) || Double.isInfinite(f) ||
                    Double.isNaN(e) || Double.isInfinite(e)) {
                    continue;
                }

                if (filterQuality && QualityFlags.isFlagged(q, activeMask)) {
                    continue;
                }

                double finalTime = t + bjdOffset;
                cleanTimes.add(finalTime);
                cleanFluxes.add(f);
                cleanErrors.add(e > 0.0 ? e : 0.0001); // Safe floor for flux error
            }

            if (cleanTimes.isEmpty()) {
                throw new FitsException("Zero valid observational epochs extracted from " + fitsPath.getFileName());
            }

            double[] timeArr = cleanTimes.stream().mapToDouble(Double::doubleValue).toArray();
            double[] fluxArr = cleanFluxes.stream().mapToDouble(Double::doubleValue).toArray();
            double[] errorArr = cleanErrors.stream().mapToDouble(Double::doubleValue).toArray();

            LightCurve lightCurve = new LightCurve(targetId, timeArr, fluxArr, errorArr);

            // Extract metadata
            double ra = primaryHeader.getDoubleValue("RA_OBJ", 0.0);
            double dec = primaryHeader.getDoubleValue("DEC_OBJ", 0.0);
            double mag = (mission == Mission.KEPLER) ? primaryHeader.getDoubleValue("KEPMAG", 0.0) :
                    primaryHeader.getDoubleValue("TESSMAG", 0.0);
            String fluxUnit = tableHdu.getHeader().getStringValue("TUNIT" + (fluxCol + 1));
            if (fluxUnit == null) fluxUnit = "e-/s";

            // Extract authentic exposure & cadence integration metadata from FITS headers
            // Do NOT automatically equate timestamp spacing with exposure duration!
            double intTimeSec = tableHeader.getDoubleValue("INT_TIME", primaryHeader.getDoubleValue("INT_TIME", Double.NaN));
            double readTimeSec = tableHeader.getDoubleValue("READTIME", primaryHeader.getDoubleValue("READTIME", 0.0));
            int numFrm = tableHeader.getIntValue("NUM_FRM", primaryHeader.getIntValue("NUM_FRM", -1));
            double timedelDays = tableHeader.getDoubleValue("TIMEDEL", primaryHeader.getDoubleValue("TIMEDEL", Double.NaN));
            double exposureDaysHeader = tableHeader.getDoubleValue("EXPOSURE", primaryHeader.getDoubleValue("EXPOSURE", Double.NaN));
            String obsMode = primaryHeader.getStringValue("OBSMODE");
            double crowdsap = tableHeader.getDoubleValue("CROWDSAP", primaryHeader.getDoubleValue("CROWDSAP", 1.0));

            // Compute empirical median timestamp spacing
            double medianDtSec = 0.0;
            if (timeArr.length >= 2) {
                double[] dts = new double[Math.min(500, timeArr.length - 1)];
                for (int i = 0; i < dts.length; i++) {
                    dts[i] = (timeArr[i + 1] - timeArr[i]) * 86_400.0;
                }
                java.util.Arrays.sort(dts);
                medianDtSec = dts[dts.length / 2];
            }

            double frameSpanSec = Double.isFinite(timedelDays) && timedelDays > 0.0 ? (timedelDays * 86_400.0) : medianDtSec;
            double activeExposureSec;
            if (Double.isFinite(intTimeSec) && intTimeSec > 0.0 && numFrm > 0) {
                // Kepler / TESS standard: NUM_FRM co-added integrations of INT_TIME seconds each (excluding readout deadtime)
                activeExposureSec = intTimeSec * numFrm;
                if (frameSpanSec <= 0.0 && readTimeSec >= 0.0) {
                    frameSpanSec = (intTimeSec + readTimeSec) * numFrm;
                }
            } else if (Double.isFinite(timedelDays) && timedelDays > 0.0) {
                activeExposureSec = timedelDays * 86_400.0;
            } else if (Double.isFinite(exposureDaysHeader) && exposureDaysHeader > 0.0 && exposureDaysHeader < 0.2) {
                activeExposureSec = exposureDaysHeader * 86_400.0;
            } else {
                // Fallback to mission standard only if headers lack INT_TIME/NUM_FRM/TIMEDEL
                activeExposureSec = (mission == Mission.KEPLER) ? 1625.3468 : (mission == Mission.TESS ? 108.0 : medianDtSec);
            }

            String cadenceType = (obsMode != null && !obsMode.isBlank()) ? obsMode.trim().toUpperCase().replace(' ', '_')
                    : (activeExposureSec > 600.0 ? "LONG_CADENCE" : (activeExposureSec > 0.0 ? "SHORT_CADENCE" : "GENERIC"));

            ObservationMetadata metadata = new ObservationMetadata(
                    targetId,
                    mission,
                    primaryHeader.getStringValue("OBJECT"),
                    ra, dec, mag,
                    fluxType.name(),
                    fluxUnit,
                    convertToAbsoluteBjd ? "BJD" : mission.getTimeFormatName(),
                    timeSys,
                    timeUnit,
                    bjdRefI,
                    bjdRefF,
                    timeArr[0],
                    timeArr[timeArr.length - 1],
                    nRows,
                    timeArr.length,
                    activeExposureSec,
                    frameSpanSec > 0.0 ? frameSpanSec : medianDtSec,
                    cadenceType,
                    Double.isFinite(crowdsap) && crowdsap > 0.0 && crowdsap <= 1.0 ? crowdsap : 1.0
            );

            log.info("Successfully ingested {} ({}): {} valid epochs ({} total frames) from {}",
                    targetId, mission.getDisplayName(), timeArr.length, nRows, fitsPath.getFileName());

            return new AstronomicalDataSet(lightCurve, metadata, fitsPath.toAbsolutePath().toString());
        }
    }

    private static double[] toDoubleArray(Object colObj, int size) {
        double[] result = new double[size];
        if (colObj instanceof double[] d) {
            System.arraycopy(d, 0, result, 0, Math.min(d.length, size));
        } else if (colObj instanceof float[] f) {
            for (int i = 0; i < Math.min(f.length, size); i++) {
                result[i] = f[i];
            }
        } else if (colObj instanceof int[] arr) {
            for (int i = 0; i < Math.min(arr.length, size); i++) {
                result[i] = arr[i];
            }
        }
        return result;
    }

    private static int[] toIntArray(Object colObj, int size) {
        int[] result = new int[size];
        if (colObj instanceof int[] arr) {
            System.arraycopy(arr, 0, result, 0, Math.min(arr.length, size));
        } else if (colObj instanceof short[] s) {
            for (int i = 0; i < Math.min(s.length, size); i++) {
                result[i] = s[i];
            }
        }
        return result;
    }
}
