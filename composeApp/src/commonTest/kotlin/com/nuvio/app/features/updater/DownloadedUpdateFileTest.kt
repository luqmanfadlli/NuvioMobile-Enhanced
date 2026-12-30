package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class DownloadedUpdateFileTest {
    private val releases = "https://github.com/owner/repo/releases/download"

    @Test
    fun aNameThatHoldsTheVersionIsKept() {
        assertEquals(
            "nuvio-1.1.0-beta.12-enhanced-full.ipa",
            downloadedUpdateFileName(
                "$releases/1.1.0-beta.12/nuvio-1.1.0-beta.12-enhanced-full.ipa",
                "nuvio-1.1.0-beta.12-enhanced-full.ipa",
            ),
        )
    }

    @Test
    fun releasesWithTheSameAssetNameUseDifferentFiles() {
        val first = downloadedUpdateFileName("$releases/1.1.0/Nuvio.ipa", "Nuvio.ipa")
        val second = downloadedUpdateFileName("$releases/1.2.0/Nuvio.ipa", "Nuvio.ipa")

        assertEquals("1.1.0-Nuvio.ipa", first)
        assertNotEquals(first, second)
    }

    @Test
    fun separatorsCannotLeaveTheUpdatesFolder() {
        assertEquals("1.2.0-.._Nuvio_App.ipa", downloadedUpdateFileName("$releases/1.2.0/x.ipa", "../Nuvio App.ipa"))
    }
}
