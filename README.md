# Java RAG CLI

A command-line tool for analyzing Java projects using Retrieval-Augmented Generation (RAG) with local LLMs via [Ollama](https://ollama.com). Ingest source code, documentation, and configuration files, then ask natural language questions about your project.

Built with [LangChain4j](https://docs.langchain4j.dev/) and Java 17.

```
     ╦┌─┐┬  ┬┌─┐  ╦═╗╔═╗╔═╗  ╔═╗╦  ╦
     ║├─┤└┐┌┘├─┤  ╠╦╝╠═╣║ ╦  ║  ║  ║
    ╚╝┴ ┴ └┘ ┴ ┴  ╩╚═╩ ╩╚═╝  ╚═╝╩═╝╩
```

## Features

- **Smart Java project ingestion** -- automatically parses build files, source code, tests, and documentation in the right order
- **Multi-format support** -- Java, XML, Gradle, Kotlin, Scala, Markdown, PDF, DOCX, and more
- **Semantic search** -- vector embeddings with configurable chunk size, overlap, and similarity threshold
- **Conversational memory** -- follow-up questions retain context from previous exchanges
- **Interactive REPL** -- tab completion and command history via JLine
- **Fully local** -- all processing happens on your machine through Ollama; no data leaves your environment

## Prerequisites

- **Java 17+**
- **Maven 3.8+**
- **Ollama** running locally (or on a reachable host)

Pull the required models before first use:

```bash
ollama pull llama3            # chat model
ollama pull nomic-embed-text  # embedding model
```

## Build

```bash
mvn clean package
```

This produces an executable uber-JAR at `target/java-rag-cli-1.0-SNAPSHOT.jar`.

## Usage

### Start the REPL

```bash
java -jar target/java-rag-cli-1.0-SNAPSHOT.jar
```

Or via Maven:

```bash
mvn exec:java
```

### REPL Commands

| Command | Description |
|---|---|
| `/project <path>` | Ingest a Java project with smart parsing (build files, src, tests, docs) |
| `/ingest <path>` | Ingest a single file or directory recursively |
| `/text` | Enter multi-line text to ingest (end with `/end`) |
| `/context <query>` | Show retrieved context chunks with similarity scores (debug) |
| `/stats` | Display ingestion statistics |
| `/config` | Show current configuration |
| `/model <name>` | Switch the chat model (e.g., `/model mistral`) |
| `/clear` | Clear conversation memory |
| `/test` | Test Ollama connection |
| `/help` | Show help |
| `/quit` or `/exit` | Exit |

Any other input is treated as a question -- the assistant answers using ingested documents as context.

### Example Session

```
rag> /project /path/to/my-spring-app
Ingesting Java project: /path/to/my-spring-app
  Ingested build file: pom.xml
  Ingested: README.md
  Ingesting source directory: src/main ...
  Ingesting source directory: src/test ...
Project ingestion complete.

rag[42]> How is authentication handled in this project?
Thinking...

The project uses Spring Security with JWT tokens. The JwtAuthFilter class
in src/main/java/com/example/security/JwtAuthFilter.java intercepts each
request, extracts the Bearer token from the Authorization header, and
validates it using the JwtService...

rag[42]> What tests cover that flow?
Thinking...

There are two relevant test classes...
```

## Configuration

Settings are resolved in this order (later overrides earlier):

1. Built-in defaults
2. `rag-cli.properties` file in the working directory
3. Environment variables

### Properties File

Copy the example and edit as needed:

```bash
cp rag-cli.properties.example rag-cli.properties
```

```properties
# Ollama connection
ollama.base-url=http://localhost:11434
ollama.chat-model=llama3
ollama.embedding-model=nomic-embed-text

# RAG tuning
rag.chunk-size=500
rag.chunk-overlap=50
rag.max-results=5
rag.min-similarity=0.5

# Chat
chat.memory-size=10
```

### Environment Variables

| Variable | Default | Description |
|---|---|---|
| `OLLAMA_BASE_URL` | `http://localhost:11434` | Ollama server URL |
| `OLLAMA_CHAT_MODEL` | `llama3` | Model used for chat responses |
| `OLLAMA_EMBEDDING_MODEL` | `nomic-embed-text` | Model used for embeddings |

## Supported File Types

| Category | Extensions |
|---|---|
| Code | `.java`, `.kt`, `.kts`, `.scala`, `.js`, `.ts`, `.html`, `.css`, `.sql`, `.sh`, `.bat` |
| Config | `.xml`, `.properties`, `.yml`, `.yaml`, `.json`, `.gradle` |
| Docs | `.md`, `.txt`, `.pdf`, `.docx`, `.doc` |

## Architecture

```
┌──────────────────────────────────────┐
│         Main (REPL / JLine)          │
├──────────────┬───────────────────────┤
│ ChatService  │     RagService        │
│ (LLM chat)   │ (embed + retrieve)   │
├──────────────┴───────────────────────┤
│        DocumentIngester              │
│   (parsing, metadata enrichment)     │
├──────────────────────────────────────┤
│    LangChain4j + Ollama backends     │
└──────────────────────────────────────┘
```

- **Main** -- REPL interface, command routing
- **ChatService** -- sends queries to Ollama augmented with retrieved context; manages conversation memory
- **RagService** -- splits documents into chunks, generates embeddings, stores them in an in-memory vector store, and retrieves relevant segments by similarity
- **DocumentIngester** -- detects file types, enriches code files with metadata (package, class name, method count), and handles smart project traversal
- **AppConfig** -- layered configuration (defaults / file / env)

## Limitations

- **In-memory vector store** -- ingested data is not persisted between sessions.
- **Requires Ollama** -- a running Ollama instance is needed for both chat and embeddings.

## License

This project does not currently specify a license.
