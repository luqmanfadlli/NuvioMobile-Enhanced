package com.nuvio.app.features.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.external_player_android_system
import org.jetbrains.compose.resources.getString
import java.io.File
import java.net.URI

private const val AndroidSystemPlayerId = "android_system"

private data class AndroidExternalPlayerSpec(
    val id: String,
    val name: String,
    val packageNames: List<String>,
)

// List of known external players with their package names
private val androidExternalPlayerSpecs = listOf(
    // NextPlayer (user requested)
    AndroidExternalPlayerSpec(
        id = "nextplayer",
        name = "NextPlayer",
        packageNames = listOf("dev.anilbeesetti.nextplayer"),
    ),
    // MX Player (Free / Pro)
    AndroidExternalPlayerSpec(
        id = "mx_player",
        name = "MX Player",
        packageNames = listOf("com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro"),
    ),
    // VLC
    AndroidExternalPlayerSpec(
        id = "vlc",
        name = "VLC",
        packageNames = listOf("org.videolan.vlc", "org.videolan.vlc.debug"),
    ),
    // Vimu Player
    AndroidExternalPlayerSpec(
        id = "vimu",
        name = "Vimu Player",
        packageNames = listOf("com.vimu.player"),
    ),
    // mpv-android
    AndroidExternalPlayerSpec(
        id = "mpv_android",
        name = "mpv-android",
        packageNames = listOf("is.xyz.mpv", "com.github.ksoichiro.mpv"),
    ),
    // Just Player
    AndroidExternalPlayerSpec(
        id = "just_player",
        name = "Just Player",
        packageNames = listOf("com.jeffmony.justplayer", "com.jeffmony.justplayer.debug"),
    ),
    // Nova Video Player
    AndroidExternalPlayerSpec(
        id = "nova",
        name = "Nova Video Player",
        packageNames = listOf("com.nova.video.player"),
    ),
    // Kodi
    AndroidExternalPlayerSpec(
        id = "kodi",
        name = "Kodi",
        packageNames = listOf("org.xbmc.kodi"),
    ),
    // Plex
    AndroidExternalPlayerSpec(
        id = "plex",
        name = "Plex",
        packageNames = listOf("com.plexapp.android"),
    ),
    // Jellyfin
    AndroidExternalPlayerSpec(
        id = "jellyfin",
        name = "Jellyfin",
        packageNames = listOf("org.jellyfin.androidtv", "com.daedalic.jellyfin"),
    ),
)

