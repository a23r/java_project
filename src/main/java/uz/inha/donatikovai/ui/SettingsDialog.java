package uz.inha.donatikovai.ui;

import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Platform;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.effect.DropShadow;
import javafx.scene.effect.InnerShadow;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import uz.inha.donatikovai.api.LlmProvider;
import uz.inha.donatikovai.api.ProviderFactory;
import uz.inha.donatikovai.exception.DonatikovException;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.service.ConfigService;

import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Modal JavaFX Settings dialog built around Apple's Liquid Glass design
 * language.
 *
 * <p>
 * Features specular inner-rim lighting via JavaFX effects, capsule glass
 * controls,
 * a live Light/Dark Glass appearance switcher, BYOK OpenRouter key reveal and
 * async
 * verification, temperature presets, and persistent storage via
 * {@link ConfigService}.
 * </p>
 */
public class SettingsDialog extends Stage {

    public static final double MIN_TEMPERATURE = 0.0;
    public static final double MAX_TEMPERATURE = 2.0;

    private static final String STYLESHEET_RESOURCE = "/css/styles.css";
    private static final List<String> DEFAULT_MODEL_SUGGESTIONS = List.of(
            AppConfig.DEFAULT_MODEL,
            "meta-llama/llama-3.3-70b-instruct:free",
            "google/gemma-3-27b-it:free",
            "openai/gpt-4o-mini");

    private final ConfigService configService;
    private final LlmProvider provider;

    private final VBox rootContainer;
    private final ToggleButton themeSwitchPill;
    private final PasswordField apiKeyField;
    private final TextField apiKeyPlainField;
    private final ToggleButton revealKeyButton;
    private final Button verifyKeyButton;
    private final Label keyStatusPill;
    private final Label keyFeedbackLabel;

    private final ComboBox<String> modelComboBox;
    private final Slider temperatureSlider;
    private final TextField temperatureField;
    private final Label temperatureModePill;
    private final Label temperatureFeedbackLabel;
    private final TextArea systemPromptArea;
    private final Label promptCounterLabel;
    private final Label formErrorLabel;

    private final Button cancelButton;
    private final Button saveButton;

    private AppConfig currentConfig;
    private AppConfig savedConfig;
    private boolean saved;
    private boolean syncingTemperature;
    private boolean syncingApiKey;

    public SettingsDialog(ConfigService configService, LlmProvider provider) {
        this(null, configService, provider, false);
    }

    public SettingsDialog(Window owner, ConfigService configService, LlmProvider provider) {
        this(owner, configService, provider, isOwnerDarkTheme(owner));
    }

    public SettingsDialog(Window owner, ConfigService configService, LlmProvider provider, boolean darkTheme) {
        this.configService = Objects.requireNonNull(configService, "ConfigService must not be null");
        this.provider = provider;
        this.currentConfig = configService.load();

        initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            initOwner(owner);
        }
        setTitle("Settings — DonatikovAI");
        setMinWidth(580);
        setMinHeight(610);
        setResizable(true);

        this.themeSwitchPill = new ToggleButton();
        this.apiKeyField = new PasswordField();
        this.apiKeyPlainField = new TextField();
        this.revealKeyButton = new ToggleButton("Show");
        this.verifyKeyButton = new Button("Verify Key");
        this.keyStatusPill = new Label("Unverified");
        this.keyFeedbackLabel = new Label();

        this.modelComboBox = new ComboBox<>();
        this.temperatureSlider = new Slider(MIN_TEMPERATURE, MAX_TEMPERATURE, currentConfig.getTemperature());
        this.temperatureField = new TextField();
        this.temperatureModePill = new Label("Balanced");
        this.temperatureFeedbackLabel = new Label();
        this.systemPromptArea = new TextArea();
        this.promptCounterLabel = new Label("0 chars");
        this.formErrorLabel = new Label();

        this.cancelButton = new Button("Cancel");
        this.saveButton = new Button("Save Changes");

