package com.example.ragcli.service;

import java.time.Duration;

import com.example.ragcli.config.AppConfig;

import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.service.AiServices;

/**
 * Service for handling chat interactions with RAG support.
 */
public class ChatService {

    private final AppConfig config;
    private final RagService ragService;
    private final ChatModel chatModel;
    private ProjectAssistant assistant;
    private ChatMemory chatMemory;

    public ChatService(AppConfig config, RagService ragService) {
        this.config = config;
        this.ragService = ragService;

        System.out.println("Initializing chat model: " + config.getChatModel());

        this.chatModel = OllamaChatModel.builder()
            .baseUrl(config.getOllamaBaseUrl())
            .modelName(config.getChatModel())
            .temperature(0.7)
            .timeout(Duration.ofMinutes(5))
            .build();

        initializeAssistant();

        System.out.println("Chat Service initialized successfully");
    }

    private void initializeAssistant() {
        this.chatMemory = MessageWindowChatMemory.withMaxMessages(config.getChatMemorySize());

        // Create a simple assistant without content retriever initially
        // We'll manually handle RAG in the chat method for more control
        this.assistant = AiServices.builder(ProjectAssistant.class)
            .chatModel(chatModel)
            .chatMemory(chatMemory)
            .build();
    }

    /**
     * Chat with RAG context
     */
    public String chat(String userMessage) {
        if (!ragService.hasData()) {
            return directChat(userMessage);
        }

        // Get relevant context
        String context = ragService.buildContext(userMessage);

        // Build augmented prompt
        String augmentedMessage = """
            Based on the following context from the project files, please answer the question.
            If the context doesn't contain relevant information, say so.

            === PROJECT CONTEXT ===
            %s
            === END CONTEXT ===

            Question: %s
            """.formatted(context, userMessage);

        return assistant.chat(augmentedMessage);
    }

    /**
     * Chat without RAG (direct to model)
     */
    public String directChat(String userMessage) {
        return chatModel.chat(userMessage);
    }

    /**
     * Show the context that would be used for a query (for debugging)
     */
    public String showContext(String query) {
        if (!ragService.hasData()) {
            return "No data ingested yet. Use /ingest to add documents.";
        }

        StringBuilder result = new StringBuilder();
        result.append("Context for query: \"").append(query).append("\"\n\n");

        var matches = ragService.retrieveWithScores(query, config.getMaxRetrievalResults());

        if (matches.isEmpty()) {
            result.append("No relevant context found.");
            return result.toString();
        }

        for (int i = 0; i < matches.size(); i++) {
            var match = matches.get(i);
            result.append("--- Match ").append(i + 1);
            result.append(" (score: ").append(String.format("%.3f", match.score())).append(") ---\n");

            String source = match.embedded().metadata().getString("source");
            if (source != null) {
                result.append("Source: ").append(source).append("\n");
            }

            result.append("\n").append(match.embedded().text()).append("\n\n");
        }

        return result.toString();
    }

    /**
     * Clear conversation memory
     */
    public void clearMemory() {
        initializeAssistant();
        System.out.println("Conversation memory cleared");
    }

    /**
     * Test connection to Ollama
     */
    public boolean testConnection() {
        try {
            String response = chatModel.chat("Say 'OK' if you can read this.");
            return response != null && !response.isEmpty();
        } catch (Exception e) {
            System.err.println("Connection test failed: " + e.getMessage());
            return false;
        }
    }
}
