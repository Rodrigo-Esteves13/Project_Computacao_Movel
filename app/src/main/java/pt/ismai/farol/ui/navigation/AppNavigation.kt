package pt.ismai.farol.ui.navigation

import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import pt.ismai.farol.AcceptedLink
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.TrustedSitesRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.ui.screens.auth.AuthScreen
import pt.ismai.farol.ui.screens.auth.AuthViewModel
import pt.ismai.farol.ui.screens.detail.DetailScreen
import pt.ismai.farol.ui.screens.detail.DetailViewModel
import pt.ismai.farol.ui.screens.favorites.FavoritesScreen
import pt.ismai.farol.ui.screens.history.HistoryScreen
import pt.ismai.farol.ui.screens.home.HomeScreen
import pt.ismai.farol.ui.screens.home.HomeViewModel
import pt.ismai.farol.ui.screens.link.LinkIntro
import pt.ismai.farol.ui.screens.network.NetworkScreen
import pt.ismai.farol.ui.screens.result.ResultScreen
import pt.ismai.farol.ui.screens.result.ResultViewModel
import pt.ismai.farol.ui.screens.score.ScoreSettingsScreen
import pt.ismai.farol.ui.screens.settings.SettingsScreen
import pt.ismai.farol.ui.screens.settings.VirusTotalScreen
import pt.ismai.farol.ui.screens.trust.TrustedSitesScreen

/**
 * The scaffold of the app: the bottom bar and, above it, the current screen. An account is optional,
 * so the app always starts on the home screen; it draws nothing until it knows whether there is one.
 */
@Composable
fun MainProgram(
    container: AppContainer,
    modifier: Modifier = Modifier,
    /** Targets received from the share sheet, offered as soon as the app is drawn. */
    sharedTargets: List<String> = emptyList(),
    onSharedHandled: () -> Unit = {},
    /** The link that leads to one of [sharedTargets], if the text had one. */
    linkTo: (String) -> String? = { null },
    /** The user wants the addresses in the text they copied, for example from a message. */
    onCheckCopied: () -> Unit = {},
    /** Already confirmed over the app where the link was tapped: opened without asking again. */
    acceptedLink: AcceptedLink? = null,
    onAcceptedOpened: () -> Unit = {},
    /** The favorites notification was tapped. */
    openFavorites: Boolean = false,
    onFavoritesOpened: () -> Unit = {},
    /** Links of the shared text that are not in [sharedTargets]. */
    ignoredLinks: Int = 0,
) {
    val session by container.auth.session.collectAsStateWithLifecycle(AuthSession.Loading)
    if (session is AuthSession.Loading) return
    val navController = rememberNavController()
    val uid = (session as? AuthSession.SignedIn)?.user?.uid
    var shownFor by rememberSaveable { mutableStateOf(uid) }
    // Signing in or out replaces the whole back stack, so back never reaches the previous account's screens.
    LaunchedEffect(uid) {
        if (uid != shownFor) {
            shownFor = uid
            navController.changeAccount()
        }
    }
    LaunchedEffect(openFavorites) {
        if (openFavorites) {
            navController.switchTab(Routes.FAVORITES)
            // The tab may bring back a result that was left open in it: show the list itself.
            navController.popBackStack(Routes.FAVORITES, inclusive = false)
            onFavoritesOpened()
        }
    }
    val context = LocalContext.current
    LaunchedEffect(acceptedLink) {
        if (acceptedLink != null) {
            navController.openShared(acceptedLink.target, acceptedLink.link)
            onAcceptedOpened()
        }
    }
    LaunchedEffect(container) {
        container.analysisRepository.saveFailures.collect {
            Toast.makeText(context, R.string.error_save_failed, Toast.LENGTH_LONG).show()
        }
    }
    val entry by navController.currentBackStackEntryAsState()
    // Beside the content on a wide screen, where height is what is missing.
    val wide = LocalConfiguration.current.screenWidthDp >= WIDE_SCREEN_DP
    val showBar = Destination.toList.any { it.route == entry?.destination?.route }
    Scaffold(
        modifier = modifier,
        // Each screen has its own Scaffold, which takes care of the system bars.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { if (showBar && !wide) BottomNavigationBar(navController, appItems = Destination.toList) },
    ) { padding ->
        Row(Modifier.padding(padding).consumeWindowInsets(padding)) {
            if (showBar && wide) SideNavigationBar(navController, appItems = Destination.toList)
            val beside = if (showBar && wide) WindowInsets.systemBars.only(WindowInsetsSides.Start) else WindowInsets(0, 0, 0, 0)
            Box(Modifier.weight(1f).consumeWindowInsets(beside)) {
                AppNavigation(navController, container, onCheckCopied, signedOut = { session is AuthSession.SignedOut })
            }
        }
    }
    if (sharedTargets.isNotEmpty()) {
        SharedTargetPrompt(navController, sharedTargets, onSharedHandled, ignoredLinks, linkTo)
    }
    // On the home screen, and never over something the user came to do.
    LinkIntro(
        visible = entry?.destination?.route == Routes.HOME &&
            sharedTargets.isEmpty() && acceptedLink == null && !openFavorites,
    )
}

