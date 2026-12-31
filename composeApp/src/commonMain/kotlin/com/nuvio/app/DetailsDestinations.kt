package com.nuvio.app

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.details.MetaDetailsScreen
import com.nuvio.app.features.details.PersonCreditField
import com.nuvio.app.features.details.PersonDetailScreen
import com.nuvio.app.features.details.TmdbEntityBrowseScreen
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityKind
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.navigation.CatalogRoute
import com.nuvio.app.navigation.DetailRoute
import com.nuvio.app.navigation.EntityBrowseRoute
import com.nuvio.app.navigation.NuvioNavigator
import com.nuvio.app.navigation.PersonDetailRoute
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.details_more_like_this
import nuvio.composeapp.generated.resources.person_role_creator
import nuvio.composeapp.generated.resources.person_role_director
import nuvio.composeapp.generated.resources.person_role_writer
import org.jetbrains.compose.resources.stringResource

internal typealias ContentPlayAction = (
    type: String,
    videoId: String,
    parentMetaId: String,
    parentMetaType: String,
    title: String,
    logo: String?,
    poster: String?,
    background: String?,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    episodeThumbnail: String?,
    pauseDescription: String?,
    resumePositionMs: Long?,
) -> Unit

@Composable
internal fun rememberOpenMeta(navController: NuvioNavigator): (MetaPreview) -> Unit {
    val scope = rememberCoroutineScope()
    return { preview ->
        scope.launch { navController.openMeta(preview) }
    }
}

internal suspend fun NuvioNavigator.openMeta(
    preview: MetaPreview,
    tmdbToImdb: suspend (tmdbId: Int, mediaType: String) -> String? = { tmdbId, mediaType ->
        TmdbService.tmdbToImdb(tmdbId = tmdbId, mediaType = mediaType)
    },
) {
    if (isShowingDetailFor(preview)) return
    val resolvedId = if (preview.id.startsWith("tmdb:")) {
        preview.id.removePrefix("tmdb:").toIntOrNull()
            ?.let { tmdbToImdb(it, preview.type) }
            ?: preview.id
    } else {
        preview.id
    }
    openPreview(preview.copy(id = resolvedId))
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun DetailsDestination(
    route: DetailRoute,
    navController: NuvioNavigator,
    onPlay: ContentPlayAction,
    onPlayManually: ContentPlayAction,
    onPlayExternally: ContentPlayAction,
    onPlayFromStart: ContentPlayAction,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    val onOpenMeta = rememberOpenMeta(navController)
    val moreLikeThisTitle = stringResource(Res.string.details_more_like_this)
    val directorRole = stringResource(Res.string.person_role_director)
    val writerRole = stringResource(Res.string.person_role_writer)
    val creatorRole = stringResource(Res.string.person_role_creator)
    MetaDetailsScreen(
        type = route.type,
        id = route.id,
        initialSeasonNumber = route.initialSeasonNumber,
        initialEpisodeNumber = route.initialEpisodeNumber,
        onBack = onBack,
        onPlay = onPlay,
        onPlayManually = onPlayManually,
        onPlayExternally = onPlayExternally,
        onPlayFromStart = onPlayFromStart,
        onOpenMeta = onOpenMeta,
        onOpenMoreLikeThis = { meta ->
            val source = meta.moreLikeThisSource
            if (source != null) {
                val launchId = CatalogLaunchStore.put(
                    CatalogLaunch(
                        title = moreLikeThisTitle,
                        subtitle = meta.name,
                        target = CatalogTarget.MoreLikeThis(
                            itemId = meta.id,
                            itemType = meta.type,
                            source = source,
                        ),
                    ),
                )
                navController.navigate(
                    CatalogRoute(
                        launchId = launchId,
                        title = moreLikeThisTitle,
                        subtitle = meta.name,
                    ),
                )
            }
        },
        onCastClick = { person, avatarTransitionKey ->
            val tmdbId = person.tmdbId
            if (tmdbId != null && tmdbId > 0) {
                navController.navigate(
                    PersonDetailRoute(
                        personId = tmdbId,
                        personName = person.name,
                        personPhoto = person.photo,
                        castAvatarTransitionKey = avatarTransitionKey,
                        creditField = when {
                            person.role.isRole("Director", directorRole) -> PersonCreditField.Directing
                            person.role.isRole("Writer", writerRole) -> PersonCreditField.Writing
                            person.role.isRole("Creator", creatorRole) -> PersonCreditField.Creator
                            else -> PersonCreditField.Acting
                        }.name,
                    ),
                )
            }
        },
        onCompanyClick = { company, entityKind ->
            val tmdbId = company.tmdbId
            if (tmdbId != null && tmdbId > 0) {
                navController.navigate(
                    EntityBrowseRoute(
                        entityKind = entityKind,
                        entityId = tmdbId,
                        entityName = company.name,
                        sourceType = route.type,
                    ),
                )
            }
        },
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        modifier = Modifier.fillMaxSize(),
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun PersonDestination(
    route: PersonDetailRoute,
    navController: NuvioNavigator,
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    PersonDetailScreen(
        personId = route.personId,
        personName = route.personName,
        initialProfilePhoto = route.personPhoto,
        avatarTransitionKey = route.castAvatarTransitionKey,
        creditField = PersonCreditField.entries.firstOrNull { it.name == route.creditField },
        onBack = onBack,
        onOpenMeta = rememberOpenMeta(navController),
        sharedTransitionScope = sharedTransitionScope,
        animatedVisibilityScope = animatedVisibilityScope,
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
internal fun EntityDestination(
    route: EntityBrowseRoute,
    navController: NuvioNavigator,
) {
    val onBack = rememberGuardedPopBackStack(navController, route)
    TmdbEntityBrowseScreen(
        entityKind = TmdbEntityKind.fromRouteValue(route.entityKind),
        entityId = route.entityId,
        entityName = route.entityName,
        sourceType = route.sourceType,
        onBack = onBack,
        onOpenMeta = rememberOpenMeta(navController),
        modifier = Modifier.fillMaxSize(),
    )
}

private fun String?.isRole(name: String, localizedName: String): Boolean =
    equals(name, ignoreCase = true) || equals(localizedName, ignoreCase = true)
