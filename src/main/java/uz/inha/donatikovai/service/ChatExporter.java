package uz.inha.donatikovai.service;

import uz.inha.donatikovai.model.ChatMessage;
import uz.inha.donatikovai.model.ChatSession;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Contract for exporting a chat session and its messages to a local file.
 */
public interface ChatExporter {

    /**
     * Exports the given session and messages to {@code targetPath}.
     *
     * @param session    chat session metadata
     * @param messages   ordered list of messages in the session
     * @param targetPath destination file path
     * @throws IOException if writing to disk fails
     */
    void export(ChatSession session, List<ChatMessage> messages, Path targetPath) throws IOException;
}
