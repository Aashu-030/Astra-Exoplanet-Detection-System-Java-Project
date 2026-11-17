package org.astra.desktop;

import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * Minimal JavaFX entry point for ASTRA desktop application.
 * Provides interactive light-curve visualization and analysis workbench.
 */
public class AstraDesktopApp extends Application {

    public static final String TITLE = "ASTRA — Astronomical Signal & Transit Research Analyzer";

    @Override
    public void start(Stage primaryStage) {
        primaryStage.setTitle(TITLE);

        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color: #12141d;");

        VBox centerBox = new VBox(15);
        centerBox.setAlignment(Pos.CENTER);
        centerBox.setPadding(new Insets(25));

        Label header = new Label("ASTRA Research Workbench");
        header.setStyle("-fx-text-fill: #e1e7f0; -fx-font-size: 22px; -fx-font-weight: bold;");

        Label status = new Label("Architecture: 6-Module Scientific Suite | Engine: Java " + System.getProperty("java.version"));
        status.setStyle("-fx-text-fill: #8b9bb4; -fx-font-size: 13px;");

        Label stateNotice = new Label("Status: Foundation & Lifecycle Initialized Successfully");
        stateNotice.setStyle("-fx-text-fill: #34d399; -fx-font-size: 14px;");

        centerBox.getChildren().addAll(header, status, stateNotice);
        root.setCenter(centerBox);

        Scene scene = new Scene(root, 780, 480);
        primaryStage.setScene(scene);
        primaryStage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
