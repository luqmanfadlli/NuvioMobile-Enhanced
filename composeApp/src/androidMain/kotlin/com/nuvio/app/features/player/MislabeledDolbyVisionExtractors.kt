@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.app.features.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SniffFailure
import androidx.media3.extractor.TrackOutput
import java.util.Locale

/**
 * Plays AV1 video whose container carries a Dolby Vision configuration for another codec.
 *
 * Some AV1 releases are tagged as Dolby Vision profile 8, which is HEVC, instead of profile 10. The
 * extractor trusts that tag over the track's own codec, so AV1 samples go to the HEVC based Dolby
 * Vision decoder, which can drop all of them without an error and leave the player buffering forever.
 * Such a track is reported as the AV1 it is; its base layer plays without the Dolby Vision metadata.
 */
internal class MislabeledDolbyVisionExtractorsFactory(
    private val delegate: ExtractorsFactory,
) : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = wrap(delegate.createExtractors())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        wrap(delegate.createExtractors(uri, responseHeaders))

    private fun wrap(extractors: Array<Extractor>): Array<Extractor> =
        Array(extractors.size) { index -> MislabeledDolbyVisionExtractor(extractors[index]) }
}

private class MislabeledDolbyVisionExtractor(
    private val delegate: Extractor,
) : RewrappableExtractor {
    override val wrappedExtractor: Extractor get() = delegate
    override fun rewrap(inner: Extractor): Extractor = MislabeledDolbyVisionExtractor(inner)

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun getSniffFailureDetails(): List<SniffFailure> = delegate.sniffFailureDetails

    override fun init(output: ExtractorOutput) = delegate.init(
        object : ExtractorOutput by output {
            private val videoOutputs = HashMap<Int, TrackOutput>()

            override fun track(id: Int, type: Int): TrackOutput {
                val track = output.track(id, type)
                if (type != C.TRACK_TYPE_VIDEO) return track
                return videoOutputs.getOrPut(id) { MislabeledDolbyVisionTrackOutput(track) }
            }
        },
    )

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int = delegate.read(input, seekPosition)

    override fun seek(position: Long, timeUs: Long) = delegate.seek(position, timeUs)

    override fun release() = delegate.release()

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation
}

private class MislabeledDolbyVisionTrackOutput(
    private val delegate: TrackOutput,
) : TrackOutput by delegate {
    override fun format(format: Format) = delegate.format(format.withAv1InsteadOfMislabeledDolbyVision())
}

/** This format as AV1 when it claims Dolby Vision on another codec but is set up with an AV1 configuration. */
internal fun Format.withAv1InsteadOfMislabeledDolbyVision(): Format {
    if (sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return this
    // Profile 10 is Dolby Vision on AV1, labeled correctly.
    if (codecs?.startsWith("dav1", ignoreCase = true) == true) return this
    val av1Codecs = initializationData.firstOrNull()?.let(::av1CodecsFromConfiguration) ?: return this
    return buildUpon()
        .setSampleMimeType(MimeTypes.VIDEO_AV1)
        .setCodecs(av1Codecs)
        .build()
}

/**
 * The `av01.P.LLT.DD` codecs string for an AV1CodecConfigurationRecord, or null for anything else.
 * HEVC and AVC initialization data starts with a zero byte (Annex B), never with the 0x81 marker.
 */
internal fun av1CodecsFromConfiguration(configuration: ByteArray): String? {
    if (configuration.size < AV1_CONFIGURATION_SIZE || configuration[0].toInt() and 0xFF != AV1_MARKER_AND_VERSION) {
        return null
    }
    val profileAndLevel = configuration[1].toInt() and 0xFF
    val flags = configuration[2].toInt() and 0xFF
    val profile = profileAndLevel shr 5
    val level = profileAndLevel and 0x1F
    val tier = if (flags and 0x80 != 0) 'H' else 'M'
    val highBitDepth = flags and 0x40 != 0
    val twelveBit = flags and 0x20 != 0
    val bitDepth = if (!highBitDepth) 8 else if (profile == 2 && twelveBit) 12 else 10
    return String.format(Locale.US, "av01.%d.%02d%c.%02d", profile, level, tier, bitDepth)
}

private const val AV1_CONFIGURATION_SIZE = 4
private const val AV1_MARKER_AND_VERSION = 0x81
