package org.astra.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URL;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("AstraCli Command Tests")
class AstraCliTest {

    @Test
    @DisplayName("Should display help when called with no arguments")
    void testCliHelp() {
        AstraCli.main(new String[]{});
    }

    @Test
    @DisplayName("Should display version info")
    void testCliVersion() {
        AstraCli.main(new String[]{"--version"});
    }

    @Test
    @DisplayName("Should execute demo command")
    void testCliDemo() {
        AstraCli.main(new String[]{"demo"});
    }

    @Test
    @DisplayName("Should execute load-fits with authentic Kepler observation")
    void testCliLoadFits() throws Exception {
        URL resource = getClass().getResource("/fits/kplr010666592-2009131105131_llc.fits");
        if (resource != null) {
            Path path = Path.of(resource.toURI());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PrintStream origOut = System.out;
            try {
                System.setOut(new PrintStream(out));
                AstraCli.main(new String[]{"load-fits", path.toString()});
                String output = out.toString();
                assertTrue(output.contains("KIC 10666592") || output.contains("10666592"));
                assertTrue(output.contains("Kepler"));
                assertTrue(output.contains("Valid Filtered Epochs:  469"));
            } finally {
                System.setOut(origOut);
            }
        }
    }

    @Test
    @DisplayName("Should execute preprocess-fits on authentic Kepler-10 observation")
    void testCliPreprocessFits() throws Exception {
        Path fitsPath = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr010666592-2009131105131_llc.fits");
        if (java.nio.file.Files.exists(fitsPath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PrintStream origOut = System.out;
            try {
                System.setOut(new PrintStream(out));
                AstraCli.main(new String[]{"preprocess-fits", fitsPath.toString()});
                String output = out.toString();
                assertTrue(output.contains("ASTRA Phase 3A Scientific Preprocessing Report"));
                assertTrue(output.contains("REAL ASTRONOMICAL OBSERVATION (Kepler)"));
                assertTrue(output.contains("KIC 10666592"));
                assertTrue(output.contains("Point-to-Point Scatter:"));
            } finally {
                System.setOut(origOut);
            }
        }
    }

    @Test
    @DisplayName("Should execute detect-transits on authentic Kepler-10 (KIC 11904151) Q2 FITS")
    void testCliDetectTransits() throws Exception {
        Path fitsPath = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        if (java.nio.file.Files.exists(fitsPath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PrintStream origOut = System.out;
            try {
                System.setOut(new PrintStream(out));
                AstraCli.main(new String[]{
                        "detect-transits",
                        fitsPath.toString(),
                        "--min-period=0.5",
                        "--max-period=2.5"
                });
                String output = out.toString();
                assertTrue(output.contains("ASTRA Phase 3B Box Least Squares (BLS) Transit Detection Report"));
                assertTrue(output.contains("KIC 11904151"));
                assertTrue(output.contains("0.837"));
            } finally {
                System.setOut(origOut);
            }
        }
    }

    @Test
    @DisplayName("Should execute characterize-fits on authentic Kepler-10 (KIC 11904151) Q2 FITS")
    void testCliCharacterizeFits() throws Exception {
        Path fitsPath = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011904151-2009259160929_llc.fits");
        if (java.nio.file.Files.exists(fitsPath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PrintStream origOut = System.out;
            try {
                System.setOut(new PrintStream(out));
                AstraCli.main(new String[]{
                        "characterize-fits",
                        fitsPath.toString(),
                        "--albedo=0.0",
                        "--redistribution=0.25",
                        "--mc-samples=5000"
                });
                String output = out.toString();
                assertTrue(output.contains("ASTRA Phase 4A Planetary Physical Characterization Report"));
                assertTrue(output.contains("Matched Host Star:      Kepler-10"));
                assertTrue(output.contains("DEGENERATE_FROM_BOX_MODEL"));
                assertTrue(output.contains("PUBLISHED CATALOG REFERENCE COMPARISON (Kepler-10 b)"));
            } finally {
                System.setOut(origOut);
            }
        }
    }

    @Test
    @DisplayName("Should execute model-and-vet on authentic TrES-2 b (KIC 11446443) Q0 FITS")
    void testCliModelAndVetFits() throws Exception {
        Path fitsPath = Path.of("C:\\astra\\astra-astronomy\\src\\test\\resources\\fits\\kplr011446443-2009131105131_llc.fits");
        if (java.nio.file.Files.exists(fitsPath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PrintStream origOut = System.out;
            try {
                System.setOut(new PrintStream(out));
                AstraCli.main(new String[]{
                        "model-and-vet",
                        fitsPath.toString(),
                        "--supersample=11"
                });
                String output = out.toString();
                assertTrue(output.contains("ASTRA Phase 4B Realistic Transit Modeling & False-Positive Vetting Report"));
                assertTrue(output.contains("Host Star: TrES-2"));
                assertTrue(output.contains("Additional Verification Required"));
                assertTrue(output.contains("NOT_PERFORMED_NO_PIXEL_CENTROID_DATA"));
            } finally {
                System.setOut(origOut);
            }
        }
    }
}
