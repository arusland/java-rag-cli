# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Common Commands

| Command | What it does |
|---|---|
| `mvn clean package` | Builds the project and creates an executable uber‑JAR at `target/java-rag-cli-1.0-SNAPSHOT.jar`.
| `java -jar target/java-rag-cli-1.0-SNAPSHOT.jar` | Starts the REPL locally.
| `mvn exec:java` | Alternative way to run the REPL via Maven.
| `mvn test` | Runs all JUnit tests.
| `mvn -Dtest=ClassName test` | Runs a single test class.
| `mvn -Dtest=ClassName#methodName test` | Runs a single test method (requires Surefire 3.0+).
| `mvn -Dtest=ClassName#methodName -DfailIfNoTests=false test` | Runs a single method even if no tests are found.

## REPL Commands (used inside the running CLI)

| Command | Description |
|---|---|
| `/project <path>` | Ingests a Java project.
| `/ingest <path>` | Ingests a single file or directory.
| `/text` | Enters multi‑line text for ingestion; end with `/end`.
| `/context <query>` | Shows retrieved context chunks.
| `/stats` | Displays ingestion statistics.
| `/config` | Shows current configuration.
| `/model <name>` | Switches the chat model.
| `/clear` | Clears conversation memory.
| `/test` | Checks Ollama connection.
| `/help` | Shows this help.
| `/quit` | Exits the REPL.

## High‑Level Architecture

```
┌─────────────────────┐
│     Main (REPL)      │  <– JLine based console
├─────────────────────┤
│   ChatService        │  <– Sends user queries to Ollama augmented with retrieved context.
│   RagService         │  <– Vector store, chunking, embeddings.
├─────────────────────┤
│   DocumentIngester   │  <– Parses files, extracts metadata, and populates the vector store.
├─────────────────────┤
│   AppConfig          │  <– Layered configuration (defaults → rag‑cli.properties → env vars).
└─────────────────────┘
```

- **Main** starts the REPL and routes commands.
- **ChatService** handles the conversation memory and delegates to **RagService**.
- **RagService** splits documents, generates embeddings via Ollama, and retrieves relevant chunks.
- **DocumentIngester** walks the file system, identifies file types, and enriches code files with package, class, and method metadata.
- **AppConfig** resolves configuration from defaults, the optional `rag-cli.properties` file, and environment variables.

## Configuration

- Default settings are defined in the code.
- Override them by creating `rag-cli.properties` in the working directory or by setting the following environment variables:
  - `OLLAMA_BASE_URL` – e.g. `http://localhost:11434`
  - `OLLAMA_CHAT_MODEL` – e.g. `llama3`
  - `OLLAMA_EMBEDDING_MODEL` – e.g. `nomic-embed-text`
  - `RAG_DB_PATH` – path to the SQLite database file (default: `rag-embeddings.db`).
  - `rag.chunk-size`, `rag.chunk-overlap`, `rag.max-results`, `rag.min-similarity` – tuning the RAG vector store.
  - `rag.db-path` – same as `RAG_DB_PATH` but via properties file.
  - `chat.memory-size` – number of turns remembered.

## Notes for Future Instances

- The vector store uses **SQLite** (`rag-embeddings.db` in the working directory); embeddings persist across restarts.
- Cosine similarity search is performed in-process (all vectors are loaded into memory at query time).
- `/clear` now fully wipes the SQLite store (no restart required).
- The REPL uses `jline` for tab completion and history.
- The executable JAR contains all dependencies via the Shade plugin.
- Maven version 3.8+ and Java 17+ are required.

---

*For any further details, refer to the repository README and source files.*