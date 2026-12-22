package com.heihun.pixivplus.core.translate

import com.heihun.pixivplus.core.config.ConfigKeys
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiTranslationPolicyTest {
    @Test fun `normalizes base URLs and appends the standard chat completions path`() {
        assertEquals("https://api.openai.com/v1", OpenAiTranslationPolicy.normalizeBaseUrl(""))
        assertEquals("https://host.example/v1", OpenAiTranslationPolicy.normalizeBaseUrl("https://host.example/v1/"))
        assertEquals("https://host.example/v1", OpenAiTranslationPolicy.normalizeBaseUrl(
            "https://host.example/v1/chat/completions"))
        assertEquals("https://host.example/v1/chat/completions",
            OpenAiTranslationPolicy.endpoint("https://host.example/v1"))
    }

    @Test fun `rejects unsafe or malformed base URLs`() {
        assertEquals("", OpenAiTranslationPolicy.normalizeBaseUrl("http://api.example/v1"))
        assertEquals("", OpenAiTranslationPolicy.normalizeBaseUrl("https://user:pass@host.example/v1"))
        assertEquals("", OpenAiTranslationPolicy.normalizeBaseUrl("https://host.example/v1?key=secret"))
        assertEquals("", OpenAiTranslationPolicy.normalizeBaseUrl("file:///tmp/api"))
        assertFalse(OpenAiTranslationPolicy.canRequest("http://api.example/v1", "gpt", "key"))
        assertEquals("http://127.0.0.1:8080/v1", OpenAiTranslationPolicy.normalizeBaseUrl("http://127.0.0.1:8080/v1"))
    }

    @Test fun `chat completion request is standard and preserves source as user content`() {
        val source = "one\n\ntwo"
        val body = JSONObject(OpenAiTranslationPolicy.requestBody(" model-x ", "zh-CN", source))
        assertEquals("model-x", body.getString("model"))
        assertFalse(body.getBoolean("stream"))
        val messages = body.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertTrue(messages.getJSONObject(0).getString("content").contains("Simplified Chinese"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertEquals(source, messages.getJSONObject(1).getString("content"))
    }

    @Test fun `parses standard string and text-part chat responses`() {
        val stringResponse = JSONObject().put("choices", JSONArray().put(
            JSONObject().put("message", JSONObject().put("content", "translated"))))
        assertEquals("translated", OpenAiTranslationPolicy.parseResponse(stringResponse.toString()))

        val parts = JSONArray()
            .put(JSONObject().put("type", "text").put("text", "hello"))
            .put(JSONObject().put("type", "output_text").put("text", " world"))
        val partResponse = JSONObject().put("choices", JSONArray().put(
            JSONObject().put("message", JSONObject().put("content", parts))))
        assertEquals("hello world", OpenAiTranslationPolicy.parseResponse(partResponse.toString()))
        assertNull(OpenAiTranslationPolicy.parseResponse("not json"))
        assertNull(OpenAiTranslationPolicy.parseResponse("{}"))
        assertEquals("model denied", OpenAiTranslationPolicy.errorMessage(
            JSONObject().put("error", JSONObject().put("message", "model denied")).toString()))
    }

    @Test fun `normalizes provider credentials and keeps API key out of backups`() {
        assertEquals(TranslationProvider.GOOGLE, ConfigKeys.TRANSLATE_PROVIDER.defaultValue)
        assertEquals(TranslationProvider.OPENAI_CHAT, ConfigKeys.TRANSLATE_PROVIDER.decode(" OPENAI_CHAT "))
        assertEquals(TranslationProvider.GOOGLE, ConfigKeys.TRANSLATE_PROVIDER.decode("unknown"))
        assertEquals("secret", ConfigKeys.TRANSLATE_AI_API_KEY.decode(" secret "))
        assertTrue(ConfigKeys.TRANSLATE_AI_API_KEY.name in ConfigKeys.LOCAL_ONLY_NAMES)
        assertFalse(ConfigKeys.TRANSLATE_AI_MODEL.name in ConfigKeys.LOCAL_ONLY_NAMES)
        assertFalse(OpenAiTranslationPolicy.canRequest("https://api.openai.com/v1", "gpt", " "))
        assertTrue(OpenAiTranslationPolicy.canRequest("https://api.openai.com/v1", "gpt", "key"))
    }
}
