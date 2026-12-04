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
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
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
 * Modal JavaFX Settings dialog designed in the Apple macOS Tahoe / Liquid Glass
 * aesthetic.
 *
 * <p>
 * Allows editing and validating the OpenRouter BYOK API key (via asynchronous
 * {@link LlmProvider#validateKey(String)}), default model, sampling temperature
 * ({@code 0.0..2.0}), and system prompt, persisting changes through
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
    private final PasswordField apiKeyField;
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
        setMinWidth(540);
        setMinHeight(560);
        setResizable(true);

        this.apiKeyField = new PasswordField();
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

        Scene scene = new Scene(rootContainer, 610, 635);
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
        VBox root = new VBox(14);
        root.getStyleClass().add("settings-root");

        // --- Header (macOS System Settings Title Block) ---
        Label badgeIcon = new Label("⚙");
        badgeIcon.getStyleClass().add("settings-badge-icon");

        Label titleLabel = new Label("Settings");
        titleLabel.getStyleClass().add("settings-title");
        Label subtitleLabel = new Label(
                "Configure your OpenRouter BYOK credentials, default model, and generation parameters.");
        subtitleLabel.getStyleClass().add("settings-subtitle");
        subtitleLabel.setWrapText(true);

        VBox titleTextCol = new VBox(3, titleLabel, subtitleLabel);
        HBox.setHgrow(titleTextCol, Priority.ALWAYS);

        HBox headerRow = new HBox(12, badgeIcon, titleTextCol);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.getStyleClass().add("settings-header");

        // --- Scrollable Glass Section Cards ---
        VBox cardsStack = new VBox(13,
                buildApiSectionCard(),
                buildModelSectionCard(),
                buildSystemPromptCard());
        cardsStack.setPadding(new Insets(2, 2, 6, 2));

        ScrollPane scrollPane = new ScrollPane(cardsStack);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        // --- Form Error Banner & Footer Actions ---
        setFeedbackVisible(formErrorLabel, false, null);
        formErrorLabel.getStyleClass().add("error-label");
        formErrorLabel.setWrapText(true);

        Label storageHint = new Label("Saved to " + configService.getConfigPath().getFileName());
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
        HBox.setHgrow(apiKeyField, Priority.ALWAYS);

        verifyKeyButton.getStyleClass().add("secondary-button");
        keyStatusPill.getStyleClass().addAll("status-pill", "status-pill-neutral");

        HBox keyRow = new HBox(8, apiKeyField, verifyKeyButton, keyStatusPill);
        keyRow.setAlignment(Pos.CENTER_LEFT);

        setFeedbackVisible(keyFeedbackLabel, false, null);
        keyFeedbackLabel.setWrapText(true);

        VBox keyContainer = new VBox(5, keyRow, keyFeedbackLabel);
        grid.add(apiKeyLabel, 0, 0);
        grid.add(keyContainer, 1, 0);
        GridPane.setValignment(apiKeyLabel, VPos.TOP);
        GridPane.setMargin(apiKeyLabel, new Insets(8, 0, 0, 0));

        VBox card = new VBox(12, sectionHeader, grid);
        card.getStyleClass().add("settings-card");
        return card;
    }

    private VBox buildModelSectionCard() {
        VBox sectionHeader = createSectionHeader(
                "Model & Sampling",
                "Select your preferred LLM endpoint and control response creativity.");

        GridPane grid = createSectionGrid();

        // Row 0: Default Model
        Label modelLabel = createFieldLabel("Default Model");
        modelComboBox.setEditable(true);
        modelComboBox.setMaxWidth(Double.MAX_VALUE);
        modelComboBox.getItems().addAll(DEFAULT_MODEL_SUGGESTIONS);

        grid.add(modelLabel, 0, 0);
        grid.add(modelComboBox, 1, 0);

        // Row 1: Temperature Slider + Numeric Input + Live Qualitative Pill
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

        Label tempHintLabel = new Label("0.0 = deterministic & focused · 0.7 = balanced · 2.0 = exploratory");
        tempHintLabel.getStyleClass().add("field-hint");
        setFeedbackVisible(temperatureFeedbackLabel, false, null);
        temperatureFeedbackLabel.getStyleClass().add("error-label");

        VBox tempContainer = new VBox(5, tempInputRow, temperatureFeedbackLabel, tempHintLabel);
        grid.add(tempLabel, 0, 1);
        grid.add(tempContainer, 1, 1);
        GridPane.setValignment(tempLabel, VPos.TOP);
        GridPane.setMargin(tempLabel, new Insets(6, 0, 0, 0));

        VBox card = new VBox(12, sectionHeader, grid);
        card.getStyleClass().add("settings-card");
        return card;
    }

    private VBox buildSystemPromptCard() {
        Label title = new Label("System Instructions");
        title.getStyleClass().add("section-title");

        Label subtitle = new Label("Global persona and formatting rules applied to every new message.");
        subtitle.getStyleClass().add("section-subtitle");

        VBox textCol = new VBox(2, title, subtitle);
        HBox.setHgrow(textCol, Priority.ALWAYS);

        promptCounterLabel.getStyleClass().add("char-counter-label");

        HBox headerRow = new HBox(10, textCol, promptCounterLabel);
        headerRow.setAlignment(Pos.BOTTOM_LEFT);
        headerRow.getStyleClass().add("section-header-box");

        systemPromptArea.setWrapText(true);
        systemPromptArea.setPrefRowCount(4);
        systemPromptArea.setMinHeight(92);
        systemPromptArea.setPromptText(AppConfig.DEFAULT_SYSTEM_PROMPT);

        VBox card = new VBox(12, headerRow, systemPromptArea);
        card.getStyleClass().add("settings-card");
        return card;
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
        labelCol.setMinWidth(128);
        labelCol.setPrefWidth(128);
        labelCol.setHalignment(HPos.LEFT);

        ColumnConstraints controlCol = new ColumnConstraints();
        controlCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, controlCol);
        return grid;
    }

    private void populateFields() {
        apiKeyField.setText(currentConfig.getApiKey());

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
            setStatusPill("Unverified", "status-pill-neutral");
            setFeedbackVisible(keyFeedbackLabel, false, null);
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
        target.setTranslateY(8.0);

        FadeTransition fade = new FadeTransition(Duration.millis(180), target);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);

        TranslateTransition slide = new TranslateTransition(Duration.millis(180), target);
        slide.setFromY(8.0);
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
