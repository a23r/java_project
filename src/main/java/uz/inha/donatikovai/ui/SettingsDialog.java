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
            "openai/gpt-4o-mini"
    );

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
    private final Label temperatureFeedbackLabel;
    private final TextArea systemPromptArea;
    private final Label formErrorLabel;

    private final Button cancelButton;
    private final Button saveButton;

    private AppConfig currentConfig;
    private AppConfig savedConfig;
    private boolean saved;
    private boolean syncingTemperature;

    /**
     * Creates a modal Settings dialog without an owner window.
     *
     * @param configService configuration persistence service
     * @param provider      provider used for key verification (may be {@code null})
     */
    public SettingsDialog(ConfigService configService, LlmProvider provider) {
        this(null, configService, provider, false);
    }

    /**
     * Creates a modal Settings dialog, inheriting dark theme state from {@code owner} when active.
     *
     * @param owner         parent window (may be {@code null})
     * @param configService configuration persistence service
     * @param provider      provider used for key verification (may be {@code null})
     */
    public SettingsDialog(Window owner, ConfigService configService, LlmProvider provider) {
        this(owner, configService, provider, isOwnerDarkTheme(owner));
    }

    /**
     * Creates a modal Settings dialog with explicit theme selection.
     *
     * @param owner         parent window (may be {@code null})
     * @param configService configuration persistence service
     * @param provider      provider used for key verification (may be {@code null})
     * @param darkTheme     {@code true} to apply Apple Dark Mode styling
     */
    public SettingsDialog(Window owner, ConfigService configService, LlmProvider provider, boolean darkTheme) {
        this.configService = Objects.requireNonNull(configService, "ConfigService must not be null");
        this.provider = provider;
        this.currentConfig = configService.load();

        initModality(Modality.APPLICATION_MODAL);
        if (owner != null) {
            initOwner(owner);
        }
        setTitle("Settings — DonatikovAI");
        setResizable(false);

        this.apiKeyField = new PasswordField();
        this.verifyKeyButton = new Button("Verify Key");
        this.keyStatusPill = new Label("Unverified");
        this.keyFeedbackLabel = new Label();

        this.modelComboBox = new ComboBox<>();
        this.temperatureSlider = new Slider(MIN_TEMPERATURE, MAX_TEMPERATURE, currentConfig.getTemperature());
        this.temperatureField = new TextField();
        this.temperatureFeedbackLabel = new Label();
        this.systemPromptArea = new TextArea();
        this.formErrorLabel = new Label();

        this.cancelButton = new Button("Cancel");
        this.saveButton = new Button("Save");

        this.rootContainer = buildLayout();
        applyDarkTheme(darkTheme);
        populateFields();
        wireEvents();

        Scene scene = new Scene(rootContainer, 560, 490);
        applyStylesheet(scene);
        setScene(scene);
    }

    /**
     * Convenience factory to display the Settings dialog modally and return the saved config.
     *
     * @param owner         parent window
     * @param configService configuration service
     * @param provider      active LLM provider
     * @return {@link Optional} containing updated {@link AppConfig}, or empty if cancelled
     */
    public static Optional<AppConfig> show(Window owner, ConfigService configService, LlmProvider provider) {
        SettingsDialog dialog = new SettingsDialog(owner, configService, provider);
        return dialog.showAndWaitForConfig();
    }

    /**
     * Parses and validates a temperature string within {@code 0.0..2.0}.
     *
     * @param rawText user-entered temperature text
     * @return validated temperature value
     * @throws NumberFormatException    if {@code rawText} is blank or not a valid decimal number
     * @throws IllegalArgumentException if the parsed number is {@code NaN}, infinite, or outside {@code 0.0..2.0}
     */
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

    /**
     * Shows the dialog modally and returns the saved {@link AppConfig} if the user clicked Save.
     *
     * @return saved configuration, or empty if cancelled
     */
    public Optional<AppConfig> showAndWaitForConfig() {
        showAndWait();
        return saved ? Optional.ofNullable(savedConfig) : Optional.empty();
    }

    /**
     * Returns whether the user saved changes in this dialog session.
     *
     * @return {@code true} if saved
     */
    public boolean isSaved() {
        return saved;
    }

    /**
     * Returns the saved {@link AppConfig} after {@link #isSaved()} is {@code true}.
     *
     * @return saved config, or {@code null} if cancelled
     */
    public AppConfig getSavedConfig() {
        return savedConfig;
    }

    /**
     * Toggles Apple Dark Mode styling on this dialog.
     *
     * @param darkTheme {@code true} for dark mode, {@code false} for light mode
     */
    public void setDarkTheme(boolean darkTheme) {
        applyDarkTheme(darkTheme);
    }

    private VBox buildLayout() {
        VBox root = new VBox();
        root.getStyleClass().add("settings-root");

        Label titleLabel = new Label("Settings");
        titleLabel.getStyleClass().add("settings-title");
        Label subtitleLabel = new Label("Manage your OpenRouter BYOK key, default model, and inference parameters.");
        subtitleLabel.getStyleClass().add("settings-subtitle");
        subtitleLabel.setWrapText(true);

        VBox headerBox = new VBox(titleLabel, subtitleLabel);
        headerBox.getStyleClass().add("settings-header");

        GridPane grid = createFormGrid();
        VBox card = new VBox(grid);
        card.getStyleClass().add("settings-card");

        setFeedbackVisible(formErrorLabel, false, null);
        formErrorLabel.getStyleClass().add("error-label");
        formErrorLabel.setWrapText(true);

        cancelButton.getStyleClass().add("secondary-button");
        cancelButton.setCancelButton(true);
        saveButton.getStyleClass().add("primary-button");
        saveButton.setDefaultButton(true);

        HBox footer = new HBox(cancelButton, saveButton);
        footer.getStyleClass().add("settings-footer");

        root.getChildren().addAll(headerBox, card, formErrorLabel, footer);
        return root;
    }

    private GridPane createFormGrid() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("settings-grid");

        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(135);
        labelCol.setPrefWidth(135);
        labelCol.setHalignment(HPos.LEFT);

        ColumnConstraints controlCol = new ColumnConstraints();
        controlCol.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labelCol, controlCol);

        // Row 0: OpenRouter API Key + Verify button + status pill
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
        GridPane.setMargin(apiKeyLabel, new Insets(7, 0, 0, 0));

        // Row 1: Default Model
        Label modelLabel = createFieldLabel("Default Model");
        modelComboBox.setEditable(true);
        modelComboBox.setMaxWidth(Double.MAX_VALUE);
        modelComboBox.getItems().addAll(DEFAULT_MODEL_SUGGESTIONS);

        grid.add(modelLabel, 0, 1);
        grid.add(modelComboBox, 1, 1);

        // Row 2: Temperature Slider + Validated TextField
        Label tempLabel = createFieldLabel("Temperature");
        temperatureSlider.setBlockIncrement(0.1);
        temperatureSlider.setMajorTickUnit(0.5);
        temperatureSlider.setMinorTickCount(4);
        HBox.setHgrow(temperatureSlider, Priority.ALWAYS);

        temperatureField.getStyleClass().add("temp-value-field");
        temperatureField.setPrefColumnCount(4);

        HBox tempInputRow = new HBox(10, temperatureSlider, temperatureField);
        tempInputRow.setAlignment(Pos.CENTER_LEFT);

        Label tempHintLabel = new Label("0.0 = focused, 0.7 = balanced, 2.0 = creative");
        tempHintLabel.getStyleClass().add("field-hint");
        setFeedbackVisible(temperatureFeedbackLabel, false, null);
        temperatureFeedbackLabel.getStyleClass().add("error-label");

        VBox tempContainer = new VBox(5, tempInputRow, temperatureFeedbackLabel, tempHintLabel);
        grid.add(tempLabel, 0, 2);
        grid.add(tempContainer, 1, 2);
        GridPane.setValignment(tempLabel, VPos.TOP);
        GridPane.setMargin(tempLabel, new Insets(5, 0, 0, 0));

        // Row 3: System Prompt
        Label promptLabel = createFieldLabel("System Prompt");
        systemPromptArea.setWrapText(true);
        systemPromptArea.setPrefRowCount(4);
        systemPromptArea.setPromptText(AppConfig.DEFAULT_SYSTEM_PROMPT);

        grid.add(promptLabel, 0, 3);
        grid.add(systemPromptArea, 1, 3);
        GridPane.setValignment(promptLabel, VPos.TOP);
        GridPane.setMargin(promptLabel, new Insets(7, 0, 0, 0));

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
        } finally {
            syncingTemperature = false;
        }

        systemPromptArea.setText(currentConfig.getSystemPrompt());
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
                temperatureField.setText(formatTemperature(newVal.doubleValue()));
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
                clearTemperatureError();
            } catch (NumberFormatException ex) {
                showTemperatureError("Enter a valid decimal number (e.g. 0.7).");
            } catch (IllegalArgumentException ex) {
                showTemperatureError(ex.getMessage());
            } finally {
                syncingTemperature = false;
            }
        });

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
            showKeyFeedback("API key verified.", false);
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

    private void setStatusPill(String text, String statusStyleClass) {
        keyStatusPill.setText(text);
        keyStatusPill.getStyleClass().removeAll(
                "status-pill-neutral",
                "status-pill-checking",
                "status-pill-valid",
                "status-pill-invalid"
        );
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
