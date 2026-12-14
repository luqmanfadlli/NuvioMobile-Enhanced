package com.nuvio.app.features.downloads

import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSLock
import platform.Foundation.NSURLSessionTaskTransactionMetrics
import platform.Foundation.NSURLSessionTaskMetrics
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIBackgroundTaskInvalid
import kotlinx.atomicfu.locks.synchronized
import kotlinx.atomicfu.locks.SynchronizedObject
import com.nuvio.app.core.logging.InAppLogger
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.download_failed
import nuvio.composeapp.generated.resources.downloads_error_finalize_file_failed
import nuvio.composeapp.generated.resources.downloads_error_open_partial_file_failed
import nuvio.composeapp.generated.resources.downloads_error_partial_file_not_open
import nuvio.composeapp.generated.resources.downloads_error_write_partial_file_failed
import nuvio.composeapp.generated.resources.network_request_failed_http
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSData
import platform.Foundation.NSURLErrorCancelled
import platform.Foundation.NSURLErrorDomain
import platform.Foundation.NSURLSessionDownloadTaskResumeData
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDownloadDelegateProtocol
import platform.Foundation.NSURLSessionDownloadTask
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionTask
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.valueForHTTPHeaderField
import platform.UIKit.UIApplication
import platform.posix.FILE
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

private const val BACKGROUND_SESSION_IDENTIFIER = "com.nuvio.app.downloads"
private const val DOWNLOAD_RESOURCE_TIMEOUT_SECONDS = 24.0 * 60.0 * 60.0
private const val LEGACY_DOWNLOAD_REQUEST_TIMEOUT_SECONDS = 60.0
private const val TORRENT_DOWNLOAD_REQUEST_TIMEOUT_SECONDS = 5.0 * 60.0
private const val PROGRESS_MIN_INTERVAL_SECONDS = 0.5
private const val PROGRESS_MIN_BYTE_DELTA = 512L * 1024L

private val backgroundSessionCompletionHandlers = mutableMapOf<String, () -> Unit>()

/**
 * Addon subtitles are fetched alongside the video. The download itself runs on a background
 * NSURLSession with no coroutine of its own, so the subtitle fetch gets a scope here and is
 * tracked per download so cancelling the download cancels it too.
 */
private val subtitlePreparationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private val subtitlePreparationJobs = mutableMapOf<String, Job>()

@OptIn(ExperimentalForeignApi::class)
private fun prepareDownloadSubtitles(downloadId: String, request: DownloadPlatformRequest) {
    subtitlePreparationJobs.remove(downloadId)?.cancel()
    val destinationUri = resolveDownloadsBaseDirectory().withAccess { downloadsDirectory ->
        NSURL.fileURLWithPath("$downloadsDirectory/${request.destinationFileName}").absoluteString
    } ?: return
    val job = subtitlePreparationScope.launch {
        try {
            DownloadSubtitles.prepare(request.item, destinationUri)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // Bundled subtitles are best effort; never fail the video download over them.
        }
    }
    subtitlePreparationJobs[downloadId] = job
    job.invokeOnCompletion { subtitlePreparationJobs.remove(downloadId) }
}

private fun cancelDownloadSubtitles(downloadId: String) {
    subtitlePreparationJobs.remove(downloadId)?.cancel()
}

fun handleDownloadsBackgroundEvents(
    identifier: String,
    completionHandler: () -> Unit,
) {
    backgroundSessionCompletionHandlers[identifier] = completionHandler
    IosBackgroundDownloadCoordinator.ensureSessionCreated()
}

private val hybridHandlesLock = SynchronizedObject()
private val hybridHandles = mutableMapOf<String, HybridDownloadsTaskHandle>()
private var downloadsBackgroundTaskId: ULong = UIBackgroundTaskInvalid

private fun registerHybridHandle(handle: HybridDownloadsTaskHandle) {
    synchronized(hybridHandlesLock) { hybridHandles[handle.downloadId] = handle }
}

private fun unregisterHybridHandle(handle: HybridDownloadsTaskHandle) {
    synchronized(hybridHandlesLock) {
        if (hybridHandles[handle.downloadId] === handle) hybridHandles.remove(handle.downloadId)
    }
}

private fun handlesRunningInApp(): List<HybridDownloadsTaskHandle> =
    synchronized(hybridHandlesLock) { hybridHandles.values.filter { it.isRunningInApp } }

fun pauseDownloadsForAppBackground() {
    if (handlesRunningInApp().isEmpty()) return
    if (backgroundDownloadsEnabled()) {
        handOffInAppDownloadsNow()
        return
    }
    if (downloadsBackgroundTaskId != UIBackgroundTaskInvalid) return
    val application = UIApplication.sharedApplication
    val taskId = application.beginBackgroundTaskWithName("NuvioDownloadsHandoff") {
        moveInAppDownloadsOffForSuspension()
        endDownloadsBackgroundTask()
    }
    if (taskId == UIBackgroundTaskInvalid) {
        moveInAppDownloadsOffForSuspension()
        return
    }
    downloadsBackgroundTaskId = taskId
}

private fun handOffInAppDownloadsNow() {
    val application = UIApplication.sharedApplication
    var taskId = UIBackgroundTaskInvalid
    taskId = application.beginBackgroundTaskWithName("NuvioDownloadsHandoffNow") {
        if (taskId != UIBackgroundTaskInvalid) application.endBackgroundTask(taskId)
        taskId = UIBackgroundTaskInvalid
    }
    val handles = handlesRunningInApp()
    InAppLogger.info("Downloads/iOS", "App entered background, handing off ${handles.size} in-app download(s)")
    handles.forEach { it.handOffToBackgroundSession() }
    if (taskId != UIBackgroundTaskInvalid) application.endBackgroundTask(taskId)
    taskId = UIBackgroundTaskInvalid
}

private var appLifecycleObserversInstalled = false

