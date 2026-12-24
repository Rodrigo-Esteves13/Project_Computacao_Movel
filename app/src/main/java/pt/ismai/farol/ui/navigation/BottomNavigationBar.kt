package pt.ismai.farol.ui.navigation

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState

/**
 * Bar at the bottom of the screen that switches between the [appItems]. Same structure as the course
 * example, with the Material 3 bar so the whole app uses one design library.
 */
@Composable
fun BottomNavigationBar(navController: NavController, appItems: List<Destination>) {
    // The selected item is in the primary colour; its indicator is the theme's secondaryContainer.
    val colors = NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.primary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
    )
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route
        appItems.forEach { item ->
            NavigationBarItem(
                // The label below already names the item, so the icon is silent for TalkBack.
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(stringResource(item.title)) },
                selected = currentRoute == item.route,
                onClick = { navController.switchTab(item.route) },
                colors = colors,
            )
        }
    }
}

/** The same tabs as [BottomNavigationBar], in a column beside the content, for wide screens. */
@Composable
fun SideNavigationBar(navController: NavController, appItems: List<Destination>) {
    val colors = NavigationRailItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.primary,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
    )
    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route
        appItems.forEach { item ->
            NavigationRailItem(
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(stringResource(item.title)) },
                selected = currentRoute == item.route,
                onClick = { navController.switchTab(item.route) },
                colors = colors,
            )
        }
    }
}

/**
 * Opens a bottom bar screen without stacking copies, keeping what each tab was showing. Pops to
 * the home screen, the start destination.
 */
fun NavController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Destination.Home.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * Somebody signed in or out: goes to the home screen and forgets everything, the back stack and also
 * what each tab saved, so nobody can get a screen of the previous account back.
 */
fun NavController.changeAccount() {
    navigate(Routes.HOME) { popUpTo(0) }
    Destination.toList.forEach { clearBackStack(it.route) }
}
