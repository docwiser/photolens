package com.photolens.ui.screens.settings

import android.content.Context
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.data.model.*
import com.photolens.ui.Screen
import com.photolens.util.*
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    
    // Version and Device Info
    val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    val version = packageInfo.versionName
    val buildNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) packageInfo.longVersionCode else packageInfo.versionCode
    val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
    val androidVersion = Build.VERSION.RELEASE
    val deviceId = Build.ID
    val currentYear = Calendar.getInstance().get(Calendar.YEAR)

    var showSecureDisableConfirm by remember { mutableStateOf(false) }

    // Load Languages
    val languagesMap = remember {
        try {
            val json = context.assets.open("languages.json").bufferedReader().use { it.readText() }
            val obj = JSONObject(json)
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { map[it] = obj.getString(it) }
            map
        } catch (e: Exception) {
            mapOf("en" to "English")
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(scrollState)
        ) {
            // General Settings
            SettingsSectionHeader("Appearance & Gallery")
            
            SettingsSelectionRow(
                icon = Icons.Default.GridView,
                title = "Gallery layout",
                subtitle = "Choose how your photos are displayed in the main gallery.",
                currentValue = settings.viewMode.name.lowercase().replaceFirstChar { it.uppercase() },
                options = listOf("Grid", "List"),
                onSelect = { viewModel.setViewMode(ViewMode.valueOf(it.uppercase())) }
            )

            if (settings.viewMode == ViewMode.GRID) {
                SettingsSelectionRow(
                    icon = Icons.Default.ViewColumn,
                    title = "Grid density",
                    subtitle = "Adjust how many photos fit on your screen at once.",
                    currentValue = when(settings.gridColumns) {
                        2 -> "2 (Standard)"
                        3 -> "3 (Compact)"
                        4 -> "4 (Dense)"
                        5 -> "5 (Extreme)"
                        else -> settings.gridColumns.toString()
                    },
                    options = listOf("2 (Standard)", "3 (Compact)", "4 (Dense)", "5 (Extreme)"),
                    onSelect = {
                        val cols = it.split(" ")[0].toInt()
                        viewModel.setGridColumns(cols)
                    }
                )
            }

            SettingsToggleRow(
                icon = Icons.Default.Description,
                title = "Image descriptions",
                subtitle = "Show AI-generated descriptions directly over photos in the gallery.",
                checked = settings.showDescriptionInGallery,
                onToggle = viewModel::setShowDescriptionInGallery
            )

            SettingsToggleRow(
                icon = Icons.Default.Refresh,
                title = "Auto-update collections",
                subtitle = "Automatically update AI smart collections whenever you view them.",
                checked = settings.autoRefreshCollections,
                onToggle = viewModel::setAutoRefreshCollections
            )

            SettingsToggleRow(
                icon = Icons.Default.Transform,
                title = "Smart image conversion",
                subtitle = "Automatically convert modern HEIF photos to standard JPEG for easier sharing.",
                checked = settings.convertHeifToJpeg,
                onToggle = viewModel::setConvertHeifToJpeg
            )

            SettingsSelectionRow(
                icon = Icons.Default.Palette,
                title = "App theme",
                subtitle = "Choose between light, dark, or follow your device settings.",
                currentValue = settings.theme.name.lowercase().replace("_", " ").capitalize(),
                options = listOf("System Default", "Light", "Dark", "AMOLED Black"),
                onSelect = { viewModel.setTheme(AppTheme.valueOf(it.replace(" ", "_").uppercase())) }
            )

            SettingsSelectionRow(
                icon = Icons.Default.ColorLens,
                title = "App color",
                subtitle = "Pick a color that suits your style or use your phone's colors.",
                currentValue = settings.accentColor.name.lowercase().capitalize(),
                options = listOf("Blue", "Green", "Purple", "Orange", "Red", "Dynamic System Color"),
                onSelect = { viewModel.setAccentColor(AccentColor.valueOf(it.split(" ")[0].uppercase())) }
            )

            SettingsSelectionRow(
                icon = Icons.Default.Home,
                title = "Opening screen",
                subtitle = "Select which screen appears first when you open the app.",
                currentValue = settings.startupScreen.name.lowercase().capitalize(),
                options = listOf("Gallery", "Collections", "Favorites"),
                onSelect = { viewModel.setStartupScreen(StartupScreen.valueOf(it.uppercase())) }
            )

            SettingsToggleRow(
                icon = Icons.Default.Visibility,
                title = "Prevent sleep",
                subtitle = "Stop your screen from turning off while you're viewing photos.",
                checked = settings.keepScreenAwake,
                onToggle = viewModel::setKeepScreenAwake
            )

            SettingsSelectionRow(
                icon = Icons.Default.Sort,
                title = "Sort order",
                subtitle = "Decide how your photos are organized in the list.",
                currentValue = when(settings.sortOption) {
                    SortOption.DATE_TAKEN_DESC -> "Date taken (newest first)"
                    SortOption.DATE_TAKEN_ASC -> "Date taken (oldest first)"
                    SortOption.DATE_ADDED_DESC -> "Date added (newest first)"
                    SortOption.DATE_ADDED_ASC -> "Date added (oldest first)"
                    SortOption.FILE_NAME_ASC -> "File Name (A-Z)"
                    SortOption.FILE_NAME_DESC -> "File name (Z-A)"
                    SortOption.FILE_SIZE_DESC -> "File size (largest first)"
                    SortOption.FILE_SIZE_ASC -> "File size (smallest first)"
                },
                options = listOf(
                    "Date taken (newest first)",
                    "Date taken (oldest first)",
                    "Date added (newest first)",
                    "Date added (oldest first)",
                    "File Name (A-Z)",
                    "File name (Z-A)",
                    "File size (largest first)",
                    "File size (smallest first)"
                ),
                onSelect = { label ->
                    val option = when(label) {
                        "Date taken (newest first)" -> SortOption.DATE_TAKEN_DESC
                        "Date taken (oldest first)" -> SortOption.DATE_TAKEN_ASC
                        "Date added (newest first)" -> SortOption.DATE_ADDED_DESC
                        "Date added (oldest first)" -> SortOption.DATE_ADDED_ASC
                        "File Name (A-Z)" -> SortOption.FILE_NAME_ASC
                        "File name (Z-A)" -> SortOption.FILE_NAME_DESC
                        "File size (largest first)" -> SortOption.FILE_SIZE_DESC
                        "File size (smallest first)" -> SortOption.FILE_SIZE_ASC
                        else -> SortOption.DATE_TAKEN_DESC
                    }
                    viewModel.setSortOption(option)
                }
            )

            SettingsToggleRow(icon = Icons.Default.Group, title = "Group similar items", subtitle = "Group together photos that look nearly identical.", checked = settings.groupSimilar, onToggle = viewModel::setGroupSimilar)
            SettingsToggleRow(icon = Icons.Default.BurstMode, title = "Stack burst shots", subtitle = "Hide multiple shots from a burst behind a single cover photo.", checked = settings.stackBurst, onToggle = viewModel::setStackBurst)
            SettingsToggleRow(icon = Icons.Default.Screenshot, title = "Show screenshots", subtitle = "Include screenshots from your phone in the gallery.", checked = settings.showScreenshots, onToggle = viewModel::setShowScreenshots)
            SettingsToggleRow(icon = Icons.Default.VisibilityOff, title = "Show hidden media", subtitle = "Reveal photos and videos hidden by other apps.", checked = settings.showHiddenFiles, onToggle = viewModel::setShowHiddenFiles)
            SettingsToggleRow(icon = Icons.Default.RawOn, title = "Show RAW photos", subtitle = "Display professional RAW format images in the gallery.", checked = settings.showRawPhotos, onToggle = viewModel::setShowRawPhotos)
            SettingsToggleRow(icon = Icons.Default.Movie, title = "Show videos", subtitle = "Include video files alongside your photos.", checked = settings.showVideos, onToggle = viewModel::setShowVideos)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            
            // AI Parameters
            SettingsSectionHeader("AI & Intelligence")
            
            SettingsSelectionRow(
                icon = Icons.Default.Memory,
                title = "Processing power",
                subtitle = "Choose between your phone's main processor (CPU) or graphics chip (GPU).",
                currentValue = settings.aiBackend.name,
                options = listOf("CPU", "GPU"),
                onSelect = { viewModel.setBackend(Backend.valueOf(it)) }
            )

            SettingsClickableRow(
                icon = Icons.Default.Psychology,
                title = "AI Model manager",
                subtitle = "Manage the downloaded AI brain. Currently using: ${settings.currentModelId}",
                onClick = { onNavigate("model_config") }
            )

            SettingsSelectionRow(
                icon = Icons.Default.Speed,
                title = "AI thinking mode",
                subtitle = "Fast mode gives instant answers. Reasoning mode thinks deeper for better quality.",
                currentValue = if (settings.responseMode == ResponseMode.FAST) "Fast (Direct)" else "Reasoning (Thinking)",
                options = listOf("Fast (Direct)", "Reasoning (Thinking)"),
                onSelect = {
                    val mode = if (it.startsWith("Fast")) ResponseMode.FAST else ResponseMode.REASONING
                    viewModel.setResponseMode(mode)
                }
            )

            if (settings.responseMode == ResponseMode.REASONING) {
                SettingsEditNumberRow(
                    icon = Icons.Default.Token,
                    title = "Thinking limit",
                    subtitle = "Adjust how much effort the AI puts into thinking (higher is slower).",
                    value = settings.thinkingBudget,
                    onValueChange = viewModel::setThinkingBudget
                )
            }

            SettingsSelectionRow(
                icon = Icons.Default.Language,
                title = "AI language",
                subtitle = "Pick the language you want the AI to use when describing photos.",
                currentValue = languagesMap[settings.responseLanguage] ?: settings.responseLanguage,
                options = languagesMap.values.toList().sorted(),
                onSelect = { label ->
                    val code = languagesMap.filterValues { it == label }.keys.firstOrNull() ?: "en"
                    viewModel.setResponseLanguage(code)
                }
            )

            SettingsSelectionRow(
                icon = Icons.Default.Height,
                title = "Description detail",
                subtitle = "Choose how long and detailed you want the AI descriptions to be.",
                currentValue = settings.responseLength.name.lowercase().capitalize(),
                options = listOf("Brief", "Balanced", "Detailed", "Extremely Detailed"),
                onSelect = { viewModel.setResponseLength(ResponseLength.valueOf(it.replace(" ", "_").uppercase())) }
            )

            SettingsToggleRow(icon = Icons.Default.Stream, title = "Live AI feedback", subtitle = "See the AI's thoughts as it types them in real-time.", checked = settings.enableStreaming, onToggle = viewModel::setEnableStreaming)
            
            SettingsToggleRow(
                icon = Icons.Default.AutoMode,
                title = "Automatic descriptions",
                subtitle = "Automatically describe photos as you browse through the gallery.",
                checked = settings.autoGenerateDescriptions,
                onToggle = viewModel::setAutoGenerateDescriptions
            )

            SettingsSliderRow(icon = Icons.Default.Thermostat, title = "Creativity", subtitle = "Lower values are more factual, higher values are more creative.", value = settings.temperature, range = 0f..2f, onValueChange = viewModel::setTemperature)
            SettingsSliderRow(icon = Icons.Default.Compress, title = "Focus level", subtitle = "Adjust how the AI focuses on probable outcomes.", value = settings.topP, range = 0f..1f, onValueChange = viewModel::setTopP)
            SettingsSliderRow(icon = Icons.Default.Numbers, title = "Diversity", subtitle = "Control the range of words the AI considers using.", value = settings.topK.toFloat(), range = 1f..100f, steps = 98, onValueChange = { viewModel.setTopK(it.toInt()) })

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // Sound and Vibration
            SettingsSectionHeader("Sounds & Alerts")
            
            SettingsToggleRow(
                icon = Icons.Default.Loop,
                title = "Processing sound",
                subtitle = "Play a subtle sound loop while the AI is analyzing a photo.",
                checked = settings.playLoopDuringGeneration,
                onToggle = viewModel::setPlayLoopDuringGeneration
            )
            
            SettingsToggleRow(icon = Icons.Default.NotificationAdd, title = "Analysis complete sound", subtitle = "Play a sound when the AI finishes describing a photo.", checked = settings.playSoundOnGenerated, onToggle = viewModel::setPlaySoundOnGenerated)
            SettingsToggleRow(icon = Icons.Default.Forum, title = "Chat reply sound", subtitle = "Play a sound when the AI sends a message in chat.", checked = settings.playSoundOnReply, onToggle = viewModel::setPlaySoundOnReply)
            SettingsToggleRow(icon = Icons.Default.DeleteSweep, title = "Deletion sound", subtitle = "Play a sound when you delete a photo.", checked = settings.playSoundOnDelete, onToggle = viewModel::setPlaySoundOnDelete)
            
            SettingsToggleRow(icon = Icons.Default.Vibration, title = "Vibration feedback", subtitle = "Feel a subtle vibration when interacting with the app.", checked = settings.enableHapticFeedback, onToggle = viewModel::setEnableHapticFeedback)
            if (settings.enableHapticFeedback) {
                SettingsSliderRow(icon = Icons.Default.Sensors, title = "Vibration strength", subtitle = "Adjust how strong the vibration feedback feels.", value = settings.hapticSensitivity, range = 0f..1f, onValueChange = viewModel::setHapticSensitivity)
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // Secure Sharing
            SettingsSectionHeader("Privacy & Sharing")
            SettingsToggleRow(icon = Icons.Default.LocationOff, title = "Strip location data", subtitle = "Automatically remove where a photo was taken before you share it.", checked = settings.removeLocationOnShare, onToggle = viewModel::setRemoveLocationOnShare)
            SettingsToggleRow(icon = Icons.Default.Info, title = "Strip device info", subtitle = "Remove technical info about your phone and camera before sharing.", checked = settings.removeMetadataOnShare, onToggle = viewModel::setRemoveMetadataOnShare)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // Security
            SettingsSectionHeader("Security & Vault")
            
            SettingsToggleRow(
                icon = Icons.Default.Security,
                title = "Enable Secure Vault",
                subtitle = "Create a private space for your sensitive photos and collections.",
                checked = settings.enableSecureCollections,
                onToggle = { 
                    if (!it) showSecureDisableConfirm = true 
                    else viewModel.setEnableSecureCollections(true)
                }
            )
            
            if (settings.enableSecureCollections) {
                SettingsToggleRow(
                    icon = Icons.Default.List,
                    title = "Show Vault in gallery",
                    subtitle = "If off, you'll need to search for your vault by name to see it.",
                    checked = settings.showSecureCollectionsInList,
                    onToggle = viewModel::setShowSecureCollectionsInList
                )
                
                SettingsSelectionRow(
                    icon = Icons.Default.Lock,
                    title = "Locking method",
                    subtitle = "Choose how to unlock your secure vault.",
                    currentValue = if (settings.encryptionMode == EncryptionMode.BIOMETRIC) "Fingerprint / Face / Phone PIN" else "Custom PhotoLens Password",
                    options = listOf("Fingerprint / Face / Phone PIN", "Custom PhotoLens Password"),
                    onSelect = { 
                        val mode = if (it.startsWith("Fingerprint")) EncryptionMode.BIOMETRIC else EncryptionMode.CUSTOM
                        viewModel.setEncryptionMode(mode)
                    }
                )
                
                if (settings.encryptionMode == EncryptionMode.CUSTOM) {
                    var showPasswordDialog by remember { mutableStateOf(false) }
                    SettingsClickableRow(
                        icon = Icons.Default.Password,
                        title = "Set Vault password",
                        subtitle = if (settings.customPassword.isNullOrEmpty()) "No password set yet" else "Password is set (********)",
                        onClick = { showPasswordDialog = true }
                    )
                    
                    if (showPasswordDialog) {
                        var pass by remember { mutableStateOf("") }
                        AlertDialog(
                            onDismissRequest = { showPasswordDialog = false },
                            title = { Text("Set Vault Password") },
                            text = {
                                OutlinedTextField(
                                    value = pass,
                                    onValueChange = { pass = it },
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    singleLine = true,
                                    label = { Text("Enter Password") }
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { 
                                    viewModel.setCustomPassword(pass)
                                    showPasswordDialog = false 
                                }) { Text("Save") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showPasswordDialog = false }) { Text("Cancel") }
                            }
                        )
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // TTS
            SettingsSectionHeader("Voice & Reading")
            
            val engines by viewModel.availableEngines.collectAsStateWithLifecycle()
            SettingsSelectionRow(
                icon = Icons.Default.RecordVoiceOver,
                title = "Speech engine",
                subtitle = "Select which app on your phone will provide the voice.",
                currentValue = engines.find { it.name == settings.ttsEngine }?.label ?: settings.ttsEngine ?: "System Default",
                options = listOf("System Default") + engines.map { it.label },
                onSelect = { label ->
                    val engineName = if (label == "System Default") null else engines.find { it.label == label }?.name ?: label
                    viewModel.setTtsEngine(engineName)
                }
            )

            val languages by viewModel.availableLanguages.collectAsStateWithLifecycle()
            val currentLangDisplayName = remember(settings.ttsLanguage) {
                try { Locale.forLanguageTag(settings.ttsLanguage).getDisplayName(Locale.getDefault()) } catch (e: Exception) { settings.ttsLanguage }
            }
            SettingsSelectionRow(
                icon = Icons.Default.Translate,
                title = "Voice language",
                subtitle = "Choose the language for the AI's spoken voice.",
                currentValue = currentLangDisplayName,
                options = languages.map { it.getDisplayName(Locale.getDefault()) }.distinct().sorted(),
                onSelect = { displayName ->
                    languages.find { it.getDisplayName(Locale.getDefault()) == displayName }?.let {
                        viewModel.setTtsLanguage(it.toLanguageTag())
                    }
                }
            )

            val voices by viewModel.availableVoices.collectAsStateWithLifecycle()
            SettingsSelectionRow(
                icon = Icons.Default.Face,
                title = "Selected voice",
                subtitle = "Choose a specific voice profile from your speech engine.",
                currentValue = voices.find { it.name == settings.ttsVoice }?.name ?: "Default",
                options = listOf("Default") + voices.map { it.name },
                onSelect = { name ->
                    viewModel.setTtsVoice(if (name == "Default") null else name)
                }
            )
            
            SettingsSliderRow(icon = Icons.Default.Speed, title = "Talking speed", subtitle = "Adjust how fast or slow the AI speaks.", value = settings.ttsRate, range = 0.5f..2.0f, onValueChange = viewModel::setTtsRate)
            SettingsSliderRow(icon = Icons.Default.KeyboardVoice, title = "Voice pitch", subtitle = "Adjust the highness or lowness of the voice.", value = settings.ttsPitch, range = 0.5f..2.0f, onValueChange = viewModel::setTtsPitch)
            
            Button(
                onClick = { viewModel.testTts() },
                modifier = Modifier.padding(16.dp).fillMaxWidth()
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Test Voice Output")
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // Reader
            SettingsSectionHeader("Advanced Reader")
            SettingsSelectionRow(
                icon = Icons.Default.MenuBook,
                title = "Reading mode",
                subtitle = "Choose how the text is read aloud (by sentence or word).",
                currentValue = settings.readMode.name.lowercase().replaceFirstChar { it.uppercase() },
                options = ReadMode.entries.map { it.name.lowercase().replaceFirstChar { it.uppercase() } },
                onSelect = { viewModel.setReadMode(ReadMode.valueOf(it.uppercase())) }
            )

            SettingsToggleRow(
                icon = Icons.Default.AutoMode,
                title = "Auto-start reading",
                subtitle = "Start speaking descriptions as soon as a photo opens.",
                checked = settings.autoplayOnLoad,
                onToggle = viewModel::setAutoplayOnLoad
            )

            SettingsToggleRow(
                icon = Icons.Default.StopCircle,
                title = "Stop in background",
                subtitle = "Automatically silence the voice if you leave the app.",
                checked = settings.stopOnBackground,
                onToggle = viewModel::setStopOnBackground
            )
            if (settings.readMode == ReadMode.CHARACTERS) {
                SettingsSliderRow(
                    icon = Icons.Default.TextFields,
                    title = "Character speed",
                    subtitle = "Control the flow of character-by-character reading.",
                    value = settings.charChunkSize.toFloat(),
                    range = 1f..20f,
                    onValueChange = { viewModel.setCharChunkSize(it.toInt()) }
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // About
            SettingsSectionHeader("Legal & About")
            SettingsClickableRow(icon = Icons.Default.Info, title = "About PhotoLens", onClick = { onNavigate(Screen.About.route) })
            SettingsClickableRow(icon = Icons.Default.Help, title = "Help and feedback", onClick = { onNavigate(Screen.HelpSupport.route) })
            SettingsClickableRow(icon = Icons.Default.PrivacyTip, title = "Privacy Policy", onClick = { onNavigate(Screen.PrivacyPolicy.route) })
            SettingsClickableRow(icon = Icons.Default.Description, title = "Terms and Conditions", onClick = { onNavigate(Screen.Terms.route) })
            SettingsClickableRow(icon = Icons.Default.LibraryBooks, title = "Open-source licenses", onClick = { onNavigate(Screen.OssLicenses.route) })

            Spacer(Modifier.height(16.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Photolens version $version (build $buildNumber)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Device: $deviceName running on android version $androidVersion ($deviceId)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text("Copyright $currentYear Susant Swain and its licenser.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("*Gemma 4, LiteRT-LM, and other Model weights are the property of Google LLC and its licensers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (showSecureDisableConfirm) {
        AlertDialog(
            onDismissRequest = { showSecureDisableConfirm = false },
            title = { Text("Disable Secure Collections?") },
            text = { Text("All secured photos will be moved to the device photos folder. Anyone can view or share them.") },
            confirmButton = {
                TextButton(onClick = { 
                    viewModel.setEnableSecureCollections(false)
                    showSecureDisableConfirm = false
                }) { Text("Disable", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showSecureDisableConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { heading() }
    )
}

@Composable
fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.fillMaxWidth().toggleable(value = checked, onValueChange = onToggle, role = Role.Switch)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSelectionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    currentValue: String,
    options: List<String>,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        
        Spacer(Modifier.height(8.dp))
        
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            modifier = Modifier.fillMaxWidth().padding(start = 40.dp)
        ) {
            OutlinedTextField(
                value = currentValue,
                onValueChange = {},
                readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodyMedium
            )

            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsSliderRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("%.2f".format(value), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            modifier = Modifier.padding(start = 40.dp)
        )
    }
}

@Composable
fun SettingsClickableRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    )
}

@Composable
fun SettingsEditNumberRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    value: Int,
    onValueChange: (Int) -> Unit
) {
    var showDialog by remember { mutableStateOf(false) }
    
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clickable { showDialog = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value.toString(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        }
    }

    if (showDialog) {
        var text by remember { mutableStateOf(value.toString()) }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.all { char -> char.isDigit() }) text = it },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    label = { Text("Value") },
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = { 
                    onValueChange(text.toIntOrNull() ?: 0)
                    showDialog = false 
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) { Text("Cancel") }
            }
        )
    }
}
