package org.astra.desktop.orbital;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Lightweight persistent user preferences for ASTRA ORBITAL stored in
 * {@code ~/.astra/preferences.properties}.
 */
public final class OrbitalPreferences {

    private static final Path PREFS_PATH = Path.of(System.getProperty("user.home"), ".astra", "preferences.properties");

    private OrbitalPreferences() {
    }

    public record PrefsData(
            boolean reducedMotion,
            boolean audioEnabled,
            String lastPlanet,
            List<String> favorites
    ) {}

    public static PrefsData load() {
        Properties props = new Properties();
        if (Files.exists(PREFS_PATH)) {
            try (InputStream in = Files.newInputStream(PREFS_PATH)) {
                props.load(in);
            } catch (IOException ignored) {
            }
        }
        boolean reduced = Boolean.parseBoolean(props.getProperty("reducedMotion", "false"));
        boolean audio = Boolean.parseBoolean(props.getProperty("audioEnabled", "false"));
        String lastPlanet = props.getProperty("lastPlanet", "TRAPPIST-1 e");
        String favRaw = props.getProperty("favorites", "");
        List<String> favs = favRaw.isBlank() ? List.of() : Arrays.stream(favRaw.split("\\|"))
                .map(String::trim).filter(s -> !s.isBlank()).toList();
        return new PrefsData(reduced, audio, lastPlanet, favs);
    }

    public static void save(boolean reducedMotion, boolean audioEnabled, String lastPlanet, Collection<String> favorites) {
        try {
            Files.createDirectories(PREFS_PATH.getParent());
            Properties props = new Properties();
            props.setProperty("reducedMotion", Boolean.toString(reducedMotion));
            props.setProperty("audioEnabled", Boolean.toString(audioEnabled));
            if (lastPlanet != null && !lastPlanet.isBlank()) {
                props.setProperty("lastPlanet", lastPlanet);
            }
            if (favorites != null && !favorites.isEmpty()) {
                props.setProperty("favorites", String.join("|", favorites));
            }
            try (OutputStream out = Files.newOutputStream(PREFS_PATH)) {
                props.store(out, "ASTRA ORBITAL Preferences");
            }
        } catch (IOException ignored) {
        }
    }
}
