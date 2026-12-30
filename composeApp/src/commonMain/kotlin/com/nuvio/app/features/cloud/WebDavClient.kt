package com.nuvio.app.features.cloud

import com.nuvio.app.features.addons.httpRequestRaw

internal data class WebDavEntry(
    val url: String,
    val name: String,
    val isCollection: Boolean,
    val sizeBytes: Long?,
    val contentType: String?,
    val addedAtEpochMs: Long? = null,
)

internal class WebDavException(val status: Int, message: String) : Exception(message)

internal object WebDavClient {
    private const val MaxResponseBytes = 16 * 1024 * 1024
    private const val PropfindBody =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<d:propfind xmlns:d=\"DAV:\"><d:prop>" +
            "<d:resourcetype/><d:getcontentlength/><d:getcontenttype/><d:displayname/>" +
            "<d:creationdate/><d:getlastmodified/>" +
            "</d:prop></d:propfind>"

    private val responseRegex = Regex("<(?:[A-Za-z0-9_-]+:)?response\\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?response>", RegexOption.DOT_MATCHES_ALL)
    private val hrefRegex = Regex("<(?:[A-Za-z0-9_-]+:)?href\\b[^>]*>(.*?)</(?:[A-Za-z0-9_-]+:)?href>", RegexOption.DOT_MATCHES_ALL)
    private val collectionRegex = Regex("<(?:[A-Za-z0-9_-]+:)?collection\\b")
    private val lengthRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getcontentlength\\b[^>]*>\\s*(\\d+)\\s*<")
    private val typeRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getcontenttype\\b[^>]*>(.*?)<", RegexOption.DOT_MATCHES_ALL)
    private val creationDateRegex = Regex("<(?:[A-Za-z0-9_-]+:)?creationdate\\b[^>]*>(.*?)<", RegexOption.DOT_MATCHES_ALL)
    private val lastModifiedRegex = Regex("<(?:[A-Za-z0-9_-]+:)?getlastmodified\\b[^>]*>(.*?)<", RegexOption.DOT_MATCHES_ALL)
    private val displayNameRegex = Regex("<(?:[A-Za-z0-9_-]+:)?displayname\\b[^>]*>(.*?)<", RegexOption.DOT_MATCHES_ALL)

    suspend fun list(connection: WebDavConnection, folderUrl: String): List<WebDavEntry> {
        val requestUrl = folderUrl.trimEnd('/') + "/"
        val response = httpRequestRaw(
            method = "PROPFIND",
            url = requestUrl,
            headers = connection.authorizationHeader + mapOf(
                "Depth" to "1",
                "Content-Type" to "application/xml; charset=utf-8",
            ),
            body = PropfindBody,
            maxResponseBodyBytes = MaxResponseBytes,
        )
        if (response.status !in 200..299) {
            throw WebDavException(response.status, "WebDAV ${response.status} ${response.statusText}".trim())
        }
        val selfPath = pathOf(requestUrl)
        return responseRegex.findAll(response.body).mapNotNull { match ->
            val block = match.groupValues[1]
            val href = hrefRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescapeXml) ?: return@mapNotNull null
            val url = absoluteUrl(requestUrl, href)
            if (pathOf(url).trimEnd('/') == selfPath.trimEnd('/')) return@mapNotNull null
            val name = displayNameRegex.find(block)?.groupValues?.get(1)?.trim()?.let(::unescapeXml)
                ?.takeIf { it.isNotBlank() }
                ?: percentDecode(pathOf(url).trimEnd('/').substringAfterLast('/'))
            WebDavEntry(
                url = url,
                name = name,
                isCollection = collectionRegex.containsMatchIn(block),
                sizeBytes = lengthRegex.find(block)?.groupValues?.get(1)?.toLongOrNull(),
                contentType = typeRegex.find(block)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() },
                addedAtEpochMs = parseCloudTimestamp(creationDateRegex.find(block)?.groupValues?.get(1))
                    ?: parseCloudTimestamp(lastModifiedRegex.find(block)?.groupValues?.get(1)),
            )
        }.toList()
    }

    private fun origin(url: String): String {
        val schemeEnd = url.indexOf("://")
        val hostEnd = url.indexOf('/', schemeEnd + 3).let { if (it < 0) url.length else it }
        return url.substring(0, hostEnd)
    }

    private fun pathOf(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return url.substringBefore('?')
        val hostEnd = url.indexOf('/', schemeEnd + 3)
        return if (hostEnd < 0) "/" else url.substring(hostEnd).substringBefore('?')
    }

    private fun absoluteUrl(base: String, href: String): String = when {
        "://" in href -> href
        href.startsWith("/") -> origin(base) + href
        else -> base.trimEnd('/') + "/" + href
    }

    private fun unescapeXml(value: String): String =
        value.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&amp;", "&")

    internal fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val bytes = ArrayList<Byte>(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    bytes.add(hex.toByte())
                    i += 3
                    continue
                }
            }
            c.toString().encodeToByteArray().forEach(bytes::add)
            i++
        }
        return bytes.toByteArray().decodeToString()
    }
}
