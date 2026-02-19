package com.example.ragcli;

import com.example.ragcli.config.AppConfig;
import com.example.ragcli.service.ChatService;
import com.example.ragcli.service.RagService;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.impl.history.DefaultHistory;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Main entry point for the Java RAG CLI tool.
 * Provides a REPL interface for ingesting documents and querying with RAG.
 */
public class Main {

    private static final String BANNER = """

         ╦┌─┐┬  ┬┌─┐  ╦═╗╔═╗╔═╗  ╔═╗╦  ╦
         ║├─┤└┐┌┘├─┤  ╠╦╝╠═╣║ ╦  ║  ║  ║
        ╚╝┴ ┴ └┘ ┴ ┴  ╩╚═╩ ╩╚═╝  ╚═╝╩═╝╩

        Analyze Java projects with local LLM (Ollama)
        Type /help for available commands

        """;

    private static final String HELP = """
        Available Commands:
        ──────────────────────────────────────────────────────────
        /ingest <path>    Ingest a file or directory
        /project <path>   Ingest a Java project (smart parsing)
        /text             Enter multi-line text to ingest (end with /end)
        /context <query>  Show retrieved context for a query
        /stats            Show ingestion statistics
        /config           Show current configuration
        /clear            Clear conversation memory
        /model <name>     Switch chat model (e.g., /model mistral)
        /test             Test Ollama connection
        /help             Show this help message
        /quit or /exit    Exit the application
        ──────────────────────────────────────────────────────────

        Any other input is treated as a question to the assistant.
        The assistant will use ingested documents as context.
        """;

    private final AppConfig config;
    private final RagService ragService;
    private final ChatService chatService;
    private final LineReader lineReader;
    private boolean running = true;

    public Main() throws Exception {
        this.config = new AppConfig();

        System.out.println("Connecting to Ollama at " + config.getOllamaBaseUrl() + "...");

        this.ragService = new RagService(config);
        this.chatService = new ChatService(config, ragService);

        Terminal terminal = TerminalBuilder.builder()
            .system(true)
            .build();

        this.lineReader = LineReaderBuilder.builder()
            .terminal(terminal)
            .history(new DefaultHistory())
            .build();
    }

    public void run() {
        System.out.println(BANNER);

        // Test connection on startup
        if (!chatService.testConnection()) {
            System.out.println("Warning: Could not connect to Ollama. Make sure it's running.");
            System.out.println("You can still ingest documents, but chat won't work.\n");
        } else {
            System.out.println("Connected to Ollama successfully!\n");
        }

        while (running) {
            try {
                String prompt = ragService.hasData()
                    ? "rag[" + ragService.getTotalSegments() + "]> "
                    : "rag> ";

                String input = lineReader.readLine(prompt);

                if (input == null || input.trim().isEmpty()) {
                    continue;
                }

                input = input.trim();
                processInput(input);

            } catch (org.jline.reader.UserInterruptException e) {
                System.out.println("\nUse /quit to exit");
            } catch (org.jline.reader.EndOfFileException e) {
                running = false;
            } catch (Exception e) {
                System.err.println("Error: " + e.getMessage());
            }
        }

        System.out.println("Goodbye!");
    }

    private void processInput(String input) {
        if (input.startsWith("/")) {
            processCommand(input);
        } else {
            // Regular chat message
            if (!ragService.hasData()) {
                System.out.println("Note: No documents ingested. Responding without project context.\n");
            }

            System.out.println("Thinking...\n");
            try {
                String response = chatService.chat(input);
                System.out.println(response);
                System.out.println();
            } catch (Exception e) {
                System.err.println("Error getting response: " + e.getMessage());
            }
        }
    }

    private void processCommand(String input) {
        String[] parts = input.split("\\s+", 2);
        String command = parts[0].toLowerCase();
        String args = parts.length > 1 ? parts[1] : "";

        switch (command) {
            case "/help" -> System.out.println(HELP);

            case "/quit", "/exit" -> running = false;

            case "/ingest" -> handleIngest(args);

            case "/project" -> handleProject(args);

            case "/text" -> handleTextIngest();

            case "/context" -> handleContext(args);

            case "/stats" -> System.out.println(ragService.getStats());

            case "/config" -> System.out.println(config);

            case "/clear" -> chatService.clearMemory();

            case "/model" -> handleModelSwitch(args);

            case "/test" -> handleTestConnection();

            default -> System.out.println("Unknown command: " + command + ". Type /help for available commands.");
        }
    }

