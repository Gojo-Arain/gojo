package com.gojo.app.ui.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gojo.app.data.ArenaApi
import com.gojo.app.data.ArenaApiException
import com.gojo.app.data.ChatRepository
import com.gojo.app.data.ErrorKind
import com.gojo.app.data.SecureKeyStore
import com.gojo.app.domain.ChatMessage
import com.gojo.app.domain.Conversation
import com.gojo.app.domain.Role
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiError(val message: String, val offerSettings: Boolean = false)

data class SettingsStatus(val message: String, val isError: Boolean)

data class ChatUiState(
    val conversations: List<Conversation>,
    val activeId: String,
    val input: String = "",
    val hasKey: Boolean = false,
    val models: List<String> = emptyList(),
    val modelsLoading: Boolean = false,
    val modelsError: String? = null,
    val selectedModel: String? = null,
    val streaming: Boolean = false,
    val error: UiError? = null,
    val settingsBusy: Boolean = false,
    val settingsStatus: SettingsStatus? = null,
) {
    val active: Conversation get() = conversations.first { it.id == activeId }
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val keyStore = SecureKeyStore(app)
    private val repo = ChatRepository(app)
    private val api = ArenaApi()
    private var streamJob: Job? = null

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    init {
        if (_state.value.hasKey) loadModels()
    }

    private fun initialState(): ChatUiState {
        val convs = repo.load().ifEmpty { listOf(Conversation()) }
        return ChatUiState(
            conversations = convs,
            activeId = convs.first().id,
            hasKey = keyStore.load() != null,
            selectedModel = repo.selectedModel,
        )
    }

    // ---------- input / chats ----------

    fun onInputChange(text: String) = _state.update { it.copy(input = text) }

    fun dismissError() = _state.update { it.copy(error = null) }

    fun newChat() {
        streamJob?.cancel()
        _state.update { s ->
            val empty = s.conversations.firstOrNull { it.messages.isEmpty() }
            if (empty != null) {
                s.copy(activeId = empty.id, input = "", error = null)
            } else {
                val c = Conversation()
                s.copy(conversations = listOf(c) + s.conversations, activeId = c.id, input = "", error = null)
            }
        }
    }

    fun select(id: String) {
        streamJob?.cancel()
        _state.update { it.copy(activeId = id, input = "", error = null) }
    }

    fun delete(id: String) {
        if (id == _state.value.activeId) streamJob?.cancel()
        _state.update { s ->
            val remaining = s.conversations.filterNot { it.id == id }
            if (remaining.isEmpty()) {
                val c = Conversation()
                s.copy(conversations = listOf(c), activeId = c.id)
            } else {
                s.copy(
                    conversations = remaining,
                    activeId = if (s.activeId == id) remaining.first().id else s.activeId,
                )
            }
        }
        persist()
    }

    // ---------- sending / streaming ----------

    fun send() {
        val s = _state.value
        val text = s.input.trim()
        if (text.isEmpty() || s.streaming) return
        val key = keyStore.load()
        if (key == null) {
            _state.update { it.copy(error = UiError("Add your Arena API key in Settings first.", true)) }
            return
        }
        val model = s.selectedModel
        if (model == null) {
            _state.update {
                it.copy(error = UiError("No model selected. Tap the model name at the top to choose one."))
            }
            return
        }

        // Conversation context: every earlier non-empty message plus the new one.
        val history = s.active.messages.filter { it.text.isNotBlank() }.map { it.role to it.text } +
            (Role.USER to text)
        val convId = s.activeId
        val aiMsg = ChatMessage(role = Role.ASSISTANT, text = "")

        _state.update { st ->
            val c = st.active
            val updated = c.copy(
                title = if (c.messages.isEmpty()) text.replace('\n', ' ').take(40) else c.title,
                messages = c.messages + ChatMessage(role = Role.USER, text = text) + aiMsg,
            )
            st.copy(
                conversations = listOf(updated) + st.conversations.filter { it.id != updated.id },
                input = "",
                streaming = true,
                error = null,
            )
        }

        streamJob = viewModelScope.launch {
            val sb = StringBuilder()
            try {
                api.streamChat(key, model, history).collect { delta ->
                    sb.append(delta)
                    setAssistantText(convId, aiMsg.id, sb.toString())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArenaApiException) {
                _state.update { it.copy(error = UiError(e.message, e.kind == ErrorKind.INVALID_KEY)) }
            } catch (e: Exception) {
                _state.update { it.copy(error = UiError("Something went wrong. Please try again.")) }
            } finally {
                _state.update { st ->
                    st.copy(
                        streaming = false,
                        conversations = st.conversations.map { c ->
                            if (c.id == convId) {
                                c.copy(messages = c.messages.filterNot { it.id == aiMsg.id && it.text.isEmpty() })
                            } else c
                        },
                    )
                }
                persist()
            }
        }
    }

    fun stop() {
        streamJob?.cancel()
    }

    private fun setAssistantText(convId: String, msgId: String, text: String) = _state.update { st ->
        st.copy(
            conversations = st.conversations.map { c ->
                if (c.id == convId) {
                    c.copy(messages = c.messages.map { if (it.id == msgId) it.copy(text = text) else it })
                } else c
            }
        )
    }

    private fun persist() {
        val snapshot = _state.value.conversations.filter { it.messages.isNotEmpty() }
        viewModelScope.launch(Dispatchers.IO) { repo.save(snapshot) }
    }

    // ---------- models ----------

    fun loadModels() {
        val key = keyStore.load() ?: return
        _state.update { it.copy(modelsLoading = true, modelsError = null) }
        viewModelScope.launch {
            try {
                applyModels(api.listModels(key))
            } catch (e: ArenaApiException) {
                _state.update { it.copy(modelsLoading = false, modelsError = e.message) }
            }
        }
    }

    private fun applyModels(ids: List<String>) {
        if (ids.isEmpty()) {
            _state.update {
                it.copy(
                    hasKey = true, modelsLoading = false, models = emptyList(),
                    modelsError = "Arena returned an empty model list for this key.",
                )
            }
            return
        }
        _state.update { s ->
            // Keep the previous choice if still offered; otherwise prefer Arena's router, then the first.
            val sel = s.selectedModel?.takeIf { it in ids }
                ?: ids.firstOrNull { it == "arena-auto" }
                ?: ids.first()
            s.copy(hasKey = true, models = ids, modelsLoading = false, modelsError = null, selectedModel = sel)
        }
        repo.selectedModel = _state.value.selectedModel
    }

    fun selectModel(id: String) {
        _state.update { it.copy(selectedModel = id) }
        repo.selectedModel = id
    }

    // ---------- API key settings ----------

    fun saveKey(raw: String) {
        val key = raw.trim().removePrefix("Bearer ").trim()
        if (key.isEmpty() || _state.value.settingsBusy) return
        _state.update { it.copy(settingsBusy = true, settingsStatus = null) }
        viewModelScope.launch {
            try {
                val ids = api.listModels(key)
                keyStore.save(key)
                applyModels(ids)
                _state.update {
                    it.copy(settingsStatus = SettingsStatus("Connected. ${ids.size} models available. Key saved securely.", false))
                }
            } catch (e: ArenaApiException) {
                if (e.kind == ErrorKind.INVALID_KEY) {
                    _state.update { it.copy(settingsStatus = SettingsStatus("Key not saved. ${e.message}", true)) }
                } else {
                    // Couldn't verify (offline, rate limit, ...). Keep the key so the user needn't retype it.
                    keyStore.save(key)
                    _state.update {
                        it.copy(
                            hasKey = true,
                            settingsStatus = SettingsStatus("Key saved, but the connection test failed.\n\n${e.message}", true),
                        )
                    }
                }
            } finally {
                _state.update { it.copy(settingsBusy = false) }
            }
        }
    }

    fun removeKey() {
        keyStore.clear()
        _state.update {
            it.copy(
                hasKey = false, models = emptyList(), modelsError = null,
                settingsStatus = SettingsStatus("API key removed from this device.", false),
            )
        }
    }

    fun clearSettingsStatus() = _state.update { it.copy(settingsStatus = null) }
}
