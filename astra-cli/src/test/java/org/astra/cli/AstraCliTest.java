package org.astra.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class AstraCliTest {

    @Test
    @DisplayName("Verify CLI responds to help and demo commands without exceptions")
    void testCliExecution() {
        assertDoesNotThrow(() -> AstraCli.main(new String[]{"--help"}));
        assertDoesNotThrow(() -> AstraCli.main(new String[]{"--version"}));
        assertDoesNotThrow(() -> AstraCli.main(new String[]{"demo"}));
    }
}
