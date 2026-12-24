package pt.ismai.farol.ui.navigation

import android.widget.Toast
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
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
import pt.ismai.farol.AppContainer
import pt.ismai.farol.R
import pt.ismai.farol.domain.AnalysisRepository
import pt.ismai.farol.domain.AuthSession
import pt.ismai.farol.ui.screens.link.LinkIntro
import pt.ismai.farol.ui.screens.auth.AuthScreen
import pt.ismai.farol.ui.screens.auth.AuthViewModel
import pt.ismai.farol.ui.screens.score.ScoreSettingsScreen
import pt.ismai.farol.ui.screens.settings.SettingsScreen
import pt.ismai.farol.ui.screens.detail.DetailScreen
import pt.ismai.farol.ui.screens.detail.DetailViewModel
import pt.ismai.farol.ui.screens.favorites.FavoritesScreen
import pt.ismai.farol.ui.screens.history.HistoryScreen
import pt.ismai.farol.ui.screens.home.HomeScreen
import pt.ismai.farol.ui.screens.home.HomeViewModel
import pt.ismai.farol.ui.screens.network.NetworkScreen
import pt.ismai.farol.ui.screens.result.ResultScreen
import pt.ismai.farol.ui.screens.result.ResultViewModel

/**
 * The scaffold of the app: the bottom bar and, above it, the current screen. It also decides between
 * the sign-in screen and the app from the account session; draws nothing until it is known.
 */
@Composable
fun MainProgram(
    container: AppContainer,
    modifier: Modifier = Modifier,
    /** Targets received from the share sheet; offered as soon as the user is past the sign-in screen. */
    sharedTargets: List<String> = emptyList(),
    onSharedHandled: () -> Unit = {},
    /** The user wants the addresses in the text they copied, for example from a message. */
    onCheckCopied: () -> Unit = {},
    /** Already confirmed over the app where the link was tapped: opened without asking again. */
    acceptedTarget: String? = null,
    onAcceptedOpened: () -> Unit = {},
    /** The favorites notification was tapped; honoured once the user is past the sign-in screen. */
    openFavorites: Boolean = false,
    onFavoritesOpened: () -> Unit = {},
    /** Links of the shared text that are not in [sharedTargets]. */
    ignoredLinks: Int = 0,
    /** [acceptedTarget] waited too long to be opened without asking. */
    acceptedExpired: () -> Boolean = { false },
) {
    val session by container.auth.session.collectAsStateWithLifecycle(AuthSession.Loading)
    if (session is AuthSession.Loading) return
    val navController = rememberNavController()
    val start = remember { if (session is AuthSession.SignedOut) Routes.AUTH else Routes.HOME }
    // Signing out (or in) replaces the whole back stack, so back never reaches the previous account's screens.
    LaunchedEffect(session) {
        val onAuth = navController.currentDestination?.route == Routes.AUTH
        when {
            session is AuthSession.SignedOut && !onAuth -> navController.leaveAccount()
            session !is AuthSession.SignedOut && onAuth -> navController.navigate(Routes.HOME) { popUpTo(0) }
        }
    }
    // Declared after the gate above, so after a sign-in the home screen is under the favorites.
    LaunchedEffect(openFavorites, session) {
        if (openFavorites && session !is AuthSession.SignedOut) {
            navController.switchTab(Routes.FAVORITES)
            // The tab may bring back a result that was left open in it: show the list itself.
            navController.popBackStack(Routes.FAVORITES, inclusive = false)
            onFavoritesOpened()
        }
    }
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(acceptedTarget, session) {
        if (acceptedTarget == null) return@LaunchedEffect
        if (session is AuthSession.SignedOut) {
            Toast.makeText(context, resources.getString(R.string.link_pending_sign_in, acceptedTarget), Toast.LENGTH_LONG).show()
        } else {
            if (acceptedExpired()) {
                Toast.makeText(context, R.string.link_pending_expired, Toast.LENGTH_LONG).show()
            } else {
                navController.openShared(acceptedTarget)
            }
            onAcceptedOpened()
        }
    }
    LaunchedEffect(container) {
        container.analysisRepository.saveFailures.collect {
            Toast.makeText(context, R.string.error_save_failed, Toast.LENGTH_LONG).show()
        }
    }
    val entry by navController.currentBackStackEntryAsState()
    val showBar = Destination.toList.any { it.route == entry?.destination?.route }
    Scaffold(
        modifier = modifier,
        // Each screen has its own Scaffold, which takes care of the system bars.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { if (showBar) BottomNavigationBar(navController, appItems = Destination.toList) },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            AppNavigation(navController, container, start, onCheckCopied)
        }
    }
    if (sharedTargets.isNotEmpty() && session !is AuthSession.SignedOut) {
        SharedTargetPrompt(navController, sharedTargets, onSharedHandled, ignoredLinks)
    }
    // On the home screen, so after the sign-in, and never over something the user came to do.
    LinkIntro(
        visible = entry?.destination?.route == Routes.HOME &&
            sharedTargets.isEmpty() && acceptedTarget == null && !openFavorites,
    )
}

