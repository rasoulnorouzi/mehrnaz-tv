package app.bolbol.tv.phone

import androidx.navigation3.runtime.NavKey
import app.bolbol.tv.core.model.WatchKey
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute : NavKey
@Serializable data object SearchRoute : NavKey
@Serializable data object MeRoute : NavKey

/** A poster grid. Strings are the names of the same enums as the TV app's route. */
@Serializable data class BrowseRoute(
    val title: String,
    val category: String,
    val country: Int? = null,
    val genre: Int? = null,
    val imdbTop250: Boolean = false,
    val type: String? = null,
    val filter: String? = null,
) : NavKey

@Serializable data class DetailsRoute(val titleId: Long, val season: Int = 0, val episode: Int = 0) : NavKey

/** [startMs] < 0: the player asks «ادامه» / «از ابتدا» when something is saved. */
@Serializable data class PlayerRoute(val postId: Long, val season: Int, val episode: Int, val startMs: Long = -1) : NavKey {
    constructor(key: WatchKey, startMs: Long = -1) : this(key.postId, key.season, key.episode, startMs)

    val key: WatchKey get() = WatchKey(postId, season, episode)
}

/** The remote for what a TV plays. */
@Serializable data object RemoteRoute : NavKey
@Serializable data object MyListRoute : NavKey
@Serializable data object DownloadsRoute : NavKey
@Serializable data object ProfileRoute : NavKey
@Serializable data object SettingsRoute : NavKey
