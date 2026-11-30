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
        LOW(512, 256, 64),
        MEDIUM(1024, 512, 128),
        HIGH(2048, 1024, 160);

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
            WritableImage cloudMap,
            Color atmosphereColor,
            boolean hasRings,
            long estimatedBytes,
            long generationMs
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

        long t0 = System.nanoTime();
        int w = preset.width();
        int h = preset.height();
        long seed = planet.seed();
        OrbitalPlanetModel.PlanetClass cls = planet.classify();
        double teq = Double.isFinite(planet.equilibriumTempK()) ? planet.equilibriumTempK() : 300.0;

        WritableImage diffuse = new WritableImage(w, h);
        WritableImage bump = new WritableImage(w, h);
        WritableImage spec = new WritableImage(w, h);
        WritableImage emissive = new WritableImage(w, h);
        boolean hasCloudShell = cls == OrbitalPlanetModel.PlanetClass.ROCKY_TERRESTRIAL && teq >= 220.0 && teq <= 340.0
                || cls == OrbitalPlanetModel.PlanetClass.SUB_NEPTUNE
                || cls == OrbitalPlanetModel.PlanetClass.NEPTUNE_LIKE;
        WritableImage clouds = hasCloudShell ? new WritableImage(w, h) : null;

        PixelWriter dw = diffuse.getPixelWriter();
        PixelWriter bw = bump.getPixelWriter();
        PixelWriter sw = spec.getPixelWriter();
        PixelWriter ew = emissive.getPixelWriter();
        PixelWriter cw = clouds != null ? clouds.getPixelWriter() : null;

        double[] heightField = new double[w * h];
        double bumpStrength = switch (cls) {
            case ROCKY_TERRESTRIAL, SUPER_EARTH, LAVA_WORLD -> 4.2;
            case GAS_GIANT, HOT_GIANT -> 1.4;
            default -> 1.6;
        };

        // Precompute deterministic crater centers for rocky worlds
        int craterCount = (cls == OrbitalPlanetModel.PlanetClass.ROCKY_TERRESTRIAL || cls == OrbitalPlanetModel.PlanetClass.SUPER_EARTH) ? 18 : 0;
        double[] cX = new double[craterCount], cY = new double[craterCount], cZ = new double[craterCount], cR = new double[craterCount];
        java.util.Random crRng = new java.util.Random(seed ^ 0xCAFEBABEL);
        for (int i = 0; i < craterCount; i++) {
            double ct = crRng.nextDouble() * Math.PI * 2.0;
            double cp = Math.acos(2.0 * crRng.nextDouble() - 1.0);
            cX[i] = Math.sin(cp) * Math.cos(ct);
            cY[i] = Math.cos(cp);
            cZ[i] = Math.sin(cp) * Math.sin(ct);
            cR[i] = 0.08 + crRng.nextDouble() * 0.22;
        }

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

                double n1 = fbm(nx * 2.6, ny * 2.6, nz * 2.6, seed, 5);
                double n2 = fbm(nx * 7.2 + 3.1, ny * 7.2 - 1.7, nz * 7.2 + 5.2, seed ^ 0x9E3779B97F4A7C15L, 4);
                double n3 = fbm(nx * 16.0 - 2.4, ny * 16.0 + 4.3, nz * 16.0 - 1.1, seed ^ 0x6C62272E07BB0142L, 3);

                Color dCol;
                double heightVal;
                double specVal;
                Color eCol = Color.BLACK;
                Color cCol = Color.TRANSPARENT;

                switch (cls) {
                    case LAVA_WORLD -> {
                        double ridge = 1.0 - Math.abs(n2 * 2.0 - 1.0);
                        double fissure = Math.pow(Math.max(0.0, ridge), 4.8);
                        double crust = clamp01(n1 * 0.65 + n3 * 0.25 + 0.15);
                        if (fissure > 0.44) {
                            double glow = clamp01((fissure - 0.44) / 0.56);
                            dCol = lerp(Color.rgb(52, 16, 8), Color.rgb(235, 130, 32), glow);
                            eCol = lerp(Color.rgb(95, 16, 0), Color.rgb(255, 128, 18), glow);
                            heightVal = 0.20;
                            specVal = 0.03;
                        } else {
                            dCol = lerp(Color.rgb(22, 20, 24), Color.rgb(64, 52, 48), crust);
                            heightVal = 0.42 + 0.50 * crust;
                            specVal = 0.04;
                        }
                    }
                    case ROCKY_TERRESTRIAL -> {
                        boolean temperate = teq >= 220.0 && teq <= 340.0;
                        boolean icy = teq < 220.0;
                        double warp = fbm(nx * 2.1 + 7.1, ny * 2.1, nz * 2.1 - 2.3, seed ^ 0x517cc1b727220a95L, 3);
                        double elev = clamp01(0.48 * n1 + 0.32 * n2 + 0.12 * n3 + 0.08 * warp);
                        double craterDelta = 0.0;
                        if (!temperate) {
                            for (int ci = 0; ci < craterCount; ci++) {
                                double dot = nx * cX[ci] + ny * cY[ci] + nz * cZ[ci];
                                double ang = Math.acos(Math.max(-1.0, Math.min(1.0, dot)));
                                double rNorm = ang / cR[ci];
                                if (rNorm < 1.25) {
                                    if (rNorm < 0.85) {
                                        craterDelta -= 0.16 * (1.0 - rNorm * rNorm);
                                    } else {
                                        double rim = 1.0 - Math.abs(rNorm - 1.0) / 0.25;
                                        craterDelta += 0.09 * Math.max(0.0, rim);
                                    }
                                }
                            }
                        }
                        if (icy) {
                            double crack = Math.pow(1.0 - Math.abs(n3 * 2.0 - 1.0), 5.0);
                            dCol = lerp(Color.rgb(98, 126, 158), Color.rgb(206, 222, 236), clamp01(elev + craterDelta));
                            dCol = lerp(dCol, Color.rgb(58, 78, 108), crack * 0.45);
                            heightVal = clamp01(0.32 + 0.58 * elev + craterDelta - crack * 0.2);
                            specVal = elev < 0.40 ? 0.22 : 0.06;
                        } else if (temperate) {
                            double seaLevel = 0.50;
                            double polar = Math.abs(sinLat) + (n2 - 0.5) * 0.14;
                            double iceBlend = clamp01((polar - 0.78) / 0.10);
                            Color baseCol;
                            if (elev < seaLevel) {
                                double depth = elev / seaLevel;
                                baseCol = depth < 0.80
                                        ? lerp(Color.rgb(10, 28, 64), Color.rgb(20, 64, 112), depth / 0.80)
                                        : lerp(Color.rgb(20, 64, 112), Color.rgb(38, 104, 142), (depth - 0.80) / 0.20);
                                heightVal = 0.22;
                                specVal = 0.28;
                            } else {
                                double land = (elev - seaLevel) / (1.0 - seaLevel);
                                double aridLat = Math.exp(-Math.pow((Math.abs(sinLat) - 0.28) / 0.18, 2.0));
                                Color biome = lerp(Color.rgb(42, 82, 52), Color.rgb(148, 124, 86), clamp01(aridLat * 0.65 + (n3 - 0.5) * 0.3));
                                baseCol = land < 0.45 ? biome
                                        : land < 0.78 ? lerp(biome, Color.rgb(104, 90, 76), (land - 0.45) / 0.33)
                                        : lerp(Color.rgb(104, 90, 76), Color.rgb(198, 202, 208), (land - 0.78) / 0.22);
                                heightVal = 0.34 + 0.64 * land;
                                specVal = 0.03;
                            }
                            dCol = lerp(baseCol, Color.rgb(218, 228, 238), iceBlend);
                            heightVal = heightVal * (1.0 - iceBlend) + 0.62 * iceBlend;
                            specVal = specVal * (1.0 - iceBlend) + 0.12 * iceBlend;
                            double cloudN = fbm(nx * 4.5 + 1.2, ny * 4.5 - 2.0, nz * 4.5 + 3.4, seed ^ 0x123456789ABCDEFL, 4);
                            double cloudAlpha = clamp01((cloudN - 0.52) / 0.30) * 0.62;
                            cCol = Color.rgb(236, 242, 250, cloudAlpha);
                        } else {
                            double finalElev = clamp01(elev + craterDelta);
                            Color basalt = Color.rgb(72, 46, 38);
                            Color regolith = Color.rgb(168, 114, 82);
                            Color highlands = Color.rgb(198, 152, 118);
                            dCol = finalElev < 0.55
                                    ? lerp(basalt, regolith, finalElev / 0.55)
                                    : lerp(regolith, highlands, (finalElev - 0.55) / 0.45);
                            heightVal = clamp01(0.24 + 0.72 * finalElev);
                            specVal = 0.03;
                        }
                    }
                    case SUPER_EARTH -> {
                        double elev = clamp01(0.48 * n1 + 0.34 * n2 + 0.18 * n3);
                        double craterDelta = 0.0;
                        for (int ci = 0; ci < craterCount; ci++) {
                            double dot = nx * cX[ci] + ny * cY[ci] + nz * cZ[ci];
                            double ang = Math.acos(Math.max(-1.0, Math.min(1.0, dot)));
                            double rNorm = ang / cR[ci];
                            if (rNorm < 1.15) craterDelta -= 0.10 * (1.0 - rNorm / 1.15);
                        }
                        double fe = clamp01(elev + craterDelta);
                        dCol = teq > 600.0
                                ? lerp(Color.rgb(74, 44, 38), Color.rgb(168, 108, 76), fe)
                                : lerp(Color.rgb(44, 62, 84), Color.rgb(138, 146, 156), fe);
                        heightVal = 0.30 + 0.64 * fe;
                        specVal = 0.04;
                    }
                    case SUB_NEPTUNE -> {
                        double turb = fbm(nx * 5.2 + n1 * 1.4, ny * 8.0, nz * 5.2 - n2 * 1.2, seed ^ 0x3333333333333333L, 4);
                        double band = 0.5 + 0.5 * Math.sin(lat * 11.0 + n1 * 2.6 + turb * 1.2);
                        double fine = 0.5 + 0.5 * Math.sin(lat * 26.0 - turb * 1.8);
                        double mix = clamp01(0.55 * band + 0.25 * fine + 0.20 * turb);
                        Color deep = Color.rgb(24, 62, 104);
                        Color mid = Color.rgb(52, 118, 152);
                        Color high = Color.rgb(126, 184, 204);
                        dCol = mix < 0.5 ? lerp(deep, mid, mix * 2.0) : lerp(mid, high, (mix - 0.5) * 2.0);
                        heightVal = 0.45 + 0.16 * mix;
                        specVal = 0.06;
                        double haze = clamp01((turb - 0.48) / 0.38) * 0.28;
                        cCol = Color.rgb(196, 228, 244, haze);
                    }
                    case NEPTUNE_LIKE -> {
                        double turb = fbm(nx * 5.0 + n1 * 1.3, ny * 9.0, nz * 5.0 + n2 * 1.3, seed ^ 0x4444444444444444L, 4);
                        double band = 0.5 + 0.5 * Math.sin(lat * 14.0 + n1 * 2.4 + turb * 1.1);
                        double darkSpot = Math.exp(-(Math.pow((lat + 0.28) * 3.8, 2) + Math.pow((lon - 2.6) * 2.2, 2)));
                        double mix = clamp01(0.60 * band + 0.40 * turb);
                        Color deep = Color.rgb(22, 48, 118);
                        Color mid = Color.rgb(44, 92, 172);
                        Color streak = Color.rgb(138, 186, 228);
                        dCol = mix < 0.65 ? lerp(deep, mid, mix / 0.65) : lerp(mid, streak, (mix - 0.65) / 0.35);
                        dCol = lerp(dCol, Color.rgb(16, 30, 82), darkSpot * 0.65);
                        heightVal = 0.46 + 0.14 * mix;
                        specVal = 0.06;
                        double methaneStreak = clamp01((n3 - 0.62) / 0.28) * 0.35;
                        cCol = Color.rgb(212, 232, 250, methaneStreak);
                    }
                    case GAS_GIANT -> {
                        double warp = n1 * 2.8 + n2 * 1.3 + n3 * 0.45;
                        double band = 0.5 + 0.5 * Math.sin(lat * 20.0 + warp);
                        double fineBand = 0.5 + 0.5 * Math.sin(lat * 44.0 - warp * 0.7);
                        double vortexDist = Math.hypot((lat + 0.32) * 3.4, (lon - 2.2) * 1.7);
                        double storm = Math.exp(-vortexDist * vortexDist * 2.5);
                        double stormSwirl = 0.5 + 0.5 * Math.sin(vortexDist * 14.0 + n2 * 3.0);
                        double zone = clamp01(0.56 * band + 0.24 * fineBand + 0.20 * n2);
                        Color belt = Color.rgb(112, 74, 52);
                        Color cream = Color.rgb(214, 192, 162);
                        Color ochre = Color.rgb(168, 122, 82);
                        Color banded = zone < 0.5 ? lerp(belt, cream, zone * 2.0) : lerp(cream, ochre, (zone - 0.5) * 2.0);
                        dCol = lerp(banded, lerp(Color.rgb(176, 84, 54), Color.rgb(220, 146, 102), stormSwirl), storm * 0.80);
                        heightVal = 0.44 + 0.14 * zone + 0.10 * storm;
                        specVal = 0.05;
                    }
                    case HOT_GIANT -> {
                        double warp = n1 * 3.2 + n2 * 1.4;
                        double band = 0.5 + 0.5 * Math.sin(lat * 16.0 + warp);
                        double hotSpot = Math.max(0.0, nx);
                        Color night = lerp(Color.rgb(22, 18, 36), Color.rgb(82, 34, 52), band);
                        Color day = lerp(Color.rgb(164, 64, 28), Color.rgb(232, 148, 68), clamp01(band * 0.6 + n2 * 0.4));
                        dCol = lerp(night, day, Math.pow(hotSpot, 1.35));
                        double glow = Math.pow(hotSpot, 2.4) * (0.35 + 0.65 * band);
                        eCol = Color.color(clamp01(glow * 0.72), clamp01(glow * 0.22), clamp01(glow * 0.05));
                        heightVal = 0.46 + 0.10 * band;
                        specVal = 0.04;
                    }
                    default -> {
                        double shade = clamp01(0.35 + 0.45 * n1 + 0.20 * n2);
                        dCol = lerp(Color.rgb(52, 64, 84), Color.rgb(106, 122, 146), shade);
                        heightVal = 0.45 + 0.20 * shade;
                        specVal = 0.05;
                    }
                }

                heightField[y * w + x] = heightVal;
                dw.setColor(x, y, dCol);
                int sGray = (int) Math.round(clamp01(specVal) * 255.0);
                sw.setColor(x, y, Color.grayRgb(sGray));
                ew.setColor(x, y, eCol);
                if (cw != null) cw.setColor(x, y, cCol);
            }
        }

        // Convert scalar heightfield into a true tangent-space RGB Normal Map for realistic JavaFX PhongMaterial bump shading
        for (int y = 0; y < h; y++) {
            int yUp = Math.max(0, y - 1);
            int yDn = Math.min(h - 1, y + 1);
            for (int x = 0; x < w; x++) {
                int xL = (x - 1 + w) % w;
                int xR = (x + 1) % w;
                double dX = (heightField[y * w + xR] - heightField[y * w + xL]) * bumpStrength;
                double dY = (heightField[yDn * w + x] - heightField[yUp * w + x]) * bumpStrength;
                double invLen = 1.0 / Math.sqrt(dX * dX + dY * dY + 1.0);
                double nxMap = (-dX * invLen) * 0.5 + 0.5;
                double nyMap = (-dY * invLen) * 0.5 + 0.5;
                double nzMap = (1.0 * invLen) * 0.5 + 0.5;
                bw.setColor(x, y, Color.color(clamp01(nxMap), clamp01(nyMap), clamp01(nzMap)));
            }
        }

        Color atmo = switch (cls) {
            case LAVA_WORLD -> Color.rgb(255, 108, 44, 0.065);
            case ROCKY_TERRESTRIAL -> (teq >= 220 && teq <= 340)
                    ? Color.rgb(96, 174, 245, 0.065)
                    : Color.rgb(198, 146, 112, 0.035);
            case SUPER_EARTH -> Color.rgb(120, 178, 228, 0.055);
            case SUB_NEPTUNE, NEPTUNE_LIKE -> Color.rgb(88, 178, 238, 0.068);
            case GAS_GIANT -> Color.rgb(222, 192, 152, 0.048);
            case HOT_GIANT -> Color.rgb(244, 128, 68, 0.070);
            default -> Color.rgb(120, 148, 188, 0.040);
        };

        boolean rings = cls == OrbitalPlanetModel.PlanetClass.GAS_GIANT
                && (Math.abs(seed % 5) == 0)
                && (!Double.isFinite(planet.orbitalPeriodDays()) || planet.orbitalPeriodDays() > 20.0);

        long mapsCount = clouds != null ? 5L : 4L;
        long bytes = mapsCount * 4L * w * h;
        long genMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);
        PlanetTextures result = new PlanetTextures(diffuse, bump, spec, emissive, clouds, atmo, rings, bytes, genMs);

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
