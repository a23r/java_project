package uz.inha.donatikovai.service;

import uz.inha.donatikovai.model.AppConfig;
import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * {@link ChatExporter} implementation that exports conversations to Markdown ({@code .md})
 * using {@link Files#writeString}.
 */
public class MarkdownExporter implements ChatExporter {

    private static final DateTimeFormatter TIMESTAMP_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    public void export(ChatSession session, List<ChatMessage> messages, Path targetPath) throws IOException {
        Objects.requireNonNull(targetPath, "Target path must not be null");
        Path parent = targetPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(targetPath, formatAsMarkdown(session, messages), StandardCharsets.UTF_8);
    }

    public String formatAsMarkdown(ChatSession session, List<ChatMessage> messages) {
        String title = (session != null && session.getTitle() != null && !session.getTitle().isBlank())
                ? session.getTitle().trim()
                : "DonatikovAI Conversation";
        String model = (session != null && session.getModel() != null && !session.getModel().isBlank())
                ? session.getModel().trim()
                : AppConfig.DEFAULT_MODEL;
        LocalDateTime createdAt = (session != null && session.getCreatedAt() != null)
                ? session.getCreatedAt()
                : LocalDateTime.now();

        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(title).append("\n\n");
        sb.append("- **Model:** `").append(model).append("`\n");
        sb.append("- **Created:** ").append(TIMESTAMP_FORMATTER.format(createdAt)).append("\n");
        sb.append("- **Exported:** ").append(TIMESTAMP_FORMATTER.format(LocalDateTime.now())).append("\n");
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

    public static String buildDefaultFileName(ChatSession session) {
        String rawTitle = (session != null && session.getTitle() != null && !session.getTitle().isBlank())
                ? session.getTitle().trim()
                : "donatikovai-chat";
        String sanitized = rawTitle
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\-_]+", "-")
                .replaceAll("^-+|-+$", "");
        return (sanitized.isEmpty() ? "donatikovai-chat" : sanitized) + ".md";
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
}
