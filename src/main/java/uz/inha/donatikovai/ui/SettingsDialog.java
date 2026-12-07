package uz.inha.donatikovai.ui;

import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.service.ConfigService;

import java.io.IOException;
import java.net.URL;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Modal Settings dialog for DonatikovAI: Light/Dark theme switch, OpenRouter API key
 * with reveal toggle, default model, temperature slider, and system prompt.
 */
public class SettingsDialog extends Stage {

    private static final String STYLESHEET_RESOURCE = "/css/styles.css";

    private final Window ownerWindow;
    private final ConfigService configService;
    private final AppConfig currentConfig;

    private final VBox rootContainer;
    private final ToggleButton lightThemeButton = new ToggleButton("Light");
    private final ToggleButton darkThemeButton = new ToggleButton("Dark");
    private final PasswordField apiKeyField = new PasswordField();
    private final TextField apiKeyPlainField = new TextField();
    private final ToggleButton revealKeyButton = new ToggleButton();
    private final TextField modelField = new TextField();
    private final Slider temperatureSlider;
    private final Label temperatureValueLabel = new Label();
    private final TextArea systemPromptArea = new TextArea();
    private final Label formErrorLabel = new Label();
    private final Button cancelButton = new Button("Cancel");
    private final Button saveButton = new Button("Save");

    private AppConfig savedConfig;
    private boolean saved;
    private boolean syncingApiKey;

    public SettingsDialog(Window owner, ConfigService configService) {
        this.ownerWindow = owner;
        this.configService = Objects.requireNonNull(configService, "ConfigService must not be null");
        this.currentConfig = configService.load();
        this.temperatureSlider = new Slider(
                AppConfig.MIN_TEMPERATURE,
                AppConfig.MAX_TEMPERATURE,
                currentConfig.getTemperature());

        initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            initOwner(owner);
        }
        setTitle("Settings — DonatikovAI");
        setMinWidth(520);
        setMinHeight(420);

        this.rootContainer = buildLayout();
        applyDarkTheme(isOwnerDarkTheme(owner), false);
        populateFields();
        wireEvents();

