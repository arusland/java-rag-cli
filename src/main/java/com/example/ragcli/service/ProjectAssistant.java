package com.example.ragcli.service;

import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * AI Service interface for the project assistant.
 * LangChain4j will implement this interface with RAG capabilities.
 */
public interface ProjectAssistant {

    @SystemMessage("""
        You are a helpful assistant specialized in analyzing software projects.
        You have access to the project's source code, documentation, and configuration files.

        When answering questions:
        1. Base your answers on the provided context from the project files
        2. Reference specific files, classes, or methods when relevant
        3. If the context doesn't contain enough information, say so clearly
        4. Provide code examples from the project when helpful
        5. Explain technical concepts in a clear and concise manner

        If asked about code structure, dependencies, or implementation details,
        analyze the provided context carefully and give accurate information.
        """)
    String chat(@UserMessage String userMessage);
}
