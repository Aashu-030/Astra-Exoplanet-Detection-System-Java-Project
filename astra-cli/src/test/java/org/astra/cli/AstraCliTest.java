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
}
