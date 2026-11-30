package org.astra.desktop.brand;

import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * Official ASTRA ELYSIAN SIGNATURE Brand Registry &amp; Master Vector Wordmark (Phase 6F).
 *
 * <p>Every division inherits the exact approved SVG geometry (crossbar-free triangular A's,
 * smooth geometric S, taller T stem, rounded R, and extended tapered T bar) with division-specific
 * gradients and taglines. No stars, dots, orbital rings, or comet trails are added.
 */
public final class ElysianBrand {

    public static final String FORMAL_APP_NAME = "ASTRONOMICAL SIGNAL & TRANSIT RESEARCH ANALYZER";

    private static final String PATH_A_PAIR = "M36 92 L57 49 L78 92 M261 92 L282 49 L303 92";
    private static final String PATH_S = "M134 49 H106 C97 49 93 54 93 60 C93 66 97 70 106 70 H122 C130 70 135 75 135 81 C135 88 130 92 122 92 H93";
    private static final String PATH_T_STEM = "M170.5 39 V92";
    private static final String PATH_R = "M206 92 V49 H229 Q245 49 245 61 Q245 72 229 72 H206 M225 72 L247 92";
    private static final String PATH_T_BAR = "M147.75 37.75 H181 C231 37.75 280 38.8 316 39 C280 39.2 231 40.25 181 40.25 H147.75 Z";

    public enum Division {
        GENERAL("ASTRA", "BEYOND THE VISIBLE", "#C4B5FD", "#F1E8FF", "#EAA6D2"),
        NEXUS("ASTRA NEXUS", "YOUR GATEWAY TO THE UNIVERSE", "#818CF8", "#E0E7FF", "#C084FC"),
        PRECISION("ASTRA PRECISION", "DISCOVERY THROUGH SCIENCE", "#34D399", "#D1FAE5", "#2DD4BF"),
        HORIZON("ASTRA HORIZON", "BEYOND THE KNOWN", "#D97706", "#FEF3C7", "#FBBF24"),
        ORBITAL("ASTRA ORBITAL", "WORLDS BEYOND OUR OWN", "#A78BFA", "#F5D0FE", "#F472B6"),
        OBSERVATORY("ASTRA OBSERVATORY", "A WINDOW INTO THE UNIVERSE", "#FB923C", "#FFEDD5", "#FCA5A5"),
        SPECTRA("ASTRA SPECTRA", "DECODING THE LANGUAGE OF LIGHT", "#22D3EE", "#E0E7FF", "#C084FC"),
        SKY_VISION("ASTRA SKY VISION", "REVEAL THE UNSEEN", "#6366F1", "#E0E7FF", "#93C5FD"),
        SURVEY_INTELLIGENCE("ASTRA SURVEY INTELLIGENCE", "DISCOVER WHAT LIES BEYOND", "#14B8A6", "#D1FAE5", "#FACC15"),
        RESEARCH_ARCHIVE("ASTRA RESEARCH ARCHIVE", "PRESERVING DISCOVERY", "#B8A17B", "#FFF4DC", "#D4AF77");

        private final String title;
        private final String tagline;
        private final String stop0;
        private final String stop48;
        private final String stop100;

        Division(String title, String tagline, String stop0, String stop48, String stop100) {
            this.title = title;
            this.tagline = tagline;
            this.stop0 = stop0;
            this.stop48 = stop48;
            this.stop100 = stop100;
        }

        public String title() { return title; }
        public String tagline() { return tagline; }
        public String stop0() { return stop0; }
        public String stop48() { return stop48; }
        public String stop100() { return stop100; }

        public LinearGradient gradient() {
            return new LinearGradient(
                    36, 0, 326, 0, false, CycleMethod.NO_CYCLE,
                    new Stop(0.0, Color.web(stop0)),
                    new Stop(0.48, Color.web(stop48)),
                    new Stop(1.0, Color.web(stop100))
            );
        }
    }

    private ElysianBrand() {
    }

    /**
     * Renders the exact ELYSIAN SIGNATURE vector wordmark scaled cleanly to {@code targetWidth}.
     */
    public static Node createWordmark(Division division, double targetWidth) {
        LinearGradient grad = (division != null ? division : Division.GENERAL).gradient();
        Group vector = new Group();

        for (String d : new String[]{PATH_A_PAIR, PATH_S, PATH_T_STEM, PATH_R}) {
            SVGPath p = new SVGPath();
            p.setContent(d);
            p.setStroke(grad);
            p.setStrokeWidth(2.5);
            p.setFill(Color.TRANSPARENT);
            p.setStrokeLineCap(StrokeLineCap.SQUARE);
            p.setStrokeLineJoin(StrokeLineJoin.MITER);
            vector.getChildren().add(p);
        }

        SVGPath tBar = new SVGPath();
        tBar.setContent(PATH_T_BAR);
        tBar.setFill(grad);
        tBar.setStroke(Color.TRANSPARENT);
        vector.getChildren().add(tBar);

        double scale = Math.max(0.15, targetWidth / 360.0);
        vector.setScaleX(scale);
        vector.setScaleY(scale);

        double w = 360.0 * scale;
        double h = 110.0 * scale;
        Pane box = new Pane(vector);
        box.setPrefSize(w, h);
        box.setMinSize(w, h);
        box.setMaxSize(w, h);
        // Center scaled Group inside Pane
        vector.setTranslateX((w - 360.0) * 0.5);
        vector.setTranslateY((h - 110.0) * 0.5);
        return box;
    }

    /**
     * Compact triangular crossbar-free A icon derived directly from the master wordmark.
     */
    public static Node createCompactIcon(Division division, double size) {
        LinearGradient grad = new LinearGradient(
                0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0.0, Color.web(division.stop0())),
                new Stop(0.48, Color.web(division.stop48())),
                new Stop(1.0, Color.web(division.stop100()))
        );
        SVGPath aIcon = new SVGPath();
        aIcon.setContent("M36 92 L57 49 L78 92");
        aIcon.setStroke(grad);
        aIcon.setStrokeWidth(4.5);
        aIcon.setFill(Color.TRANSPARENT);
        aIcon.setStrokeLineCap(StrokeLineCap.SQUARE);
        aIcon.setStrokeLineJoin(StrokeLineJoin.MITER);

        double s = size / 48.0;
        aIcon.setScaleX(s);
        aIcon.setScaleY(s);
        Pane p = new Pane(aIcon);
        p.setPrefSize(size, size);
        p.setMinSize(size, size);
        p.setMaxSize(size, size);
        aIcon.setTranslateX(size * 0.5 - 57.0);
        aIcon.setTranslateY(size * 0.5 - 70.5);
        return p;
    }

    public static VBox createBrandBanner(Division division, double wordmarkWidth, boolean includeFormalName) {
        VBox box = new VBox(4);
        box.setAlignment(Pos.CENTER);
        box.getChildren().add(createWordmark(division, wordmarkWidth));
        if (includeFormalName) {
            Label formal = new Label(FORMAL_APP_NAME);
            formal.setStyle("-fx-text-fill: #A8B3CF; -fx-font-family: 'Space Grotesk', sans-serif; "
                    + "-fx-font-size: 11px; -fx-letter-spacing: 2.2px;");
            box.getChildren().add(formal);
        }
        Label tag = new Label(division.tagline());
        tag.setStyle("-fx-text-fill: " + division.stop0() + "; -fx-font-family: 'JetBrains Mono', monospace; "
                + "-fx-font-size: 11px; -fx-font-weight: bold; -fx-letter-spacing: 1.8px;");
        box.getChildren().add(tag);
        return box;
    }
}
