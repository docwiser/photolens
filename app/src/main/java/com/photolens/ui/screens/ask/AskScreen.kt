package com.photolens.ui.screens.ask

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.google.accompanist.permissions.shouldShowRationale
import com.photolens.ui.components.MarkdownBody
import com.photolens.ui.components.parseMarkdown
import com.photolens.ui.Screen
import com.photolens.ui.screens.home.MAX_CHAT_PHOTOS
import com.photolens.ui.screens.home.NewPhotoBottomSheet
import com.photolens.util.shareText
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun AskScreen(
    onBack: () -> Unit,
    onNavigate: (String) -> Unit = {},
    viewModel: AskViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scrollState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }

    val permissionState = rememberPermissionState(Manifest.permission.RECORD_AUDIO)
    var showPermissionSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState()

    var showNewPhotoSheet by remember { mutableStateOf(false) }
    var cameraFilePath by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { viewModel.destroyVoiceParser() }
    }

    LaunchedEffect(uiState.voiceError) {
        uiState.voiceError?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? -> uri?.let(viewModel::addPickedPhoto) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = cameraFilePath?.let(::File)
        cameraFilePath = null
        if (file != null) { if (success) viewModel.addCapturedPhoto(file) else file.delete() }
    }

    val lastMessageContent = uiState.messages.lastOrNull()?.content
    val messagesSize = uiState.messages.size
    LaunchedEffect(messagesSize, lastMessageContent) {
        if (uiState.messages.isNotEmpty()) {
            scrollState.animateScrollToItem(uiState.messages.size - 1)
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf {
            val lastVisibleIndex = scrollState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisibleIndex < uiState.messages.size - 1
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ask AI") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Copy all messages") },
                            onClick = {
                                showMenu = false
                                val allText = viewModel.exportChat()
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Chat", allText))
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) }
                        )
                        DropdownMenuItem(
                            text = { Text("Clear messages") },
                            onClick = { showMenu = false; viewModel.clearMessages() },
                            leadingIcon = { Icon(Icons.Default.DeleteSweep, contentDescription = null) }
                        )
                        DropdownMenuItem(
                            text = { Text("Export chat") },
                            onClick = { showMenu = false; shareText(context, viewModel.exportChat()) },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Help and Support") },
                            onClick = { showMenu = false; onNavigate(Screen.HelpSupport.route) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Help, contentDescription = null) }
                        )
                    }
                }
            )
        },
        bottomBar = {
            ChatInput(
                value = uiState.currentInput,
                isSending = uiState.isSending,
                isListening = uiState.isListening,
                enabled = uiState.isSessionReady,
                onValueChange = viewModel::onInputChange,
                onClearInput = viewModel::clearInput,
                onSend = viewModel::sendMessage,
                onStop = viewModel::stopResponse,
                canAddPhoto = uiState.photos.size < MAX_CHAT_PHOTOS,
                onAddPhoto = { showNewPhotoSheet = true },
                onMicClick = {
                    if (permissionState.status.isGranted) {
                        if (uiState.isListening) viewModel.stopListening() else viewModel.startListening()
                    } else if (permissionState.status.shouldShowRationale) {
                        permissionState.launchPermissionRequest()
                    } else {
                        if (!permissionState.status.isGranted) showPermissionSheet = true
                        else permissionState.launchPermissionRequest()
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Photo strip
                if (uiState.photos.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        itemsIndexed(uiState.photos, key = { _, p -> p.id }) { i, photo ->
                            Box(modifier = Modifier.size(80.dp).clip(RoundedCornerShape(8.dp))) {
                                AsyncImage(
                                    model = photo.uri,
                                    contentDescription = "Photo ${i + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = { viewModel.removePhoto(photo) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(24.dp)
                                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), CircleShape)
                                        .padding(4.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Remove photo", modifier = Modifier.size(16.dp))
                                }
                                if (uiState.photos.size > 1) {
                                    Text(
                                        "${i + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                        modifier = Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(topEnd = 6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
                }

                LazyColumn(
                    state = scrollState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (uiState.messages.isEmpty() && uiState.isSessionReady) {
                        item {
                            Text(
                                if (uiState.photos.isEmpty()) "Add a photo, then ask anything about it."
                                else "Ask anything about ${if (uiState.photos.size == 1) "this photo" else "these ${uiState.photos.size} photos"}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(top = 32.dp)
                            )
                        }
                    }
                    itemsIndexed(uiState.messages) { index, message ->
                        ChatBubble(
                            message = message,
                            onCopy = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Chat message", message.content))
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            },
                            onShare = { shareText(context, message.content) },
                            onRegenerate = { viewModel.regenerateMessage(index) }
                        )
                    }
                }
            }

            if (uiState.isSending) {
                LinearProgressIndicator(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }

            if (!uiState.isSessionReady) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                        .clickable(enabled = false) {},
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        val error = uiState.setupError
                        if (error == null) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(16.dp))
                            Text("Loading the AI model…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        } else {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(16.dp))
                            Text(error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(16.dp))
                            if (uiState.needsModel) {
                                Button(onClick = { onNavigate(Screen.ModelConfig.route) }) { Text("Download a model") }
                            } else {
                                Button(onClick = viewModel::retrySetup) { Text("Try again") }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showScrollToBottom,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).padding(bottom = 8.dp)
            ) {
                FloatingActionButton(
                    onClick = { scope.launch { scrollState.animateScrollToItem(uiState.messages.size - 1) } },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Default.ArrowDownward, contentDescription = "Scroll to bottom", modifier = Modifier.size(20.dp))
                }
            }
        }
    }

    if (showNewPhotoSheet) {
        NewPhotoBottomSheet(
            onDismiss = { showNewPhotoSheet = false },
            onTakePhoto = {
                showNewPhotoSheet = false
                val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                val file = File(dir, "chat_${System.currentTimeMillis()}.jpg")
                cameraFilePath = file.absolutePath
                try {
                    cameraLauncher.launch(FileProvider.getUriForFile(context, "${context.packageName}.provider", file))
                } catch (e: android.content.ActivityNotFoundException) {
                    cameraFilePath = null
                    Toast.makeText(context, "No camera app found", Toast.LENGTH_SHORT).show()
                }
            },
            onUploadPhoto = {
                showNewPhotoSheet = false
                photoPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        )
    }

    if (showPermissionSheet) {
        ModalBottomSheet(onDismissRequest = { showPermissionSheet = false }, sheetState = sheetState, dragHandle = null) {
            PermissionRationaleContent(
                onDismiss = { showPermissionSheet = false },
                onRequestPermission = { showPermissionSheet = false; permissionState.launchPermissionRequest() },
                onOpenSettings = {
                    showPermissionSheet = false
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    })
                }
            )
        }
    }
}