    private void handleIngest(String pathStr) {
        if (pathStr.isEmpty()) {
            System.out.println("Usage: /ingest <file-or-directory-path>");
            return;
        }

        Path path = Path.of(pathStr);
        if (!Files.exists(path)) {
            System.out.println("Path does not exist: " + path);
            return;
        }

        try {
            if (Files.isDirectory(path)) {
                ragService.ingestDirectory(path);
            } else {
                ragService.ingestFile(path);
            }
        } catch (Exception e) {
            System.err.println("Error ingesting: " + e.getMessage());
        }
    }

    private void handleProject(String pathStr) {
        if (pathStr.isEmpty()) {
            System.out.println("Usage: /project <project-directory-path>");
            return;
        }

        Path path = Path.of(pathStr);
        if (!Files.exists(path)) {
            System.out.println("Path does not exist: " + path);
            return;
        }

        if (!Files.isDirectory(path)) {
            System.out.println("Path must be a directory: " + path);
            return;
        }

        try {
            ragService.ingestJavaProject(path);
        } catch (Exception e) {
            System.err.println("Error ingesting project: " + e.getMessage());
        }
    }

    private void handleTextIngest() {
        System.out.println("Enter text to ingest (type /end on a new line to finish):");

        StringBuilder text = new StringBuilder();
        String source = "user-input-" + System.currentTimeMillis();

        try {
            while (true) {
                String line = lineReader.readLine("... ");
                if (line == null || "/end".equalsIgnoreCase(line.trim())) {
                    break;
                }
                text.append(line).append("\n");
            }

            if (text.length() > 0) {
                ragService.ingestText(text.toString(), source);
            } else {
                System.out.println("No text entered.");
            }
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
        }
    }

    private void handleContext(String query) {
        if (query.isEmpty()) {
            System.out.println("Usage: /context <your query>");
            return;
        }

        String context = chatService.showContext(query);
        System.out.println(context);
    }

    private void handleModelSwitch(String modelName) {
        if (modelName.isEmpty()) {
            System.out.println("Current model: " + config.getChatModel());
            System.out.println("Usage: /model <model-name>");
            System.out.println("Examples: llama3, mistral, codellama, mixtral");
            return;
        }

        System.out.println("Switching to model: " + modelName);
        System.out.println("Note: Model switch requires restart. Updating config for next session.");
        config.setChatModel(modelName);
    }

    private void handleTestConnection() {
        System.out.println("Testing connection to Ollama...");
        if (chatService.testConnection()) {
            System.out.println("Connection successful!");
        } else {
            System.out.println("Connection failed. Make sure Ollama is running at " + config.getOllamaBaseUrl());
        }
    }

    public static void main(String[] args) {
        try {
            // Handle command line arguments for quick operations
            if (args.length > 0) {
                handleCommandLineArgs(args);
                return;
            }

            // Start REPL
            Main app = new Main();
            app.run();

        } catch (Exception e) {
            System.err.println("Failed to start: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void handleCommandLineArgs(String[] args) throws Exception {
        if (args[0].equals("--help") || args[0].equals("-h")) {
            System.out.println("""
                Java RAG CLI - Analyze Java projects with local LLM

                Usage:
                  java -jar java-rag-cli.jar              Start interactive REPL
                  java -jar java-rag-cli.jar --help       Show this help

                Environment Variables:
                  OLLAMA_BASE_URL       Ollama server URL (default: http://localhost:11434)
                  OLLAMA_CHAT_MODEL     Chat model to use (default: llama3)
                  OLLAMA_EMBEDDING_MODEL Embedding model (default: nomic-embed-text)

                Configuration File:
                  Create 'rag-cli.properties' in current directory to customize settings.

                Example properties file:
                  ollama.base-url=http://localhost:11434
                  ollama.chat-model=llama3
                  ollama.embedding-model=nomic-embed-text
                  rag.chunk-size=500
                  rag.chunk-overlap=50
                  rag.max-results=5
                  rag.min-similarity=0.5
                  chat.memory-size=10
                """);
            return;
        }

        System.out.println("Unknown argument: " + args[0]);
        System.out.println("Use --help for usage information.");
    }
}
