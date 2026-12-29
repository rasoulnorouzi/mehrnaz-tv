package app.bolbol.tv.phone

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.bolbol.tv.core.cast.CastTarget
import app.bolbol.tv.core.designsystem.BolbolColors
import app.bolbol.tv.core.designsystem.BolbolIcons
import app.bolbol.tv.core.model.Category
import app.bolbol.tv.core.model.ListQuery
import app.bolbol.tv.core.model.StreamOption
import app.bolbol.tv.core.model.TitleType
import app.bolbol.tv.core.model.WatchKey
import app.bolbol.tv.feature.account.AccountProfile
import app.bolbol.tv.feature.account.AccountViewModel
import app.bolbol.tv.feature.account.ProfileViewModel
import app.bolbol.tv.feature.browse.BrowseViewModel
import app.bolbol.tv.feature.browse.catalogFilterFromRoute
import app.bolbol.tv.feature.details.DetailsViewModel
import app.bolbol.tv.feature.downloads.DownloadsViewModel
import app.bolbol.tv.feature.home.HomeViewModel
import app.bolbol.tv.feature.search.SearchViewModel
import app.bolbol.tv.feature.settings.SettingsViewModel
import kotlinx.coroutines.flow.map

private enum class Tab(val label: String, val root: NavKey) {
    HOME("خانه", HomeRoute),
    MOVIES("فیلم", BrowseRoute("فیلم‌ها", Category.MOVIES.name, type = TitleType.MOVIE.name)),
    SERIES("سریال", BrowseRoute("سریال‌ها", Category.SERIES.name, type = TitleType.SERIES.name)),
    SEARCH("جستجو", SearchRoute),
    ME("من", MeRoute),
}

private val Tab.icon: ImageVector
    get() = when (this) {
        Tab.HOME -> PhoneIcons.Home
        Tab.MOVIES -> PhoneIcons.Movie
        Tab.SERIES -> PhoneIcons.Tv
        Tab.SEARCH -> BolbolIcons.Search
        Tab.ME -> PhoneIcons.Person
    }

/** What pages may ask for: going somewhere, playing here, playing on a TV. */
@Stable
class PhoneNav(
    val open: (NavKey) -> Unit,
    val back: () -> Unit,
    /** Plays on the TV when one is connected, else on the phone. */
    val play: (key: WatchKey, startMs: Long) -> Unit,
    /** Asks for a TV, then plays there. [stream] and [startMs] as in [PhoneApp.castTitle]. */
    val castTo: (CastAsk) -> Unit,
    val openRemote: () -> Unit,
    /** Android 13+ asks once before the first notification (downloads, casting). */
    val askNotifications: () -> Unit,
)

class CastAsk(val key: WatchKey, val startMs: Long? = null, val stream: StreamOption? = null, val onStarted: () -> Unit = {})