private fun ensureAppLifecycleObservers() {
    if (appLifecycleObserversInstalled) return
    appLifecycleObserversInstalled = true
    val center = NSNotificationCenter.defaultCenter
    center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ ->
        pauseDownloadsForAppBackground()
    }
    center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ ->
        resumeDownloadsForAppForeground()
    }
}

fun resumeDownloadsForAppForeground() {
    endDownloadsBackgroundTask()
}

private fun endDownloadsBackgroundTask() {
    val taskId = downloadsBackgroundTaskId
    if (taskId == UIBackgroundTaskInvalid) return
    downloadsBackgroundTaskId = UIBackgroundTaskInvalid
    UIApplication.sharedApplication.endBackgroundTask(taskId)
}

private fun moveInAppDownloadsOffForSuspension() {
    val handles = handlesRunningInApp()
    if (handles.isEmpty()) return
    if (backgroundDownloadsEnabled()) {
        handles.forEach { it.handOffToBackgroundSession() }
    } else {
        DownloadsRepository.pauseActiveDownloads()
    }
}

private fun backgroundDownloadsEnabled(): Boolean {
    DownloadsSettingsRepository.ensureLoaded()
    return DownloadsSettingsRepository.backgroundDownloads.value
}

private fun hasResumeData(fileName: String): Boolean =
    NSFileManager.defaultManager.fileExistsAtPath(resumeDataPath(fileName, cellular = true)) ||
        NSFileManager.defaultManager.fileExistsAtPath(resumeDataPath(fileName, cellular = false))

@OptIn(ExperimentalForeignApi::class)
internal actual object DownloadsPlatformDownloader {
    // A running task's bytes live only in its resume data, which carries the task's cellular rule.
    // So a transfer started under Wi-Fi-only stays Wi-Fi-only until it finishes, even after mobile
    // data is allowed; restarting it under the new rule would discard its progress.
    actual val restartKeepsProgress: Boolean
        get() = true

    actual fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String) -> Unit,
        onPaused: () -> Unit,
        onQueued: () -> Unit,
    ): DownloadsTaskHandle {
        ensureAppLifecycleObservers()
        prepareDownloadSubtitles(request.item.id, request)
        lateinit var handle: HybridDownloadsTaskHandle
        val callbacks = DownloadCallbacks(
            onProgress = onProgress,
            onSuccess = { uri, total ->
                unregisterHybridHandle(handle)
                onSuccess(uri, total)
            },
            onFailure = { message ->
                unregisterHybridHandle(handle)
                onFailure(message)
            },
        )
        handle = HybridDownloadsTaskHandle(request.item.id, request, callbacks)
        registerHybridHandle(handle)
        val continueInBackgroundSession = request.item.torrentSource == null &&
            (IosBackgroundDownloadCoordinator.isTracking(request.item.id) || hasResumeData(request.destinationFileName))
        if (continueInBackgroundSession) {
            IosBackgroundDownloadCoordinator.startOrResume(
                downloadId = request.item.id,
                request = request,
                rangeStart = null,
                callbacks = callbacks,
            )
        } else {
            handle.startInApp()
        }
        return handle
    }

    actual fun restoreItem(item: DownloadItem): DownloadItem =
        if (item.status == DownloadStatus.Downloading) {
            item.copy(status = DownloadStatus.Paused, errorMessage = null)
        } else {
            item
        }

    actual fun pauseRestoredItem(item: DownloadItem) = Unit

    actual fun clearUnfinishedTransfers() = Unit

    actual fun removeFile(localFileUri: String?): Boolean {
        if (localFileUri.isNullOrBlank()) return false
        return resolveDownloadsBaseDirectory().withAccess { downloadsDirectory ->
            val path = localFileUri.toLocalPath() ?: return@withAccess false
            if (NSFileManager.defaultManager.fileExistsAtPath(path)) {
                return@withAccess removePathIfExists(path)
            }

            val fileName = path.substringAfterLast('/').takeIf { it.isNotBlank() } ?: return@withAccess false
            removePathIfExists("$downloadsDirectory/$fileName")
        }
    }

    actual fun removePartialFile(destinationFileName: String): Boolean =
        resolveDownloadsBaseDirectory().withAccess { downloadsDirectory ->
            val destinationPath = "$downloadsDirectory/$destinationFileName"
            NSURL.fileURLWithPath(destinationPath).absoluteString?.let { uri ->
                DownloadSubtitleStorage(uri).remove()
            }
            IosBackgroundDownloadCoordinator.discardResumeData(destinationFileName)
            removePathIfExists("$destinationPath.part")
        }

    actual fun resolveLocalFileUri(localFileUri: String?, destinationFileName: String): String? =
        resolveDownloadsBaseDirectory().withAccess { downloadsDirectory ->
            localFileUri?.toLocalPath()
                ?.takeIf { NSFileManager.defaultManager.fileExistsAtPath(it) }
                ?.let { path ->
                    return@withAccess NSURL.fileURLWithPath(path).absoluteString ?: "file://$path"
                }

            val fileName = destinationFileName.trim().takeIf { it.isNotBlank() }
                ?: localFileUri?.toLocalPath()?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: return@withAccess null
            val currentPath = "$downloadsDirectory/$fileName"
            if (NSFileManager.defaultManager.fileExistsAtPath(currentPath)) {
                NSURL.fileURLWithPath(currentPath).absoluteString ?: "file://$currentPath"
            } else {
                null
            }
        }

    actual fun openDownloadsDirectory(): Boolean =
        resolveDownloadsBaseDirectory().withAccess { downloadsDirectory ->
            val fileUrl = NSURL.fileURLWithPath(downloadsDirectory).absoluteString
                ?.takeIf { it.startsWith("file://") }
                ?: return@withAccess false
            val url = NSURL(string = "shareddocuments://" + fileUrl.removePrefix("file://"))
            val application = UIApplication.sharedApplication
            if (!application.canOpenURL(url)) return@withAccess false

            application.openURL(
                url = url,
                options = emptyMap<Any?, Any>(),
                completionHandler = null,
            )
            true
        }
}

