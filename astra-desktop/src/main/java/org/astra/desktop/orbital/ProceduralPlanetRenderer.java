package org.astra.desktop.orbital;

import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Deterministic procedural planetary texture generator for ASTRA ORBITAL.
 * Generates seamless equirectangular diffuse, bump/height, specular, and emissive maps
 * using spherical 3D value-fBm noise so there are no longitude seam or polar pinch artifacts.
 *
 * <p>All outputs are strictly labeled as scientifically informed artistic impressions.
 */
public final class ProceduralPlanetRenderer {

    public enum GraphicsPreset {
        LOW(256, 128, 36),
        MEDIUM(512, 256, 64),
        HIGH(1024, 512, 96);

        private final int width;
        private final int height;
        private final int sphereDivisions;

        GraphicsPreset(int width, int height, int sphereDivisions) {
            this.width = width;
            this.height = height;
            this.sphereDivisions = sphereDivisions;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public int sphereDivisions() {
            return sphereDivisions;
        }
    }

    public record PlanetTextures(
            WritableImage diffuseMap,
            WritableImage bumpMap,
            WritableImage specularMap,
            WritableImage selfIlluminationMap,
            Color atmosphereColor,
            boolean hasRings,
            long estimatedBytes
    ) {}

    /** Hard cap of 250 MB for ORBITAL procedural texture cache per Phase 6D resource policy. */
    public static final long MAX_CACHE_BYTES = 250L * 1024L * 1024L;

    private static final Map<String, PlanetTextures> CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private static long currentCacheBytes = 0L;

    private ProceduralPlanetRenderer() {
    }

    public static synchronized long getCachedBytes() {
        return currentCacheBytes;
    }

    public static synchronized int getCachedCount() {
        return CACHE.size();
    }

    public static synchronized void clearCache() {
        CACHE.clear();
        currentCacheBytes = 0L;
    }

