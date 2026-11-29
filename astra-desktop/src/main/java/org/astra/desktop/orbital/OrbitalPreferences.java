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
            String graphicsPreset,
            String lastPlanet,
            List<String> favorites,
            List<String> recentPlanets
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
        String graphicsPreset = props.getProperty("graphicsPreset", "MEDIUM");
        String lastPlanet = props.getProperty("lastPlanet", "TRAPPIST-1 e");
        String favRaw = props.getProperty("favorites", "");
        List<String> favs = favRaw.isBlank() ? List.of() : Arrays.stream(favRaw.split("\\|"))
                .map(String::trim).filter(s -> !s.isBlank()).toList();
        String recRaw = props.getProperty("recentPlanets", "");
        List<String> recents = recRaw.isBlank() ? List.of() : Arrays.stream(recRaw.split("\\|"))
                .map(String::trim).filter(s -> !s.isBlank()).toList();
        return new PrefsData(reduced, audio, graphicsPreset, lastPlanet, favs, recents);
    }

    public static void save(boolean reducedMotion, boolean audioEnabled, String graphicsPreset,
                            String lastPlanet, Collection<String> favorites, Collection<String> recentPlanets) {
        try {
            Files.createDirectories(PREFS_PATH.getParent());
            Properties props = new Properties();
            props.setProperty("reducedMotion", Boolean.toString(reducedMotion));
            props.setProperty("audioEnabled", Boolean.toString(audioEnabled));
            if (graphicsPreset != null && !graphicsPreset.isBlank()) {
                props.setProperty("graphicsPreset", graphicsPreset);
            }
            if (lastPlanet != null && !lastPlanet.isBlank()) {
                props.setProperty("lastPlanet", lastPlanet);
            }
            if (favorites != null && !favorites.isEmpty()) {
                props.setProperty("favorites", String.join("|", favorites));
            }
            if (recentPlanets != null && !recentPlanets.isEmpty()) {
                props.setProperty("recentPlanets", String.join("|", recentPlanets));
            }
            try (OutputStream out = Files.newOutputStream(PREFS_PATH)) {
                props.store(out, "ASTRA ORBITAL Preferences");
            }
        } catch (IOException ignored) {
        }
    }
}
