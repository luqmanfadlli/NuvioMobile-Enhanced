package com.nuvio.app.features.details.components

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.tracking.TrackingExternalIds
import com.nuvio.app.features.tracking.TrackingMediaReference
import com.nuvio.app.features.tracking.buildTrackingMediaReference

internal fun MetaDetails.ratingReference(episode: MetaVideo? = null): TrackingMediaReference {
    val reference = buildTrackingMediaReference(
        contentType = type,
        parentMetaId = id,
        videoId = episode?.id,
        title = name,
        releaseInfo = releaseInfo,
        seasonNumber = episode?.season,
        episodeNumber = episode?.episode,
        episodeTitle = episode?.title,
    )
    return reference.copy(ids = reference.ids.mergeMissing(TrackingExternalIds(imdb = imdbId)))
}