private class HybridDownloadsTaskHandle(
    val downloadId: String,
    private val request: DownloadPlatformRequest,
    private val callbacks: DownloadCallbacks,
) : DownloadsTaskHandle {
    private var inApp: LegacyDownloadsTaskHandle? = null

    val isRunningInApp: Boolean
        get() = inApp != null

    val isTorrent: Boolean
        get() = request.item.torrentSource != null

    fun startInApp() {
        inApp = startLegacyDownload(request, callbacks.onProgress, callbacks.onSuccess, callbacks.onFailure)
    }

    fun handOffToBackgroundSession() {
        if (isTorrent) {
            DownloadsRepository.pauseDownload(downloadId)
            return
        }
        val current = inApp ?: return
        inApp = null
        current.stopForHandoff()
        InAppLogger.info("Downloads/iOS", "Continuing download $downloadId in the background session")
        IosBackgroundDownloadCoordinator.startOrResume(
            downloadId = downloadId,
            request = request,
            rangeStart = null,
            callbacks = callbacks,
        )
    }

    override fun cancel() {
        unregisterHybridHandle(this)
        cancelDownloadSubtitles(downloadId)
        inApp?.cancel()
        inApp = null
        IosBackgroundDownloadCoordinator.cancelDownload(downloadId)
    }
}

private class DownloadCallbacks(
    val onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    val onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
    val onFailure: (message: String) -> Unit,
)

/** Bookkeeping for one in-flight NSURLSessionDownloadTask, alive only as long as this process is. */
private class ActiveDownload(
    val request: DownloadPlatformRequest,
    val taskIdentifier: ULong,
    var callbacks: DownloadCallbacks?,
    /** The cellular rule this transfer runs under; resume data keeps it. */
    val allowsCellular: Boolean,
    val resumedFromData: Boolean = false,
    var retriedWithoutRange: Boolean = false,
    var deliberatelyCancelled: Boolean = false,
    var lastProgressBytes: Long = -1L,
    var lastProgressTimestampSeconds: Double = 0.0,
)

@OptIn(ExperimentalForeignApi::class)
private val IosBackgroundDownloadCoordinator: IosBackgroundDownloadCoordinatorImpl by lazy {
    IosBackgroundDownloadCoordinatorImpl()
}

