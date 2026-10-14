package atrium.features.adminsettings

/**
 * The settings sections of the services Atrium uses (documents and retrieval, web search, audio, images, code
 * execution, ...). [SECTIONS] merges them with [CORE_SECTIONS] by [SettingsSection.order].
 */
val KNOB_SECTIONS: List<SettingsSection> by lazy {
    listOf(
        SettingsSection("documents", "Documents", DocumentsSection, listOf("rag", "embedding", "chunk", "reindex", "upload"), order = 30),
        SettingsSection("web", "Web search", WebSearchSection, listOf("search", "internet", "provider"), order = 40),
        SettingsSection("audio", "Audio", AudioSection, listOf("tts", "stt", "speech", "voice"), order = 50),
        SettingsSection("images", "Images", ImagesSection, listOf("image generation", "dall-e", "comfyui"), order = 60),
        SettingsSection("code", "Code execution", CodeSection, listOf("jupyter", "pyodide", "interpreter"), order = 70),
    )
}
