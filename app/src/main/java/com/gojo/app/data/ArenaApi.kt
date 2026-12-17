package com.gojo.app.data

import com.gojo.app.domain.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

enum class ErrorKind { INVALID_KEY, BALANCE, RATE_LIMIT, MODEL, SERVER, NETWORK, INTERRUPTED, OTHER }

/** [message] is written for the end user and never contains the API key. */
class ArenaApiException(val kind: ErrorKind, override val message: String) : Exception(message)

/**
 * Client for the Arena AI Gateway (OpenAI-compatible):
 *   GET  {base}/models
 *   POST {base}/chat/completions   (stream = true -> Server-Sent Events)
 * Auth: "Authorization: Bearer <key>". No request/response logging is done here on purpose.
 */
class ArenaApi(private val baseUrl: String = BASE_URL) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS) // max silence between streamed chunks
        .build()

    private fun requestBuilder(key: String, path: String): Request.Builder = try {
        Request.Builder().url(baseUrl + path).header("Authorization", "Bearer $key")
    } catch (e: IllegalArgumentException) {
        throw ArenaApiException(
            ErrorKind.INVALID_KEY,
            "The API key contains invalid characters. Re-enter it without spaces or line breaks.",
        )
    }

    suspend fun listModels(key: String): List<String> = withContext(Dispatchers.IO) {
        val request = requestBuilder(key, "/models").get().build()
        try {
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw httpError(resp.code, body)
                parseModels(body)
            }
        } catch (e: IOException) {
            throw networkError(e)
        }
    }

    private fun parseModels(body: String): List<String> = try {
        val trimmed = body.trim()
        val arr: JSONArray = if (trimmed.startsWith("[")) JSONArray(trimmed)
        else JSONObject(trimmed).optJSONArray("data") ?: JSONArray()
        (0 until arr.length())
            .mapNotNull { arr.optJSONObject(it)?.optString("id")?.takeIf { id -> id.isNotBlank() } }
            .distinct()
            .sorted()
    } catch (e: JSONException) {
        throw ArenaApiException(ErrorKind.OTHER, "Arena returned a model list in an unexpected format.")
    }

    /** Emits text deltas as they arrive. Throws [ArenaApiException] on failure. */
    fun streamChat(key: String, model: String, history: List<Pair<Role, String>>): Flow<String> = flow {
        val messages = JSONArray()
        history.forEach { (role, text) ->
            messages.put(
                JSONObject()
                    .put("role", if (role == Role.USER) "user" else "assistant")
                    .put("content", text)
            )
        }
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", true)
            .toString()
        val request = requestBuilder(key, "/chat/completions")
            .header("Accept", "text/event-stream")
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        val call = client.newCall(request)
        // Cancelling the collecting coroutine (Stop button) aborts the HTTP call.
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                throw networkError(e)
            }
            response.use { resp ->
                if (!resp.isSuccessful) throw httpError(resp.code, resp.body?.string().orEmpty())
                val source = resp.body?.source()
                    ?: throw ArenaApiException(ErrorKind.OTHER, "Arena sent an empty response.")
                var finished = false
                try {
                    while (!finished) {
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val data = line.removePrefix("data:").trim()
                        if (data.isEmpty()) continue
                        if (data == "[DONE]") {
                            finished = true
                            break
                        }
                        val json = try {
                            JSONObject(data)
                        } catch (e: JSONException) {
                            continue
                        }
                        json.optJSONObject("error")?.let { throw streamError(it) }
                        val choice = json.optJSONArray("choices")?.optJSONObject(0) ?: continue
                        val delta = choice.optJSONObject("delta")
                        if (delta != null && !delta.isNull("content")) {
                            val piece = delta.getString("content")
                            if (piece.isNotEmpty()) emit(piece)
                        }
                        if (!choice.isNull("finish_reason") && choice.optString("finish_reason").isNotEmpty()) {
                            finished = true
                        }
                    }
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    throw ArenaApiException(
                        ErrorKind.INTERRUPTED,
                        "The connection dropped while the answer was being written. " +
                            "The text received so far is kept.",
                    )
                }
                if (!finished) {
                    throw ArenaApiException(
                        ErrorKind.INTERRUPTED,
                        "The response ended early. The text received so far is kept.",
                    )
                }
            }
        } finally {
            cancelHandle?.dispose()
        }
    }.flowOn(Dispatchers.IO)

    // ---- error mapping ----

    private fun httpError(code: Int, body: String): ArenaApiException {
        val detail = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return classify(code, detail, body)
    }

    private fun streamError(error: JSONObject): ArenaApiException {
        val detail = error.optString("message").takeIf { it.isNotBlank() }
        return classify(error.optInt("code", 0), detail, error.toString())
    }

    private fun classify(code: Int, detail: String?, raw: String): ArenaApiException {
        val haystack = "${detail.orEmpty()} $raw".lowercase()
        val balance = BALANCE_WORDS.any { it in haystack }
        val (kind, text) = when {
            code == 401 ->
                ErrorKind.INVALID_KEY to "Arena rejected the API key. Open Settings and check or re-enter it."
            code == 402 || balance ->
                ErrorKind.BALANCE to "Your Arena account has insufficient balance or credits for this request. " +
                    "Add funds on platform.arena.ai or choose a different model."
            code == 429 ->
                ErrorKind.RATE_LIMIT to "Too many requests (rate limit reached). Wait a moment and try again."
            code == 403 || code == 404 || (code == 400 && "model" in haystack) ->
                ErrorKind.MODEL to "This model isn't available to your account right now. Pick another model."
            code >= 500 ->
                ErrorKind.SERVER to "Arena had a server problem (HTTP $code). Try again shortly."
            else ->
                ErrorKind.OTHER to "Arena returned an error (HTTP $code)."
        }
        val extra = detail?.take(300)?.let { "\n\nArena says: $it" }.orEmpty()
        return ArenaApiException(kind, text + extra)
    }

    private fun networkError(e: IOException): ArenaApiException {
        val reason = when (e) {
            is UnknownHostException -> "Couldn't find api.arena.ai (DNS failed)."
            is SocketTimeoutException -> "The connection to Arena timed out."
            is ConnectException -> "Couldn't connect to Arena."
            is SSLException -> "A secure connection to Arena couldn't be established."
            else -> "The network request failed."
        }
        return ArenaApiException(
            ErrorKind.NETWORK,
            "$reason Check your internet connection. If you use a VPN, proxy or restricted " +
                "network (work, school, public Wi-Fi), turn it off or switch networks and try again.",
        )
    }

    companion object {
        const val BASE_URL = "https://api.arena.ai/v1"
        private val BALANCE_WORDS = listOf("insufficient", "balance", "credits", "funds", "billing", "payment")
    }
}
