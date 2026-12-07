package uz.inha.donatikovai.service;

import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ModelInfo;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Conversation search, model filtering, and usage analytics powered by the Java Streams API.
 */
public class ChatAnalyticsService {

    public record ConversationMetrics(
            int totalMessages,
            int totalTokens,
            Map<String, Long> messagesByRole
    ) {
    }

    public List<ChatMessage> searchMessages(List<ChatMessage> messages, String query) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        if (query == null || query.isBlank()) {
            return messages.stream().filter(Objects::nonNull).toList();
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return messages.stream()
                .filter(Objects::nonNull)
                .filter(msg -> msg.getContent() != null
                        && msg.getContent().toLowerCase(Locale.ROOT).contains(needle))
                .toList();
    }

    public List<ModelInfo> filterFreeModels(List<ModelInfo> models) {
        if (models == null || models.isEmpty()) {
            return List.of();
        }
        return models.stream()
                .filter(Objects::nonNull)
                .filter(ModelInfo::isFree)
                .sorted(Comparator
                        .comparing(ModelInfo::getName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ModelInfo::getId, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public int countTotalMessages(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        return (int) messages.stream().filter(Objects::nonNull).count();
    }

    public int countTotalTokens(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        return messages.stream()
                .filter(Objects::nonNull)
                .mapToInt(ChatMessage::getTokens)
                .sum();
    }

    public Map<String, Long> countMessagesByRole(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return Map.of();
        }
        return messages.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(
                        msg -> (msg.getRole() != null && !msg.getRole().isBlank()) ? msg.getRole() : "unknown",
                        Collectors.counting()
                ));
    }

    public ConversationMetrics computeMetrics(List<ChatMessage> messages) {
        return new ConversationMetrics(
                countTotalMessages(messages),
                countTotalTokens(messages),
                countMessagesByRole(messages)
        );
    }
}
