package com.example.ragcli.ingestion;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.document.parser.TextDocumentParser;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Handles ingestion of various document types including Java project files.
 */
public class DocumentIngester {

    // File extensions that should be treated as code/text
    private static final Set<String> CODE_EXTENSIONS = Set.of(
        ".java", ".xml", ".properties", ".yml", ".yaml", ".json",
        ".md", ".txt", ".gradle", ".kts", ".kt", ".scala",
        ".html", ".css", ".js", ".ts", ".sql", ".sh", ".bat"
    );

    // Files to ignore
    private static final Set<String> IGNORE_PATTERNS = Set.of(
        ".git", ".idea", ".vscode", "target", "build", "node_modules",
        ".class", ".jar", ".war", ".ear", ".DS_Store"
    );

    private final DocumentParser tikaParser;
    private final DocumentParser textParser;

    public DocumentIngester() {
        this.tikaParser = new ApacheTikaDocumentParser();
        this.textParser = new TextDocumentParser();
    }

    /**
     * Ingest a single file
     */
    public Document ingestFile(Path filePath) throws IOException {
        String fileName = filePath.getFileName().toString().toLowerCase();
        String content;
        String fileType;

        if (isCodeFile(fileName)) {
            content = Files.readString(filePath);
            fileType = getFileType(fileName);

            // Add file context for better understanding
            content = enrichCodeContent(filePath, content, fileType);
        } else {
            // Use Tika for PDF, DOCX, etc.
            try (var inputStream = Files.newInputStream(filePath)) {
                Document doc = tikaParser.parse(inputStream);
                content = doc.text();
                fileType = "document";
            }
        }

        Metadata metadata = Metadata.from("source", filePath.toString())
            .put("fileName", filePath.getFileName().toString())
            .put("fileType", fileType);

        return Document.from(content, metadata);
    }

