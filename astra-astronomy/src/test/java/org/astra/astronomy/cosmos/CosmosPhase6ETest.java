package org.astra.astronomy.cosmos;

import org.astra.astronomy.observatory.ObservatoryArchiveService;
import org.astra.astronomy.spectra.SpectraArchiveService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CosmosPhase6ETest {

    @Test
    void observatoryOfflineSearchAndTargetResolutionWorkWithoutNetwork() {
        ObservatoryArchiveService svc = new ObservatoryArchiveService();
        svc.setOfflineMode(true);

        var tr = svc.resolveTarget("WASP-39 b");
        assertTrue(tr.resolved());
        assertEquals(217.3267, tr.raDeg(), 0.01);

        List<ObservatoryArchiveService.ObservatoryObservation> jwst = svc.searchObservations("WASP-39", "JWST", "ALL", 20);
        assertFalse(jwst.isEmpty());
        assertTrue(jwst.stream().allMatch(o -> "JWST".equals(o.observatory())));

        List<ObservatoryArchiveService.ObservatoryObservation> hst = svc.searchObservations("WASP-39", "HST", "ALL", 20);
        assertFalse(hst.isEmpty());
        assertTrue(hst.stream().allMatch(o -> "HST".equals(o.observatory())));

        assertFalse(ObservatoryArchiveService.isSupportedProduct("JWST", "NIRSpec", "spectrum", 1));
        assertTrue(ObservatoryArchiveService.isSupportedProduct("JWST", "NIRSpec", "spectrum", 3));
    }

    @Test
    void spectraLibraryDistinguishesCategoriesAndEvidenceWithoutFabrication() {
        SpectraArchiveService svc = new SpectraArchiveService();
        List<SpectraArchiveService.SpectrumDataset> lib = svc.getPublishedSpectraLibrary();
        assertTrue(lib.size() >= 5);

        assertTrue(lib.stream().anyMatch(s -> s.category() == SpectraArchiveService.SpectrumCategory.TRANSMISSION));
        assertTrue(lib.stream().anyMatch(s -> s.category() == SpectraArchiveService.SpectrumCategory.EMISSION_ECLIPSE));
        assertTrue(lib.stream().anyMatch(s -> s.category() == SpectraArchiveService.SpectrumCategory.DIRECT_IMAGING));

        List<SpectraArchiveService.MolecularBand> bands = SpectraArchiveService.getReferenceMolecularBands();
        assertTrue(bands.size() >= 10);
        assertTrue(bands.stream().allMatch(b -> b.defaultStatus() == SpectraArchiveService.EvidenceStatus.THEORETICAL_REFERENCE));
    }

    @Test
    void ssrfAllowlistBlocksUntrustedObservatoryDownloadHosts() {
        ObservatoryArchiveService svc = new ObservatoryArchiveService();
        var untrusted = new ObservatoryArchiveService.ObservatoryObservation(
                "evil_obs", "JWST", "NIRSpec", "NRS1", "999",
                "WASP-39", 217.3, -3.4, "2023-01-01", "G395H", "2.8-5.1 um",
                100.0, 3, "spectrum", 1024L, true, true,
                "http://169.254.169.254/latest/meta-data/", "Untrusted");
        assertThrows(SecurityException.class, () -> svc.downloadPublicProduct(untrusted, null));
    }
}