    public static PlanetTextures generateTextures(OrbitalPlanetModel planet, GraphicsPreset preset) {
        String cacheKey = planet.planetName() + "|" + planet.seed() + "|" + preset.name();
        synchronized (ProceduralPlanetRenderer.class) {
            PlanetTextures existing = CACHE.get(cacheKey);
            if (existing != null) {
                return existing;
            }
        }

        int w = preset.width();
        int h = preset.height();
        long seed = planet.seed();
        OrbitalPlanetModel.PlanetClass cls = planet.classify();
        double teq = Double.isFinite(planet.equilibriumTempK()) ? planet.equilibriumTempK() : 300.0;

        WritableImage diffuse = new WritableImage(w, h);
        WritableImage bump = new WritableImage(w, h);
        WritableImage spec = new WritableImage(w, h);
        WritableImage emissive = new WritableImage(w, h);

        PixelWriter dw = diffuse.getPixelWriter();
        PixelWriter bw = bump.getPixelWriter();
        PixelWriter sw = spec.getPixelWriter();
        PixelWriter ew = emissive.getPixelWriter();

        boolean isGiant = cls == OrbitalPlanetModel.PlanetClass.GAS_GIANT
                || cls == OrbitalPlanetModel.PlanetClass.HOT_GIANT
                || cls == OrbitalPlanetModel.PlanetClass.NEPTUNE_LIKE
                || cls == OrbitalPlanetModel.PlanetClass.SUB_NEPTUNE;

        for (int y = 0; y < h; y++) {
            double v = (y + 0.5) / h;
            double lat = (0.5 - v) * Math.PI;
            double cosLat = Math.cos(lat);
            double sinLat = Math.sin(lat);

            for (int x = 0; x < w; x++) {
                double u = (x + 0.5) / w;
                double lon = u * 2.0 * Math.PI;
                double nx = cosLat * Math.cos(lon);
                double ny = sinLat;
                double nz = cosLat * Math.sin(lon);

                double n1 = fbm(nx * 2.4, ny * 2.4, nz * 2.4, seed, 4);
                double n2 = fbm(nx * 6.5 + 3.1, ny * 6.5 - 1.7, nz * 6.5 + 5.2, seed ^ 0x9E3779B97F4A7C15L, 3);

                Color dCol;
                double heightVal;
                double specVal;
                Color eCol = Color.BLACK;

                switch (cls) {
                    case LAVA_WORLD -> {
                        double ridge = 1.0 - Math.abs(n2 * 2.0 - 1.0);
                        double fissure = Math.pow(Math.max(0.0, ridge), 4.0);
                        double crust = clamp01(n1 * 0.7 + 0.25);
                        if (fissure > 0.42) {
                            double glow = clamp01((fissure - 0.42) / 0.58);
                            dCol = lerp(Color.rgb(60, 18, 8), Color.rgb(255, 175, 45), glow);
                            eCol = lerp(Color.rgb(120, 20, 0), Color.rgb(255, 140, 20), glow);
                            heightVal = 0.25;
                            specVal = 0.08;
                        } else {
                            dCol = lerp(Color.rgb(24, 22, 26), Color.rgb(66, 54, 50), crust);
                            heightVal = 0.45 + 0.45 * crust;
                            specVal = 0.14;
                        }
                    }
                    case ROCKY_TERRESTRIAL -> {
                        boolean temperate = teq >= 220.0 && teq <= 340.0;
                        boolean icy = teq < 220.0;
                        double warp = fbm(nx * 1.8 + 7.1, ny * 1.8, nz * 1.8 - 2.3, seed ^ 0x517cc1b727220a95L, 3);
                        double elev = clamp01(0.50 * n1 + 0.35 * n2 + 0.15 * warp);
                        if (icy) {
                            dCol = lerp(Color.rgb(120, 152, 186), Color.rgb(228, 240, 250), elev);
                            heightVal = 0.32 + 0.58 * elev;
                            specVal = elev < 0.42 ? 0.58 : 0.20;
                        } else if (temperate) {
                            double seaLevel = 0.49;
                            double polar = Math.abs(sinLat) + (n2 - 0.5) * 0.12;
                            double iceBlend = clamp01((polar - 0.78) / 0.10);
                            Color baseCol;
                            if (elev < seaLevel) {
                                double depth = elev / seaLevel;
                                baseCol = depth < 0.78
                                        ? lerp(Color.rgb(8, 32, 78), Color.rgb(22, 82, 142), depth / 0.78)
                                        : lerp(Color.rgb(22, 82, 142), Color.rgb(46, 134, 178), (depth - 0.78) / 0.22);
                                heightVal = 0.22;
                                specVal = 0.82;
                            } else {
                                double land = (elev - seaLevel) / (1.0 - seaLevel);
                                double aridLat = Math.exp(-Math.pow((Math.abs(sinLat) - 0.30) / 0.18, 2.0));
                                Color lush = lerp(Color.rgb(38, 96, 56), Color.rgb(72, 128, 66), clamp01(n2));
                                Color desert = Color.rgb(174, 144, 96);
                                Color veg = lerp(lush, desert, aridLat * 0.55);
                                baseCol = land < 0.42 ? veg
                                        : land < 0.75 ? lerp(veg, Color.rgb(122, 104, 84), (land - 0.42) / 0.33)
                                        : lerp(Color.rgb(122, 104, 84), Color.rgb(212, 214, 218), (land - 0.75) / 0.25);
                                heightVal = 0.34 + 0.66 * land;
                                specVal = 0.08;
                            }
                            dCol = lerp(baseCol, Color.rgb(236, 244, 252), iceBlend);
                            heightVal = heightVal * (1.0 - iceBlend) + 0.65 * iceBlend;
                            specVal = specVal * (1.0 - iceBlend) + 0.28 * iceBlend;
                        } else {
                            // Arid / Mars-like / cratered rocky world
                            double crater = Math.abs(Math.sin(n2 * 18.0)) * 0.12;
                            dCol = lerp(Color.rgb(82, 46, 36), Color.rgb(206, 138, 94), clamp01(elev + crater));
                            heightVal = 0.28 + 0.70 * clamp01(elev + crater);
                            specVal = 0.08;
                        }
                    }
                    case SUPER_EARTH -> {
                        double elev = clamp01(0.5 * n1 + 0.5 * n2);
                        Color base = teq > 600.0
                                ? lerp(Color.rgb(88, 52, 44), Color.rgb(185, 125, 86), elev)
                                : lerp(Color.rgb(42, 64, 96), Color.rgb(142, 154, 164), elev);
                        dCol = base;
                        heightVal = 0.35 + 0.6 * elev;
                        specVal = teq < 450.0 && elev < 0.38 ? 0.5 : 0.14;
                    }
                    case SUB_NEPTUNE -> {
                        double band = 0.5 + 0.5 * Math.sin(lat * 9.0 + n1 * 3.2);
                        double swirl = clamp01(0.65 * band + 0.35 * n2);
                        dCol = lerp(Color.rgb(24, 92, 138), Color.rgb(112, 206, 224), swirl);
                        heightVal = 0.45 + 0.12 * swirl;
                        specVal = 0.35;
                    }
                    case NEPTUNE_LIKE -> {
                        double band = 0.5 + 0.5 * Math.sin(lat * 12.0 + n1 * 2.5);
                        double streak = clamp01(0.7 * band + 0.3 * n2);
                        dCol = lerp(Color.rgb(22, 62, 168), Color.rgb(98, 178, 245), streak);
                        heightVal = 0.48 + 0.1 * streak;
                        specVal = 0.38;
                    }
                    case GAS_GIANT -> {
                        double warp = n1 * 3.1 + n2 * 1.1;
                        double band = 0.5 + 0.5 * Math.sin(lat * 18.0 + warp);
                        double fineBand = 0.5 + 0.5 * Math.sin(lat * 38.0 - warp * 0.6);
                        double vortexDist = Math.hypot((lat + 0.32) * 3.2, (lon - 2.2) * 1.5);
                        double storm = Math.exp(-vortexDist * vortexDist * 2.2);
                        double zone = clamp01(0.62 * band + 0.22 * fineBand + 0.16 * n2);
                        Color c1 = Color.rgb(124, 84, 58);
                        Color c2 = Color.rgb(228, 204, 172);
                        Color c3 = Color.rgb(182, 132, 90);
                        Color banded = zone < 0.5 ? lerp(c1, c2, zone * 2.0) : lerp(c2, c3, (zone - 0.5) * 2.0);
                        dCol = lerp(banded, Color.rgb(208, 112, 74), storm * 0.75);
                        heightVal = 0.45 + 0.10 * zone + 0.06 * storm;
                        specVal = 0.22;
                    }
                    case HOT_GIANT -> {
                        double warp = n1 * 3.4 + n2 * 1.1;
                        double band = 0.5 + 0.5 * Math.sin(lat * 14.0 + warp);
                        double hotSpot = Math.max(0.0, nx);
                        Color night = lerp(Color.rgb(24, 18, 42), Color.rgb(94, 34, 58), band);
                        Color day = lerp(Color.rgb(185, 68, 28), Color.rgb(255, 168, 76), clamp01(band * 0.6 + n2 * 0.4));
                        dCol = lerp(night, day, Math.pow(hotSpot, 1.3));
                        double glow = Math.pow(hotSpot, 2.2) * (0.4 + 0.6 * band);
                        eCol = Color.color(clamp01(glow * 0.85), clamp01(glow * 0.28), clamp01(glow * 0.06));
                        heightVal = 0.47 + 0.08 * band;
                        specVal = 0.18;
                    }
                    default -> {
                        double grid = (Math.abs(Math.sin(lat * 12.0)) < 0.04 || Math.abs(Math.sin(lon * 12.0)) < 0.04) ? 0.25 : 0.0;
                        double shade = clamp01(0.4 + 0.4 * n1 + grid);
                        dCol = lerp(Color.rgb(54, 68, 92), Color.rgb(112, 134, 164), shade);
                        heightVal = 0.5;
                        specVal = 0.2;
                    }
                }

                dw.setColor(x, y, dCol);
                int bGray = (int) Math.round(clamp01(heightVal) * 255.0);
                bw.setColor(x, y, Color.grayRgb(bGray));
                int sGray = (int) Math.round(clamp01(specVal) * 255.0);
                sw.setColor(x, y, Color.grayRgb(sGray));
                ew.setColor(x, y, eCol);
            }
        }

        Color atmo = switch (cls) {
            case LAVA_WORLD -> Color.rgb(255, 110, 45, 0.11);
            case ROCKY_TERRESTRIAL -> (teq >= 220 && teq <= 340)
                    ? Color.rgb(88, 174, 255, 0.10)
                    : Color.rgb(210, 152, 118, 0.06);
            case SUPER_EARTH -> Color.rgb(120, 185, 240, 0.10);
            case SUB_NEPTUNE, NEPTUNE_LIKE -> Color.rgb(80, 190, 255, 0.13);
            case GAS_GIANT -> Color.rgb(235, 200, 160, 0.08);
            case HOT_GIANT -> Color.rgb(255, 130, 70, 0.12);
            default -> Color.rgb(120, 150, 200, 0.06);
        };

        boolean rings = cls == OrbitalPlanetModel.PlanetClass.GAS_GIANT
                && (Math.abs(seed % 5) == 0)
                && (!Double.isFinite(planet.orbitalPeriodDays()) || planet.orbitalPeriodDays() > 20.0);

        long bytes = 4L * 4L * w * h; // 4 maps * 4 bytes/px
        PlanetTextures result = new PlanetTextures(diffuse, bump, spec, emissive, atmo, rings, bytes);

        synchronized (ProceduralPlanetRenderer.class) {
            while (currentCacheBytes + bytes > MAX_CACHE_BYTES && !CACHE.isEmpty()) {
                Iterator<Map.Entry<String, PlanetTextures>> it = CACHE.entrySet().iterator();
                Map.Entry<String, PlanetTextures> oldest = it.next();
                currentCacheBytes -= oldest.getValue().estimatedBytes();
                it.remove();
            }
            CACHE.put(cacheKey, result);
            currentCacheBytes += bytes;
        }
        return result;
    }