private const val NAV_MS = 280

/** One composable for each route. */
@Composable
fun AppNavigation(
    navController: NavHostController,
    container: AppContainer,
    startDestination: String,
    onCheckCopied: () -> Unit = {},
) {
    NavHost(
        navController,
        startDestination = startDestination,
        // A short slide with a fade, a little scale on the way out: the screens glide, not jump.
        enterTransition = { fadeIn(tween(NAV_MS)) + slideInHorizontally(tween(NAV_MS)) { it / 12 } + scaleIn(tween(NAV_MS), 0.97f) },
        exitTransition = { fadeOut(tween(NAV_MS / 2)) + scaleOut(tween(NAV_MS), 0.97f) },
        popEnterTransition = { fadeIn(tween(NAV_MS)) + scaleIn(tween(NAV_MS), 0.97f) },
        popExitTransition = { fadeOut(tween(NAV_MS / 2)) + slideOutHorizontally(tween(NAV_MS)) { it / 12 } },
    ) {
        composable(Routes.AUTH) {
            AuthScreen(viewModel(factory = AuthViewModel.factory(container)))
        }
        home(navController, container, onCheckCopied)
        result(navController, container.analysisRepository, container.offlineChanges)
        detail(navController, container)
        secondary(navController, container)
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
) {
    composable(
        Routes.RESULT,
        arguments = listOf(
            navArgument(Routes.ARG_TARGET) { type = NavType.StringType },
            navArgument(Routes.ARG_ANALYSIS_ID) {
                type = NavType.LongType
                defaultValue = Routes.NO_ANALYSIS
            },
        ),
    ) { entry ->
        val target = entry.arguments?.getString(Routes.ARG_TARGET).orEmpty()
        val vm: ResultViewModel = viewModel(
            factory = ResultViewModel.factory(repository, target, entry.analysisId(), offlineChanges),
        )
        ResultScreen(
            viewModel = vm,
            target = target,
            onBack = { nav.goBack(entry) },
            onDetail = { id, check -> nav.goTo(entry, Routes.detail(id, check)) },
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

private fun NavGraphBuilder.secondary(nav: NavHostController, container: AppContainer) {
    composable(Routes.NETWORK) { entry -> NetworkScreen(container, onBack = { nav.goBack(entry) }) }
    composable(Routes.FAVORITES) { entry ->
        FavoritesScreen(
            container,
            onBack = { nav.goBack(entry) },
            onOpen = { nav.goTo(entry, Routes.result(it)) },
        )
    }
    composable(Routes.HISTORY) { entry ->
        HistoryScreen(
            container,
            onBack = { nav.goBack(entry) },
            onOpenAnalysis = { id, target -> nav.goTo(entry, Routes.result(target, id)) },
        )
    }
    composable(Routes.SETTINGS) { entry ->
        SettingsScreen(
            container,
            onBack = { nav.goBack(entry) },
            onScoreSettings = { nav.goTo(entry, Routes.SCORE_SETTINGS) },
        )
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
