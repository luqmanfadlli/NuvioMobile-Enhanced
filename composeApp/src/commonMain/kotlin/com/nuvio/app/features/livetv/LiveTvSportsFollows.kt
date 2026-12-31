package com.nuvio.app.features.livetv

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class LiveTvSportsHomePosition { AboveContinueWatching, BelowContinueWatching }

data class LiveTvSportsFollowState(
    val teams: List<LiveTvSportsTeam> = emptyList(),
    val leagueIds: Set<String> = emptySet(),
    val hideScores: Boolean = false,
    val showsOnHome: Boolean = true,
    val homePosition: LiveTvSportsHomePosition = LiveTvSportsHomePosition.AboveContinueWatching,
) {
    val teamKeys: Set<String> = teams.mapTo(mutableSetOf()) { it.key }
}

@Serializable
private data class SavedSportsTeam(val id: String, val leagueId: String, val name: String, val logoUrl: String? = null)

@Serializable
private data class SavedSportsHub(
    val teams: List<SavedSportsTeam> = emptyList(),
    val leagueIds: List<String> = emptyList(),
    val hideScores: Boolean = false,
    val showsOnHome: Boolean = true,
    val isBelowContinueWatching: Boolean = false,
)

object LiveTvSportsFollows {
    private val json = Json { ignoreUnknownKeys = true }
    private val _state = MutableStateFlow(LiveTvSportsFollowState())
    val state: StateFlow<LiveTvSportsFollowState> = _state.asStateFlow()
    private var loadedBlob: String? = null

    fun sync() {
        val blob = LiveTvStorage.loadSportsHubBlob().orEmpty()
        if (blob == loadedBlob) return
        loadedBlob = blob
        val saved = runCatching { json.decodeFromString<SavedSportsHub>(blob) }.getOrNull() ?: SavedSportsHub()
        _state.value = LiveTvSportsFollowState(
            teams = saved.teams.map { LiveTvSportsTeam(it.id, it.leagueId, it.name, it.logoUrl) },
            leagueIds = saved.leagueIds.toSet(),
            hideScores = saved.hideScores,
            showsOnHome = saved.showsOnHome,
            homePosition = if (saved.isBelowContinueWatching) {
                LiveTvSportsHomePosition.BelowContinueWatching
            } else {
                LiveTvSportsHomePosition.AboveContinueWatching
            },
        )
    }

    fun toggleTeam(team: LiveTvSportsTeam) = update { state ->
        val isFollowed = team.key in state.teamKeys
        state.copy(teams = if (isFollowed) state.teams.filterNot { it.key == team.key } else state.teams + team)
    }

    fun toggleLeague(leagueId: String) = update { state ->
        state.copy(leagueIds = if (leagueId in state.leagueIds) state.leagueIds - leagueId else state.leagueIds + leagueId)
    }

    fun toggleHideScores() = update { it.copy(hideScores = !it.hideScores) }

    fun setShowsOnHome(shows: Boolean) = update { it.copy(showsOnHome = shows) }

    fun setHomePosition(position: LiveTvSportsHomePosition) = update { it.copy(homePosition = position) }

    private fun update(change: (LiveTvSportsFollowState) -> LiveTvSportsFollowState) {
        sync()
        val next = change(_state.value)
        val blob = json.encodeToString(
            SavedSportsHub(
                teams = next.teams.map { SavedSportsTeam(it.id, it.leagueId, it.name, it.logoUrl) },
                leagueIds = next.leagueIds.toList(),
                hideScores = next.hideScores,
                showsOnHome = next.showsOnHome,
                isBelowContinueWatching = next.homePosition == LiveTvSportsHomePosition.BelowContinueWatching,
            ),
        )
        LiveTvStorage.saveSportsHubBlob(blob)
        loadedBlob = blob
        _state.value = next
    }
}
