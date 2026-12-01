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
    val buildIntent: (Context, ExternalPlayerPlaybackRequest, Uri) -> Intent,
)

private val androidExternalPlayerSpecs = listOf(
    // NextPlayer (user requested)
    AndroidExternalPlayerSpec(
        id = "nextplayer",
        name = "NextPlayer",
        packageNames = listOf("dev.anilbeesetti.nextplayer"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                setPackage("dev.anilbeesetti.nextplayer")
                // NextPlayer supports standard Android intent extras
                putExtra("position", request.resumePositionMs.toInt())
                putExtra("return_result", true)
            }
        },
    ),
    // MX Player (Free / Pro)
    AndroidExternalPlayerSpec(
        id = "mx_player",
        name = "MX Player",
        packageNames = listOf("com.mxtech.videoplayer.ad", "com.mxtech.videoplayer.pro"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                // Try free first, then pro
                packageNames.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
                    ?.let { setPackage(it) }
                // MX Player specific extras
                putExtra("position", request.resumePositionMs.toInt())
                putExtra("return_result", true)
            }
        },
    ),
    // VLC
    AndroidExternalPlayerSpec(
        id = "vlc",
        name = "VLC",
        packageNames = listOf("org.videolan.vlc", "org.videolan.vlc.debug"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                packageNames.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
                    ?.let { setPackage(it) }
                // VLC specific extras
                putExtra("from_start", false)
                putExtra("title", request.buildPlayerTitle(includeEpisodeTitle = true))
                putExtra("position", request.resumePositionMs.toLong())
                putExtra("subtitles_location", request.subtitles?.firstOrNull()?.url ?: "")
            }
        },
    ),
    // Vimu Player
    AndroidExternalPlayerSpec(
        id = "vimu",
        name = "Vimu Player",
        packageNames = listOf("com.vimu.player"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                setPackage("com.vimu.player")
                // Vimu specific extras
                putExtra("forcename", request.buildPlayerTitle(includeEpisodeTitle = true))
                putExtra("startfrom", request.resumePositionMs.toInt())
                putExtra("forceresume", true)
                putExtra("forcedsrt", request.subtitles?.firstOrNull()?.url ?: "")
            }
        },
    ),
    // mpv-android
    AndroidExternalPlayerSpec(
        id = "mpv_android",
        name = "mpv-android",
        packageNames = listOf("is.xyz.mpv", "com.github.ksoichiro.mpv"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                packageNames.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
                    ?.let { setPackage(it) }
                // mpv-android specific extras
                putExtra("position", request.resumePositionMs.toInt())
                putExtra("return_result", true)
            }
        },
    ),
    // Just Player
    AndroidExternalPlayerSpec(
        id = "just_player",
        name = "Just Player",
        packageNames = listOf("com.jeffmony.justplayer", "com.jeffmony.justplayer.debug"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                packageNames.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
                    ?.let { setPackage(it) }
                // Just Player specific extras
                putExtra("position", request.resumePositionMs.toInt())
                putExtra("subtitle_uri", request.subtitles?.map { it.url }.toTypedArray())
                putExtra("subtitle_name", request.subtitles?.map { it.name }.toTypedArray())
            }
        },
    ),
    // Nova Video Player
    AndroidExternalPlayerSpec(
        id = "nova",
        name = "Nova Video Player",
        packageNames = listOf("com.nova.video.player"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                setPackage("com.nova.video.player")
                putExtra("position", request.resumePositionMs.toInt())
            }
        },
    ),
    // Kodi
    AndroidExternalPlayerSpec(
        id = "kodi",
        name = "Kodi",
        packageNames = listOf("org.xbmc.kodi"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                setPackage("org.xbmc.kodi")
                putExtra("position", request.resumePositionMs.toInt())
            }
        },
    ),
    // Plex
    AndroidExternalPlayerSpec(
        id = "plex",
        name = "Plex",
        packageNames = listOf("com.plexapp.android"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                setPackage("com.plexapp.android")
            }
        },
    ),
    // Jellyfin
    AndroidExternalPlayerSpec(
        id = "jellyfin",
        name = "Jellyfin",
        packageNames = listOf("org.jellyfin.androidtv", "com.daedalic.jellyfin"),
        buildIntent = { context, request, uri ->
            buildBaseIntent(context, request, uri).apply {
                packageNames.firstOrNull { context.packageManager.getLaunchIntentForPackage(it) != null }
                    ?.let { setPackage(it) }
            }
        },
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
            else -> {
                val spec = androidExternalPlayerSpecs.firstOrNull { it.id == playerId }
                    ?: return ExternalPlayerOpenResult.NotConfigured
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
                    return ExternalPlayerOpenResult.NoPlayerAvailable
                }
                spec.buildIntent(context, request, uri)
            }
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
            else -> {
                val spec = androidExternalPlayerSpecs.firstOrNull { it.id == playerId }
                    ?: return ExternalPlayerIntentResult.NotConfigured
                val installedPackage = spec.packageNames.firstOrNull { pkg ->
                    try {
                        context.packageManager.getPackageInfo(pkg, 0)
                        true
                    } catch (_: PackageManager.NameNotFoundException) {
                        false
                    }
                }
                if (installedPackage == null) {
                    return ExternalPlayerIntentResult.Failed
                }
                spec.buildIntent(context, request, uri)
            }
        }

        return ExternalPlayerIntentResult.Success(intent)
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