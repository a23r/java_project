package uz.inha.donatikovai.service;

import javafx.stage.FileChooser;
import javafx.stage.Window;
import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * {@link ChatExporter} implementation that exports conversations to Markdown ({@code .md})
 * or plain text ({@code .txt}) files using {@link Files#writeString} and JavaFX {@link FileChooser}.
 */
public class MarkdownExporter implements ChatExporter {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Exports the given {@link ChatSession} and {@link ChatMessage} list to {@code targetPath}.
     *
     * @param session    chat session metadata (nullable; defaults are used if omitted)
     * @param messages   ordered list of messages in the session
     * @param targetPath destination file path
     * @throws IOException if creating directories or writing the file fails
     */
    @Override
    public void export(ChatSession session, List<ChatMessage> messages, Path targetPath) throws IOException {
        Objects.requireNonNull(targetPath, "Target path must not be null");
        Path parent = targetPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        String markdown = formatAsMarkdown(session, messages);
        Files.writeString(targetPath, markdown, StandardCharsets.UTF_8);
    }

    /**
     * Prompts the user with a JavaFX {@link FileChooser} configured for {@code .md} and {@code .txt}
     * files and writes the formatted conversation to the chosen path.
     *
     * @param owner    parent window for the save dialog (may be {@code null})
     * @param session  chat session metadata
     * @param messages messages to export
     * @return {@link Optional} containing the written {@link Path}, or empty if the user cancelled
     * @throws IOException if writing to the selected path fails
     */
    public Optional<Path> exportWithDialog(Window owner, ChatSession session, List<ChatMessage> messages)
            throws IOException {
        FileChooser chooser = createFileChooser(session);
        File selectedFile = chooser.showSaveDialog(owner);
        if (selectedFile == null) {
            return Optional.empty();
        }
        Path targetPath = selectedFile.toPath();
        export(session, messages, targetPath);
        return Optional.of(targetPath);
    }

    /**
     * Builds a configured JavaFX {@link FileChooser} with {@code .md} and {@code .txt} filters.
     *
     * @param session optional session used to generate a clean default file name
     * @return configured {@link FileChooser}
     */
    public FileChooser createFileChooser(ChatSession session) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Chat Conversation");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("Markdown Files (*.md)", "*.md"),
                new FileChooser.ExtensionFilter("Text Files (*.txt)", "*.txt")
        );
        chooser.setInitialFileName(buildDefaultFileName(session));
        return chooser;
    }

    /**
     * Formats the session metadata and messages into a clean Markdown document.
     *
     * @param session  chat session metadata
     * @param messages ordered list of messages
     * @return formatted Markdown text
     */
    public String formatAsMarkdown(ChatSession session, List<ChatMessage> messages) {
        String title = (session != null && session.getTitle() != null && !session.getTitle().isBlank())
                ? session.getTitle().trim()
                : "DonatikovAI Conversation";
        String model = (session != null && session.getModel() != null && !session.getModel().isBlank())
                ? session.getModel().trim()
                : AppConfig.DEFAULT_MODEL;
        double temperature = session != null ? session.getTemperature() : AppConfig.DEFAULT_TEMPERATURE;
        LocalDateTime createdAt = (session != null && session.getCreatedAt() != null)
                ? session.getCreatedAt()
                : LocalDateTime.now();

        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(title).append("\n\n");
        sb.append("- **Model:** `").append(model).append("`\n");
        sb.append("- **Temperature:** ").append(String.format(Locale.US, "%.2f", temperature)).append("\n");
        sb.append("- **Created:** ").append(TIMESTAMP_FORMATTER.format(createdAt)).append("\n");
        sb.append("- **Exported:** ").append(TIMESTAMP_FORMATTER.format(LocalDateTime.now())).append("\n");

        if (session != null && session.getSystemPrompt() != null && !session.getSystemPrompt().isBlank()) {
            sb.append("\n> **System Prompt:** ").append(session.getSystemPrompt().trim()).append("\n");
        }

        sb.append("\n---\n\n");

        if (messages == null || messages.isEmpty()) {
            sb.append("_No messages in this conversation._\n");
            return sb.toString();
        }

        for (ChatMessage msg : messages) {
            if (msg == null) {
                continue;
            }
            sb.append("### ").append(formatRoleHeading(msg.getRole()));
            if (msg.getCreatedAt() != null) {
                sb.append(" · ").append(TIMESTAMP_FORMATTER.format(msg.getCreatedAt()));
            }
            if (msg.getTokens() > 0) {
                sb.append(" · ").append(msg.getTokens()).append(" tokens");
            }
            sb.append("\n\n");
            sb.append(msg.getContent() != null ? msg.getContent().trim() : "").append("\n\n");
            sb.append("---\n\n");
        }

        return sb.toString();
    }

    private static String formatRoleHeading(String role) {
        if (role == null || role.isBlank()) {
            return "Unknown";
        }
        return switch (role.trim().toLowerCase(Locale.ROOT)) {
            case "user" -> "You";
            case "assistant" -> "Assistant";
            case "system" -> "System";
            default -> role.trim();
        };
    }

    private static String buildDefaultFileName(ChatSession session) {
        String rawTitle = (session != null && session.getTitle() != null && !session.getTitle().isBlank())
                ? session.getTitle().trim()
                : "donatikovai-chat";
        String sanitized = rawTitle
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\-_]+", "-")
                .replaceAll("^-+|-+$", "");
        if (sanitized.isEmpty()) {
            sanitized = "donatikovai-chat";
        }
        return sanitized + ".md";
    }
}
