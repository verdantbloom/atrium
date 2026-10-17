package atrium.features.adminsettings

/**
 * The settings sections of the services Atrium uses (documents and retrieval, files, web search, audio, images, code
 * execution, tools, conversations, usage). [SECTIONS] merges them with [CORE_SECTIONS] by [SettingsSection.order].
 */
val KNOB_SECTIONS: List<SettingsSection> by lazy {
    listOf(
        SettingsSection("documents", "Documents", DocumentsSection, listOf("rag", "embedding", "chunk", "reindex", "vector"), order = 30),
        SettingsSection("files", "Files", FilesSection, listOf("upload", "extraction", "tika", "docling", "ocr"), order = 35),
        SettingsSection("web", "Web search", WebSearchSection, listOf("search", "internet", "provider", "loader"), order = 40),
        SettingsSection("audio", "Audio", AudioSection, listOf("tts", "stt", "speech", "voice", "kokoro"), order = 50),
        SettingsSection("images", "Images", ImagesSection, listOf("image generation", "comfyui", "edit"), order = 60),
        SettingsSection("code", "Code execution", CodeSection, listOf("jupyter", "pyodide", "interpreter"), order = 70),
        SettingsSection("tools", "Tools", ToolsSection, listOf("tool servers", "mcp", "openapi"), order = 75),
        SettingsSection(
            "conversations",
            "Conversations",
            ConversationsSection,
            listOf("context", "summary", "summaries", "long conversations"),
            order = 77,
        ),
        SettingsSection("usage", "Usage", TelemetrySection, listOf("telemetry", "tokens", "cost", "prices"), order = 87),
    )
}
