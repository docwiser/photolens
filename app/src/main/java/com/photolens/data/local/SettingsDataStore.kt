package com.photolens.data.local

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.photolens.data.model.*
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "photolens_settings",
    corruptionHandler = ReplaceFileCorruptionHandler {
        Log.e("SettingsDataStore", "Settings file corrupted, resetting", it)
        emptyPreferences()
    }
)

/** Parses a stored enum name, falling back to [default] if the value is unknown (e.g. renamed). */
internal inline fun <reified T : Enum<T>> safeEnum(raw: String?, default: T): T =
    raw?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default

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
        val CUSTOM_PASSWORD_HASH = stringPreferencesKey("custom_password_hash")
        val CUSTOM_PASSWORD_SALT = stringPreferencesKey("custom_password_salt")
        val CUSTOM_PASSWORD_ITERATIONS = intPreferencesKey("custom_password_iterations")

        val PERMISSION_REQUESTED = booleanPreferencesKey("permission_requested")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")

        /** Keys of features that no longer exist; removed on the next write. */
        val LEGACY = listOf(
            "group_similar", "stack_burst", "response_mode", "thinking_budget",
            "tts_engine", "tts_language", "tts_pitch", "tts_rate", "tts_voice",
            "read_mode", "autoplay_on_load", "stop_on_background", "char_chunk_size"
        )
    }

    private val data: Flow<Preferences> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    val onboardingCompleted: Flow<Boolean> = data
        .map { prefs -> prefs[Keys.ONBOARDING_COMPLETED] ?: false }
        .distinctUntilChanged()

    suspend fun markOnboardingCompleted() {
        context.dataStore.edit { prefs -> prefs[Keys.ONBOARDING_COMPLETED] = true }
    }

    val settings: Flow<AppSettings> = data.map { it.toAppSettings() }.distinctUntilChanged()

    /**
     * Atomically applies [transform] to the *current* stored settings. Callers never write a
     * whole stale snapshot, so concurrent changes from different screens are not lost.
     */
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val updated = transform(prefs.toAppSettings())
            prefs.write(updated)
            Keys.LEGACY.forEach { name ->
                prefs.asMap().keys.filter { it.name == name }.forEach { key -> prefs.remove(key) }
            }
        }
    }

    suspend fun markPermissionRequested() {
        context.dataStore.edit { prefs -> prefs[Keys.PERMISSION_REQUESTED] = true }
    }

    private fun Preferences.toAppSettings(): AppSettings {
        val prefs = this
        val d = AppSettings()
        return AppSettings(
            viewMode = safeEnum(prefs[Keys.VIEW_MODE], d.viewMode),
            gridColumns = (prefs[Keys.GRID_COLUMNS] ?: d.gridColumns).coerceIn(2, 6),
            showDescriptionInGallery = prefs[Keys.SHOW_DESCRIPTION_IN_GALLERY] ?: d.showDescriptionInGallery,
            autoRefreshCollections = prefs[Keys.AUTO_REFRESH_COLLECTIONS] ?: d.autoRefreshCollections,
            convertHeifToJpeg = prefs[Keys.CONVERT_HEIF_TO_JPEG] ?: d.convertHeifToJpeg,
            theme = safeEnum(prefs[Keys.THEME], d.theme),
            accentColor = safeEnum(prefs[Keys.ACCENT_COLOR], d.accentColor),
            startupScreen = safeEnum(prefs[Keys.STARTUP_SCREEN], d.startupScreen),
            keepScreenAwake = prefs[Keys.KEEP_SCREEN_AWAKE] ?: d.keepScreenAwake,
            sortOption = safeEnum(prefs[Keys.SORT_OPTION], d.sortOption),
            showScreenshots = prefs[Keys.SHOW_SCREENSHOTS] ?: d.showScreenshots,
            showHiddenFiles = prefs[Keys.SHOW_HIDDEN_FILES] ?: d.showHiddenFiles,
            showRawPhotos = prefs[Keys.SHOW_RAW_PHOTOS] ?: d.showRawPhotos,
            showVideos = prefs[Keys.SHOW_VIDEOS] ?: d.showVideos,

            minWidth = prefs[Keys.MIN_WIDTH] ?: d.minWidth,
            maxWidth = prefs[Keys.MAX_WIDTH] ?: d.maxWidth,
            minHeight = prefs[Keys.MIN_HEIGHT] ?: d.minHeight,
            maxHeight = prefs[Keys.MAX_HEIGHT] ?: d.maxHeight,
            fromDate = prefs[Keys.FROM_DATE] ?: d.fromDate,
            toDate = prefs[Keys.TO_DATE] ?: d.toDate,
            minSize = prefs[Keys.MIN_SIZE] ?: d.minSize,
            maxSize = prefs[Keys.MAX_SIZE] ?: d.maxSize,
            mimeTypes = prefs[Keys.MIME_TYPES] ?: d.mimeTypes,

            aiBackend = safeEnum(prefs[Keys.AI_BACKEND], d.aiBackend),
            currentModelId = prefs[Keys.CURRENT_MODEL_ID] ?: d.currentModelId,
            responseLanguage = prefs[Keys.RESPONSE_LANGUAGE] ?: d.responseLanguage,
            responseLength = safeEnum(prefs[Keys.RESPONSE_LENGTH], d.responseLength),
            enableStreaming = prefs[Keys.ENABLE_STREAMING] ?: d.enableStreaming,
            autoGenerateDescriptions = prefs[Keys.AUTO_GENERATE_DESCRIPTIONS] ?: d.autoGenerateDescriptions,
            autoRunClassifier = prefs[Keys.AUTO_RUN_CLASSIFIER] ?: d.autoRunClassifier,
            temperature = prefs[Keys.TEMPERATURE] ?: d.temperature,
            topP = prefs[Keys.TOP_P] ?: d.topP,
            topK = prefs[Keys.TOP_K] ?: d.topK,
            provideTechnicalDetails = prefs[Keys.PROVIDE_TECHNICAL_DETAILS] ?: d.provideTechnicalDetails,

            playLoopDuringGeneration = prefs[Keys.PLAY_LOOP_DURING_GENERATION] ?: d.playLoopDuringGeneration,
            playSoundOnGenerated = prefs[Keys.PLAY_SOUND_ON_GENERATED] ?: d.playSoundOnGenerated,
            playSoundOnReply = prefs[Keys.PLAY_SOUND_ON_REPLY] ?: d.playSoundOnReply,
            playSoundOnDelete = prefs[Keys.PLAY_SOUND_ON_DELETE] ?: d.playSoundOnDelete,
            enableHapticFeedback = prefs[Keys.ENABLE_HAPTIC_FEEDBACK] ?: d.enableHapticFeedback,
            hapticSensitivity = prefs[Keys.HAPTIC_SENSITIVITY] ?: d.hapticSensitivity,

            removeLocationOnShare = prefs[Keys.REMOVE_LOCATION_ON_SHARE] ?: d.removeLocationOnShare,
            removeMetadataOnShare = prefs[Keys.REMOVE_METADATA_ON_SHARE] ?: d.removeMetadataOnShare,

            enableSecureCollections = prefs[Keys.ENABLE_SECURE_COLLECTIONS] ?: d.enableSecureCollections,
            showSecureCollectionsInList = prefs[Keys.SHOW_SECURE_COLLECTIONS_IN_LIST] ?: d.showSecureCollectionsInList,
            encryptionMode = safeEnum(prefs[Keys.ENCRYPTION_MODE], d.encryptionMode),
            customPasswordHash = prefs[Keys.CUSTOM_PASSWORD_HASH],
            customPasswordSalt = prefs[Keys.CUSTOM_PASSWORD_SALT],
            customPasswordIterations = prefs[Keys.CUSTOM_PASSWORD_ITERATIONS],

            hasRequestedPermissions = prefs[Keys.PERMISSION_REQUESTED] ?: d.hasRequestedPermissions
        )
    }

    private fun MutablePreferences.write(settings: AppSettings) {
        val prefs = this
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
        settings.customPasswordHash?.let { prefs[Keys.CUSTOM_PASSWORD_HASH] = it } ?: prefs.remove(Keys.CUSTOM_PASSWORD_HASH)
        settings.customPasswordSalt?.let { prefs[Keys.CUSTOM_PASSWORD_SALT] = it } ?: prefs.remove(Keys.CUSTOM_PASSWORD_SALT)
        settings.customPasswordIterations?.let { prefs[Keys.CUSTOM_PASSWORD_ITERATIONS] = it } ?: prefs.remove(Keys.CUSTOM_PASSWORD_ITERATIONS)

        prefs[Keys.PERMISSION_REQUESTED] = settings.hasRequestedPermissions
    }
}
