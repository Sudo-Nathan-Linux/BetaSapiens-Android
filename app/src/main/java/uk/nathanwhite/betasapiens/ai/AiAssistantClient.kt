package uk.nathanwhite.betasapiens.ai

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

class AiAssistantClient {
    fun complete(provider: AiProvider, model: String, apiKey: String, prompt: String): String {
        require(apiKey.isNotBlank()) { "Clé API manquante" }
        val endpoint = when (provider) {
            AiProvider.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
            AiProvider.OPENAI -> "https://api.openai.com/v1/chat/completions"
            AiProvider.ANTHROPIC -> "https://api.anthropic.com/v1/messages"
            AiProvider.GEMINI -> "https://generativelanguage.googleapis.com/v1beta/models/${safeModel(model)}:generateContent"
        }
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        return try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 45_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            when (provider) {
                AiProvider.OPENROUTER, AiProvider.OPENAI -> connection.setRequestProperty("Authorization", "Bearer $apiKey")
                AiProvider.ANTHROPIC -> { connection.setRequestProperty("x-api-key", apiKey); connection.setRequestProperty("anthropic-version", "2023-06-01") }
                AiProvider.GEMINI -> connection.setRequestProperty("x-goog-api-key", apiKey)
            }
            val body = requestBody(provider, model, prompt.take(AiPolicy.PROMPT_LIMIT)).toString()
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("Le fournisseur IA a refusé la requête (HTTP $status). Vérifie la clé et le modèle.")
            parse(provider, JSONObject(raw)).trim().ifBlank { throw IllegalStateException("Réponse IA vide") }.take(6000)
        } finally {
            connection.disconnect()
        }
    }

    private fun requestBody(provider: AiProvider, model: String, prompt: String): JSONObject = when (provider) {
        AiProvider.GEMINI -> JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
        AiProvider.ANTHROPIC -> JSONObject().put("model", model).put("max_tokens", 900).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        else -> JSONObject().put("model", model).put("temperature", 0.2).put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
    }

    private fun parse(provider: AiProvider, json: JSONObject): String = when (provider) {
        AiProvider.GEMINI -> json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        AiProvider.ANTHROPIC -> json.getJSONArray("content").getJSONObject(0).getString("text")
        else -> json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }

    private fun safeModel(model: String): String {
        require(model.matches(Regex("[A-Za-z0-9._-]{1,100}"))) { "Nom de modèle Gemini invalide" }
        return model
    }
}