internal actual object ExternalPlayerPlatform {
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    actual fun defaultPlayerId(): String? = AndroidSystemPlayerId

    actual fun availablePlayers(): List<ExternalPlayerApp> {
        val context = appContext ?: return listOf(
            ExternalPlayerApp(AndroidSystemPlayerId, runBlocking { getString(Res.string.external_player_android_system) })
        )

        val pm = context.packageManager
        val detectedPlayers = mutableListOf<ExternalPlayerApp>()

        // Add detected third-party players
        for (spec in androidExternalPlayerSpecs) {
            val installedPackage = spec.packageNames.firstOrNull { pkg ->
                try {
                    pm.getPackageInfo(pkg, 0)
                    true
                } catch (_: PackageManager.NameNotFoundException) {
                    false
                }
            }
            if (installedPackage != null) {
                detectedPlayers.add(ExternalPlayerApp(spec.id, spec.name))
            }
        }

        // Always add "Android System" as fallback (generic intent)
        detectedPlayers.add(
            ExternalPlayerApp(AndroidSystemPlayerId, runBlocking { getString(Res.string.external_player_android_system) })
        )

        return detectedPlayers
    }

    actual fun open(
        request: ExternalPlayerPlaybackRequest,
        playerId: String?,
    ): ExternalPlayerOpenResult {
        val context = appContext ?: return ExternalPlayerOpenResult.Failed
        val uri = request.sourceUrl.toExternalPlaybackUri(context)
            ?: return ExternalPlayerOpenResult.Failed

        val intent = when (playerId) {
            null, AndroidSystemPlayerId -> buildGenericIntent(context, request, uri)
            else -> buildPlayerSpecificIntent(context, request, uri, playerId)
        }

        if (intent == null) {
            return ExternalPlayerOpenResult.NoPlayerAvailable
        }

        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            ExternalPlayerOpenResult.Opened
        } catch (_: ActivityNotFoundException) {
            ExternalPlayerOpenResult.NoPlayerAvailable
        } catch (_: Throwable) {
            ExternalPlayerOpenResult.Failed
        }
    }

    actual fun buildIntent(
        request: ExternalPlayerPlaybackRequest,
        playerId: String?,
    ): ExternalPlayerIntentResult {
        val context = appContext ?: return ExternalPlayerIntentResult.Failed
        val uri = request.sourceUrl.toExternalPlaybackUri(context)
            ?: return ExternalPlayerIntentResult.Failed

        val intent = when (playerId) {
            null, AndroidSystemPlayerId -> buildGenericIntent(context, request, uri)
            else -> buildPlayerSpecificIntent(context, request, uri, playerId)
        }

        return if (intent != null) {
            ExternalPlayerIntentResult.Success(intent)
        } else {
            ExternalPlayerIntentResult.Failed
        }
    }

    private fun buildPlayerSpecificIntent(
        context: Context,
        request: ExternalPlayerPlaybackRequest,
        uri: Uri,
        playerId: String,
    ): Intent? {
        val spec = androidExternalPlayerSpecs.firstOrNull { it.id == playerId }
            ?: return null

        // Verify the player is actually installed
        val installedPackage = spec.packageNames.firstOrNull { pkg ->
            try {
                context.packageManager.getPackageInfo(pkg, 0)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
        if (installedPackage == null) {
            return null
        }

        return buildBaseIntent(context, request, uri).apply {
            setPackage(installedPackage)
            applyPlayerSpecificExtras(this, request, installedPackage)
        }
    }

    private fun applyPlayerSpecificExtras(
        intent: Intent,
        request: ExternalPlayerPlaybackRequest,
        packageName: String,
    ) {
        val displayTitle = request.buildPlayerTitle(includeEpisodeTitle = true)
        val resumePos = request.resumePositionMs.toInt()
        val resumePosLong = request.resumePositionMs.toLong()

        when (packageName) {
            "dev.anilbeesetti.nextplayer" -> {
                // NextPlayer
                intent.putExtra("position", resumePos)
                intent.putExtra("return_result", true)
            }
            "com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro" -> {
                // MX Player
                intent.putExtra("position", resumePos)
                intent.putExtra("return_result", true)
            }
            "org.videolan.vlc", "org.videolan.vlc.debug" -> {
                // VLC
                intent.putExtra("from_start", false)
                intent.putExtra("title", displayTitle)
                intent.putExtra("position", resumePosLong)
                request.subtitles?.firstOrNull()?.url?.let { intent.putExtra("subtitles_location", it) }
            }
            "com.vimu.player" -> {
                // Vimu Player
                intent.putExtra("forcename", displayTitle)
                intent.putExtra("startfrom", resumePos)
                intent.putExtra("forceresume", true)
                request.subtitles?.firstOrNull()?.url?.let { intent.putExtra("forcedsrt", it) }
            }
            "is.xyz.mpv", "com.github.ksoichiro.mpv" -> {
                // mpv-android
                intent.putExtra("position", resumePos)
                intent.putExtra("return_result", true)
            }
            "com.jeffmony.justplayer", "com.jeffmony.justplayer.debug" -> {
                // Just Player
                intent.putExtra("position", resumePos)
                request.subtitles?.let { subs ->
                    intent.putExtra("subtitle_uri", subs.map { it.url }.toTypedArray())
                    intent.putExtra("subtitle_name", subs.map { it.name }.toTypedArray())
                }
            }
            "com.nova.video.player" -> {
                // Nova Video Player
                intent.putExtra("position", resumePos)
            }
            "org.xbmc.kodi" -> {
                // Kodi
                intent.putExtra("position", resumePos)
            }
            "com.plexapp.android" -> {
                // Plex - no specific extras needed
            }
            "org.jellyfin.androidtv", "com.daedalic.jellyfin" -> {
                // Jellyfin - no specific extras needed
            }
        }
    }

    private fun buildGenericIntent(
        context: Context,
        request: ExternalPlayerPlaybackRequest,
        uri: Uri,
    ): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, request.sourceUrl.videoMimeType())
        addCategory(Intent.CATEGORY_DEFAULT)
        if (uri.scheme.equals("content", ignoreCase = true)) {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        // Title extras
        val displayTitle = request.buildPlayerTitle(includeEpisodeTitle = true)
        putExtra(Intent.EXTRA_TITLE, displayTitle)
        putExtra("title", displayTitle)
        putExtra("forcename", displayTitle) // Vimu Player

        // Resume position extras (broadcast to all known players)
        if (request.resumePositionMs > 0L) {
            putExtra("position", request.resumePositionMs.toInt())   // MX Player / Just Player / mpv
            putExtra("startfrom", request.resumePositionMs.toInt()) // Vimu Player
            putExtra("forceresume", true)                           // Vimu: enable resume for network streams
            putExtra("from_start", false)                           // VLC: don't force start from beginning
        }

        // Request that the player returns result with position/duration.
        // Required by MX Player; harmless for other players.
        putExtra("return_result", true)

        // Episode/movie skip segments
        request.skipSegmentsJson?.let { putExtra("skip_segments", it) }

        // Headers
        if (request.sourceHeaders.isNotEmpty()) {
            val headerArray = request.sourceHeaders.entries
                .map { "${it.key}: ${it.value}" }
                .toTypedArray()
            putExtra("headers", headerArray)
        }

        // Subtitle extras (broadcast to all known players)
        val subtitles = request.subtitles
        if (!subtitles.isNullOrEmpty()) {
            val subtitleUris = subtitles.map { Uri.parse(it.url) }.toTypedArray()
            val subtitleNames = subtitles.map { it.name }.toTypedArray()
            val subtitleFilenames = subtitles.map { "${it.lang}_${it.name}.srt" }.toTypedArray()

            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val clipData = android.content.ClipData(
                "subtitles",
                arrayOf("application/x-subrip", "text/vtt"),
                android.content.ClipData.Item(subtitleUris.first())
            )
            subtitleUris.drop(1).forEach { subtitleUri ->
                clipData.addItem(android.content.ClipData.Item(subtitleUri))
            }
            setClipData(clipData)

            // MX Player / mpv-android / Nova
            putExtra("subs", subtitleUris)
            putExtra("subs.name", subtitleNames)
            putExtra("subs.filename", subtitleFilenames)
            putExtra("subs.enable", arrayOf(subtitleUris.first()))

            // Just Player
            putExtra("subtitle_uri", subtitleUris)
            putExtra("subtitle_name", subtitleNames)

            // VLC (single subtitle — use first one)
            putExtra("subtitles_location", subtitleUris.first())

            // Vimu Player
            putExtra("forcedsrt", subtitles.first().url)
        }
    }

    private fun buildBaseIntent(
        context: Context,
        request: ExternalPlayerPlaybackRequest,
        uri: Uri,
    ): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, request.sourceUrl.videoMimeType())
        addCategory(Intent.CATEGORY_DEFAULT)
        if (uri.scheme.equals("content", ignoreCase = true)) {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        // Common title
        val displayTitle = request.buildPlayerTitle(includeEpisodeTitle = true)
        putExtra(Intent.EXTRA_TITLE, displayTitle)
        putExtra("title", displayTitle)
    }
}

private fun String.toExternalPlaybackUri(context: Context): Uri? {
    val trimmed = trim()
    if (trimmed.isBlank()) return null
    if (!trimmed.startsWith("file:", ignoreCase = true)) {
        return Uri.parse(trimmed)
    }

    val localFile = runCatching { File(URI(trimmed)) }.getOrNull() ?: return Uri.parse(trimmed)
    return runCatching {
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            localFile,
        )
    }.getOrNull()
}

private fun String.videoMimeType(): String {
    val normalized = substringBefore('?').substringBefore('#').lowercase()
    return when {
        normalized.endsWith(".m3u8") -> "application/x-mpegURL"
        normalized.endsWith(".mpd") -> "application/dash+xml"
        normalized.endsWith(".mkv") -> "video/x-matroska"
        normalized.endsWith(".webm") -> "video/webm"
        normalized.endsWith(".avi") -> "video/x-msvideo"
        normalized.endsWith(".mov") -> "video/quicktime"
        else -> "video/*"
    }
}