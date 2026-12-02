package uz.inha.donatikovai.service;

import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ModelInfo;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Provides conversation search, model filtering, and usage analytics powered by
 * the Java Streams API ({@link java.util.stream}).
 */
public class ChatAnalyticsService {

    /**
     * Aggregated analytics snapshot for a conversation.
     *
     * @param totalMessages  total number of messages
     * @param totalTokens    sum of reported/estimated tokens across all messages
     * @param messagesByRole message count grouped by normalized sender role
     */
    public record ConversationMetrics(
            int totalMessages,
            int totalTokens,
            Map<String, Long> messagesByRole
    ) {
    }

    /**
     * Performs a case-insensitive keyword search across message contents.
     *
     * @param messages candidate messages (may be {@code null})
     * @param query    keyword to search for (blank returns all non-null messages)
     * @return matching messages in original order
     */
    public List<ChatMessage> searchMessages(List<ChatMessage> messages, String query) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        if (query == null || query.isBlank()) {
            return messages.stream()
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
        }
        String needle = query.trim().toLowerCase(Locale.ROOT);
        return messages.stream()
                .filter(Objects::nonNull)
                .filter(msg -> msg.getContent() != null
                        && msg.getContent().toLowerCase(Locale.ROOT).contains(needle))
                .collect(Collectors.toList());
    }

    /**
     * Filters OpenRouter models that support free usage ({@code :free} suffix or
     * {@code openrouter/free} router) and sorts them alphabetically by display name.
     *
     * @param models list of models to filter (may be {@code null})
     * @return sorted list of free models
     */
    public List<ModelInfo> filterFreeModels(List<ModelInfo> models) {
        if (models == null || models.isEmpty()) {
            return List.of();
        }
        return models.stream()
                .filter(Objects::nonNull)
                .filter(ChatAnalyticsService::isFreeOpenRouterModel)
                .sorted(Comparator
                        .comparing(ModelInfo::getName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(ModelInfo::getId, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toList());
    }

    /**
     * Counts the total number of non-null messages in a list.
     *
     * @param messages list of messages
     * @return total message count
     */
    public int countTotalMessages(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        return (int) messages.stream()
                .filter(Objects::nonNull)
                .count();
    }

    /**
     * Computes the total token count across all messages using {@code mapToInt(...).sum()}.
     *
     * @param messages list of messages
     * @return total token count
     */
    public int countTotalTokens(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return 0;
        }
        return messages.stream()
                .filter(Objects::nonNull)
                .mapToInt(ChatMessage::getTokens)
                .sum();
    }

    /**
     * Groups messages by sender role ({@code user}, {@code assistant}, {@code system}, etc.)
     * using {@link Collectors#groupingBy}.
     *
     * @param messages list of messages
     * @return map of normalized role name to message count
     */
    public Map<String, Long> countMessagesByRole(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return Map.of();
        }
        return messages.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(
                        msg -> normalizeRole(msg.getRole()),
                        LinkedHashMap::new,
                        Collectors.counting()
                ));
    }

    /**
     * Computes all conversation metrics in one call.
     *
     * @param messages list of messages
     * @return {@link ConversationMetrics} summary
     */
    public ConversationMetrics computeMetrics(List<ChatMessage> messages) {
        return new ConversationMetrics(
                countTotalMessages(messages),
                countTotalTokens(messages),
                countMessagesByRole(messages)
        );
    }

    private static boolean isFreeOpenRouterModel(ModelInfo model) {
        String id = model.getId().toLowerCase(Locale.ROOT);
        return id.contains(":free") || "openrouter/free".equals(id);
    }

    private static String normalizeRole(String role) {
        if (role == null || role.isBlank()) {
            return "unknown";
        }
        return role.trim().toLowerCase(Locale.ROOT);
    }
}