private const val NAV_MS = 280

/** Tablets, and phones held sideways. */
private const val WIDE_SCREEN_DP = 600

/** One composable for each route. */
@Composable
fun AppNavigation(
    navController: NavHostController,
    container: AppContainer,
    onCheckCopied: () -> Unit = {},
    /** Nobody is signed in, although this build has accounts. */
    signedOut: () -> Boolean = { false },
) {
    NavHost(
        navController,
        startDestination = Routes.HOME,
        // A short slide with a fade, a little scale on the way out: the screens glide, not jump.
        enterTransition = { fadeIn(tween(NAV_MS)) + slideInHorizontally(tween(NAV_MS)) { it / 12 } + scaleIn(tween(NAV_MS), 0.97f) },
        exitTransition = { fadeOut(tween(NAV_MS / 2)) + scaleOut(tween(NAV_MS), 0.97f) },
        popEnterTransition = { fadeIn(tween(NAV_MS)) + scaleIn(tween(NAV_MS), 0.97f) },
        popExitTransition = { fadeOut(tween(NAV_MS / 2)) + slideOutHorizontally(tween(NAV_MS)) { it / 12 } },
    ) {
        composable(Routes.AUTH) { entry ->
            AuthScreen(viewModel(factory = AuthViewModel.factory(container)), onBack = { navController.goBack(entry) })
        }
        home(navController, container, onCheckCopied)
        result(
            navController, container.analysisRepository, container.offlineChanges, signedOut,
            hasKey = container.hasVirusTotalKey,
            trusted = container.trustedSites,
        )
        detail(navController, container)
        secondary(navController, container, signedOut)
    }
}

private fun NavGraphBuilder.home(nav: NavHostController, container: AppContainer, onCheckCopied: () -> Unit) {
    composable(Routes.HOME) { entry ->
        val vm: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
        HomeScreen(
            viewModel = vm,
            onAnalyze = { nav.goTo(entry, Routes.result(it)) },
            onOpenAnalysis = { id, target -> nav.goTo(entry, Routes.result(target, id)) },
            onNetwork = { nav.goTo(entry, Routes.NETWORK) },
            onCheckCopied = onCheckCopied,
        )
    }
}

internal fun NavGraphBuilder.result(
    nav: NavHostController,
    repository: AnalysisRepository,
    offlineChanges: Flow<Boolean> = flowOf(false),
    signedOut: () -> Boolean = { false },
    /** Whether the account has a VirusTotal key; null if this build has no accounts to keep one. */
    hasKey: Flow<Boolean>? = null,
    trusted: TrustedSitesRepository? = null,
) {
    composable(
        Routes.RESULT,
        arguments = listOf(
            navArgument(Routes.ARG_TARGET) { type = NavType.StringType },
            navArgument(Routes.ARG_ANALYSIS_ID) {
                type = NavType.LongType
                defaultValue = Routes.NO_ANALYSIS
            },
            navArgument(Routes.ARG_LINK) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
        ),
    ) { entry ->
        val target = entry.arguments?.getString(Routes.ARG_TARGET).orEmpty()
        val vm: ResultViewModel = viewModel(
            factory = ResultViewModel.factory(repository, target, entry.analysisId(), offlineChanges, hasKey ?: flowOf(false)),
        )
        val activity = LocalActivity.current
        ResultScreen(
            viewModel = vm,
            target = target,
            onBack = { nav.goBack(entry) },
            onDetail = { id, check -> nav.goTo(entry, Routes.detail(id, check)) },
            link = entry.arguments?.getString(Routes.ARG_LINK),
            onLeave = { activity?.moveTaskToBack(true) },
            onSignIn = if (signedOut()) ({ nav.goTo(entry, Routes.AUTH) }) else null,
            onAddKey = hasKey?.let { { nav.goTo(entry, if (signedOut()) Routes.AUTH else Routes.VIRUSTOTAL) } },
            trusted = trusted,
        )
    }
}

