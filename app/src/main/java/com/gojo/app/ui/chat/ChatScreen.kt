package com.gojo.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gojo.app.domain.ChatMessage
import com.gojo.app.domain.Role
import com.gojo.app.ui.settings.SettingsScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ChatRoute(vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }

    if (showSettings) {
        BackHandler { showSettings = false }
        SettingsScreen(
            state = state,
            onSave = vm::saveKey,
            onRemove = vm::removeKey,
            onBack = {
                vm.clearSettingsStatus()
                showSettings = false
            },
        )
    } else {
        ChatScreen(
            state = state,
            onInputChange = vm::onInputChange,
            onSend = vm::send,
            onStop = vm::stop,
            onNewChat = vm::newChat,
            onSelect = vm::select,
            onDelete = vm::delete,
            onSelectModel = vm::selectModel,
            onRefreshModels = vm::loadModels,
            onDismissError = vm::dismissError,
            onOpenSettings = { showSettings = true },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    state: ChatUiState,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onNewChat: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    "Gojo",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                )
                HorizontalDivider()
                LazyColumn(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    items(state.conversations, key = { it.id }) { c ->
                        NavigationDrawerItem(
                            label = { Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            selected = c.id == state.activeId,
                            onClick = {
                                onSelect(c.id)
                                scope.launch { drawerState.close() }
                            },
                            badge = {
                                IconButton(onClick = { onDelete(c.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete chat")
                                }
                            },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
                HorizontalDivider()
                NavigationDrawerItem(
                    label = { Text("API settings") },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        onOpenSettings()
                    },
                    modifier = Modifier.padding(12.dp),
                )
            }
        },
    ) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing, // includes the keyboard
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Chat history")
                        }
                    },
                    title = { ModelPicker(state, onSelectModel, onRefreshModels, onOpenSettings) },
                    actions = {
                        IconButton(onClick = onNewChat) {
                            Icon(Icons.Default.Add, contentDescription = "New chat")
                        }
                    },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                key(state.activeId) {
                    MessageList(
                        messages = state.active.messages,
                        streaming = state.streaming,
                        hasKey = state.hasKey,
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.weight(1f),
                    )
                }
                state.error?.let { ErrorBanner(it, onDismissError, onOpenSettings) }
                InputBar(state.input, state.streaming, onInputChange, onSend, onStop)
            }
        }
    }
}

// ---------------- model picker ----------------

@Composable
private fun ModelPicker(
    state: ChatUiState,
    onSelect: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = when {
        state.selectedModel != null -> state.selectedModel
        !state.hasKey -> "Set API key"
        state.modelsLoading -> "Loading models…"
        else -> "Select model"
    }
    TextButton(onClick = { open = true }) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
    }
    if (open) {
        var query by remember { mutableStateOf("") }
        val filtered = remember(state.models, query) {
            state.models.filter { it.contains(query.trim(), ignoreCase = true) }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text("Model") },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
            dismissButton = {
                if (state.hasKey) TextButton(onClick = onRefresh) { Text("Refresh") }
            },
            text = {
                Column {
                    when {
                        !state.hasKey -> {
                            Text("Add your Arena API key first to load the available models.")
                            TextButton(onClick = {
                                open = false
                                onOpenSettings()
                            }) { Text("Open API settings") }
                        }
                        state.modelsLoading -> Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                            CircularProgressIndicator()
                        }
                        state.modelsError != null -> Text(
                            "Couldn't load models.\n\n${state.modelsError}",
                            color = MaterialTheme.colorScheme.error,
                        )
                        else -> {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                placeholder = { Text("Search ${state.models.size} models") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                items(filtered, key = { it }) { id ->
                                    val selected = id == state.selectedModel
                                    Text(
                                        id,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onSelect(id)
                                                open = false
                                            }
                                            .padding(vertical = 12.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}

// ---------------- messages ----------------

@Composable
private fun MessageList(
    messages: List<ChatMessage>,
    streaming: Boolean,
    hasKey: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (messages.isEmpty()) {
        Column(
            modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                if (hasKey) "How can I help?" else "Welcome to Gojo",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!hasKey) {
                Text(
                    "Add your Arena API key to start chatting.",
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onOpenSettings, modifier = Modifier.padding(top = 16.dp)) {
                    Text("Open API settings")
                }
            }
        }
        return
    }

    val listState = rememberLazyListState()
    // reverseLayout keeps the newest message anchored at the bottom while it grows during streaming.
    LaunchedEffect(messages.size) { listState.scrollToItem(0) }
    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(messages.asReversed(), key = { it.id }) { m ->
            MessageBubble(m, isStreamingThis = streaming && m.id == messages.last().id)
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, isStreamingThis: Boolean) {
    val isUser = message.role == Role.USER
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (isUser) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant,
            modifier = if (isUser) Modifier.widthIn(max = 320.dp) else Modifier.fillMaxWidth(0.97f),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (isUser) {
                    Text(message.text, style = MaterialTheme.typography.bodyLarge)
                } else if (message.text.isEmpty()) {
                    Text(
                        if (isStreamingThis) "Thinking…" else "",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    SelectionContainer { MarkdownText(message.text) }
                    if (!isStreamingThis) {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(message.text))
                                copied = true
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Text(if (copied) "Copied" else "Copy", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(error: UiError, onDismiss: () -> Unit, onOpenSettings: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(error.message, style = MaterialTheme.typography.bodyMedium)
            Row {
                if (error.offerSettings) {
                    TextButton(onClick = {
                        onDismiss()
                        onOpenSettings()
                    }) { Text("Open settings") }
                }
                TextButton(onClick = onDismiss) { Text("Dismiss") }
            }
        }
    }
}

@Composable
private fun InputBar(
    value: String,
    streaming: Boolean,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text("Message Gojo") },
            maxLines = 6,
            shape = RoundedCornerShape(24.dp),
        )
        if (streaming) {
            IconButton(onClick = onStop, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) {
                // Stop square (the core icon set has no stop icon).
                Box(
                    Modifier
                        .size(16.dp)
                        .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(3.dp))
                )
            }
        } else {
            IconButton(
                onClick = onSend,
                enabled = value.isNotBlank(),
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
            }
        }
    }
}
