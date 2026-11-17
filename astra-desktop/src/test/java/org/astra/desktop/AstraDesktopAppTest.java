package org.astra.desktop;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class AstraDesktopAppTest {

    @Test
    @DisplayName("Verify AstraDesktopApp class definition and title metadata")
    void testAppMetadata() {
        assertNotNull(AstraDesktopApp.TITLE);
    }
}