    /**
     * Ingest all files from a directory recursively
     */
    public List<Document> ingestDirectory(Path directoryPath) throws IOException {
        List<Document> documents = new ArrayList<>();

        Files.walkFileTree(directoryPath, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String dirName = dir.getFileName().toString();
                if (shouldIgnore(dirName)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                String fileName = file.getFileName().toString();
                if (!shouldIgnore(fileName) && isSupported(fileName)) {
                    try {
                        Document doc = ingestFile(file);
                        documents.add(doc);
                    } catch (Exception e) {
                        System.err.println("Warning: Could not parse " + file + ": " + e.getMessage());
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });

        return documents;
    }

    /**
     * Ingest a Java project specifically
     */
    public List<Document> ingestJavaProject(Path projectPath) throws IOException {
        List<Document> documents = new ArrayList<>();

        // First, try to parse pom.xml or build.gradle for project context
        Path pomPath = projectPath.resolve("pom.xml");
        Path gradlePath = projectPath.resolve("build.gradle");
        Path gradleKtsPath = projectPath.resolve("build.gradle.kts");

        if (Files.exists(pomPath)) {
            documents.add(ingestBuildFile(pomPath, "maven"));
        } else if (Files.exists(gradlePath)) {
            documents.add(ingestBuildFile(gradlePath, "gradle"));
        } else if (Files.exists(gradleKtsPath)) {
            documents.add(ingestBuildFile(gradleKtsPath, "gradle-kts"));
        }

        // Ingest README if exists
        for (String readme : List.of("README.md", "README.txt", "README")) {
            Path readmePath = projectPath.resolve(readme);
            if (Files.exists(readmePath)) {
                documents.add(ingestFile(readmePath));
                break;
            }
        }

        // Ingest source files
        Path srcMain = projectPath.resolve("src/main");
        Path srcTest = projectPath.resolve("src/test");
        Path src = projectPath.resolve("src");

        if (Files.exists(srcMain)) {
            documents.addAll(ingestDirectory(srcMain));
        }
        if (Files.exists(srcTest)) {
            documents.addAll(ingestDirectory(srcTest));
        }
        if (!Files.exists(srcMain) && !Files.exists(srcTest) && Files.exists(src)) {
            documents.addAll(ingestDirectory(src));
        }

        // Ingest docs folder if exists
        for (String docsDir : List.of("docs", "doc", "documentation")) {
            Path docsPath = projectPath.resolve(docsDir);
            if (Files.exists(docsPath)) {
                documents.addAll(ingestDirectory(docsPath));
            }
        }

        return documents;
    }

    private Document ingestBuildFile(Path path, String buildSystem) throws IOException {
        String content = Files.readString(path);
        String enriched = """
            [BUILD FILE: %s]
            Build System: %s
            Path: %s

            Content:
            %s
            """.formatted(path.getFileName(), buildSystem, path, content);

        Metadata metadata = Metadata.from("source", path.toString())
            .put("fileName", path.getFileName().toString())
            .put("fileType", "build-file")
            .put("buildSystem", buildSystem);

        return Document.from(enriched, metadata);
    }

    private String enrichCodeContent(Path filePath, String content, String fileType) {
        StringBuilder enriched = new StringBuilder();

        // Add file header
        enriched.append("[FILE: ").append(filePath.getFileName()).append("]\n");
        enriched.append("Type: ").append(fileType).append("\n");
        enriched.append("Path: ").append(filePath).append("\n");

        // For Java files, extract additional metadata
        if ("java".equals(fileType)) {
            enriched.append(extractJavaMetadata(content));
        }

        enriched.append("\nContent:\n");
        enriched.append(content);

        return enriched.toString();
    }

    private String extractJavaMetadata(String content) {
        StringBuilder metadata = new StringBuilder();

        // Extract package
        int packageStart = content.indexOf("package ");
        if (packageStart >= 0) {
            int packageEnd = content.indexOf(";", packageStart);
            if (packageEnd > packageStart) {
                String packageName = content.substring(packageStart + 8, packageEnd).trim();
                metadata.append("Package: ").append(packageName).append("\n");
            }
        }

        // Extract class/interface name
        String[] classKeywords = {"class ", "interface ", "enum ", "record "};
        for (String keyword : classKeywords) {
            int classStart = content.indexOf(keyword);
            if (classStart >= 0) {
                int classEnd = content.indexOf(" ", classStart + keyword.length());
                int braceEnd = content.indexOf("{", classStart);
                int extendsEnd = content.indexOf(" extends ", classStart);
                int implementsEnd = content.indexOf(" implements ", classStart);

                int end = Math.min(
                    braceEnd > 0 ? braceEnd : Integer.MAX_VALUE,
                    Math.min(
                        extendsEnd > 0 ? extendsEnd : Integer.MAX_VALUE,
                        Math.min(
                            implementsEnd > 0 ? implementsEnd : Integer.MAX_VALUE,
                            classEnd > 0 ? classEnd : Integer.MAX_VALUE
                        )
                    )
                );

                if (end < Integer.MAX_VALUE && end > classStart + keyword.length()) {
                    String className = content.substring(classStart + keyword.length(), end).trim();
                    metadata.append("Type: ").append(keyword.trim()).append(" ").append(className).append("\n");
                }
                break;
            }
        }

        // Count methods (simple heuristic)
        int methodCount = 0;
        int idx = 0;
        while ((idx = content.indexOf("public ", idx)) != -1) {
            if (content.indexOf("(", idx) != -1 && content.indexOf("(", idx) < content.indexOf(";", idx)) {
                methodCount++;
            }
            idx++;
        }
        if (methodCount > 0) {
            metadata.append("Approximate public methods: ").append(methodCount).append("\n");
        }

        return metadata.toString();
    }

    private boolean isCodeFile(String fileName) {
        return CODE_EXTENSIONS.stream().anyMatch(fileName::endsWith);
    }

    private boolean isSupported(String fileName) {
        String lower = fileName.toLowerCase();
        return CODE_EXTENSIONS.stream().anyMatch(lower::endsWith)
            || lower.endsWith(".pdf")
            || lower.endsWith(".docx")
            || lower.endsWith(".doc");
    }

    private boolean shouldIgnore(String name) {
        return IGNORE_PATTERNS.stream().anyMatch(pattern ->
            name.equals(pattern) || name.endsWith(pattern)
        );
    }

    private String getFileType(String fileName) {
        if (fileName.endsWith(".java")) return "java";
        if (fileName.endsWith(".xml")) return "xml";
        if (fileName.endsWith(".properties")) return "properties";
        if (fileName.endsWith(".yml") || fileName.endsWith(".yaml")) return "yaml";
        if (fileName.endsWith(".json")) return "json";
        if (fileName.endsWith(".md")) return "markdown";
        if (fileName.endsWith(".gradle") || fileName.endsWith(".kts")) return "gradle";
        if (fileName.endsWith(".sql")) return "sql";
        return "text";
    }
}
