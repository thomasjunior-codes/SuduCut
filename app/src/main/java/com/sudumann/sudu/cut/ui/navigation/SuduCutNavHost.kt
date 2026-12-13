package com.sudumann.sudu.cut.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.sudumann.sudu.cut.ui.collage.CollageEditorRoute as CollageEditorScreen
import com.sudumann.sudu.cut.ui.editor.EditorRoute
import com.sudumann.sudu.cut.ui.home.HomeScreen
import com.sudumann.sudu.cut.ui.photo.PhotoEditorRoute as PhotoEditorScreen
import com.sudumann.sudu.cut.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable

// Type-safe routes (Navigation Compose + kotlinx.serialization).
@Serializable
data object HomeRoute

@Serializable
data class VideoEditorRoute(val projectId: String)

@Serializable
data class PhotoEditorRoute(val projectId: String)

@Serializable
data class CollageEditorRoute(val projectId: String)

@Serializable
data object SettingsRoute

@Composable
fun SuduCutNavHost(
    navController: NavHostController = rememberNavController(),
) {
    NavHost(navController = navController, startDestination = HomeRoute) {

        composable<HomeRoute> {
            HomeScreen(
                onOpenVideoEditor = { projectId -> navController.navigate(VideoEditorRoute(projectId)) },
                onOpenPhotoEditor = { projectId -> navController.navigate(PhotoEditorRoute(projectId)) },
                onOpenCollageEditor = { projectId -> navController.navigate(CollageEditorRoute(projectId)) },
                onOpenSettings = { navController.navigate(SettingsRoute) },
            )
        }

        composable<VideoEditorRoute> { entry ->
            val route = entry.toRoute<VideoEditorRoute>()
            EditorRoute(
                projectId = route.projectId,
                onBack = { navController.navigateUp() },
            )
        }

        composable<PhotoEditorRoute> { entry ->
            val route = entry.toRoute<PhotoEditorRoute>()
            PhotoEditorScreen(
                projectId = route.projectId,
                onBack = { navController.navigateUp() },
            )
        }

        composable<CollageEditorRoute> { entry ->
            val route = entry.toRoute<CollageEditorRoute>()
            CollageEditorScreen(
                projectId = route.projectId,
                onBack = { navController.navigateUp() },
            )
        }

        composable<SettingsRoute> {
            SettingsScreen(onBack = { navController.navigateUp() })
        }
    }
}
