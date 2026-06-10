package com.photolens.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.photolens.data.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "photolens_settings",
    corruptionHandler = ReplaceFileCorruptionHandler {
        it.printStackTrace()
        emptyPreferences()
    }
)

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private object Keys {
        // Gallery
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val GRID_COLUMNS = intPreferencesKey("grid_columns")
        val SHOW_DESCRIPTION_IN_GALLERY = booleanPreferencesKey("show_description_in_gallery")
        val AUTO_REFRESH_COLLECTIONS = booleanPreferencesKey("auto_refresh_collections")
        val CONVERT_HEIF_TO_JPEG = booleanPreferencesKey("convert_heif_to_jpeg")
        val THEME = stringPreferencesKey("theme")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val STARTUP_SCREEN = stringPreferencesKey("startup_screen")
        val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake")
        val SORT_OPTION = stringPreferencesKey("sort_option")
        val GROUP_SIMILAR = booleanPreferencesKey("group_similar")
        val STACK_BURST = booleanPreferencesKey("stack_burst")
        val SHOW_SCREENSHOTS = booleanPreferencesKey("show_screenshots")
        val SHOW_HIDDEN_FILES = booleanPreferencesKey("show_hidden_files")
        val SHOW_RAW_PHOTOS = booleanPreferencesKey("show_raw_photos")
        val SHOW_VIDEOS = booleanPreferencesKey("show_videos")

        // Advanced Filters
        val MIN_WIDTH = intPreferencesKey("min_width")
        val MAX_WIDTH = intPreferencesKey("max_width")
        val MIN_HEIGHT = intPreferencesKey("min_height")
        val MAX_HEIGHT = intPreferencesKey("max_height")
        val FROM_DATE = longPreferencesKey("from_date")
        val TO_DATE = longPreferencesKey("to_date")
        val MIN_SIZE = longPreferencesKey("min_size")
        val MAX_SIZE = longPreferencesKey("max_size")
        val MIME_TYPES = stringSetPreferencesKey("mime_types")

        // AI
        val AI_BACKEND = stringPreferencesKey("ai_backend")
        val CURRENT_MODEL_ID = stringPreferencesKey("current_model_id")
        val RESPONSE_MODE = stringPreferencesKey("response_mode")
        val THINKING_BUDGET = intPreferencesKey("thinking_budget")
        val RESPONSE_LANGUAGE = stringPreferencesKey("response_language")
        val RESPONSE_LENGTH = stringPreferencesKey("response_length")
        val ENABLE_STREAMING = booleanPreferencesKey("enable_streaming")
        val AUTO_GENERATE_DESCRIPTIONS = booleanPreferencesKey("auto_generate_descriptions")
        val AUTO_RUN_CLASSIFIER = booleanPreferencesKey("auto_run_classifier")
        val TEMPERATURE = floatPreferencesKey("temperature")
        val TOP_P = floatPreferencesKey("top_p")
        val TOP_K = intPreferencesKey("top_k")
        val PROVIDE_TECHNICAL_DETAILS = booleanPreferencesKey("provide_technical_details")

        // Sound & Vibration
        val PLAY_LOOP_DURING_GENERATION = booleanPreferencesKey("play_loop_during_generation")
        val PLAY_SOUND_ON_GENERATED = booleanPreferencesKey("play_sound_on_generated")
        val PLAY_SOUND_ON_REPLY = booleanPreferencesKey("play_sound_on_reply")
        val PLAY_SOUND_ON_DELETE = booleanPreferencesKey("play_sound_on_delete")
        val ENABLE_HAPTIC_FEEDBACK = booleanPreferencesKey("enable_haptic_feedback")
        val HAPTIC_SENSITIVITY = floatPreferencesKey("haptic_sensitivity")

        // Secure Sharing
        val REMOVE_LOCATION_ON_SHARE = booleanPreferencesKey("remove_location_on_share")
        val REMOVE_METADATA_ON_SHARE = booleanPreferencesKey("remove_metadata_on_share")

        // Security
        val ENABLE_SECURE_COLLECTIONS = booleanPreferencesKey("enable_secure_collections")
        val SHOW_SECURE_COLLECTIONS_IN_LIST = booleanPreferencesKey("show_secure_collections_in_list")
        val ENCRYPTION_MODE = stringPreferencesKey("encryption_mode")
        // FIX: Plaintext password replaced with separate hash + salt keys.
        // The raw password is NEVER written to disk. PasswordHasher.hash() is called
        // before updateSettings() so AppSettings.customPasswordHash/Salt hold the
        // derived values, not the original string.
        val CUSTOM_PASSWORD_HASH = stringPreferencesKey("custom_password_hash")
        val CUSTOM_PASSWORD_SALT = stringPreferencesKey("custom_password_salt")

        // TTS
        val TTS_ENGINE = stringPreferencesKey("tts_engine")
        val TTS_LANGUAGE = stringPreferencesKey("tts_language")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_RATE = floatPreferencesKey("tts_rate")
        val TTS_VOICE = stringPreferencesKey("tts_voice")

        // Reader
        val READ_MODE = stringPreferencesKey("read_mode")
        val AUTOPLAY_ON_LOAD = booleanPreferencesKey("autoplay_on_load")
        val STOP_ON_BACKGROUND = booleanPreferencesKey("stop_on_background")
        val CHAR_CHUNK_SIZE = intPreferencesKey("char_chunk_size")

        val PERMISSION_REQUESTED = booleanPreferencesKey("permission_requested")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }

    val onboardingCompleted: Flow<Boolean> = context.dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs -> prefs[Keys.ONBOARDING_COMPLETED] ?: false }

    suspend fun markOnboardingCompleted() {
        context.dataStore.edit { prefs -> prefs[Keys.ONBOARDING_COMPLETED] = true }
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { prefs ->
            AppSettings(
                viewMode = ViewMode.valueOf(prefs[Keys.VIEW_MODE] ?: ViewMode.GRID.name),
                gridColumns = prefs[Keys.GRID_COLUMNS] ?: 3,
                showDescriptionInGallery = prefs[Keys.SHOW_DESCRIPTION_IN_GALLERY] ?: true,
                autoRefreshCollections = prefs[Keys.AUTO_REFRESH_COLLECTIONS] ?: true,
                convertHeifToJpeg = prefs[Keys.CONVERT_HEIF_TO_JPEG] ?: true,
                theme = AppTheme.valueOf(prefs[Keys.THEME] ?: AppTheme.SYSTEM.name),
                accentColor = AccentColor.valueOf(prefs[Keys.ACCENT_COLOR] ?: AccentColor.DYNAMIC.name),
                startupScreen = StartupScreen.valueOf(prefs[Keys.STARTUP_SCREEN] ?: StartupScreen.GALLERY.name),
                keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: false,
                sortOption = SortOption.valueOf(prefs[Keys.SORT_OPTION] ?: SortOption.DATE_TAKEN_DESC.name),
                groupSimilar = prefs[Keys.GROUP_SIMILAR] ?: false,
                stackBurst = prefs[Keys.STACK_BURST] ?: true,
                showScreenshots = prefs[Keys.SHOW_SCREENSHOTS] ?: true,
                showHiddenFiles = prefs[Keys.SHOW_HIDDEN_FILES] ?: false,
                showRawPhotos = prefs[Keys.SHOW_RAW_PHOTOS] ?: true,
                showVideos = prefs[Keys.SHOW_VIDEOS] ?: true,

                minWidth = prefs[Keys.MIN_WIDTH] ?: 0,
                maxWidth = prefs[Keys.MAX_WIDTH] ?: Int.MAX_VALUE,
                minHeight = prefs[Keys.MIN_HEIGHT] ?: 0,
                maxHeight = prefs[Keys.MAX_HEIGHT] ?: Int.MAX_VALUE,
                fromDate = prefs[Keys.FROM_DATE] ?: 0L,
                toDate = prefs[Keys.TO_DATE] ?: Long.MAX_VALUE,
                minSize = prefs[Keys.MIN_SIZE] ?: 0L,
                maxSize = prefs[Keys.MAX_SIZE] ?: Long.MAX_VALUE,
                mimeTypes = prefs[Keys.MIME_TYPES] ?: emptySet(),

                aiBackend = Backend.valueOf(prefs[Keys.AI_BACKEND] ?: Backend.GPU.name),
                currentModelId = prefs[Keys.CURRENT_MODEL_ID] ?: "gemma-4-e2b",
                responseMode = ResponseMode.valueOf(prefs[Keys.RESPONSE_MODE] ?: ResponseMode.FAST.name),
                thinkingBudget = prefs[Keys.THINKING_BUDGET] ?: 0,
                responseLanguage = prefs[Keys.RESPONSE_LANGUAGE] ?: "en",
                responseLength = ResponseLength.valueOf(prefs[Keys.RESPONSE_LENGTH] ?: ResponseLength.BALANCED.name),
                enableStreaming = prefs[Keys.ENABLE_STREAMING] ?: true,
                autoGenerateDescriptions = prefs[Keys.AUTO_GENERATE_DESCRIPTIONS] ?: false,
                autoRunClassifier = prefs[Keys.AUTO_RUN_CLASSIFIER] ?: false,
                temperature = prefs[Keys.TEMPERATURE] ?: 0.8f,
                topP = prefs[Keys.TOP_P] ?: 0.95f,
                topK = prefs[Keys.TOP_K] ?: 10,
                provideTechnicalDetails = prefs[Keys.PROVIDE_TECHNICAL_DETAILS] ?: true,

                playLoopDuringGeneration = prefs[Keys.PLAY_LOOP_DURING_GENERATION] ?: true,
                playSoundOnGenerated = prefs[Keys.PLAY_SOUND_ON_GENERATED] ?: true,
                playSoundOnReply = prefs[Keys.PLAY_SOUND_ON_REPLY] ?: true,
                playSoundOnDelete = prefs[Keys.PLAY_SOUND_ON_DELETE] ?: true,
                enableHapticFeedback = prefs[Keys.ENABLE_HAPTIC_FEEDBACK] ?: false,
                hapticSensitivity = prefs[Keys.HAPTIC_SENSITIVITY] ?: 0.5f,

                removeLocationOnShare = prefs[Keys.REMOVE_LOCATION_ON_SHARE] ?: false,
                removeMetadataOnShare = prefs[Keys.REMOVE_METADATA_ON_SHARE] ?: false,

                enableSecureCollections = prefs[Keys.ENABLE_SECURE_COLLECTIONS] ?: true,
                showSecureCollectionsInList = prefs[Keys.SHOW_SECURE_COLLECTIONS_IN_LIST] ?: true,
                encryptionMode = EncryptionMode.valueOf(prefs[Keys.ENCRYPTION_MODE] ?: EncryptionMode.BIOMETRIC.name),
                // FIX: Read hash and salt, never the plaintext password.
                customPasswordHash = prefs[Keys.CUSTOM_PASSWORD_HASH],
                customPasswordSalt = prefs[Keys.CUSTOM_PASSWORD_SALT],

                ttsEngine = prefs[Keys.TTS_ENGINE],
                ttsLanguage = prefs[Keys.TTS_LANGUAGE] ?: "en-US",
                ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
                ttsRate = prefs[Keys.TTS_RATE] ?: 1.0f,
                ttsVoice = prefs[Keys.TTS_VOICE],

                readMode = ReadMode.valueOf(prefs[Keys.READ_MODE] ?: ReadMode.LINES.name),
                autoplayOnLoad = prefs[Keys.AUTOPLAY_ON_LOAD] ?: true,
                stopOnBackground = prefs[Keys.STOP_ON_BACKGROUND] ?: true,
                charChunkSize = prefs[Keys.CHAR_CHUNK_SIZE] ?: 1,

                hasRequestedPermissions = prefs[Keys.PERMISSION_REQUESTED] ?: false
            )
        }

    suspend fun updateSettings(settings: AppSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.VIEW_MODE] = settings.viewMode.name
            prefs[Keys.GRID_COLUMNS] = settings.gridColumns
            prefs[Keys.SHOW_DESCRIPTION_IN_GALLERY] = settings.showDescriptionInGallery
            prefs[Keys.AUTO_REFRESH_COLLECTIONS] = settings.autoRefreshCollections
            prefs[Keys.CONVERT_HEIF_TO_JPEG] = settings.convertHeifToJpeg
            prefs[Keys.THEME] = settings.theme.name
            prefs[Keys.ACCENT_COLOR] = settings.accentColor.name
            prefs[Keys.STARTUP_SCREEN] = settings.startupScreen.name
            prefs[Keys.KEEP_SCREEN_AWAKE] = settings.keepScreenAwake
            prefs[Keys.SORT_OPTION] = settings.sortOption.name
            prefs[Keys.GROUP_SIMILAR] = settings.groupSimilar
            prefs[Keys.STACK_BURST] = settings.stackBurst
            prefs[Keys.SHOW_SCREENSHOTS] = settings.showScreenshots
            prefs[Keys.SHOW_HIDDEN_FILES] = settings.showHiddenFiles
            prefs[Keys.SHOW_RAW_PHOTOS] = settings.showRawPhotos
            prefs[Keys.SHOW_VIDEOS] = settings.showVideos

            prefs[Keys.MIN_WIDTH] = settings.minWidth
            prefs[Keys.MAX_WIDTH] = settings.maxWidth
            prefs[Keys.MIN_HEIGHT] = settings.minHeight
            prefs[Keys.MAX_HEIGHT] = settings.maxHeight
            prefs[Keys.FROM_DATE] = settings.fromDate
            prefs[Keys.TO_DATE] = settings.toDate
            prefs[Keys.MIN_SIZE] = settings.minSize
            prefs[Keys.MAX_SIZE] = settings.maxSize
            prefs[Keys.MIME_TYPES] = settings.mimeTypes

            prefs[Keys.AI_BACKEND] = settings.aiBackend.name
            prefs[Keys.CURRENT_MODEL_ID] = settings.currentModelId
            prefs[Keys.RESPONSE_MODE] = settings.responseMode.name
            prefs[Keys.THINKING_BUDGET] = settings.thinkingBudget
            prefs[Keys.RESPONSE_LANGUAGE] = settings.responseLanguage
            prefs[Keys.RESPONSE_LENGTH] = settings.responseLength.name
            prefs[Keys.ENABLE_STREAMING] = settings.enableStreaming
            prefs[Keys.AUTO_GENERATE_DESCRIPTIONS] = settings.autoGenerateDescriptions
            prefs[Keys.AUTO_RUN_CLASSIFIER] = settings.autoRunClassifier
            prefs[Keys.TEMPERATURE] = settings.temperature
            prefs[Keys.TOP_P] = settings.topP
            prefs[Keys.TOP_K] = settings.topK
            prefs[Keys.PROVIDE_TECHNICAL_DETAILS] = settings.provideTechnicalDetails

            prefs[Keys.PLAY_LOOP_DURING_GENERATION] = settings.playLoopDuringGeneration
            prefs[Keys.PLAY_SOUND_ON_GENERATED] = settings.playSoundOnGenerated
            prefs[Keys.PLAY_SOUND_ON_REPLY] = settings.playSoundOnReply
            prefs[Keys.PLAY_SOUND_ON_DELETE] = settings.playSoundOnDelete
            prefs[Keys.ENABLE_HAPTIC_FEEDBACK] = settings.enableHapticFeedback
            prefs[Keys.HAPTIC_SENSITIVITY] = settings.hapticSensitivity

            prefs[Keys.REMOVE_LOCATION_ON_SHARE] = settings.removeLocationOnShare
            prefs[Keys.REMOVE_METADATA_ON_SHARE] = settings.removeMetadataOnShare

            prefs[Keys.ENABLE_SECURE_COLLECTIONS] = settings.enableSecureCollections
            prefs[Keys.SHOW_SECURE_COLLECTIONS_IN_LIST] = settings.showSecureCollectionsInList
            prefs[Keys.ENCRYPTION_MODE] = settings.encryptionMode.name
            // FIX: Store hash and salt only — never the plaintext password.
            settings.customPasswordHash?.let { prefs[Keys.CUSTOM_PASSWORD_HASH] = it }
                ?: prefs.remove(Keys.CUSTOM_PASSWORD_HASH)
            settings.customPasswordSalt?.let { prefs[Keys.CUSTOM_PASSWORD_SALT] = it }
                ?: prefs.remove(Keys.CUSTOM_PASSWORD_SALT)

            settings.ttsEngine?.let { prefs[Keys.TTS_ENGINE] = it } ?: prefs.remove(Keys.TTS_ENGINE)
            prefs[Keys.TTS_LANGUAGE] = settings.ttsLanguage
            prefs[Keys.TTS_PITCH] = settings.ttsPitch
            prefs[Keys.TTS_RATE] = settings.ttsRate
            settings.ttsVoice?.let { prefs[Keys.TTS_VOICE] = it } ?: prefs.remove(Keys.TTS_VOICE)

            prefs[Keys.READ_MODE] = settings.readMode.name
            prefs[Keys.AUTOPLAY_ON_LOAD] = settings.autoplayOnLoad
            prefs[Keys.STOP_ON_BACKGROUND] = settings.stopOnBackground
            prefs[Keys.CHAR_CHUNK_SIZE] = settings.charChunkSize

            prefs[Keys.PERMISSION_REQUESTED] = settings.hasRequestedPermissions
        }
    }

    suspend fun markPermissionRequested() {
        context.dataStore.edit { prefs -> prefs[Keys.PERMISSION_REQUESTED] = true }
    }
}