    private static double fbm(double x, double y, double z, long seed, int octaves) {
        double sum = 0.0;
        double amp = 0.5;
        double freq = 1.0;
        double norm = 0.0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * valueNoise3D(x * freq, y * freq, z * freq, seed + i * 1013904223L);
            norm += amp;
            amp *= 0.5;
            freq *= 2.02;
        }
        return sum / Math.max(1e-9, norm);
    }

    private static double valueNoise3D(double x, double y, double z, long seed) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        int iz = (int) Math.floor(z);
        double fx = smooth(x - ix);
        double fy = smooth(y - iy);
        double fz = smooth(z - iz);

        double c000 = hash01(ix, iy, iz, seed);
        double c100 = hash01(ix + 1, iy, iz, seed);
        double c010 = hash01(ix, iy + 1, iz, seed);
        double c110 = hash01(ix + 1, iy + 1, iz, seed);
        double c001 = hash01(ix, iy, iz + 1, seed);
        double c101 = hash01(ix + 1, iy, iz + 1, seed);
        double c011 = hash01(ix, iy + 1, iz + 1, seed);
        double c111 = hash01(ix + 1, iy + 1, iz + 1, seed);

        double x00 = c000 + fx * (c100 - c000);
        double x10 = c010 + fx * (c110 - c010);
        double x01 = c001 + fx * (c101 - c001);
        double x11 = c011 + fx * (c111 - c011);

        double y0 = x00 + fy * (x10 - x00);
        double y1 = x01 + fy * (x11 - x01);
        return y0 + fz * (y1 - y0);
    }

    private static double smooth(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static double hash01(int x, int y, int z, long seed) {
        long h = seed ^ (x * 374761393L) ^ (y * 668265263L) ^ (z * 2147483647L);
        h = (h ^ (h >>> 13)) * 1274126177L;
        h = h ^ (h >>> 16);
        return (h & 0x7FFFFFFFL) / (double) 0x7FFFFFFFL;
    }

    private static Color lerp(Color a, Color b, double t) {
        double k = clamp01(t);
        return new Color(
                a.getRed() + (b.getRed() - a.getRed()) * k,
                a.getGreen() + (b.getGreen() - a.getGreen()) * k,
                a.getBlue() + (b.getBlue() - a.getBlue()) * k,
                1.0
        );
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }
}
