package uk.nathanwhite.betasapiens.ai

enum class AiProvider(val key: String, val label: String, val defaultModel: String) {
    OPENROUTER("openrouter", "OpenRouter", "google/gemini-2.5-flash"),
    GEMINI("gemini", "Gemini", "gemini-2.5-flash"),
    OPENAI("openai", "ChatGPT / OpenAI", "gpt-4.1-mini"),
    ANTHROPIC("anthropic", "Claude / Anthropic", "claude-3-5-haiku-latest");

    companion object { fun fromKey(value: String?) = entries.firstOrNull { it.key == value } ?: OPENROUTER }
}

data class AiSettings(
    val enabled: Boolean = false,
    val provider: AiProvider = AiProvider.OPENROUTER,
    val model: String = AiProvider.OPENROUTER.defaultModel,
    val encryptedApiKey: String? = null,
) {
    val hasKey: Boolean get() = !encryptedApiKey.isNullOrBlank()
    fun sanitized() = copy(model = model.trim().take(100).ifBlank { provider.defaultModel })
}

object AiPolicy {
    const val PROMPT_LIMIT = 7000

    /** An old unbound key is never assumed to belong to the currently selected provider. */
    internal fun boundKey(provider: AiProvider, keyProvider: String?, encrypted: String?): String? =
        encrypted?.takeIf { keyProvider == provider.key && it.isNotBlank() }

    fun canRun(settings: AiSettings, decryptedKey: String?): Boolean = settings.enabled && settings.hasKey && !decryptedKey.isNullOrBlank() && settings.model.isNotBlank()
}

/** Last-line check before a prompt leaves the device for the optional AI provider. */
object AiPromptGuard {
    fun isFreeOfCredentials(prompt: String, saved: uk.nathanwhite.betasapiens.data.remote.SavedCredentials?): Boolean {
        if (saved == null) return true
        val identifier = saved.identifier.trim()
        if (identifier.length >= 3 && prompt.contains(identifier, ignoreCase = true)) return false
        val password = String(saved.password)
        return !(password.length >= 4 && prompt.contains(password))
    }
}
