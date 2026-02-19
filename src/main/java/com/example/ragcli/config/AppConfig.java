package com.example.ragcli.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Application configuration with defaults and optional properties file support.
 */
public class AppConfig {

    private static final String CONFIG_FILE = "rag-cli.properties";

    private String ollamaBaseUrl;
    private String chatModel;
    private String embeddingModel;
    private int chunkSize;
    private int chunkOverlap;
    private int maxRetrievalResults;
    private double minSimilarityScore;
    private int chatMemorySize;
    private String dbPath;

    public AppConfig() {
        // Set defaults
        this.ollamaBaseUrl = "http://localhost:11434";
        this.chatModel = "codellama";
        this.embeddingModel = "nomic-embed-text";
        this.chunkSize = 500;
        this.chunkOverlap = 50;
        this.maxRetrievalResults = 5;
        this.minSimilarityScore = 0.5;
        this.chatMemorySize = 10;
        this.dbPath = "rag-embeddings.db";

        // Try to load from properties file
        loadFromFile();

        // Override with environment variables
        loadFromEnvironment();
    }

    private void loadFromFile() {
        Path configPath = Path.of(CONFIG_FILE);
        if (Files.exists(configPath)) {
            try (FileInputStream fis = new FileInputStream(configPath.toFile())) {
                Properties props = new Properties();
                props.load(fis);

                ollamaBaseUrl = props.getProperty("ollama.base-url", ollamaBaseUrl);
                chatModel = props.getProperty("ollama.chat-model", chatModel);
                embeddingModel = props.getProperty("ollama.embedding-model", embeddingModel);
                chunkSize = Integer.parseInt(props.getProperty("rag.chunk-size", String.valueOf(chunkSize)));
                chunkOverlap = Integer.parseInt(props.getProperty("rag.chunk-overlap", String.valueOf(chunkOverlap)));
                maxRetrievalResults = Integer.parseInt(props.getProperty("rag.max-results", String.valueOf(maxRetrievalResults)));
                minSimilarityScore = Double.parseDouble(props.getProperty("rag.min-similarity", String.valueOf(minSimilarityScore)));
                chatMemorySize = Integer.parseInt(props.getProperty("chat.memory-size", String.valueOf(chatMemorySize)));
                dbPath = props.getProperty("rag.db-path", dbPath);

                System.out.println("Loaded configuration from " + CONFIG_FILE);
            } catch (IOException e) {
                // Ignore, use defaults
            }
        }
    }

    private void loadFromEnvironment() {
        String url = System.getenv("OLLAMA_BASE_URL");
        if (url != null && !url.isEmpty()) {
            ollamaBaseUrl = url;
        }

        String chat = System.getenv("OLLAMA_CHAT_MODEL");
        if (chat != null && !chat.isEmpty()) {
            chatModel = chat;
        }

        String embed = System.getenv("OLLAMA_EMBEDDING_MODEL");
        if (embed != null && !embed.isEmpty()) {
            embeddingModel = embed;
        }

        String db = System.getenv("RAG_DB_PATH");
        if (db != null && !db.isEmpty()) {
            dbPath = db;
        }
    }

    // Getters
    public String getOllamaBaseUrl() { return ollamaBaseUrl; }
    public String getChatModel() { return chatModel; }
    public String getEmbeddingModel() { return embeddingModel; }
    public int getChunkSize() { return chunkSize; }
    public int getChunkOverlap() { return chunkOverlap; }
    public int getMaxRetrievalResults() { return maxRetrievalResults; }
    public double getMinSimilarityScore() { return minSimilarityScore; }
    public int getChatMemorySize() { return chatMemorySize; }
    public String getDbPath() { return dbPath; }

    // Setters for runtime configuration
    public void setChatModel(String chatModel) { this.chatModel = chatModel; }
    public void setEmbeddingModel(String embeddingModel) { this.embeddingModel = embeddingModel; }
    public void setMaxRetrievalResults(int maxRetrievalResults) { this.maxRetrievalResults = maxRetrievalResults; }

    @Override
    public String toString() {
        return """
            Configuration:
              Ollama URL: %s
              Chat Model: %s
              Embedding Model: %s
              Chunk Size: %d
              Chunk Overlap: %d
              Max Results: %d
              Min Similarity: %.2f
              Memory Size: %d messages
              DB Path: %s
            """.formatted(
                ollamaBaseUrl, chatModel, embeddingModel,
                chunkSize, chunkOverlap, maxRetrievalResults,
                minSimilarityScore, chatMemorySize, dbPath
            );
    }
}
