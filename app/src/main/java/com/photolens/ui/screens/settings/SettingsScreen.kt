package com.photolens.ui.screens.settings

import android.os.Build
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photolens.data.model.*
import com.photolens.ui.Screen
import com.photolens.ui.screens.vault.VaultUnlockPrompt
import kotlinx.coroutines.launch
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
    val vaultUnlocked by viewModel.vaultUnlocked.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Vault settings are protected: the action runs only after the user unlocks the vault.
    var pendingVaultAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun withVaultAuth(action: () -> Unit) { if (vaultUnlocked) action() else pendingVaultAction = action }
    var showPasswordDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }
    val scrollState = rememberScrollState()

    val packageInfo = remember { context.packageManager.getPackageInfo(context.packageName, 0) }
    val version = packageInfo.versionName
    val buildNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        packageInfo.longVersionCode else @Suppress("DEPRECATION") packageInfo.versionCode.toLong()
    val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
    val androidVersion = Build.VERSION.RELEASE
    val deviceId = Build.ID
    val currentYear = Calendar.getInstance().get(Calendar.YEAR)

    var showSecureDisableConfirm by remember { mutableStateOf(false) }

    val languagesMap = remember {
        try {
            val json = context.assets.open("languages.json").bufferedReader().use { it.readText() }
            val obj = JSONObject(json)
            val map = mutableMapOf<String, String>()
            obj.keys().forEach { map[it] = obj.getString(it) }
            map
        } catch (e: Exception) { mapOf("en" to "English") }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(scrollState)) {

            // ── Appearance & Gallery ──────────────────────────────────────────
            SettingsSectionHeader("Appearance & Gallery")

            SettingsSelectionRow(
                icon = Icons.Default.GridView, title = "Gallery layout",
                subtitle = "Choose how your photos are displayed in the main gallery.",
                currentValue = settings.viewMode.name.lowercase().replaceFirstChar { it.uppercase() },
                options = listOf("Grid", "List"),
                onSelect = { viewModel.setViewMode(ViewMode.valueOf(it.uppercase())) }
            )

            if (settings.viewMode == ViewMode.GRID) {
                SettingsSelectionRow(
                    icon = Icons.Default.ViewColumn, title = "Grid density",
                    subtitle = "Adjust how many photos fit on your screen at once.",
                    currentValue = when (settings.gridColumns) {
                        2 -> "2 (Standard)"; 3 -> "3 (Compact)"; 4 -> "4 (Dense)"; 5 -> "5 (Extreme)"; 6 -> "6 (Tiny)"
                        else -> settings.gridColumns.toString()
                    },
                    options = listOf("2 (Standard)", "3 (Compact)", "4 (Dense)", "5 (Extreme)", "6 (Tiny)"),
                    onSelect = { viewModel.setGridColumns(it.split(" ")[0].toInt()) }
                )
            }

            SettingsToggleRow(icon = Icons.Default.Description, title = "Show descriptions in gallery", subtitle = "Show AI descriptions on photos in the gallery.", checked = settings.showDescriptionInGallery, onToggle = viewModel::setShowDescriptionInGallery)
            SettingsToggleRow(icon = Icons.Default.Transform, title = "Share HEIF as JPEG", subtitle = "Convert HEIF/HEIC photos to JPEG when sharing, for apps that can't open them.", checked = settings.convertHeifToJpeg, onToggle = viewModel::setConvertHeifToJpeg)

            SettingsSelectionRow(
                icon = Icons.Default.Palette, title = "App theme",
                subtitle = "Choose between light, dark, or follow your device settings.",
                currentValue = THEME_LABELS.getValue(settings.theme),
                options = THEME_LABELS.values.toList(),
                onSelect = { label -> THEME_LABELS.entries.firstOrNull { it.value == label }?.let { viewModel.setTheme(it.key) } }
            )

            SettingsSelectionRow(
                icon = Icons.Default.ColorLens, title = "App color",
                subtitle = "Pick a color that suits your style or use your phone's colors.",
                currentValue = if (settings.accentColor == AccentColor.DYNAMIC) "Dynamic System Color" else settings.accentColor.name.lowercase().replaceFirstChar { it.uppercase() },
                options = listOf("Blue", "Green", "Purple", "Orange", "Red", "Dynamic System Color"),
                onSelect = { viewModel.setAccentColor(AccentColor.valueOf(it.split(" ")[0].uppercase())) }
            )

            SettingsSelectionRow(
                icon = Icons.Default.Home, title = "Opening screen",
                subtitle = "Select which screen appears first when you open the app.",
                currentValue = settings.startupScreen.name.lowercase().replaceFirstChar { it.uppercase() },
                options = listOf("Gallery", "Collections", "Favorites"),
                onSelect = { viewModel.setStartupScreen(StartupScreen.valueOf(it.uppercase())) }
            )

            SettingsToggleRow(icon = Icons.Default.Visibility, title = "Prevent sleep", subtitle = "Stop your screen from turning off while you're viewing photos.", checked = settings.keepScreenAwake, onToggle = viewModel::setKeepScreenAwake)

            SettingsSelectionRow(
                icon = Icons.AutoMirrored.Filled.Sort, title = "Sort order",
                subtitle = "Decide how your photos are organized in the list.",
                currentValue = when (settings.sortOption) {
                    SortOption.DATE_TAKEN_DESC -> "Date taken (newest first)"
                    SortOption.DATE_TAKEN_ASC  -> "Date taken (oldest first)"
                    SortOption.DATE_ADDED_DESC -> "Date added (newest first)"
                    SortOption.DATE_ADDED_ASC  -> "Date added (oldest first)"
                    SortOption.FILE_NAME_ASC   -> "File name (A-Z)"
                    SortOption.FILE_NAME_DESC  -> "File name (Z-A)"
                    SortOption.FILE_SIZE_DESC  -> "File size (largest first)"
                    SortOption.FILE_SIZE_ASC   -> "File size (smallest first)"
                },
                options = listOf(
                    "Date taken (newest first)", "Date taken (oldest first)",
                    "Date added (newest first)", "Date added (oldest first)",
                    "File name (A-Z)", "File name (Z-A)",
                    "File size (largest first)", "File size (smallest first)"
                ),
                onSelect = { label ->
                    viewModel.setSortOption(when (label) {
                        "Date taken (newest first)" -> SortOption.DATE_TAKEN_DESC
                        "Date taken (oldest first)" -> SortOption.DATE_TAKEN_ASC
                        "Date added (newest first)" -> SortOption.DATE_ADDED_DESC
                        "Date added (oldest first)" -> SortOption.DATE_ADDED_ASC
                        "File name (A-Z)"           -> SortOption.FILE_NAME_ASC
                        "File name (Z-A)"           -> SortOption.FILE_NAME_DESC
                        "File size (largest first)" -> SortOption.FILE_SIZE_DESC
                        else                        -> SortOption.FILE_SIZE_ASC
                    })
                }
            )

            SettingsToggleRow(icon = Icons.Default.Screenshot, title = "Show screenshots", subtitle = "Include screenshots from your phone in the gallery.", checked = settings.showScreenshots, onToggle = viewModel::setShowScreenshots)
            SettingsToggleRow(icon = Icons.Default.VisibilityOff, title = "Show hidden media", subtitle = "Reveal photos and videos hidden by other apps.", checked = settings.showHiddenFiles, onToggle = viewModel::setShowHiddenFiles)
            SettingsToggleRow(icon = Icons.Default.RawOn, title = "Show RAW photos", subtitle = "Display professional RAW format images in the gallery.", checked = settings.showRawPhotos, onToggle = viewModel::setShowRawPhotos)
            SettingsToggleRow(icon = Icons.Default.Movie, title = "Show videos", subtitle = "Include video files alongside your photos.", checked = settings.showVideos, onToggle = viewModel::setShowVideos)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ── AI & Intelligence ─────────────────────────────────────────────
            SettingsSectionHeader("AI & Intelligence")

            SettingsSelectionRow(
                icon = Icons.Default.Memory, title = "Processing power",
                subtitle = "Choose between your phone's main processor (CPU) or graphics chip (GPU).",
                currentValue = settings.aiBackend.name,
                options = listOf("CPU", "GPU"),
                onSelect = { viewModel.setBackend(Backend.valueOf(it)) }
            )

            SettingsClickableRow(
                icon = Icons.Default.Psychology, title = "AI models",
                subtitle = "Download and choose the on-device model. Current: ${settings.currentModelId}",
                onClick = { onNavigate(Screen.ModelConfig.route) }
            )

            SettingsSelectionRow(
                icon = Icons.Default.Language, title = "AI language",
                subtitle = "Pick the language you want the AI to use when describing photos.",
                currentValue = languagesMap[settings.responseLanguage] ?: settings.responseLanguage,
                options = languagesMap.values.toList().sorted(),
                onSelect = { label ->
                    val code = languagesMap.filterValues { it == label }.keys.firstOrNull() ?: "en"
                    viewModel.setResponseLanguage(code)
                }
            )

            SettingsSelectionRow(
                icon = Icons.Default.Height, title = "Description detail",
                subtitle = "Choose how long and detailed you want the AI descriptions to be.",
                currentValue = settings.responseLength.name.lowercase().replace("_", " ").split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } },
                options = listOf("Brief", "Balanced", "Detailed", "Extremely Detailed"),
                onSelect = { viewModel.setResponseLength(ResponseLength.valueOf(it.replace(" ", "_").uppercase())) }
            )

            SettingsToggleRow(
                icon = Icons.Default.Tune,
                title = "Technical details in descriptions",
                subtitle = "Include lighting quality, resolution, and camera details in AI descriptions.",
                checked = settings.provideTechnicalDetails,
                onToggle = viewModel::setProvideTechnicalDetails
            )

            SettingsToggleRow(icon = Icons.Default.Stream, title = "Live AI feedback", subtitle = "Show descriptions word by word as they're written.", checked = settings.enableStreaming, onToggle = viewModel::setEnableStreaming)
            SettingsToggleRow(icon = Icons.Default.AutoMode, title = "Automatic descriptions", subtitle = "Automatically describe photos as you browse through the gallery.", checked = settings.autoGenerateDescriptions, onToggle = viewModel::setAutoGenerateDescriptions)
            SettingsToggleRow(icon = Icons.Default.Category, title = "Auto-run photo classifier", subtitle = "Automatically categorize photos and find collections as soon as descriptions are generated.", checked = settings.autoRunClassifier, onToggle = viewModel::setAutoRunClassifier)
            SettingsSliderRow(icon = Icons.Default.Thermostat, title = "Creativity", subtitle = "Lower values are more factual, higher values are more creative.", value = settings.temperature, range = 0f..2f, onValueChange = viewModel::setTemperature)
            SettingsSliderRow(icon = Icons.Default.Compress, title = "Focus level", subtitle = "Adjust how the AI focuses on probable outcomes.", value = settings.topP, range = 0f..1f, onValueChange = viewModel::setTopP)
            SettingsSliderRow(icon = Icons.Default.Numbers, title = "Diversity", subtitle = "Control the range of words the AI considers using.", value = settings.topK.toFloat(), range = 1f..100f, steps = 98, onValueChange = { viewModel.setTopK(it.toInt()) })

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ── Sounds & Alerts ───────────────────────────────────────────────
            SettingsSectionHeader("Sounds & Alerts")
            SettingsToggleRow(icon = Icons.Default.Loop, title = "Processing sound", subtitle = "Play a subtle sound loop while the AI is analyzing a photo.", checked = settings.playLoopDuringGeneration, onToggle = viewModel::setPlayLoopDuringGeneration)
            SettingsToggleRow(icon = Icons.Default.NotificationAdd, title = "Analysis complete sound", subtitle = "Play a sound when the AI finishes describing a photo.", checked = settings.playSoundOnGenerated, onToggle = viewModel::setPlaySoundOnGenerated)
            SettingsToggleRow(icon = Icons.Default.Forum, title = "Chat reply sound", subtitle = "Play a sound when the AI sends a message in chat.", checked = settings.playSoundOnReply, onToggle = viewModel::setPlaySoundOnReply)
            SettingsToggleRow(icon = Icons.Default.DeleteSweep, title = "Deletion sound", subtitle = "Play a sound when you delete a photo.", checked = settings.playSoundOnDelete, onToggle = viewModel::setPlaySoundOnDelete)
            SettingsToggleRow(icon = Icons.Default.Vibration, title = "Vibration feedback", subtitle = "Feel a subtle vibration when interacting with the app.", checked = settings.enableHapticFeedback, onToggle = viewModel::setEnableHapticFeedback)
            if (settings.enableHapticFeedback) {
                SettingsSliderRow(icon = Icons.Default.Sensors, title = "Vibration strength", subtitle = "Adjust how strong the vibration feedback feels.", value = settings.hapticSensitivity, range = 0f..1f, onValueChange = viewModel::setHapticSensitivity)
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ── Privacy & Sharing ─────────────────────────────────────────────
            SettingsSectionHeader("Privacy & Sharing")
            SettingsToggleRow(icon = Icons.Default.LocationOff, title = "Strip location data", subtitle = "Automatically remove where a photo was taken before you share it.", checked = settings.removeLocationOnShare, onToggle = viewModel::setRemoveLocationOnShare)
            SettingsToggleRow(icon = Icons.Default.Info, title = "Strip device info", subtitle = "Remove technical info about your phone and camera before sharing.", checked = settings.removeMetadataOnShare, onToggle = viewModel::setRemoveMetadataOnShare)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ── Security & Vault ──────────────────────────────────────────────
            SettingsSectionHeader("Security & Vault")

            SettingsToggleRow(
                icon = Icons.Default.Security, title = "Enable Secure Vault",
                subtitle = "Create a private space for your sensitive photos and collections.",
                checked = settings.enableSecureCollections,
                onToggle = { if (!it) withVaultAuth { showSecureDisableConfirm = true } else viewModel.setEnableSecureCollections(true) }
            )

            if (settings.enableSecureCollections) {
                SettingsToggleRow(icon = Icons.AutoMirrored.Filled.List, title = "Show vault albums in Collections", subtitle = "If off, search for a vault album by its exact name to open it.", checked = settings.showSecureCollectionsInList, onToggle = { v -> withVaultAuth { viewModel.setShowSecureCollectionsInList(v) } })

                SettingsSelectionRow(
                    icon = Icons.Default.Lock, title = "Locking method",
                    subtitle = "Choose how to unlock your secure vault.",
                    currentValue = if (settings.encryptionMode == EncryptionMode.BIOMETRIC) "Fingerprint / Face / Phone PIN" else "Custom PhotoLens Password",
                    options = listOf("Fingerprint / Face / Phone PIN", "Custom PhotoLens Password"),
                    onSelect = { label ->
                        withVaultAuth {
                            if (label.startsWith("Fingerprint")) viewModel.setEncryptionMode(EncryptionMode.BIOMETRIC)
                            else if (settings.hasCustomPassword) viewModel.setEncryptionMode(EncryptionMode.CUSTOM)
                            else showPasswordDialog = true
                        }
                    }
                )

                SettingsClickableRow(
                    icon = Icons.Default.Password,
                    title = if (settings.hasCustomPassword) "Change vault password" else "Set vault password",
                    subtitle = if (settings.hasCustomPassword) "A PhotoLens password is set" else "Use a password instead of your phone's lock",
                    onClick = { withVaultAuth { showPasswordDialog = true } }
                )
                if (settings.hasCustomPassword) {
                    SettingsClickableRow(
                        icon = Icons.Default.LockReset, title = "Remove vault password",
                        subtitle = "Go back to unlocking with your phone's lock",
                        onClick = { withVaultAuth { viewModel.removePassword() } }
                    )
                }
                if (vaultUnlocked) {
                    SettingsClickableRow(icon = Icons.Default.Lock, title = "Lock vault now", onClick = viewModel::lockVault)
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            // ── Legal & About ─────────────────────────────────────────────────
            SettingsSectionHeader("Legal & About")
            SettingsClickableRow(icon = Icons.Default.Info, title = "About PhotoLens", onClick = { onNavigate(Screen.About.route) })
            SettingsClickableRow(icon = Icons.AutoMirrored.Filled.Help, title = "Help and feedback", onClick = { onNavigate(Screen.HelpSupport.route) })
            SettingsClickableRow(icon = Icons.Default.PrivacyTip, title = "Privacy Policy", onClick = { onNavigate(Screen.PrivacyPolicy.route) })
            SettingsClickableRow(icon = Icons.Default.Description, title = "Terms and Conditions", onClick = { onNavigate(Screen.Terms.route) })
            SettingsClickableRow(icon = Icons.AutoMirrored.Filled.LibraryBooks, title = "Open-source licenses", onClick = { onNavigate(Screen.OssLicenses.route) })

            Spacer(Modifier.height(16.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("PhotoLens version $version (build $buildNumber)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Device: $deviceName running Android $androidVersion ($deviceId)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text("Copyright $currentYear Susant Swain and its licensers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("*Gemma 4, LiteRT-LM, and other model weights are the property of Google LLC and its licensers.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    pendingVaultAction?.let { action ->
        VaultUnlockPrompt(
            title = "Confirm it's you",
            onUnlocked = { pendingVaultAction = null; action() },
            onDismiss = { pendingVaultAction = null }
        )
    }

    if (showPasswordDialog) {
        PasswordChangeDialog(
            hasPassword = settings.hasCustomPassword,
            onDismiss = { showPasswordDialog = false },
            onSubmit = { current, new -> viewModel.changePassword(current, new) },
            onDone = {
                showPasswordDialog = false
                Toast.makeText(context, "Vault password saved", Toast.LENGTH_SHORT).show()
            }
        )
    }

    busy?.let { label ->
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text(label) },
            text = { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        )
    }

    if (showSecureDisableConfirm) {
        AlertDialog(
            onDismissRequest = { showSecureDisableConfirm = false },
            title = { Text("Turn off the vault?") },
            text = { Text("All vault photos will be decrypted and moved back to your gallery, into the folders they came from. Other apps will be able to see them again.") },
            confirmButton = { TextButton(onClick = { viewModel.setEnableSecureCollections(false); showSecureDisableConfirm = false }) { Text("Turn off", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { showSecureDisableConfirm = false }) { Text("Cancel") } }
        )
    }
}

// ── Reusable setting row components ──────────────────────────────────────────

@Composable
fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@Composable
fun SettingsToggleRow(icon: ImageVector, title: String, subtitle: String? = null, checked: Boolean, onToggle: (Boolean) -> Unit) {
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
fun SettingsSelectionRow(icon: ImageVector, title: String, subtitle: String, currentValue: String, options: List<String>, onSelect: (String) -> Unit) {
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
        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = Modifier.fillMaxWidth().padding(start = 40.dp)) {
            OutlinedTextField(
                value = currentValue, onValueChange = {}, readOnly = true,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
                modifier = Modifier.menuAnchor().fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodyMedium
            )
            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = { onSelect(option); expanded = false },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsSliderRow(icon: ImageVector, title: String, subtitle: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onValueChange: (Float) -> Unit) {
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
        Slider(value = value, onValueChange = onValueChange, valueRange = range, steps = steps, modifier = Modifier.padding(start = 40.dp))
    }
}

@Composable
fun SettingsClickableRow(icon: ImageVector, title: String, subtitle: String? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
        modifier = Modifier.fillMaxWidth().clickable { onClick() }
    )
}

@Composable
fun SettingsEditNumberRow(icon: ImageVector, title: String, subtitle: String, value: Int, onValueChange: (Int) -> Unit) {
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
                    onValueChange = { if (it.all { c -> c.isDigit() }) text = it },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, label = { Text("Value") }, shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = { TextButton(onClick = { onValueChange(text.toIntOrNull() ?: 0); showDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
        )
    }
}

private val THEME_LABELS = linkedMapOf(
    AppTheme.SYSTEM to "System default",
    AppTheme.LIGHT to "Light",
    AppTheme.DARK to "Dark",
    AppTheme.AMOLED to "AMOLED black"
)

@Composable
private fun PasswordChangeDialog(
    hasPassword: Boolean,
    onDismiss: () -> Unit,
    onSubmit: suspend (CharArray?, CharArray) -> String?,
    onDone: () -> Unit
) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasPassword) "Change vault password" else "Set vault password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasPassword) {
                    OutlinedTextField(value = current, onValueChange = { current = it; error = null }, label = { Text("Current password") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
                OutlinedTextField(value = new, onValueChange = { new = it; error = null }, label = { Text("New password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(value = confirm, onValueChange = { confirm = it; error = null }, label = { Text("Confirm new password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Text("There is no way to recover a forgotten vault password, so keep it safe.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && new.isNotEmpty(),
                onClick = {
                    if (new != confirm) { error = "Passwords don't match"; return@TextButton }
                    saving = true
                    scope.launch {
                        val result = onSubmit(if (hasPassword) current.toCharArray() else null, new.toCharArray())
                        saving = false
                        if (result == null) onDone() else error = result
                    }
                }
            ) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
