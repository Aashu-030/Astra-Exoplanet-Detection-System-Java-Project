package org.astra.astronomy.csv;

import org.astra.astronomy.model.AstronomicalDataSet;
import org.astra.astronomy.model.Mission;
import org.astra.core.model.LightCurve;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("CsvLightCurveReader Defensive Ingestion Tests")
class CsvLightCurveReaderTest {

    private CsvLightCurveReader reader;

    @BeforeEach
    void setUp() {
        reader = new CsvLightCurveReader();
    }

    @Test
    @DisplayName("Should parse standard astronomical light curve CSV with headers")
    void testParseValidCsv(@TempDir Path tempDir) throws IOException {
        Path csvFile = tempDir.resolve("test_lightcurve.csv");
        String content = """
                time,flux,error
                2455000.1,1.002,0.0005
                2455000.2,0.998,0.0005
                2455000.3,1.001,0.0004
                2455000.4,0.985,0.0006
                2455000.5,1.000,0.0005
                """;
        Files.writeString(csvFile, content);

        AstronomicalDataSet dataset = reader.read(csvFile, "TARGET-1");
        assertNotNull(dataset);
        assertEquals("TARGET-1", dataset.getMetadata().targetId());
        assertEquals(Mission.GENERIC, dataset.getMetadata().mission());

        LightCurve lc = dataset.getLightCurve();
        assertEquals(5, lc.size());
        assertEquals(2455000.1, lc.getTimeAt(0), 1e-6);
        assertEquals(1.002, lc.getFluxAt(0), 1e-6);
        assertEquals(0.0005, lc.getFluxErrorAt(0), 1e-6);
    }

    @Test
    @DisplayName("Should reject CSV missing required flux or time column")
    void testRejectMissingColumns(@TempDir Path tempDir) throws IOException {
        Path csvFile = tempDir.resolve("invalid_header.csv");
        String content = """
                colA,colB,colC
                1.0,2.0,3.0
                """;
        Files.writeString(csvFile, content);

        assertThrows(IOException.class, () -> reader.read(csvFile, "TARGET-BAD"));
    }

    @Test
    @DisplayName("Should filter out NaN, infinite, and malformed numeric lines")
    void testFilterMalformedLines(@TempDir Path tempDir) throws IOException {
        Path csvFile = tempDir.resolve("dirty_data.csv");
        String content = """
                time,flux,error
                2455000.1,1.002,0.0005
                NaN,1.000,0.001
                2455000.3,Infinity,0.001
                corrupted,line,here
                2455000.5,1.001,0.0005
                """;
        Files.writeString(csvFile, content);

        AstronomicalDataSet dataset = reader.read(csvFile, "TARGET-CLEAN");
        assertEquals(2, dataset.getLightCurve().size());
    }

    @Test
    @DisplayName("Should reject empty CSV file")
    void testRejectEmptyCsv(@TempDir Path tempDir) throws IOException {
        Path csvFile = tempDir.resolve("empty.csv");
        Files.writeString(csvFile, "");

        assertThrows(SecurityException.class, () -> reader.read(csvFile, "TARGET-EMPTY"));
    }
}