@OptIn(ExperimentalForeignApi::class)
private class IosBackgroundDownloadCoordinatorImpl : NSObject(), NSURLSessionDownloadDelegateProtocol {

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didFinishCollectingMetrics: NSURLSessionTaskMetrics,
    ) {
        logDownloadTransferMetrics("background", task, didFinishCollectingMetrics)
    }

    private var session: NSURLSession? = null
    private val activeDownloads = mutableMapOf<String, ActiveDownload>()
    private val tasksByDownloadId = mutableMapOf<String, NSURLSessionDownloadTask>()

    private val pendingPauses = mutableMapOf<String, PendingPause>()

    private class PendingPause(val fileName: String) {
        var discard: Boolean = false
        var deferredStart: (() -> Unit)? = null
    }

    fun ensureSessionCreated(): NSURLSession {
        session?.let { return it }
        val configuration = NSURLSessionConfiguration.backgroundSessionConfigurationWithIdentifier(
            BACKGROUND_SESSION_IDENTIFIER,
        ).apply {
            timeoutIntervalForResource = DOWNLOAD_RESOURCE_TIMEOUT_SECONDS
            allowsCellularAccess = true // Each request carries the Wi-Fi-only rule; the session is created once.
            sessionSendsLaunchEvents = true
        }
        val created = NSURLSession.sessionWithConfiguration(
            configuration = configuration,
            delegate = this,
            delegateQueue = NSOperationQueue().apply { maxConcurrentOperationCount = 1 },
        )
        session = created
        return created
    }

    fun startOrResume(
        downloadId: String,
        request: DownloadPlatformRequest,
        rangeStart: Long?,
        callbacks: DownloadCallbacks?,
    ) {
        val existing = activeDownloads[downloadId]
        if (existing != null) {
            existing.callbacks = callbacks ?: existing.callbacks
            return
        }

        pendingPauses[downloadId]?.let { pending ->
            pending.deferredStart = { startOrResume(downloadId, request, rangeStart, callbacks) }
            return
        }

        if (rangeStart == null) {
            val resumed = takeResumeData(request.destinationFileName)
            if (resumed != null) {
                val (resumeData, allowsCellular) = resumed
                val task = ensureSessionCreated().downloadTaskWithResumeData(resumeData)
                task.taskDescription = downloadId
                activeDownloads[downloadId] = ActiveDownload(
                    request = request,
                    taskIdentifier = task.taskIdentifier,
                    callbacks = callbacks,
                    allowsCellular = allowsCellular,
                    resumedFromData = true,
                )
                tasksByDownloadId[downloadId] = task
                task.resume()
                return
            }
        } else {
            removeResumeData(request.destinationFileName)
        }

        val base = resolveDownloadsBaseDirectory()
        val started = base.scopedUrl?.startAccessingSecurityScopedResource() ?: false
        try {
            val tempPath = "${base.path}/${request.destinationFileName}.part"
            val resumeFromBytes = rangeStart ?: fileSizeOrNull(tempPath)?.coerceAtLeast(0L) ?: 0L

            val nativeRequest = buildRequest(request, rangeStart = resumeFromBytes.takeIf { it > 0L })
            val task = ensureSessionCreated().downloadTaskWithRequest(nativeRequest)
            task.taskDescription = downloadId

            activeDownloads[downloadId] = ActiveDownload(
                request = request,
                taskIdentifier = task.taskIdentifier,
                callbacks = callbacks,
                allowsCellular = nativeRequest.allowsCellularAccess,
            )
            tasksByDownloadId[downloadId] = task
            callbacks?.onProgress?.invoke(resumeFromBytes, null)
            task.resume()
        } finally {
            if (started) base.scopedUrl?.stopAccessingSecurityScopedResource()
        }
    }

    fun cancelDownload(downloadId: String) {
        val active = activeDownloads.remove(downloadId)
        active?.deliberatelyCancelled = true
        val task = tasksByDownloadId.remove(downloadId) ?: return
        val fileName = active?.request?.destinationFileName
        if (fileName == null) {
            task.cancel()
            return
        }

        val pending = PendingPause(fileName)
        pendingPauses[downloadId] = pending
        task.cancelByProducingResumeData { resumeData ->
            dispatch_async(dispatch_get_main_queue()) {
                if (pendingPauses[downloadId] === pending) pendingPauses.remove(downloadId)
                if (resumeData != null && !pending.discard) {
                    writeResumeData(fileName, resumeData, active?.allowsCellular ?: mobileDataAllowed())
                }
                pending.deferredStart?.invoke()
            }
        }
    }

    fun isTracking(downloadId: String): Boolean =
        activeDownloads.containsKey(downloadId) || pendingPauses.containsKey(downloadId)

    fun discardResumeData(fileName: String) {
        pendingPauses.values
            .filter { it.fileName == fileName }
            .forEach { it.discard = true }
        removeResumeData(fileName)
    }

    private fun activeFor(task: NSURLSessionTask): Pair<String, ActiveDownload>? {
        val downloadId = task.taskDescription ?: return null
        val active = activeDownloads[downloadId] ?: return null
        if (active.taskIdentifier != task.taskIdentifier) return null
        return downloadId to active
    }

    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didResumeAtOffset: Long,
        expectedTotalBytes: Long,
    ) {
        val (downloadId, _) = activeFor(downloadTask) ?: return
        reportProgress(
            downloadId = downloadId,
            downloadedBytes = didResumeAtOffset,
            totalBytes = expectedTotalBytes.takeIf { it > 0L },
        )
    }

    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didWriteData: Long,
        totalBytesWritten: Long,
        totalBytesExpectedToWrite: Long,
    ) {
        val (downloadId, _) = activeFor(downloadTask) ?: return
        reportProgress(
            downloadId = downloadId,
            downloadedBytes = resumeOffset(downloadTask) + totalBytesWritten,
            totalBytes = totalBytesExpectedToWrite.takeIf { it > 0L }
                ?.let { resumeOffset(downloadTask) + it },
        )
    }

    override fun URLSession(
        session: NSURLSession,
        downloadTask: NSURLSessionDownloadTask,
        didFinishDownloadingToURL: NSURL,
    ) {
        val downloadId = downloadTask.taskDescription ?: return
        val active = activeFor(downloadTask)?.second
        val request = active?.request
        if (request == null) {
            runCatching { NSFileManager.defaultManager.removeItemAtPath(didFinishDownloadingToURL.path.orEmpty(), null) }
            return
        }

        val statusCode = (downloadTask.response as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 200
        val base = resolveDownloadsBaseDirectory()
        val scopedStarted = base.scopedUrl?.startAccessingSecurityScopedResource() ?: false
        try {
            val tempPath = "${base.path}/${request.destinationFileName}.part"
            val destinationPath = "${base.path}/${request.destinationFileName}"
            val requestedRange = resumeOffset(downloadTask)

            if (statusCode == 416 && !( active?.retriedWithoutRange ?: false)) {
                removePathIfExists(tempPath)
                activeDownloads.remove(downloadId)
                tasksByDownloadId.remove(downloadId)
                startOrResume(
                    downloadId = downloadId,
                    request = request,
                    rangeStart = 0L,
                    callbacks = active?.callbacks,
                ).also {
                    activeDownloads[downloadId]?.retriedWithoutRange = true
                }
                return
            }

            if (statusCode !in 200..299) {
                finishWithFailure(
                    downloadId,
                    runBlocking { getString(Res.string.network_request_failed_http, statusCode) },
                )
                return
            }

            val isPartialResume = statusCode == 206 && requestedRange > 0L
            if (!isPartialResume) {
                removePathIfExists(tempPath)
            }
            val appended = appendFile(
                fromPath = didFinishDownloadingToURL.path.orEmpty(),
                toPath = tempPath,
                append = isPartialResume,
            )
            if (!appended) {
                finishWithFailure(
                    downloadId,
                    runBlocking { getString(Res.string.downloads_error_finalize_file_failed) },
                )
                return
            }

            removePathIfExists(destinationPath)
            val moved = moveOrCopy(tempPath, destinationPath)
            if (!moved) {
                finishWithFailure(
                    downloadId,
                    runBlocking { getString(Res.string.downloads_error_finalize_file_failed) },
                )
                return
            }

            val localFileUri = NSURL.fileURLWithPath(destinationPath).absoluteString ?: "file://$destinationPath"
            val finalSize = fileSizeOrNull(destinationPath)
            val callbacks = activeDownloads.remove(downloadId)?.callbacks
            tasksByDownloadId.remove(downloadId)
            if (callbacks != null) {
                callbacks.onSuccess(localFileUri, finalSize)
            }
        } finally {
            if (scopedStarted) base.scopedUrl?.stopAccessingSecurityScopedResource()
        }
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didCompleteWithError: NSError?,
    ) {
        val (downloadId, active) = activeFor(task) ?: return
        tasksByDownloadId.remove(downloadId)
        if (didCompleteWithError == null) return
        if (active.deliberatelyCancelled) {
            activeDownloads.remove(downloadId)
            return
        }
        val isCancelled = didCompleteWithError.domain == NSURLErrorDomain &&
            didCompleteWithError.code == NSURLErrorCancelled
        if (active.resumedFromData && !isCancelled) {
            activeDownloads.remove(downloadId)
            startOrResume(downloadId, active.request, rangeStart = 0L, callbacks = active.callbacks)
            return
        }
        (didCompleteWithError.userInfo[NSURLSessionDownloadTaskResumeData] as? NSData)?.let { data ->
            writeResumeData(active.request.destinationFileName, data, active.allowsCellular)
        }
        finishWithFailure(downloadId, didCompleteWithError.localizedDescription)
    }

    override fun URLSessionDidFinishEventsForBackgroundURLSession(session: NSURLSession) {
        val identifier = session.configuration.identifier ?: return
        backgroundSessionCompletionHandlers.remove(identifier)?.invoke()
    }

    private fun finishWithFailure(downloadId: String, message: String) {
        val callbacks = activeDownloads.remove(downloadId)?.callbacks
        if (callbacks != null) {
            callbacks.onFailure(message)
        }
    }

    private fun reportProgress(downloadId: String, downloadedBytes: Long, totalBytes: Long?) {
        val active = activeDownloads[downloadId]
        val now = NSDate().timeIntervalSince1970
        val byteDelta = downloadedBytes - (active?.lastProgressBytes ?: -1L)
        val timeDelta = now - (active?.lastProgressTimestampSeconds ?: 0.0)
        val reachedEnd = totalBytes != null && downloadedBytes >= totalBytes
        if (
            active != null &&
            active.lastProgressBytes >= 0L &&
            !reachedEnd &&
            byteDelta < PROGRESS_MIN_BYTE_DELTA &&
            timeDelta < PROGRESS_MIN_INTERVAL_SECONDS
        ) {
            return
        }
        active?.lastProgressBytes = downloadedBytes
        active?.lastProgressTimestampSeconds = now

        val callbacks = active?.callbacks
        if (callbacks != null) {
            callbacks.onProgress(downloadedBytes, totalBytes)
        }
    }

    private fun resumeOffset(downloadTask: NSURLSessionDownloadTask): Long {
        val rangeHeader = downloadTask.originalRequest?.valueForHTTPHeaderField("Range") ?: return 0L
        return rangeHeader.removePrefix("bytes=").substringBefore('-').toLongOrNull() ?: 0L
    }

    private fun buildRequest(request: DownloadPlatformRequest, rangeStart: Long?): NSMutableURLRequest {
        val nativeRequest = NSMutableURLRequest(
            uRL = NSURL(string = request.sourceUrl),
            cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
            timeoutInterval = DOWNLOAD_RESOURCE_TIMEOUT_SECONDS,
        )
        nativeRequest.setHTTPMethod("GET")
        request.sourceHeaders.forEach { (key, value) -> nativeRequest.setValue(value, forHTTPHeaderField = key) }
        if (rangeStart != null && rangeStart > 0L) {
            nativeRequest.setValue("bytes=$rangeStart-", forHTTPHeaderField = "Range")
        }
        nativeRequest.setAllowsCellularAccess(mobileDataAllowed())
        return nativeRequest
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun appendFile(fromPath: String, toPath: String, append: Boolean): Boolean {
    if (!append) {
        return moveOrCopy(fromPath, toPath)
    }
    return copyByAppending(fromPath, toPath)
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun moveOrCopy(fromPath: String, toPath: String): Boolean {
    val manager = NSFileManager.defaultManager
    val moveError = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        if (manager.moveItemAtPath(fromPath, toPath, error.ptr)) return true
        error.value
    }
    InAppLogger.warn(
        "Downloads/iOS",
        "move failed from=$fromPath to=$toPath domain=${moveError?.domain} code=${moveError?.code} ${moveError?.localizedDescription}",
    )
    val copyError = memScoped {
        val error = alloc<ObjCObjectVar<NSError?>>()
        if (manager.copyItemAtPath(fromPath, toPath, error.ptr)) {
            manager.removeItemAtPath(fromPath, null)
            return true
        }
        error.value
    }
    InAppLogger.warn(
        "Downloads/iOS",
        "copy failed from=$fromPath to=$toPath domain=${copyError?.domain} code=${copyError?.code} ${copyError?.localizedDescription}",
    )
    return copyByAppending(fromPath, toPath)
}

@OptIn(ExperimentalForeignApi::class)
private fun copyByAppending(fromPath: String, toPath: String): Boolean {
    val input = fopen(fromPath, "rb") ?: return false
    val output = fopen(toPath, "ab")
    if (output == null) {
        fclose(input)
        return false
    }

    val ok = runCatching {
        val buffer = ByteArray(64 * 1024)
        buffer.usePinned { pinned ->
            while (true) {
                val read = fread(pinned.addressOf(0), 1uL, buffer.size.convert(), input).toInt()
                if (read <= 0) break
                fwrite(pinned.addressOf(0), 1uL, read.convert(), output)
            }
        }
        true
    }.getOrDefault(false)

    fclose(input)
    fclose(output)
    if (ok) {
        NSFileManager.defaultManager.removeItemAtPath(fromPath, null)
    }
    return ok
}

private data class DownloadsBaseDirectory(val path: String, val scopedUrl: NSURL?)

@OptIn(ExperimentalForeignApi::class)
private fun downloadsDirectoryPath(): String {
    val root = NSHomeDirectory().trimEnd('/')
    val path = "$root/Documents/nuvio_downloads"
    NSFileManager.defaultManager.createDirectoryAtPath(
        path = path,
        withIntermediateDirectories = true,
        attributes = null,
        error = null,
    )
    excludeFromBackupOnce(path)
    return path
}

private var downloadsExcludedFromBackup = false

/**
 * Downloads can be many GB and can be downloaded again, so they must not be part of iCloud or
 * computer backups. The flag is set on the folder and covers everything inside it, files that
 * were downloaded before this change included.
 */
@OptIn(ExperimentalForeignApi::class)
private fun excludeFromBackupOnce(path: String) {
    if (downloadsExcludedFromBackup) return
    val excluded = NSURL.fileURLWithPath(path)
        .setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
    if (excluded) downloadsExcludedFromBackup = true
}

@OptIn(ExperimentalForeignApi::class)
private fun resolveDownloadsBaseDirectory(): DownloadsBaseDirectory {
    val bookmarkBase64 = DownloadsSettingsRepository.downloadLocationUri.value
    val resolvedUrl = bookmarkBase64?.let(::resolveDownloadLocationBookmark)
    val resolvedPath = resolvedUrl?.path
    return if (resolvedUrl != null && resolvedPath != null) {
        DownloadsBaseDirectory(resolvedPath, resolvedUrl)
    } else {
        DownloadsBaseDirectory(downloadsDirectoryPath(), null)
    }
}

private fun <T> DownloadsBaseDirectory.withAccess(block: (String) -> T): T {
    val started = scopedUrl?.startAccessingSecurityScopedResource() ?: false
    try {
        return block(path)
    } finally {
        if (started) scopedUrl?.stopAccessingSecurityScopedResource()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun removePathIfExists(path: String): Boolean {
    if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return true
    return NSFileManager.defaultManager.removeItemAtPath(path, null)
}

@OptIn(ExperimentalForeignApi::class)
private fun fileSizeOrNull(path: String): Long? {
    val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, error = null)
    val value = attrs?.get("NSFileSize")
    return when (value) {
        is Long -> value
        is Number -> value.toLong()
        else -> null
    }
}

private fun String.toLocalPath(): String? {
    val value = trim()
    if (value.startsWith("file:")) {
        return NSURL(string = value).path ?: value.removePrefix("file://")
    }
    return value.takeIf { it.isNotBlank() }
}

@OptIn(ExperimentalForeignApi::class)
private fun resumeDataDirectoryPath(): String {
    val path = "${NSHomeDirectory().trimEnd('/')}/Library/Application Support/nuvio_download_resume"
    NSFileManager.defaultManager.createDirectoryAtPath(
        path = path,
        withIntermediateDirectories = true,
        attributes = null,
        error = null,
    )
    return path
}

private fun mobileDataAllowed(): Boolean {
    DownloadsSettingsRepository.ensureLoaded()
    return DownloadsSettingsRepository.allowMobileDataDownloads.value
}

// Resume data keeps the request it was created with, including its cellular rule, so it is
// filed by that rule. Wi-Fi-only data is always safe to reuse; cellular data only while allowed.
private fun resumeDataPath(fileName: String, cellular: Boolean): String =
    "${resumeDataDirectoryPath()}/$fileName${if (cellular) "" else ".wifi"}.resumedata"

private fun removeResumeData(fileName: String) {
    removePathIfExists(resumeDataPath(fileName, cellular = true))
    removePathIfExists(resumeDataPath(fileName, cellular = false))
}

@OptIn(ExperimentalForeignApi::class)
private fun writeResumeData(fileName: String, data: NSData, cellular: Boolean) {
    removeResumeData(fileName)
    data.writeToFile(resumeDataPath(fileName, cellular), atomically = true)
}

@OptIn(ExperimentalForeignApi::class)
private fun takeResumeData(fileName: String): Pair<NSData, Boolean>? {
    val candidates = if (mobileDataAllowed()) listOf(true, false) else listOf(false)
    val taken = candidates.firstNotNullOfOrNull { cellular ->
        NSData.dataWithContentsOfFile(resumeDataPath(fileName, cellular))
            ?.takeIf { it.length > 0uL }
            ?.let { it to cellular }
    }
    removeResumeData(fileName)
    return taken
}

@OptIn(ExperimentalForeignApi::class)
private fun startLegacyDownload(
    request: DownloadPlatformRequest,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
    onFailure: (message: String) -> Unit,
): LegacyDownloadsTaskHandle {
    val job = SupervisorJob()
    val scope = CoroutineScope(job + Dispatchers.Default)
    val handle = LegacyDownloadsTaskHandle(request.item.id, job)

    scope.launch {
        val base = resolveDownloadsBaseDirectory()
        val scopedStarted = base.scopedUrl?.startAccessingSecurityScopedResource() ?: false
        val destinationPath = "${base.path}/${request.destinationFileName}"
        val tempPath = "$destinationPath.part"

        suspend fun fetch(request: DownloadPlatformRequest): Long? {
            var resumeFromBytes = fileSizeOrNull(tempPath)?.coerceAtLeast(0L) ?: 0L
            var attemptedRangeRequest = resumeFromBytes > 0L
            var result = performLegacyDownloadRequest(
                request = request,
                rangeStart = if (attemptedRangeRequest) resumeFromBytes else null,
                resumeFromBytes = resumeFromBytes,
                tempPath = tempPath,
                handle = handle,
                onProgress = onProgress,
            )

            if (attemptedRangeRequest && result.statusCode == 416) {
                removePathIfExists(tempPath)
                resumeFromBytes = 0L
                attemptedRangeRequest = false
                result = performLegacyDownloadRequest(
                    request = request,
                    rangeStart = null,
                    resumeFromBytes = 0L,
                    tempPath = tempPath,
                    handle = handle,
                    onProgress = onProgress,
                )
            }

            if (result.statusCode !in 200..299) {
                error(getString(Res.string.network_request_failed_http, result.statusCode))
            }

            val isPartialResume = attemptedRangeRequest && result.statusCode == 206 && resumeFromBytes > 0L
            val totalBytes = resolveTotalBytes(
                startingBytes = if (isPartialResume) resumeFromBytes else 0L,
                isPartialResume = isPartialResume,
                contentRangeHeader = result.contentRange,
                contentLength = result.contentLength,
            )

            removePathIfExists(destinationPath)
            if (!moveOrCopy(tempPath, destinationPath)) {
                error(getString(Res.string.downloads_error_finalize_file_failed))
            }

            return totalBytes
        }

        try {
            IosBackgroundDownloadCoordinator.discardResumeData(request.destinationFileName)
            val torrentSource = request.item.torrentSource
            val totalBytes = if (torrentSource == null) {
                fetch(request)
            } else {
                transferFromTorrentStream(
                    item = request.item,
                    source = torrentSource,
                    partialBytes = { fileSizeOrNull(tempPath) ?: 0L },
                ) { streamUrl ->
                    fetch(DownloadPlatformRequest(request.item.copy(sourceUrl = streamUrl, sourceHeaders = emptyMap())))
                }
            }
            val localFileUri = NSURL.fileURLWithPath(destinationPath).absoluteString ?: "file://$destinationPath"
            onSuccess(localFileUri, totalBytes ?: fileSizeOrNull(destinationPath))
        } catch (_: CancellationException) {
            handle.cancelNativeTask()
        } catch (error: Throwable) {
            InAppLogger.warn("Downloads/iOS", "legacy download failed: ${error.message}")
            onFailure(error.message ?: getString(Res.string.download_failed))
        } finally {
            if (scopedStarted) base.scopedUrl?.stopAccessingSecurityScopedResource()
        }
    }

    return handle
}

private class LegacyDownloadsTaskHandle(
    private val downloadId: String,
    private val job: Job,
) : DownloadsTaskHandle {
    private var task: NSURLSessionTask? = null
    private var session: NSURLSession? = null
    private var delegate: IosDownloadDelegate? = null

    fun attach(task: NSURLSessionTask, session: NSURLSession, delegate: IosDownloadDelegate) {
        this.task = task
        this.session = session
        this.delegate = delegate
    }

    fun stopForHandoff() {
        delegate?.stopWriting()
        cancelNativeTask()
        job.cancel()
    }

    override fun cancel() {
        cancelDownloadSubtitles(downloadId)
        cancelNativeTask()
        job.cancel()
    }

    fun cancelNativeTask() {
        task?.cancel()
        session?.invalidateAndCancel()
        task = null
        session = null
    }
}

internal data class IosDownloadResult(
    val statusCode: Int,
    val contentRange: String?,
    val contentLength: Long?,
)

@OptIn(ExperimentalForeignApi::class)
internal class IosDownloadDelegate(
    private val attemptedRangeRequest: Boolean,
    private val resumeFromBytes: Long,
    private val tempPath: String,
    private val onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
) : NSObject(), NSURLSessionDataDelegateProtocol {

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didFinishCollectingMetrics: NSURLSessionTaskMetrics,
    ) {
        logDownloadTransferMetrics("legacy", task, didFinishCollectingMetrics)
    }

    private val completion = CompletableDeferred<IosDownloadResult>()
    private var result: IosDownloadResult? = null
    private var fileError: Throwable? = null
    private var outputFile: CPointer<FILE>? = null
    private var startingBytesForResponse = 0L
    private var bytesWrittenForResponse = 0L
    private var totalBytesForResponse: Long? = null
    private var lastProgressBytes = -1L
    private var lastProgressTimestampSeconds = 0.0
    private val writeLock = NSLock()
    private var writingStopped = false

    suspend fun awaitCompletion(): IosDownloadResult = completion.await()

    fun stopWriting() {
        writeLock.lock()
        writingStopped = true
        writeLock.unlock()
    }

    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveResponse: NSURLResponse,
        completionHandler: (Long) -> Unit,
    ) {
        val nextResult = didReceiveResponse.toIosDownloadResult()
        result = nextResult

        if (nextResult.statusCode in 200..299) {
            val isPartialResume = attemptedRangeRequest && nextResult.statusCode == 206 && resumeFromBytes > 0L
            startingBytesForResponse = if (isPartialResume) resumeFromBytes else 0L
            bytesWrittenForResponse = 0L
            totalBytesForResponse = resolveTotalBytes(
                startingBytes = startingBytesForResponse,
                isPartialResume = isPartialResume,
                contentRangeHeader = nextResult.contentRange,
                contentLength = nextResult.contentLength,
            )

            outputFile = fopen(tempPath, if (isPartialResume) "ab" else "wb") ?: run {
                fileError = IllegalStateException(runBlocking { getString(Res.string.downloads_error_open_partial_file_failed) })
                null
            }

            reportProgress(startingBytesForResponse, totalBytesForResponse)
        }

        completionHandler(1L)
    }

    override fun URLSession(
        session: NSURLSession,
        dataTask: NSURLSessionDataTask,
        didReceiveData: NSData,
    ) {
        writeLock.lock()
        try {
            writeReceivedData(didReceiveData)
        } finally {
            writeLock.unlock()
        }
    }

    private fun writeReceivedData(didReceiveData: NSData) {
        val statusCode = result?.statusCode ?: return
        if (statusCode !in 200..299 || fileError != null || writingStopped) return

        val file = outputFile ?: run {
            fileError = IllegalStateException(runBlocking { getString(Res.string.downloads_error_partial_file_not_open) })
            return
        }

        val bytesToWrite = didReceiveData.length.toLong()
        val wrote = fwrite(
            didReceiveData.bytes,
            1.convert(),
            bytesToWrite.convert(),
            file,
        ).toLong()
        if (wrote != bytesToWrite) {
            fileError = IllegalStateException(runBlocking { getString(Res.string.downloads_error_write_partial_file_failed) })
            return
        }
        fflush(file)

        bytesWrittenForResponse += bytesToWrite
        reportProgress(
            downloadedBytes = startingBytesForResponse + bytesWrittenForResponse,
            totalBytes = totalBytesForResponse,
        )
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didCompleteWithError: NSError?,
    ) {
        closeOutputFile()

        if (didCompleteWithError != null) {
            completion.completeExceptionally(IllegalStateException(didCompleteWithError.localizedDescription))
            return
        }

        val error = fileError
        if (error != null) {
            completion.completeExceptionally(error)
            return
        }

        val response = result ?: task.response.toIosDownloadResult()
        if (attemptedRangeRequest && response.statusCode == 206) {
            val expectedSize = parseContentRangeTotal(response.contentRange)
            if (expectedSize == null || fileSizeOrNull(tempPath) != expectedSize) {
                completion.completeExceptionally(
                    IllegalStateException(runBlocking { getString(Res.string.downloads_error_finalize_file_failed) }),
                )
                return
            }
        }
        completion.complete(response)
    }

    private fun closeOutputFile() {
        outputFile?.let { file ->
            fflush(file)
            fclose(file)
        }
        outputFile = null
    }

    private fun reportProgress(downloadedBytes: Long, totalBytes: Long?) {
        val normalizedDownloadedBytes = downloadedBytes.coerceAtLeast(0L)
        val now = NSDate().timeIntervalSince1970
        val byteDelta = normalizedDownloadedBytes - lastProgressBytes
        val timeDelta = now - lastProgressTimestampSeconds
        val reachedEnd = totalBytes != null && normalizedDownloadedBytes >= totalBytes

        if (
            lastProgressBytes >= 0L &&
            !reachedEnd &&
            byteDelta < PROGRESS_MIN_BYTE_DELTA &&
            timeDelta < PROGRESS_MIN_INTERVAL_SECONDS
        ) {
            return
        }

        lastProgressBytes = normalizedDownloadedBytes
        lastProgressTimestampSeconds = now
        onProgress(normalizedDownloadedBytes, totalBytes)
    }
}

private fun NSURLResponse?.toIosDownloadResult(): IosDownloadResult {
    val httpResponse = this as? NSHTTPURLResponse
    return IosDownloadResult(
        statusCode = httpResponse?.statusCode?.toInt() ?: 200,
        contentRange = httpResponse?.valueForHTTPHeaderField("Content-Range"),
        contentLength = httpResponse
            ?.valueForHTTPHeaderField("Content-Length")
            ?.toLongOrNull()
            ?.takeIf { it > 0L },
    )
}

@OptIn(ExperimentalForeignApi::class)
private suspend fun performLegacyDownloadRequest(
    request: DownloadPlatformRequest,
    rangeStart: Long?,
    resumeFromBytes: Long,
    tempPath: String,
    handle: LegacyDownloadsTaskHandle,
    onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
): IosDownloadResult {
    val requestTimeoutSeconds = if (request.item.torrentSource != null) {
        TORRENT_DOWNLOAD_REQUEST_TIMEOUT_SECONDS
    } else {
        LEGACY_DOWNLOAD_REQUEST_TIMEOUT_SECONDS
    }
    val nativeRequest = NSMutableURLRequest(
        uRL = NSURL(string = request.sourceUrl),
        cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
        timeoutInterval = requestTimeoutSeconds,
    )
    nativeRequest.setHTTPMethod("GET")
    nativeRequest.setAllowsCellularAccess(mobileDataAllowed())
    request.sourceHeaders.forEach { (key, value) ->
        nativeRequest.setValue(value, forHTTPHeaderField = key)
    }
    if (rangeStart != null && rangeStart > 0L) {
        nativeRequest.setValue("bytes=$rangeStart-", forHTTPHeaderField = "Range")
    }

    val delegate = IosDownloadDelegate(
        attemptedRangeRequest = rangeStart != null && rangeStart > 0L,
        resumeFromBytes = resumeFromBytes,
        tempPath = tempPath,
        onProgress = onProgress,
    )
    val configuration = NSURLSessionConfiguration.defaultSessionConfiguration().apply {
        timeoutIntervalForRequest = requestTimeoutSeconds
        timeoutIntervalForResource = DOWNLOAD_RESOURCE_TIMEOUT_SECONDS
        waitsForConnectivity = true
    }
    val session = NSURLSession.sessionWithConfiguration(
        configuration = configuration,
        delegate = delegate,
        delegateQueue = NSOperationQueue().apply { maxConcurrentOperationCount = 1 },
    )
    val task = session.dataTaskWithRequest(nativeRequest)

    handle.attach(task, session, delegate)
    onProgress(resumeFromBytes.coerceAtLeast(0L), null)
    task.resume()

    return try {
        delegate.awaitCompletion()
    } finally {
        session.finishTasksAndInvalidate()
    }
}

private fun resolveTotalBytes(
    startingBytes: Long,
    isPartialResume: Boolean,
    contentRangeHeader: String?,
    contentLength: Long?,
): Long? {
    parseContentRangeTotal(contentRangeHeader)?.let { return it }
    val normalizedLength = contentLength?.takeIf { it > 0L } ?: return null
    return if (isPartialResume && startingBytes > 0L) startingBytes + normalizedLength else normalizedLength
}

private fun parseContentRangeTotal(headerValue: String?): Long? {
    val value = headerValue?.trim().orEmpty()
    if (value.isBlank()) return null
    val slashIndex = value.lastIndexOf('/')
    if (slashIndex == -1 || slashIndex == value.lastIndex) return null
    val totalPart = value.substring(slashIndex + 1).trim()
    if (totalPart == "*") return null
    return totalPart.toLongOrNull()?.takeIf { it > 0L }
}

private fun logDownloadTransferMetrics(mode: String, task: NSURLSessionTask, metrics: NSURLSessionTaskMetrics) {
    val taskSeconds = metrics.taskInterval.duration
    metrics.transactionMetrics.filterIsInstance<NSURLSessionTaskTransactionMetrics>().forEachIndexed { index, transaction ->
        val start = transaction.responseStartDate?.timeIntervalSince1970
        val end = transaction.responseEndDate?.timeIntervalSince1970
        val bodySeconds = if (start != null && end != null) end - start else null
        val bodyBytes = transaction.countOfResponseBodyBytesReceived
        val kbPerSecond = if (bodySeconds != null && bodySeconds > 0.0) (bodyBytes / 1024.0 / bodySeconds).toLong() else null
        InAppLogger.info(
            "Downloads/Metrics",
            "mode=$mode task=${task.taskIdentifier} tx=$index protocol=${transaction.networkProtocolName ?: "?"} " +
                "reused=${transaction.reusedConnection} proxy=${transaction.proxyConnection} " +
                "remote=${transaction.remoteAddress ?: "?"}:${transaction.remotePort ?: "?"} " +
                "fetch=${transaction.resourceFetchType} status=${(transaction.response as? NSHTTPURLResponse)?.statusCode ?: "?"} " +
                "bodyBytes=$bodyBytes bodySec=${bodySeconds?.let { (it * 10).toLong() / 10.0 } ?: "?"} " +
                "kbps=${kbPerSecond ?: "?"} taskSec=${(taskSeconds * 10).toLong() / 10.0}",
        )
    }
}
