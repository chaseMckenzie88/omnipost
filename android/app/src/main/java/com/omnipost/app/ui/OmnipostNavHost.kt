package com.omnipost.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.omnipost.app.OmnipostApp
import com.omnipost.app.ui.dashboard.DashboardScreen
import com.omnipost.app.ui.dashboard.DashboardViewModel
import com.omnipost.app.ui.newpost.NewPostScreen
import com.omnipost.app.ui.newpost.NewPostViewModel

private object Routes {
    const val DASHBOARD = "dashboard"
    const val NEW_POST = "new_post"
    const val ACCOUNTS = "accounts"
}

@Composable
fun OmnipostNavHost() {
    val navController = rememberNavController()
    val app = LocalContext.current.applicationContext as OmnipostApp

    NavHost(navController = navController, startDestination = Routes.DASHBOARD) {

        composable(Routes.DASHBOARD) {
            DashboardScreen(
                viewModel = viewModel(factory = DashboardViewModel.Factory(app.repository)),
                onCompose = { navController.navigate(Routes.NEW_POST) },
                onConnectAccounts = { navController.navigate(Routes.ACCOUNTS) },
            )
        }

        composable(Routes.NEW_POST) {
            NewPostScreen(
                viewModel = viewModel(
                    factory = NewPostViewModel.Factory(app, app.repository)
                ),
                onBack = { navController.popBackStack() },
                onScheduled = { navController.popBackStack() },
            )
        }

        composable(Routes.ACCOUNTS) {
            // Intentionally a stub: connecting an account requires the OAuth flows,
            // which are not built yet on either the app or the backend side.
            AccountsPlaceholderScreen(onBack = { navController.popBackStack() })
        }
    }
}