        this.rootContainer = buildLayout();
        applyDarkTheme(darkTheme);
        populateFields();
        wireEvents();

        Scene scene = new Scene(rootContainer, 640, 680);
        applyStylesheet(scene);
        setScene(scene);

        setOnShown(event -> playEntranceAnimation(rootContainer));
    }

    public static Optional<AppConfig> show(Window owner, ConfigService configService, LlmProvider provider) {
        SettingsDialog dialog = new SettingsDialog(owner, configService, provider);
        return dialog.showAndWaitForConfig();
    }

    public static double parseAndValidateTemperature(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            throw new NumberFormatException("Temperature cannot be empty.");
        }
        double value = Double.parseDouble(rawText.trim());
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException("Temperature must be a finite number between 0.0 and 2.0.");
        }
        if (value < MIN_TEMPERATURE || value > MAX_TEMPERATURE) {
            throw new IllegalArgumentException("Temperature must be between 0.0 and 2.0.");
        }
        return value;
    }

    public Optional<AppConfig> showAndWaitForConfig() {
        showAndWait();
        return saved ? Optional.ofNullable(savedConfig) : Optional.empty();
    }

    public boolean isSaved() {
        return saved;
    }

    public AppConfig getSavedConfig() {
        return savedConfig;
    }

    public void setDarkTheme(boolean darkTheme) {
        applyDarkTheme(darkTheme);
    }

    private VBox buildLayout() {
        VBox root = new VBox(15);
        root.getStyleClass().add("settings-root");

        // --- Header with Liquid Glass App Badge & Live Glass Theme Switcher ---
        Label badgeIcon = new Label("✦");
        badgeIcon.getStyleClass().add("settings-badge-icon");

        Label titleLabel = new Label("Settings");
        titleLabel.getStyleClass().add("settings-title");
        Label subtitleLabel = new Label("Liquid Glass Control Center · OpenRouter BYOK & Inference");
        subtitleLabel.getStyleClass().add("settings-subtitle");
        subtitleLabel.setWrapText(true);

        VBox titleTextCol = new VBox(2, titleLabel, subtitleLabel);
        HBox.setHgrow(titleTextCol, Priority.ALWAYS);

        themeSwitchPill.setOnAction(event -> applyDarkTheme(themeSwitchPill.isSelected()));

        HBox headerRow = new HBox(12, badgeIcon, titleTextCol, themeSwitchPill);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.getStyleClass().add("settings-header");

        // --- Scrollable Liquid Glass Section Cards ---
        VBox cardsStack = new VBox(14,
                buildApiSectionCard(),
                buildModelSectionCard(),
                buildSystemPromptCard());
        cardsStack.setPadding(new Insets(2, 4, 8, 4));

        ScrollPane scrollPane = new ScrollPane(cardsStack);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        // --- Error Banner & Footer Capsule Actions ---
        setFeedbackVisible(formErrorLabel, false, null);
        formErrorLabel.getStyleClass().add("error-label");
        formErrorLabel.setWrapText(true);

        Label storageHint = new Label("Stored locally in " + configService.getConfigPath().getFileName());
        storageHint.getStyleClass().add("field-hint");

        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);

        cancelButton.getStyleClass().add("secondary-button");
        cancelButton.setCancelButton(true);
        saveButton.getStyleClass().add("primary-button");
        saveButton.setDefaultButton(true);

        HBox footer = new HBox(10, storageHint, footerSpacer, cancelButton, saveButton);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("settings-footer");

        root.getChildren().addAll(headerRow, scrollPane, formErrorLabel, footer);
        return root;
    }

    private VBox buildApiSectionCard() {
        VBox sectionHeader = createSectionHeader(
                "API Authentication",
                "Bring-Your-Own-Key (BYOK) access for OpenRouter cloud models.");

        GridPane grid = createSectionGrid();

        Label apiKeyLabel = createFieldLabel("OpenRouter Key");
        apiKeyField.setPromptText("sk-or-v1-...");
        apiKeyPlainField.setPromptText("sk-or-v1-...");
        apiKeyPlainField.setVisible(false);
        apiKeyPlainField.setManaged(false);

        StackPane keyInputStack = new StackPane(apiKeyField, apiKeyPlainField);
        HBox.setHgrow(keyInputStack, Priority.ALWAYS);

        revealKeyButton.getStyleClass().add("preset-pill");
        verifyKeyButton.getStyleClass().add("secondary-button");
        keyStatusPill.getStyleClass().addAll("status-pill", "status-pill-neutral");

        HBox keyRow = new HBox(8, keyInputStack, revealKeyButton, verifyKeyButton, keyStatusPill);
        keyRow.setAlignment(Pos.CENTER_LEFT);

        setFeedbackVisible(keyFeedbackLabel, false, null);
        keyFeedbackLabel.setWrapText(true);

        VBox keyContainer = new VBox(6, keyRow, keyFeedbackLabel);
        grid.add(apiKeyLabel, 0, 0);
        grid.add(keyContainer, 1, 0);
        GridPane.setValignment(apiKeyLabel, VPos.TOP);
        GridPane.setMargin(apiKeyLabel, new Insets(9, 0, 0, 0));

        VBox card = new VBox(12, sectionHeader, grid);
        card.getStyleClass().add("settings-card");
        applyLiquidGlassElevation(card);
        return card;
    }

    private VBox buildModelSectionCard() {
        VBox sectionHeader = createSectionHeader(
                "Model & Sampling",
                "Select your preferred endpoint and tune response creativity.");

        GridPane grid = createSectionGrid();

        // Row 0: Default Model
        Label modelLabel = createFieldLabel("Default Model");
        modelComboBox.setEditable(true);
        modelComboBox.setMaxWidth(Double.MAX_VALUE);
        modelComboBox.getItems().addAll(DEFAULT_MODEL_SUGGESTIONS);

        grid.add(modelLabel, 0, 0);
        grid.add(modelComboBox, 1, 0);

        // Row 1: Temperature Slider + Numeric Capsule + Mode Pill + Quick Presets
        Label tempLabel = createFieldLabel("Temperature");
        temperatureSlider.setBlockIncrement(0.1);
        temperatureSlider.setMajorTickUnit(0.5);
        temperatureSlider.setMinorTickCount(4);
        HBox.setHgrow(temperatureSlider, Priority.ALWAYS);

        temperatureField.getStyleClass().add("temp-value-field");
        temperatureField.setPrefColumnCount(4);
        temperatureModePill.getStyleClass().add("temp-mode-pill");

        HBox tempInputRow = new HBox(10, temperatureSlider, temperatureField, temperatureModePill);
        tempInputRow.setAlignment(Pos.CENTER_LEFT);

        HBox presetsRow = new HBox(6,
                createTemperaturePresetPill("0.2 Focused", 0.20),
                createTemperaturePresetPill("0.7 Balanced", 0.70),
                createTemperaturePresetPill("1.2 Creative", 1.20),
                createTemperaturePresetPill("1.8 Wild", 1.80));
        presetsRow.setAlignment(Pos.CENTER_LEFT);

        setFeedbackVisible(temperatureFeedbackLabel, false, null);
        temperatureFeedbackLabel.getStyleClass().add("error-label");

        VBox tempContainer = new VBox(7, tempInputRow, presetsRow, temperatureFeedbackLabel);
        grid.add(tempLabel, 0, 1);
        grid.add(tempContainer, 1, 1);
        GridPane.setValignment(tempLabel, VPos.TOP);
        GridPane.setMargin(tempLabel, new Insets(7, 0, 0, 0));

        VBox card = new VBox(12, sectionHeader, grid);
        card.getStyleClass().add("settings-card");
        applyLiquidGlassElevation(card);
        return card;
    }

    private VBox buildSystemPromptCard() {
        Label title = new Label("System Instructions");
        title.getStyleClass().add("section-title");

        Label subtitle = new Label("Persistent persona and response rules applied across conversations.");
        subtitle.getStyleClass().add("section-subtitle");

        VBox textCol = new VBox(2, title, subtitle);
        HBox.setHgrow(textCol, Priority.ALWAYS);

        promptCounterLabel.getStyleClass().add("char-counter-label");

        HBox headerRow = new HBox(10, textCol, promptCounterLabel);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.getStyleClass().add("section-header-box");

        systemPromptArea.setWrapText(true);
        systemPromptArea.setPrefRowCount(4);
        systemPromptArea.setMinHeight(96);
        systemPromptArea.setPromptText(AppConfig.DEFAULT_SYSTEM_PROMPT);

        VBox card = new VBox(12, headerRow, systemPromptArea);
        card.getStyleClass().add("settings-card");
        applyLiquidGlassElevation(card);
        return card;
    }

    private Button createTemperaturePresetPill(String label, double value) {
        Button pill = new Button(label);
        pill.getStyleClass().add("preset-pill");
        pill.setOnAction(event -> {
            syncingTemperature = true;
            try {
                temperatureSlider.setValue(value);
                temperatureField.setText(formatTemperature(value));
                updateTemperatureModePill(value);
                clearTemperatureError();
            } finally {
                syncingTemperature = false;
            }
        });
        return pill;
    }

    private static VBox createSectionHeader(String titleText, String subtitleText) {
        Label title = new Label(titleText);
        title.getStyleClass().add("section-title");

        Label subtitle = new Label(subtitleText);
        subtitle.getStyleClass().add("section-subtitle");
        subtitle.setWrapText(true);

        VBox header = new VBox(2, title, subtitle);
        header.getStyleClass().add("section-header-box");
        return header;
    }

    private static GridPane createSectionGrid() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("settings-grid");

        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(124);
        labelCol.setPrefWidth(124);
        labelCol.setHalignment(HPos.LEFT);

        ColumnConstraints controlCol = new ColumnConstraints();
        controlCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, controlCol);
        return grid;
    }

    private static void applyLiquidGlassElevation(Node glassNode) {
        InnerShadow topSpecularRim = new InnerShadow();
        topSpecularRim.setColor(Color.rgb(255, 255, 255, 0.24));
        topSpecularRim.setRadius(6.0);
        topSpecularRim.setOffsetX(0.0);
        topSpecularRim.setOffsetY(1.2);

        DropShadow ambientDepth = new DropShadow();
        ambientDepth.setColor(Color.rgb(5, 10, 24, 0.28));
        ambientDepth.setRadius(22.0);
        ambientDepth.setOffsetX(0.0);
        ambientDepth.setOffsetY(8.0);
        ambientDepth.setInput(topSpecularRim);

        glassNode.setEffect(ambientDepth);
    }

    private void populateFields() {
        String key = currentConfig.getApiKey();
        apiKeyField.setText(key);
        apiKeyPlainField.setText(key);

        String configuredModel = currentConfig.getDefaultModel();
        if (configuredModel != null && !configuredModel.isBlank()
                && !modelComboBox.getItems().contains(configuredModel)) {
            modelComboBox.getItems().add(0, configuredModel);
        }
        modelComboBox.setValue(configuredModel);

        double temp = clampTemperature(currentConfig.getTemperature());
        syncingTemperature = true;
        try {
            temperatureSlider.setValue(temp);
            temperatureField.setText(formatTemperature(temp));
            updateTemperatureModePill(temp);
        } finally {
            syncingTemperature = false;
        }

        String prompt = currentConfig.getSystemPrompt();
        systemPromptArea.setText(prompt);
        updatePromptCounter(prompt);
    }

    private void wireEvents() {
        apiKeyField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!syncingApiKey) {
                syncingApiKey = true;
                apiKeyPlainField.setText(newVal);
                syncingApiKey = false;
            }
            setStatusPill("Unverified", "status-pill-neutral");
            setFeedbackVisible(keyFeedbackLabel, false, null);
        });

        apiKeyPlainField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (!syncingApiKey) {
                syncingApiKey = true;
                apiKeyField.setText(newVal);
                syncingApiKey = false;
            }
        });

        revealKeyButton.setOnAction(event -> {
            boolean show = revealKeyButton.isSelected();
            revealKeyButton.setText(show ? "Hide" : "Show");
            apiKeyField.setVisible(!show);
            apiKeyField.setManaged(!show);
            apiKeyPlainField.setVisible(show);
            apiKeyPlainField.setManaged(show);
        });

        verifyKeyButton.setOnAction(event -> verifyApiKeyAsync());

        temperatureSlider.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (syncingTemperature) {
                return;
            }
            syncingTemperature = true;
            try {
                double val = newVal.doubleValue();
                temperatureField.setText(formatTemperature(val));
                updateTemperatureModePill(val);
                clearTemperatureError();
            } finally {
                syncingTemperature = false;
            }
        });

        temperatureField.textProperty().addListener((obs, oldVal, newVal) -> {
            if (syncingTemperature) {
                return;
            }
            syncingTemperature = true;
            try {
                double parsed = parseAndValidateTemperature(newVal);
                temperatureSlider.setValue(parsed);
                updateTemperatureModePill(parsed);
                clearTemperatureError();
            } catch (NumberFormatException ex) {
                showTemperatureError("Enter a valid decimal number (e.g. 0.70).");
            } catch (IllegalArgumentException ex) {
                showTemperatureError(ex.getMessage());
            } finally {
                syncingTemperature = false;
            }
        });

        systemPromptArea.textProperty().addListener((obs, oldVal, newVal) -> updatePromptCounter(newVal));

        cancelButton.setOnAction(event -> {
            saved = false;
            savedConfig = null;
            close();
        });

        saveButton.setOnAction(event -> handleSave());
    }

    private void verifyApiKeyAsync() {
        String candidateKey = apiKeyField.getText();
        if (candidateKey == null || candidateKey.isBlank()) {
            setStatusPill("Invalid", "status-pill-invalid");
            showKeyFeedback("Please enter an OpenRouter API key first.", true);
            return;
        }

        verifyKeyButton.setDisable(true);
        setStatusPill("Checking...", "status-pill-checking");
        setFeedbackVisible(keyFeedbackLabel, false, null);

        LlmProvider targetProvider = provider != null
                ? provider
                : ProviderFactory.create(false, candidateKey.trim());

        Thread worker = new Thread(() -> {
            try {
                boolean valid = targetProvider.validateKey(candidateKey.trim());
                Platform.runLater(() -> applyVerificationResult(valid, null));
            } catch (DonatikovException ex) {
                Platform.runLater(() -> applyVerificationResult(false, ex.getMessage()));
            } catch (Exception ex) {
                Platform.runLater(() -> applyVerificationResult(false, "Verification failed: " + ex.getMessage()));
            }
        }, "donatikov-key-verify");
        worker.setDaemon(true);
        worker.start();
    }

    private void applyVerificationResult(boolean valid, String errorMessage) {
        verifyKeyButton.setDisable(false);
        if (valid) {
            setStatusPill("Valid", "status-pill-valid");
            showKeyFeedback("API key verified and ready.", false);
        } else {
            setStatusPill("Invalid", "status-pill-invalid");
            String msg = (errorMessage != null && !errorMessage.isBlank())
                    ? errorMessage
                    : "API key was rejected (401 Unauthorized).";
            showKeyFeedback(msg, true);
        }
    }

    private void handleSave() {
        setFeedbackVisible(formErrorLabel, false, null);

        double temperature;
        try {
            temperature = parseAndValidateTemperature(temperatureField.getText());
            clearTemperatureError();
        } catch (NumberFormatException ex) {
            showTemperatureError("Enter a valid decimal number between 0.0 and 2.0.");
            temperatureField.requestFocus();
            return;
        } catch (IllegalArgumentException ex) {
            showTemperatureError(ex.getMessage());
            temperatureField.requestFocus();
            return;
        }

        String selectedModel = modelComboBox.getEditor().getText();
        if (selectedModel == null || selectedModel.isBlank()) {
            selectedModel = modelComboBox.getValue();
        }

        currentConfig.setApiKey(apiKeyField.getText());
        currentConfig.setDefaultModel(selectedModel);
        currentConfig.setTemperature(temperature);
        currentConfig.setSystemPrompt(systemPromptArea.getText());

        try {
            configService.save(currentConfig);
            savedConfig = currentConfig;
            saved = true;
            close();
        } catch (IOException ex) {
            setFeedbackVisible(formErrorLabel, true, "Failed to save settings: " + ex.getMessage());
        }
    }

    private void updateTemperatureModePill(double temp) {
        if (temp <= 0.35) {
            temperatureModePill.setText("Focused");
        } else if (temp <= 1.15) {
            temperatureModePill.setText("Balanced");
        } else {
            temperatureModePill.setText("Creative");
        }
    }

    private void updatePromptCounter(String text) {
        int len = text != null ? text.length() : 0;
        promptCounterLabel.setText(len + " chars");
    }

    private void setStatusPill(String text, String statusStyleClass) {
        keyStatusPill.setText(text);
        keyStatusPill.getStyleClass().removeAll(
                "status-pill-neutral",
                "status-pill-checking",
                "status-pill-valid",
                "status-pill-invalid");
        keyStatusPill.getStyleClass().add(statusStyleClass);
    }

    private void showKeyFeedback(String message, boolean isError) {
        keyFeedbackLabel.getStyleClass().removeAll("field-hint", "error-label");
        keyFeedbackLabel.getStyleClass().add(isError ? "error-label" : "field-hint");
        setFeedbackVisible(keyFeedbackLabel, true, message);
    }

    private void showTemperatureError(String message) {
        if (!temperatureField.getStyleClass().contains("input-error")) {
            temperatureField.getStyleClass().add("input-error");
        }
        setFeedbackVisible(temperatureFeedbackLabel, true, message);
    }

    private void clearTemperatureError() {
        temperatureField.getStyleClass().remove("input-error");
        setFeedbackVisible(temperatureFeedbackLabel, false, null);
    }

    private static void playEntranceAnimation(Node target) {
        target.setOpacity(0.0);
        target.setTranslateY(10.0);

        FadeTransition fade = new FadeTransition(Duration.millis(200), target);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);

        TranslateTransition slide = new TranslateTransition(Duration.millis(200), target);
        slide.setFromY(10.0);
        slide.setToY(0.0);

        new ParallelTransition(fade, slide).play();
    }

    private static void setFeedbackVisible(Label label, boolean visible, String text) {
        label.setText(text != null ? text : "");
        label.setVisible(visible);
        label.setManaged(visible);
    }

    private static Label createFieldLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    private void applyDarkTheme(boolean darkTheme) {
        if (darkTheme) {
            if (!rootContainer.getStyleClass().contains("dark-theme")) {
                rootContainer.getStyleClass().add("dark-theme");
            }
        } else {
            rootContainer.getStyleClass().remove("dark-theme");
        }
        themeSwitchPill.setSelected(darkTheme);
        themeSwitchPill.setText(darkTheme ? "Dark Glass" : "Light Glass");
    }

    private static boolean isOwnerDarkTheme(Window owner) {
        return owner != null
                && owner.getScene() != null
                && owner.getScene().getRoot() != null
                && owner.getScene().getRoot().getStyleClass().contains("dark-theme");
    }

    private static void applyStylesheet(Scene scene) {
        URL cssUrl = SettingsDialog.class.getResource(STYLESHEET_RESOURCE);
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }
    }

    private static double clampTemperature(double value) {
        if (Double.isNaN(value) || value < MIN_TEMPERATURE || value > MAX_TEMPERATURE) {
            return AppConfig.DEFAULT_TEMPERATURE;
        }
        return value;
    }

    private static String formatTemperature(double value) {
        return String.format(Locale.US, "%.2f", value);
    }
}