/** Tabs, each with its own history; the only place that knows the back stacks. */
@Composable
fun PhoneRoot(app: PhoneApp) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val stacks = Tab.entries.associateWith { rememberNavBackStack(it.root) }
    val stack = stacks.getValue(tab)
    val context = LocalContext.current
    var castAsk by remember { mutableStateOf<CastAsk?>(null) }
    val session by app.castManager.session.collectAsStateWithLifecycle()

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val nav = remember(app) {
        fun current() = stacks.getValue(tab)
        fun open(key: NavKey) {
            if (current().lastOrNull() != key) current().add(key)
        }
        fun startCast(target: CastTarget, key: WatchKey, startMs: Long?, stream: StreamOption?) {
            app.castTitle(target, key, startMs, stream) {
                Toast.makeText(context, "پخش این مورد ممکن نیست.", Toast.LENGTH_LONG).show()
            }
            open(RemoteRoute)
        }
        PhoneNav(
            open = ::open,
            back = {
                when {
                    current().size > 1 -> current().removeAt(current().lastIndex)
                    tab != Tab.HOME -> tab = Tab.HOME
                }
            },
            play = { key, startMs ->
                val target = app.castManager.session.value?.target
                if (target == null) open(PlayerRoute(key, startMs)) else startCast(target, key, startMs.takeIf { it >= 0 }, null)
            },
            castTo = { ask ->
                val target = app.castManager.session.value?.target
                if (target == null) castAsk = ask else { ask.onStarted(); startCast(target, ask.key, ask.startMs, ask.stream) }
            },
            openRemote = { open(RemoteRoute) },
            askNotifications = {
                if (Build.VERSION.SDK_INT >= 33) runCatching { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
            },
        )
    }

    val provider = entryProvider<NavKey> { pages(app, nav) { stacks.getValue(tab) } }
    val entries = stacks.mapValues { (_, s) ->
        rememberDecoratedNavEntries(
            s,
            listOf(rememberSaveableStateHolderNavEntryDecorator<NavKey>(), rememberViewModelStoreNavEntryDecorator<NavKey>()),
            provider,
        )
    }
    val full = stack.lastOrNull() is PlayerRoute
    if (full) FullScreen()
    Column(Modifier.fillMaxSize().background(BolbolColors.Background)) {
        Box(Modifier.weight(1f)) {
            NavDisplay(
                // Home stays below the other tabs, so Back from a tab's first page goes Home.
                entries = if (tab == Tab.HOME) entries.getValue(Tab.HOME) else entries.getValue(Tab.HOME) + entries.getValue(tab),
                onBack = nav.back,
                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(160)) },
                popTransitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(160)) },
                predictivePopTransitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(160)) },
            )
        }
        if (!full) {
            val casting = session
            if (casting != null && stack.lastOrNull() != RemoteRoute) MiniRemote(casting, app.castManager, nav.openRemote)
            NavigationBar(containerColor = BolbolColors.Surface) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = {
                            if (t == tab) while (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = t
                        },
                        icon = { Icon(t.icon, null) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = BolbolColors.OnAccent, indicatorColor = BolbolColors.Accent, selectedTextColor = BolbolColors.Accent,
                            unselectedIconColor = BolbolColors.TextSecondary, unselectedTextColor = BolbolColors.TextSecondary,
                        ),
                    )
                }
            }
        }
    }
    castAsk?.let { ask ->
        CastPicker(app.castManager, onClose = { castAsk = null }) { target ->
            castAsk = null
            nav.askNotifications()
            ask.onStarted()
            app.castTitle(target, ask.key, ask.startMs, ask.stream) {
                Toast.makeText(context, "پخش این مورد ممکن نیست.", Toast.LENGTH_LONG).show()
            }
            nav.openRemote()
        }
    }
}

private fun androidx.navigation3.runtime.EntryProviderScope<NavKey>.pages(app: PhoneApp, nav: PhoneNav, stack: () -> MutableList<NavKey>) {
    val data = app.data
    entry<HomeRoute> { HomePage(app, viewModel(factory = HomeViewModel.factory(data.catalog, data.watch)), nav) }
    entry<BrowseRoute> { r ->
        val query = ListQuery(Category.valueOf(r.category), r.country, r.genre, r.imdbTop250)
        val type = TitleType.entries.firstOrNull { it.name == r.type }
        BrowsePage(
            viewModel(factory = BrowseViewModel.factory(query, r.title, data.catalog, type, catalogFilterFromRoute(r.filter))),
            nav, isTab = Tab.entries.any { it.root == r },
        )
    }
    entry<SearchRoute> {
        val context = LocalContext.current
        SearchPage(viewModel(factory = SearchViewModel.factory(data.catalog, context)), nav)
    }
    entry<DetailsRoute> { r ->
        DetailsPage(
            viewModel(
                factory = DetailsViewModel.factory(
                    r.titleId, data.catalog, data.watch, data.prefs, app.myListActions, r.season, r.episode, app.downloads,
                ),
            ),
            nav,
        )
    }
    entry<PlayerRoute> { r ->
        PlayerPage(
            app, r, nav,
            replace = { key, startMs ->
                app.pushProgress(r.key)
                stack().let { it[it.lastIndex] = PlayerRoute(key, startMs) }
            },
        )
    }
    entry<RemoteRoute> { RemotePage(app, nav) }
    entry<MeRoute> { MePage(app, viewModel(factory = AccountViewModel.factory(data.account)), nav) }
    entry<MyListRoute> { MyListPage(viewModel(factory = AccountViewModel.factory(data.account)), nav) }
    entry<DownloadsRoute> { DownloadsPage(viewModel(factory = DownloadsViewModel.factory(app.downloads)), nav) }
    entry<ProfileRoute> {
        val profile = remember {
            data.accountProfile.map { d -> d?.let { AccountProfile(it.username, it.email, it.displayName, it.vipDaysLeft, it.vipExpire) } }
        }
        ProfilePage(viewModel(factory = ProfileViewModel.factory(data.account, profile)), nav)
    }
    entry<SettingsRoute> {
        SettingsPage(
            viewModel(
                factory = SettingsViewModel.factory(
                    data.prefs, app.appSettings, { data.currentMirror }, { data.resetServers() }, app.versionName, app.updates, app.appScope,
                ),
            ),
            nav,
        )
    }
}
