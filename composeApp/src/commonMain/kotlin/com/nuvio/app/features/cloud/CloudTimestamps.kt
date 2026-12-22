package com.nuvio.app.features.cloud

import com.nuvio.app.core.time.parseZonedIsoDateTimeToEpochMs

private const val EarliestCloudTimestampMs = 946_684_800_000L
private val httpDateRegex = Regex("""(\d{1,2})[ -]([A-Za-z]{3})[ -](\d{4}) (\d{2}:\d{2}:\d{2})""")
private val monthNames = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

internal fun parseCloudTimestamp(raw: String?): Long? {
    val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val isoValue = value.replace(' ', 'T')
    val epochMs = parseZonedIsoDateTimeToEpochMs(isoValue)
        ?: parseZonedIsoDateTimeToEpochMs(isoValue + "Z")
        ?: parseHttpDate(value)
    return epochMs?.takeIf { it > EarliestCloudTimestampMs }
}

private fun parseHttpDate(value: String): Long? {
    val (day, monthName, year, time) = httpDateRegex.find(value)?.destructured ?: return null
    val month = monthNames.indexOf(monthName.lowercase()) + 1
    if (month == 0) return null
    return parseZonedIsoDateTimeToEpochMs(
        "$year-${month.toString().padStart(2, '0')}-${day.padStart(2, '0')}T${time}Z",
    )
}