        Scene scene = new Scene(rootContainer, 560, 440);
        URL cssUrl = SettingsDialog.class.getResource(STYLESHEET_RESOURCE);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
        setScene(scene);
    }

    public static Optional<AppConfig> show(Window owner, ConfigService configService) {
        SettingsDialog dialog = new SettingsDialog(owner, configService);
        dialog.showAndWait();
        return dialog.saved ? Optional.ofNullable(dialog.savedConfig) : Optional.empty();
    }

    private VBox buildLayout() {
        VBox root = new VBox(16);
        root.getStyleClass().add("settings-root");

        Label titleLabel = new Label("Settings");
        titleLabel.getStyleClass().add("settings-title");
        Label subtitleLabel = new Label("OpenRouter BYOK key and inference defaults");
        subtitleLabel.getStyleClass().add("settings-subtitle");

        VBox titleCol = new VBox(2, titleLabel, subtitleLabel);
        HBox.setHgrow(titleCol, Priority.ALWAYS);

        ToggleGroup themeGroup = new ToggleGroup();
        lightThemeButton.setToggleGroup(themeGroup);
        darkThemeButton.setToggleGroup(themeGroup);
        lightThemeButton.getStyleClass().add("segment-button");
        darkThemeButton.getStyleClass().add("segment-button");
        lightThemeButton.setOnAction(event -> applyDarkTheme(false, true));
        darkThemeButton.setOnAction(event -> applyDarkTheme(true, true));

        HBox themeSwitch = new HBox(2, lightThemeButton, darkThemeButton);
        themeSwitch.setAlignment(Pos.CENTER);
        themeSwitch.setMaxHeight(Region.USE_PREF_SIZE);
        themeSwitch.getStyleClass().add("segmented-control");

        HBox headerRow = new HBox(12, titleCol, themeSwitch);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.getStyleClass().add("settings-header");

        GridPane formGrid = buildFormGrid();
        VBox formCard = new VBox(formGrid);
        formCard.getStyleClass().add("settings-card");
        VBox.setVgrow(formCard, Priority.ALWAYS);

        formErrorLabel.getStyleClass().add("error-label");
        formErrorLabel.setWrapText(true);
        formErrorLabel.setVisible(false);
        formErrorLabel.setManaged(false);

        Label storageHint = new Label("Saved to " + configService.getConfigPath().getFileName());
        storageHint.getStyleClass().add("char-counter-label");

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        cancelButton.getStyleClass().add("secondary-button");
        cancelButton.setCancelButton(true);
        saveButton.getStyleClass().add("primary-button");
        saveButton.setDefaultButton(true);

        HBox footer = new HBox(8, storageHint, footerSpacer, cancelButton, saveButton);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("settings-footer");

        root.getChildren().addAll(headerRow, formCard, formErrorLabel, footer);
        return root;
    }

    private GridPane buildFormGrid() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("settings-grid");

        ColumnConstraints labelCol = new ColumnConstraints(120);
        labelCol.setHalignment(HPos.LEFT);
        ColumnConstraints controlCol = new ColumnConstraints();
        controlCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, controlCol);

        apiKeyField.setPromptText("sk-or-v1-...");
        apiKeyPlainField.setPromptText("sk-or-v1-...");
        apiKeyPlainField.setVisible(false);
        apiKeyPlainField.setManaged(false);

        StackPane keyInputStack = new StackPane(apiKeyField, apiKeyPlainField);
        HBox.setHgrow(keyInputStack, Priority.ALWAYS);

        revealKeyButton.setGraphic(Icons.eye(14));
        revealKeyButton.getStyleClass().add("icon-button");
        revealKeyButton.setTooltip(new Tooltip("Show or hide API key"));

        HBox keyRow = new HBox(8, keyInputStack, revealKeyButton);
        keyRow.setAlignment(Pos.CENTER_LEFT);

        modelField.setPromptText(AppConfig.DEFAULT_MODEL);

        temperatureSlider.setBlockIncrement(0.1);
        temperatureSlider.setMajorTickUnit(0.5);
        temperatureSlider.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(temperatureSlider, Priority.ALWAYS);

        temperatureValueLabel.getStyleClass().add("char-counter-label");
        temperatureValueLabel.setMinWidth(38);

        HBox tempRow = new HBox(10, temperatureSlider, temperatureValueLabel);
        tempRow.setAlignment(Pos.CENTER_LEFT);

        systemPromptArea.setWrapText(true);
        systemPromptArea.setPrefRowCount(4);
        systemPromptArea.setPromptText("Leave empty for default model behavior");
        GridPane.setVgrow(systemPromptArea, Priority.ALWAYS);

        Label promptLabel = createFieldLabel("System prompt");
        GridPane.setValignment(promptLabel, VPos.TOP);

        grid.add(createFieldLabel("OpenRouter key"), 0, 0);
        grid.add(keyRow, 1, 0);
        grid.add(createFieldLabel("Default model"), 0, 1);
        grid.add(modelField, 1, 1);
        grid.add(createFieldLabel("Temperature"), 0, 2);
        grid.add(tempRow, 1, 2);
        grid.add(promptLabel, 0, 3);
        grid.add(systemPromptArea, 1, 3);
        return grid;
    }

    private void populateFields() {
        String key = currentConfig.getApiKey();
        apiKeyField.setText(key);
        apiKeyPlainField.setText(key);
        modelField.setText(currentConfig.getDefaultModel());
        temperatureSlider.setValue(currentConfig.getTemperature());
        temperatureValueLabel.setText(formatTemperature(currentConfig.getTemperature()));
        systemPromptArea.setText(currentConfig.getSystemPrompt());
    }

    private void wireEvents() {
        apiKeyField.textProperty().addListener((obs, oldVal, newVal) -> syncKeyField(apiKeyPlainField, newVal));
        apiKeyPlainField.textProperty().addListener((obs, oldVal, newVal) -> syncKeyField(apiKeyField, newVal));

        revealKeyButton.setOnAction(event -> {
            boolean show = revealKeyButton.isSelected();
            revealKeyButton.setGraphic(show ? Icons.eyeOff(14) : Icons.eye(14));
            apiKeyField.setVisible(!show);
            apiKeyField.setManaged(!show);
            apiKeyPlainField.setVisible(show);
            apiKeyPlainField.setManaged(show);
        });

        temperatureSlider.valueProperty().addListener((obs, oldVal, newVal) ->
                temperatureValueLabel.setText(formatTemperature(newVal.doubleValue())));

        cancelButton.setOnAction(event -> {
            saved = false;
            savedConfig = null;
            close();
        });
        saveButton.setOnAction(event -> handleSave());
    }

    private void syncKeyField(TextField target, String value) {
        if (!syncingApiKey) {
            syncingApiKey = true;
            target.setText(value);
            syncingApiKey = false;
        }
    }

    private void handleSave() {
        formErrorLabel.setVisible(false);
        formErrorLabel.setManaged(false);

        double roundedTemp = Math.round(temperatureSlider.getValue() * 100.0) / 100.0;
        currentConfig.setApiKey(apiKeyField.getText());
        currentConfig.setDefaultModel(modelField.getText());
        currentConfig.setTemperature(roundedTemp);
        currentConfig.setSystemPrompt(systemPromptArea.getText());

        try {
            configService.save(currentConfig);
            savedConfig = currentConfig;
            saved = true;
            close();
        } catch (IOException ex) {
            formErrorLabel.setText("Failed to save settings: " + ex.getMessage());
            formErrorLabel.setVisible(true);
            formErrorLabel.setManaged(true);
        }
    }

    private void applyDarkTheme(boolean darkTheme, boolean syncOwner) {
        if (darkTheme) {
            if (!rootContainer.getStyleClass().contains("dark-theme")) {
                rootContainer.getStyleClass().add("dark-theme");
            }
        } else {
            rootContainer.getStyleClass().remove("dark-theme");
        }
        darkThemeButton.setSelected(darkTheme);
        lightThemeButton.setSelected(!darkTheme);

        if (syncOwner && ownerWindow != null && ownerWindow.getScene() != null
                && ownerWindow.getScene().getRoot() instanceof ChatView chatView) {
            chatView.setDarkTheme(darkTheme);
        }
    }

    private static boolean isOwnerDarkTheme(Window owner) {
        return owner != null
                && owner.getScene() != null
                && owner.getScene().getRoot() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-theme");
    }

    private static Label createFieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private static String formatTemperature(double value) {
        return String.format(Locale.US, "%.2f", value);
    }
}