private fun NavGraphBuilder.detail(nav: NavHostController, container: AppContainer) {
    composable(
        Routes.DETAIL,
        arguments = listOf(
            navArgument(Routes.ARG_ANALYSIS_ID) { type = NavType.LongType },
            navArgument(Routes.ARG_CHECK) { type = NavType.StringType },
        ),
    ) { entry ->
        val vm: DetailViewModel = viewModel(
            factory = DetailViewModel.factory(container, entry.analysisId(), entry.check()),
        )
        DetailScreen(viewModel = vm, onBack = { nav.goBack(entry) })
    }
}

private fun NavGraphBuilder.secondary(nav: NavHostController, container: AppContainer, signedOut: () -> Boolean) {
    fun signIn(entry: NavBackStackEntry): (() -> Unit)? = if (signedOut()) ({ nav.goTo(entry, Routes.AUTH) }) else null
    composable(Routes.NETWORK) { entry -> NetworkScreen(container, onBack = { nav.goBack(entry) }) }
    composable(Routes.FAVORITES) { entry ->
        FavoritesScreen(
            container,
            onBack = { nav.goBack(entry) },
            onOpen = { nav.goTo(entry, Routes.result(it)) },
            onSignIn = signIn(entry),
        )
    }
    composable(Routes.HISTORY) { entry ->
        HistoryScreen(
            container,
            onBack = { nav.goBack(entry) },
            onOpenAnalysis = { id, target -> nav.goTo(entry, Routes.result(target, id)) },
            onSignIn = signIn(entry),
        )
    }
    composable(Routes.SETTINGS) { entry ->
        SettingsScreen(
            container,
            onBack = { nav.goBack(entry) },
            onScoreSettings = { nav.goTo(entry, Routes.SCORE_SETTINGS) },
            onSignIn = { nav.goTo(entry, Routes.AUTH) },
            onTrusted = { nav.goTo(entry, Routes.TRUSTED) },
            onVirusTotal = { nav.goTo(entry, Routes.VIRUSTOTAL) },
        )
    }
    composable(Routes.TRUSTED) { entry ->
        TrustedSitesScreen(container.trustedSites, container.analysisRepository, onBack = { nav.goBack(entry) })
    }
    composable(Routes.VIRUSTOTAL) { entry ->
        VirusTotalScreen(container, onBack = { nav.goBack(entry) }, onSignIn = { nav.goTo(entry, Routes.AUTH) })
    }
    composable(Routes.SCORE_SETTINGS) { entry ->
        ScoreSettingsScreen(container, onBack = { nav.goBack(entry) })
    }
}

private fun NavBackStackEntry.analysisId(): Long =
    arguments?.getLong(Routes.ARG_ANALYSIS_ID) ?: Routes.NO_ANALYSIS

private fun NavBackStackEntry.check(): String =
    arguments?.getString(Routes.ARG_CHECK).orEmpty()

/** Only navigates if the source screen is visible: ignores repeated taps during the transition. */
private fun NavHostController.goTo(origin: NavBackStackEntry, route: String) {
    if (origin.lifecycle.currentState == Lifecycle.State.RESUMED) {
        navigate(route) { launchSingleTop = true }
    }
}

private fun NavHostController.goBack(origin: NavBackStackEntry) {
    if (origin.lifecycle.currentState == Lifecycle.State.RESUMED) popBackStack()
}
