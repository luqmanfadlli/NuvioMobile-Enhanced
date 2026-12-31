package com.nuvio.app.features.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MislabeledDolbyVisionTest {

    @Test
    fun av1TaggedAsHevcDolbyVisionIsPlayedAsAv1() {
        val format = dolbyVision("dvhe.08.10", AV1_CONFIGURATION).withAv1InsteadOfMislabeledDolbyVision()

        assertEquals(MimeTypes.VIDEO_AV1, format.sampleMimeType)
        assertEquals("av01.0.12M.10", format.codecs)
        assertEquals(3840, format.width)
    }

    @Test
    fun realDolbyVisionIsLeftAlone() {
        val hevc = dolbyVision("dvhe.08.06", byteArrayOf(0, 0, 0, 1, 0x40, 1))
        val av1 = dolbyVision("dav1.10.06", AV1_CONFIGURATION)

        assertSame(hevc, hevc.withAv1InsteadOfMislabeledDolbyVision())
        assertSame(av1, av1.withAv1InsteadOfMislabeledDolbyVision())
    }

    @Test
    fun otherVideoIsLeftAlone() {
        val av1 = dolbyVision("av01.0.12M.10", AV1_CONFIGURATION).buildUpon()
            .setSampleMimeType(MimeTypes.VIDEO_AV1)
            .build()

        assertSame(av1, av1.withAv1InsteadOfMislabeledDolbyVision())
    }

    @Test
    fun onlyAnAv1ConfigurationIsRead() {
        assertEquals("av01.0.08M.08", av1CodecsFromConfiguration(byteArrayOf(0x81.toByte(), 0x08, 0x0C, 0)))
        assertEquals("av01.2.13H.12", av1CodecsFromConfiguration(byteArrayOf(0x81.toByte(), 0x4D, 0xE0.toByte(), 0)))
        assertNull(av1CodecsFromConfiguration(byteArrayOf(0x81.toByte(), 0x08)))
        assertNull(av1CodecsFromConfiguration(byteArrayOf(1, 2, 3, 4)))
    }

    private fun dolbyVision(codecs: String, initializationData: ByteArray): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
            .setCodecs(codecs)
            .setInitializationData(listOf(initializationData))
            .setWidth(3840)
            .setHeight(2160)
            .build()

    private companion object {
        val AV1_CONFIGURATION = byteArrayOf(0x81.toByte(), 0x0C, 0x4C, 0)
    }
}
