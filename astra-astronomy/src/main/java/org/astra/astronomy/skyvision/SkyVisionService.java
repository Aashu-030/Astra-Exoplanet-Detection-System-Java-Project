package org.astra.astronomy.skyvision;

import org.astra.core.skyvision.SkyFootprint;
import org.astra.core.skyvision.SkyVisionAnalysisResult;
import org.astra.core.skyvision.WcsSolution;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Headless-first orchestrator for ASTRA Sky Vision:
 * loads a telescope image, validates/obtains its WCS astrometric solution,
 * computes its sky footprint, and queries the NASA Exoplanet Archive for host systems in the field.
 */
public class SkyVisionService {

    private final TelescopeImageReader imageReader;
    private final SkyVisionCatalogClient catalogClient;
    private final AstrometryNetClient plateSolver;

    public SkyVisionService() {
        this(new TelescopeImageReader(), new SkyVisionCatalogClient(), new AstrometryNetClient());
    }

    public SkyVisionService(
            TelescopeImageReader imageReader,
            SkyVisionCatalogClient catalogClient,
            AstrometryNetClient plateSolver
    ) {
        this.imageReader = Objects.requireNonNull(imageReader);
        this.catalogClient = Objects.requireNonNull(catalogClient);
        this.plateSolver = Objects.requireNonNull(plateSolver);
    }

    public TelescopeImageData loadImage(Path imagePath) throws IOException {
        return imageReader.read(imagePath);
    }

    public TelescopeImageData plateSolveImage(
            TelescopeImageData imageData,
            Path imagePath,
            String apiKey,
            boolean userConsentedToRemoteUpload,
            AtomicBoolean cancelFlag
    ) throws IOException, InterruptedException {
        WcsSolution solved = plateSolver.plateSolve(
                imagePath, imageData.width(), imageData.height(),
                apiKey, userConsentedToRemoteUpload, cancelFlag);
        return imageData.withWcsSolution(solved, solved.qualitySummary());
    }

    public SkyVisionAnalysisResult identifyExoplanetsInImage(
            TelescopeImageData imageData,
            double searchMarginDeg,
            boolean useLocalCacheIfAvailable
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(imageData, "imageData must not be null");
        if (!imageData.hasValidWcs()) {
            throw new IllegalStateException(
                    "Cannot identify exoplanet hosts without a verified astrometric WCS solution: "
                            + imageData.wcsStatusMessage());
        }

        WcsSolution wcs = imageData.wcsSolution();
        SkyFootprint footprint = wcs.computeFootprint();
        SkyVisionCatalogClient.CatalogQueryOutcome outcome = catalogClient.findExoplanetHostsInField(
                wcs, footprint, searchMarginDeg, useLocalCacheIfAvailable);

        List<String> warnings = new ArrayList<>();
        warnings.add("Positional catalog match only: indicates cataloged sky coordinates fall within the image footprint, not that the planet or host is resolved or transiting in this single image.");
        if (outcome.hostSystems().isEmpty()) {
            warnings.add("No confirmed exoplanet-hosting systems found in the NASA Exoplanet Archive within this sky footprint.");
        }

        return new SkyVisionAnalysisResult(
                imageData.fileName(),
                imageData.format(),
                imageData.width(),
                imageData.height(),
                wcs,
                footprint,
                outcome.hostSystems(),
                outcome.totalPlanetsInField(),
                outcome.sourceDescription(),
                outcome.retrievedAt(),
                warnings
        );
    }

    public int syncFullCatalogCache() throws IOException, InterruptedException {
        return catalogClient.syncFullCatalogCache();
    }

    public int getCachedRecordCount() {
        catalogClient.loadLocalCacheIfPresent();
        return catalogClient.getCachedRecordCount();
    }

    public java.time.Instant getCacheLastSyncedAt() {
        catalogClient.loadLocalCacheIfPresent();
        return catalogClient.getCacheLastSyncedAt();
    }
}