@Composable
fun PermissionRationaleContent(
    onDismiss: () -> Unit,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp).padding(bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Microphone permission", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Allow microphone access to type your questions by voice.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth()) { Text("Allow") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("Open Settings") }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Not now") }
    }
}

@Composable
fun ChatBubble(
    message: Message,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onRegenerate: () -> Unit
) {
    val alignment = if (message.isUser) Alignment.End else Alignment.Start
    val containerColor = when {
        message.isUser -> MaterialTheme.colorScheme.primary
        message.isError -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (message.isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    val shape = if (message.isUser) RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
    else RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = alignment
    ) {
        Box(modifier = Modifier.clip(shape).background(containerColor).padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (message.isUser) {
                Text(text = message.content, color = contentColor, style = MaterialTheme.typography.bodyLarge)
            } else {
                if (message.isStreaming && message.content.isEmpty()) {
                    Text("…", color = contentColor, style = MaterialTheme.typography.bodyLarge)
                } else {
                    val elements = remember(message.content) { parseMarkdown(message.content) }
                    MarkdownBody(elements = elements)
                }
            }
        }

        if (!message.isUser && !message.isStreaming) {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onShare, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Share, contentDescription = "Share", modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onRegenerate, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Refresh, contentDescription = "Regenerate", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
fun ChatInput(
    value: String,
    isSending: Boolean,
    isListening: Boolean,
    enabled: Boolean = true,
    canAddPhoto: Boolean = true,
    onValueChange: (String) -> Unit,
    onClearInput: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAddPhoto: () -> Unit,
    onMicClick: () -> Unit
) {
    Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth().shadow(8.dp).alpha(if (enabled) 1f else 0.6f)) {
        Row(
            modifier = Modifier.padding(8.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onAddPhoto, enabled = enabled && canAddPhoto) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Add photo")
            }
            Spacer(Modifier.width(4.dp))
            TextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(if (!enabled) "Loading AI…" else if (isListening) "Listening…" else "Ask something…")
                },
                maxLines = 4,
                enabled = enabled && !isSending,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                shape = RoundedCornerShape(24.dp)
            )
            Spacer(Modifier.width(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isSending) {
                    IconButton(
                        onClick = onStop,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop response")
                    }
                } else if (value.isEmpty() || isListening) {
                    val micColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    IconButton(
                        onClick = onMicClick,
                        enabled = enabled,
                        colors = IconButtonDefaults.iconButtonColors(contentColor = micColor)
                    ) {
                        Icon(
                            if (isListening) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = if (isListening) "Stop listening" else "Voice typing"
                        )
                    }
                } else {
                    IconButton(
                        onClick = onClearInput,
                        enabled = enabled,
                        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
                    ) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear text")
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = onSend,
                        enabled = enabled,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            }
        }
    }
}
