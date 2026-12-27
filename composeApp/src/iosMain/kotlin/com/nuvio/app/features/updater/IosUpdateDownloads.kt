@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nuvio.app.features.updater

import com.nuvio.app.core.logging.InAppLogger
import com.nuvio.app.features.downloads.IosDownloadDelegate
import com.nuvio.app.features.downloads.IosDownloadResult
import com.nuvio.app.features.settings.settingsConfigTopViewController
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_download_failed
import nuvio.composeapp.generated.resources.updates_download_failed_http
import nuvio.composeapp.generated.resources.updates_downloaded_file_missing
import nuvio.composeapp.generated.resources.updates_install_failed
import org.jetbrains.compose.resources.getString
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSFileManager
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.popoverPresentationController

private const val UpdatesFolderName = "Updates"
private const val PackageSuffix = ".ipa"
private const val PartialSuffix = ".part"
private const val RequestTimeoutSeconds = 60.0
private const val MaxFailuresWithoutProgress = 3
private const val RetryDelayMs = 1_500L

internal object IosUpdateDownloads {
    private val downloadMutex = Mutex()
    private val fileManager: NSFileManager
        get() = NSFileManager.defaultManager
    private val folderPath: String
        get() = "${NSHomeDirectory().trimEnd('/')}/Documents/$UpdatesFolderName"

    fun retain(update: AppUpdate?): String? {
        val keptName = update?.let { downloadedUpdateFileName(it.assetUrl, it.assetName) }
        fileManager.contentsOfDirectoryAtPath(folderPath, null).orEmpty()
            .filterIsInstance<String>()
            .filter { name -> name.endsWith(PackageSuffix) || name.endsWith("$PackageSuffix$PartialSuffix") }
            .filterNot { name -> keptName != null && name.removeSuffix(PartialSuffix) == keptName }
            .forEach { name -> delete("$folderPath/$name") }
        if (update == null || keptName == null) return null

        val path = "$folderPath/$keptName"
        val size = fileSize(path) ?: return null
        if (update.assetSizeBytes != null && update.assetSizeBytes != size) {
            delete(path)
            return null
        }
        return path
    }

    fun delete(path: String) {
        if (fileManager.fileExistsAtPath(path)) fileManager.removeItemAtPath(path, null)
    }

    suspend fun download(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = downloadMutex.withLock {
        val backgroundTime = BackgroundTime()
        try {
            Result.success(downloadToFolder(assetUrl, downloadedUpdateFileName(assetUrl, assetName), onProgress))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            InAppLogger.warn("Updater/iOS", "download failed: ${InAppLogger.throwableSummary(error)}")
            Result.failure(error)
        } finally {
            backgroundTime.end()
        }
    }

    fun share(path: String): Result<Unit> = runCatching {
        check(fileManager.fileExistsAtPath(path)) {
            runBlocking { getString(Res.string.updates_downloaded_file_missing) }
        }
        val presenter = checkNotNull(settingsConfigTopViewController()) {
            runBlocking { getString(Res.string.updates_install_failed) }
        }
        val sheet = UIActivityViewController(
            activityItems = listOf(NSURL.fileURLWithPath(path)),
            applicationActivities = null,
        )
        sheet.popoverPresentationController?.let { popover ->
            popover.sourceView = presenter.view
            popover.sourceRect = presenter.view.bounds.useContents {
                CGRectMake(size.width / 2.0, size.height / 2.0, 1.0, 1.0)
            }
            popover.permittedArrowDirections = 0uL
        }
        presenter.presentViewController(sheet, animated = true, completion = null)
    }

    private suspend fun downloadToFolder(
        assetUrl: String,
        fileName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): String {
        createFolder()
        val path = "$folderPath/$fileName"
        if (fileSize(path) != null) return path

        val partialPath = "$path$PartialSuffix"
        var failures = 0
        while (true) {
            val resumeFrom = fileSize(partialPath) ?: 0L
            val result = try {
                request(assetUrl, partialPath, resumeFrom, onProgress)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val advanced = (fileSize(partialPath) ?: 0L) > resumeFrom
                failures = if (advanced) 0 else failures + 1
                if (failures >= MaxFailuresWithoutProgress) throw error
                InAppLogger.info("Updater/iOS", "download interrupted at ${fileSize(partialPath) ?: 0L}, retrying")
                delay(RetryDelayMs)
                continue
            }
            if (result.statusCode == 416 && resumeFrom > 0L) {
                delete(partialPath)
                continue
            }
            if (result.statusCode !in 200..299) {
                error(getString(Res.string.updates_download_failed_http, result.statusCode))
            }
            val expectedSize = result.contentLength.takeIf { result.statusCode != 206 }
            if (expectedSize != null && fileSize(partialPath) != expectedSize) {
                delete(partialPath)
                error(getString(Res.string.updates_download_failed))
            }
            break
        }

        if (!fileManager.moveItemAtPath(partialPath, toPath = path, error = null)) {
            error(getString(Res.string.updates_download_failed))
        }
        InAppLogger.info("Updater/iOS", "downloaded $fileName bytes=${fileSize(path) ?: 0L}")
        return path
    }

    private suspend fun request(
        assetUrl: String,
        partialPath: String,
        resumeFrom: Long,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): IosDownloadResult {
        val request = NSMutableURLRequest(
            uRL = NSURL(string = assetUrl),
            cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
            timeoutInterval = RequestTimeoutSeconds,
        )
        request.setHTTPMethod("GET")
        if (resumeFrom > 0L) request.setValue("bytes=$resumeFrom-", forHTTPHeaderField = "Range")

        val delegate = IosDownloadDelegate(
            attemptedRangeRequest = resumeFrom > 0L,
            resumeFromBytes = resumeFrom,
            tempPath = partialPath,
            onProgress = { downloadedBytes, totalBytes -> runCatching { onProgress(downloadedBytes, totalBytes) } },
        )
        val session = NSURLSession.sessionWithConfiguration(
            configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration(),
            delegate = delegate,
            delegateQueue = NSOperationQueue().apply { maxConcurrentOperationCount = 1 },
        )
        val task = session.dataTaskWithRequest(request)
        task.resume()
        return try {
            delegate.awaitCompletion()
        } catch (error: CancellationException) {
            delegate.stopWriting()
            task.cancel()
            throw error
        } finally {
            session.finishTasksAndInvalidate()
        }
    }

    private fun createFolder() {
        fileManager.createDirectoryAtPath(
            path = folderPath,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        NSURL.fileURLWithPath(folderPath)
            .setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    }

    private fun fileSize(path: String): Long? =
        (fileManager.attributesOfItemAtPath(path, error = null)?.get("NSFileSize") as? Number)?.toLong()
}

private class BackgroundTime {
    private var taskId = UIBackgroundTaskInvalid

    init {
        taskId = UIApplication.sharedApplication.beginBackgroundTaskWithName("NuvioUpdateDownload") { end() }
    }

    fun end() {
        val current = taskId
        if (current == UIBackgroundTaskInvalid) return
        taskId = UIBackgroundTaskInvalid
        UIApplication.sharedApplication.endBackgroundTask(current)
    }
}
