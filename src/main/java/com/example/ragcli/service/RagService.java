package com.example.ragcli.service;

import com.example.ragcli.config.AppConfig;
import com.example.ragcli.ingestion.DocumentIngester;
import com.example.ragcli.store.SqliteEmbeddingStore;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Service for managing RAG operations: embedding, storing, and retrieving documents.
 */
public class RagService {

    private final AppConfig config;
    private final EmbeddingModel embeddingModel;
    private final SqliteEmbeddingStore embeddingStore;
    private final DocumentSplitter splitter;
    private final DocumentIngester ingester;

    private int totalDocuments = 0;
    private int totalSegments = 0;
    private final List<String> ingestedSources = new ArrayList<>();

    public RagService(AppConfig config) {
        this.config = config;

        System.out.println("Initializing embedding model: " + config.getEmbeddingModel());

        this.embeddingModel = OllamaEmbeddingModel.builder()
            .baseUrl(config.getOllamaBaseUrl())
            .modelName(config.getEmbeddingModel())
            .timeout(Duration.ofMinutes(5))
            .build();

        System.out.println("Opening vector store: " + config.getDbPath());
        this.embeddingStore = new SqliteEmbeddingStore(config.getDbPath());

        this.splitter = DocumentSplitters.recursive(
            config.getChunkSize(),
            config.getChunkOverlap()
        );

        this.ingester = new DocumentIngester();

        // Restore segment count from persisted data
        int existing = embeddingStore.count();
        if (existing > 0) {
            totalSegments = existing;
            System.out.println("Loaded " + existing + " existing segments from database");
        }

        System.out.println("RAG Service initialized successfully");
    }

    /**
     * Ingest a single file
     */
    public void ingestFile(Path filePath) throws IOException {
        System.out.println("Ingesting file: " + filePath);

        Document document = ingester.ingestFile(filePath);
        ingestDocuments(List.of(document));

        ingestedSources.add(filePath.toString());
    }

    /**
     * Ingest all files from a directory
     */
    public void ingestDirectory(Path directoryPath) throws IOException {
        System.out.println("Ingesting directory: " + directoryPath);

        List<Document> documents = ingester.ingestDirectory(directoryPath);
        ingestDocuments(documents);

        ingestedSources.add(directoryPath.toString() + " (directory)");
    }

    /**
     * Ingest a Java project with smart handling of source files
     */
    public void ingestJavaProject(Path projectPath) throws IOException {
        System.out.println("Ingesting Java project: " + projectPath);

        List<Document> documents = ingester.ingestJavaProject(projectPath);
        ingestDocuments(documents);

        ingestedSources.add(projectPath.toString() + " (Java project)");
    }

    /**
     * Ingest raw text with a source identifier
     */
    public void ingestText(String text, String source) {
        System.out.println("Ingesting text from: " + source);

        Document document = Document.from(text);
        document.metadata().put("source", source);

        ingestDocuments(List.of(document));
        ingestedSources.add(source + " (text)");
    }

    private void ingestDocuments(List<Document> documents) {
        if (documents.isEmpty()) {
            System.out.println("No documents to ingest");
            return;
        }

        totalDocuments += documents.size();
        System.out.println("Processing " + documents.size() + " document(s)...");

        // Split documents into segments
        List<TextSegment> allSegments = new ArrayList<>();
        for (Document doc : documents) {
            List<TextSegment> segments = splitter.split(doc);
            allSegments.addAll(segments);
        }

        totalSegments += allSegments.size();
        System.out.println("Created " + allSegments.size() + " text segments");

        // Generate embeddings in batches
        int batchSize = 10;
        for (int i = 0; i < allSegments.size(); i += batchSize) {
            int end = Math.min(i + batchSize, allSegments.size());
            List<TextSegment> batch = allSegments.subList(i, end);

            List<Embedding> embeddings = embeddingModel.embedAll(batch).content();
            embeddingStore.addAll(embeddings, batch);

            System.out.print("\rEmbedded " + end + "/" + allSegments.size() + " segments");
        }
        System.out.println("\nIngestion complete!");
    }

    /**
     * Retrieve relevant segments for a query
     */
    public List<TextSegment> retrieve(String query) {
        return retrieve(query, config.getMaxRetrievalResults());
    }

    /**
     * Retrieve relevant segments with custom limit
     */
    public List<TextSegment> retrieve(String query, int maxResults) {
        Embedding queryEmbedding = embeddingModel.embed(query).content();

        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
            .queryEmbedding(queryEmbedding)
            .maxResults(maxResults)
            .minScore(config.getMinSimilarityScore())
            .build();

        EmbeddingSearchResult<TextSegment> result = embeddingStore.search(searchRequest);

        return result.matches().stream()
            .map(EmbeddingMatch::embedded)
            .toList();
    }

    /**
     * Retrieve with scores for debugging
     */
    public List<EmbeddingMatch<TextSegment>> retrieveWithScores(String query, int maxResults) {
        Embedding queryEmbedding = embeddingModel.embed(query).content();

        EmbeddingSearchRequest searchRequest = EmbeddingSearchRequest.builder()
            .queryEmbedding(queryEmbedding)
            .maxResults(maxResults)
            .minScore(config.getMinSimilarityScore())
            .build();

        return embeddingStore.search(searchRequest).matches();
    }

    /**
     * Build context string from retrieved segments
     */
    public String buildContext(String query) {
        List<TextSegment> segments = retrieve(query);

        if (segments.isEmpty()) {
            return "No relevant context found.";
        }

        StringBuilder context = new StringBuilder();
        for (int i = 0; i < segments.size(); i++) {
            TextSegment segment = segments.get(i);
            context.append("--- Source ").append(i + 1);

            String source = segment.metadata().getString("source");
            if (source != null) {
                context.append(" (").append(Path.of(source).getFileName()).append(")");
            }
            context.append(" ---\n");
            context.append(segment.text());
            context.append("\n\n");
        }

        return context.toString();
    }

    /**
     * Clear all ingested data from the vector store and reset statistics.
     */
    public void clear() {
        System.out.println("Clearing all ingested data...");
        embeddingStore.removeAll();
        totalDocuments = 0;
        totalSegments = 0;
        ingestedSources.clear();
        System.out.println("Vector store cleared.");
    }

    /**
     * Get statistics about ingested data
     */
    public String getStats() {
        StringBuilder stats = new StringBuilder();
        stats.append("RAG Statistics:\n");
        stats.append("  Total documents: ").append(totalDocuments).append("\n");
        stats.append("  Total segments: ").append(totalSegments).append("\n");
        stats.append("  Ingested sources:\n");

        for (String source : ingestedSources) {
            stats.append("    - ").append(source).append("\n");
        }

        return stats.toString();
    }

    public int getTotalSegments() {
        return totalSegments;
    }

    public int getTotalDocuments() {
        return totalDocuments;
    }

    public boolean hasData() {
        return totalSegments > 0;
    }
}
