package com.example.ragcli.store;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;

import java.lang.reflect.Type;
import java.nio.ByteBuffer;
import java.sql.*;
import java.util.*;

/**
 * SQLite-backed embedding store. Persists embeddings and text segments to a local
 * SQLite database file. Cosine similarity search is performed in-process after
 * loading all embedding vectors from the database.
 */
public class SqliteEmbeddingStore implements EmbeddingStore<TextSegment> {

    private static final Gson GSON = new Gson();
    private static final Type META_TYPE = new TypeToken<Map<String, Object>>() {}.getType();

    private final Connection connection;

    public SqliteEmbeddingStore(String dbPath) {
        try {
            Class.forName("org.sqlite.JDBC");
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
            initSchema();
        } catch (ClassNotFoundException | SQLException e) {
            throw new RuntimeException("Failed to initialize SQLite embedding store at: " + dbPath, e);
        }
    }

    private void initSchema() throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS embeddings (
                    id       TEXT PRIMARY KEY,
                    vector   BLOB NOT NULL,
                    text     TEXT NOT NULL,
                    metadata TEXT NOT NULL DEFAULT '{}'
                )
            """);
        }
    }

    @Override
    public String add(Embedding embedding) {
        return add(embedding, null);
    }

    @Override
    public void add(String id, Embedding embedding) {
        add(id, embedding, null);
    }

    @Override
    public String add(Embedding embedding, TextSegment textSegment) {
        String id = UUID.randomUUID().toString();
        add(id, embedding, textSegment);
        return id;
    }

    private void add(String id, Embedding embedding, TextSegment textSegment) {
        String text = textSegment != null ? textSegment.text() : "";
        String meta = textSegment != null ? GSON.toJson(textSegment.metadata().toMap()) : "{}";
        byte[] blob = toBytes(embedding.vector());

        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO embeddings (id, vector, text, metadata) VALUES (?, ?, ?, ?)")) {
            ps.setString(1, id);
            ps.setBytes(2, blob);
            ps.setString(3, text);
            ps.setString(4, meta);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to store embedding", e);
        }
    }

    @Override
    public List<String> addAll(List<Embedding> embeddings) {
        List<String> ids = new ArrayList<>(embeddings.size());
        for (Embedding e : embeddings) {
            ids.add(add(e));
        }
        return ids;
    }

    @Override
    public List<String> addAll(List<Embedding> embeddings, List<TextSegment> segments) {
        List<String> ids = new ArrayList<>(embeddings.size());
        try {
            connection.setAutoCommit(false);
            for (int i = 0; i < embeddings.size(); i++) {
                TextSegment seg = (segments != null && i < segments.size()) ? segments.get(i) : null;
                ids.add(add(embeddings.get(i), seg));
            }
            connection.commit();
        } catch (SQLException e) {
            try { connection.rollback(); } catch (SQLException ignored) {}
            throw new RuntimeException("Failed to store embeddings in batch", e);
        } finally {
            try { connection.setAutoCommit(true); } catch (SQLException ignored) {}
        }
        return ids;
    }

    @Override
    public EmbeddingSearchResult<TextSegment> search(EmbeddingSearchRequest request) {
        float[] query = request.queryEmbedding().vector();
        int maxResults = request.maxResults();
        double minScore = request.minScore();

        List<EmbeddingMatch<TextSegment>> matches = new ArrayList<>();

        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT id, vector, text, metadata FROM embeddings")) {

            while (rs.next()) {
                String id = rs.getString("id");
                float[] vector = fromBytes(rs.getBytes("vector"));
                double score = cosineSimilarity(query, vector);

                if (score >= minScore) {
                    String text = rs.getString("text");
                    String metaJson = rs.getString("metadata");
                    TextSegment segment = buildSegment(text, metaJson);
                    matches.add(new EmbeddingMatch<>(score, id, new Embedding(vector), segment));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to search embeddings", e);
        }

        matches.sort(Comparator.comparingDouble((EmbeddingMatch<TextSegment> m) -> m.score()).reversed());
        List<EmbeddingMatch<TextSegment>> top = matches.subList(0, Math.min(maxResults, matches.size()));
        return new EmbeddingSearchResult<>(top);
    }

    @Override
    public void removeAll() {
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("DELETE FROM embeddings");
        } catch (SQLException e) {
            throw new RuntimeException("Failed to clear embeddings", e);
        }
    }

    /** Returns the total number of stored embedding vectors. */
    public int count() {
        try (Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM embeddings")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            throw new RuntimeException("Failed to count embeddings", e);
        }
    }

    public void close() {
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
            }
        } catch (SQLException ignored) {}
    }

    // --- helpers ---

    private static byte[] toBytes(float[] floats) {
        ByteBuffer buf = ByteBuffer.allocate(floats.length * Float.BYTES);
        for (float f : floats) buf.putFloat(f);
        return buf.array();
    }

    private static float[] fromBytes(byte[] bytes) {
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        float[] floats = new float[bytes.length / Float.BYTES];
        for (int i = 0; i < floats.length; i++) floats[i] = buf.getFloat();
        return floats;
    }

    private static double cosineSimilarity(float[] a, float[] b) {
        if (a.length != b.length) return 0.0;
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot   += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        return denom == 0.0 ? 0.0 : dot / denom;
    }

    private static TextSegment buildSegment(String text, String metaJson) {
        Metadata metadata = new Metadata();
        if (metaJson != null && !metaJson.isBlank()) {
            Map<String, Object> map = GSON.fromJson(metaJson, META_TYPE);
            if (map != null) {
                map.forEach((k, v) -> metadata.put(k, v.toString()));
            }
        }
        return TextSegment.from(text, metadata);
    }
}
