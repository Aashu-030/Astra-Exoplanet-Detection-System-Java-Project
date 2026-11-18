package org.astra.desktop.views;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.astra.core.characterization.*;
import org.astra.core.transit.TransitFitResult;
import org.astra.desktop.state.AstraState;
import org.astra.desktop.ui.AstraComponents;

import java.util.Locale;

/**
 * Workspace 5: Planetary Characterization.
 * Readable card-based layout separating STELLAR_CATALOG, FITTED, ASSUMED, DERIVED, and CATALOG quantities.
 */
public class PlanetCharacterizationView extends VBox {

    private final AstraState state;

    private final TextField bondAlbedoField = new TextField("0.00");
    private final ComboBox<String> heatRedistBox = new ComboBox<>();
    private final CheckBox preferIndividualCheck = new CheckBox("Prefer Published Solution (ps default_flag=1)");

    private final Label hostNameVal = new Label("—");
    private final Label hostIdsVal = new Label("—");
    private final Label hostSepVal = new Label("—");
    private final Label hostRadiusVal = new Label("—");
    private final Label hostMassVal = new Label("—");
    private final Label hostTeffVal = new Label("—");
    private final Label hostProvVal = new Label("—");

    private final Label boxRadiusVal = new Label("—");
    private final Label physRadiusEarthVal = new Label("—");
    private final Label physRadiusJupVal = new Label("—");
    private final Label catRadiusVal = new Label("—");
    private final Label semiMajorVal = new Label("—");
    private final Label teqVal = new Label("—");

    private final TextArea limitationsArea = new TextArea();

    public PlanetCharacterizationView(
            AstraState state,
            Runnable onRecharacterize,
            Runnable onNavigateToVetting
    ) {
        this.state = state;
        setSpacing(14);
        setPadding(new Insets(16));

        heatRedistBox.getItems().addAll(
                "f = 0.25 (Uniform Global 4pi Redistribution)",
                "f = 0.50 (Uniform Dayside-Only Redistribution)",
                "f = 0.6667 (Instant Reradiation / Zero Circulation)"
        );
        heatRedistBox.getSelectionModel().select(0);
        preferIndividualCheck.setSelected(true);
        bondAlbedoField.setPrefWidth(80);

        // Top Assumptions & Action Bar
        FlowPane controlsBar = new FlowPane(10, 8);
        controlsBar.getStyleClass().add("card-subtle");
        controlsBar.setAlignment(Pos.CENTER_LEFT);

        Label bondLabel = new Label("Bond Albedo A_B:");
        bondLabel.setMinWidth(Region.USE_PREF_SIZE);
        Label heatLabel = new Label("Heat Factor f:");
        heatLabel.setMinWidth(Region.USE_PREF_SIZE);
        preferIndividualCheck.setMinWidth(Region.USE_PREF_SIZE);

        Button runBtn = new Button("Recompute Characterization");
        runBtn.getStyleClass().add("btn-primary");
        runBtn.setMinWidth(Region.USE_PREF_SIZE);
        runBtn.setOnAction(e -> onRecharacterize.run());

        Button nextBtn = new Button("Transit Modeling & Vetting →");
        nextBtn.getStyleClass().add("btn-accent-violet");
        nextBtn.setMinWidth(Region.USE_PREF_SIZE);
        nextBtn.setOnAction(e -> onNavigateToVetting.run());

        controlsBar.getChildren().addAll(
                bondLabel, bondAlbedoField,
                heatLabel, heatRedistBox,
                preferIndividualCheck, runBtn, nextBtn
        );

        // Two-Column Cards: Host Star (Left) + Derived Planetary Properties (Right)
        VBox starCard = AstraComponents.sectionCard(
                "Host Star Properties (NASA Exoplanet Archive TAP)",
                AstraComponents.keyValueRow("Matched Host Star", hostNameVal),
                AstraComponents.keyValueRow("TIC / Gaia DR3 IDs", hostIdsVal),
                AstraComponents.keyValueRow("J2000 Cone Match", hostSepVal),
                AstraComponents.keyValueRow("Stellar Radius (R_*)", hostRadiusVal),
                AstraComponents.keyValueRow("Stellar Mass (M_*)", hostMassVal),
                AstraComponents.keyValueRow("Effective Temp (Teff)", hostTeffVal),
                AstraComponents.keyValueRow("Catalog Source", hostProvVal)
        );

        VBox planetCard = AstraComponents.sectionCard(
                "Derived Planetary Properties (Box vs. Physical Model vs. Catalog)",
                AstraComponents.keyValueRow("1. BLS Box Model Rp", boxRadiusVal),
                AstraComponents.keyValueRow("2. Physical Model Rp (Earth)", physRadiusEarthVal),
                AstraComponents.keyValueRow("   Physical Model Rp (Jupiter)", physRadiusJupVal),
                AstraComponents.keyValueRow("3. Published Catalog Rp", catRadiusVal),
                AstraComponents.keyValueRow("Orbital Semi-Major Axis (a)", semiMajorVal),
                AstraComponents.keyValueRow("Equilibrium Temp Teq (Assumed)", teqVal)
        );

        HBox cardsRow = new HBox(14, starCard, planetCard);
        HBox.setHgrow(starCard, Priority.ALWAYS);
        HBox.setHgrow(planetCard, Priority.ALWAYS);

        limitationsArea.setEditable(false);
        limitationsArea.setWrapText(true);
        limitationsArea.setPrefHeight(190);
        VBox limCard = AstraComponents.sectionCard("Model Assumptions, Provenance & Scientific Limitations", limitationsArea);
        VBox.setVgrow(limCard, Priority.ALWAYS);

        getChildren().addAll(controlsBar, cardsRow, limCard);
        state.addListener(this::refresh);
    }

