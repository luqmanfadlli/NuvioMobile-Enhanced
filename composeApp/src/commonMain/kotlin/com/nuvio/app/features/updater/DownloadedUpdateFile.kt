package com.nuvio.app.features.updater

private val unsafeFileNameCharacters = Regex("[^a-zA-Z0-9._-]")

internal fun downloadedUpdateFileName(assetUrl: String, assetName: String): String {
    val safeName = assetName.replace(unsafeFileNameCharacters, "_")
    val releaseTag = assetUrl.substringBefore('?')
        .substringBeforeLast('/', missingDelimiterValue = "")
        .substringAfterLast('/')
        .replace(unsafeFileNameCharacters, "_")
    return if (releaseTag.isEmpty() || releaseTag in safeName) safeName else "$releaseTag-$safeName"
}
