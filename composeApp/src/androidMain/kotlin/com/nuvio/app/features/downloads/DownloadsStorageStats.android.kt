package com.nuvio.app.features.downloads

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import java.io.File

actual object DownloadsStoragePlatform {
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

    private var appContext: Context? = null
    fun initialize(context: Context) { appContext = context.applicationContext }

    actual fun getDeviceStorageStats(): DeviceStorageStats {
        val context = appContext ?: return DeviceStorageStats(0L, 0L)
        DownloadsSettingsRepository.ensureLoaded()
        val location = DownloadsSettingsRepository.downloadLocationUri.value
        val directory = if (location.isNullOrBlank()) context.filesDir else customLocationVolume(context, location)
        directory ?: return DeviceStorageStats(0L, 0L)
        return runCatching {
            val stat = StatFs(directory.path)
            DeviceStorageStats(
                totalBytes = stat.totalBytes.coerceAtLeast(0L),
                freeBytes = stat.availableBytes.coerceAtLeast(0L),
            )
        }.getOrElse { DeviceStorageStats(0L, 0L) }
    }

    private fun customLocationVolume(context: Context, location: String): File? = runCatching {
        val treeUri = Uri.parse(location)
        if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY) return@runCatching null
        val volumeId = DocumentsContract.getTreeDocumentId(treeUri).substringBefore(':')
        if (volumeId.equals("primary", ignoreCase = true)) return@runCatching Environment.getExternalStorageDirectory()
        val storageManager = context.getSystemService(StorageManager::class.java)
        val volumeDirectory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            storageManager?.storageVolumes
                ?.firstOrNull { it.uuid.equals(volumeId, ignoreCase = true) }
                ?.directory
        } else {
            null
        }
        volumeDirectory ?: File("/storage/$volumeId").takeIf { it.exists() }
    }.getOrNull()
}