    public double getBondAlbedo() {
        return Double.parseDouble(bondAlbedoField.getText().trim());
    }

    public double getHeatRedistributionFactor() {
        int idx = heatRedistBox.getSelectionModel().getSelectedIndex();
        return (idx == 1) ? CharacterizationAssumptions.REDISTRIBUTION_DAYSIDE_UNIFORM
                : (idx == 2) ? CharacterizationAssumptions.REDISTRIBUTION_INSTANT_RERADIATION
                : CharacterizationAssumptions.REDISTRIBUTION_FULL_UNIFORM;
    }

    public String getHeatRedistributionRegime() {
        return heatRedistBox.getSelectionModel().getSelectedItem();
    }

    public boolean isPreferIndividualCatalog() {
        return preferIndividualCheck.isSelected();
    }

    public void refresh() {
        PlanetaryCharacterizationResult box = state.getBoxCharacterization();
        PlanetaryCharacterizationResult phys = state.getPhysicalCharacterization();
        TransitFitResult fit = state.getPhysicalFit();
        if (box == null && phys == null) {
            limitationsArea.setText("Run Physical Model & Characterization on a BLS candidate to view stellar properties, derived planetary radius, semi-major axis, and radiative equilibrium temperature.");
            return;
        }
        PlanetaryCharacterizationResult res = (phys != null) ? phys : box;
        StellarParameters sp = res.stellarParameters();

        hostNameVal.setText(sp.matchedHostname());
        hostIdsVal.setText(sp.ticId() + " | " + sp.gaiaDr3Id());
        hostSepVal.setText(String.format(Locale.US, "%.2f arcsec (RA %.4f°, Dec %.4f°)",
                sp.coordinateSeparationArcsec(), sp.raDegrees(), sp.decDegrees()));
        hostRadiusVal.setText(sp.radiusSolar().formatWithUncertainty("%.3f"));
        hostMassVal.setText(sp.massSolar().formatWithUncertainty("%.3f"));
        hostTeffVal.setText(sp.effectiveTempKelvin().formatWithUncertainty("%.0f"));
        hostProvVal.setText(sp.sourceType().getDisplayName());

        boxRadiusVal.setText(box != null ? box.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f") : "—");
        physRadiusEarthVal.setText(phys != null ? phys.planetRadiusEarthAnalytical().formatWithUncertainty("%.3f") : "—");
        physRadiusJupVal.setText(phys != null ? phys.planetRadiusJupiterMonteCarlo().formatWithUncertainty("%.3f") : "—");
        catRadiusVal.setText(res.catalogReference() != null
                ? res.catalogReference().planetRadiusEarth().formatWithUncertainty("%.3f") + " (" + res.catalogReference().planetName() + ")"
                : "No matched planet in catalog");
        semiMajorVal.setText(res.semiMajorAxisAuMonteCarlo().formatWithUncertainty("%.5f")
                + " (a/R* = " + res.scaledSemiMajorAxisArMonteCarlo().formatWithUncertainty("%.2f") + ")");
        teqVal.setText(res.equilibriumTempKelvinMonteCarlo().formatWithUncertainty("%.0f")
                + String.format(Locale.US, " [A_B=%.2f, f=%.2f]", res.assumptions().bondAlbedo(), res.assumptions().heatRedistributionFactor()));

        StringBuilder sb = new StringBuilder();
        sb.append("Provenance Table: ").append(sp.catalogTableName()).append("\n");
        if (fit != null) {
            sb.append(String.format(Locale.US, "Physical Fit Geometry: b = %s | i = %s | corr(Rp/R*, b) = %+.3f\n",
                    fit.fittedImpactParameterB().formatWithUncertainty("%.3f"),
                    fit.derivedOrbitalInclinationDeg().formatWithUncertainty("%.2f"),
                    fit.correlationRpRsWithImpactB()));
        }
        sb.append("Warning Flags: ").append(res.warningFlags()).append("\n\n");
        for (String lim : res.modelLimitations()) {
            sb.append("• ").append(lim).append("\n");
        }
        limitationsArea.setText(sb.toString());
    }
}
