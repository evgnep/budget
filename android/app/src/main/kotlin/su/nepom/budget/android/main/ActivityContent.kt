package su.nepom.budget.android.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.koin.compose.koinInject
import su.nepom.budget.android.di.AppReadiness
import su.nepom.budget.android.eventstore.EventStoreInteractor
import su.nepom.budget.android.settings.MainSettingsRepository
import su.nepom.budget.android.settings.SettingsRoute
import su.nepom.budget.android.settings.SettingsScreen

@Composable
fun ActivityContent(readiness: AppReadiness = koinInject()) {
  val ready by readiness.ready.collectAsStateWithLifecycle()

  MaterialTheme {
    Surface(modifier = Modifier.fillMaxSize()) {
      when {
        // база и основные бины не загружены
        !ready -> LoadingIndicator()
        // настройки не считаны из БД
        koinInject<MainSettingsRepository>().settings.collectAsStateWithLifecycle().value == null ->
          LoadingIndicator()

        else -> NavHostComponent()
      }
    }
  }
}

@Composable
private fun NavHostComponent(
  settingsRepository: MainSettingsRepository = koinInject(),
  eventStoreInteractor: EventStoreInteractor = koinInject(),
) {
  val navController = rememberNavController()
  val syncNow by eventStoreInteractor.syncState.collectAsStateWithLifecycle()
  val settings by settingsRepository.settings.collectAsStateWithLifecycle()

  Box(
    modifier = Modifier.fillMaxSize()
  ) {
    NavHost(navController = navController, startDestination = MainRoute) {
      composable<MainRoute> {
        if (settings?.isValid == true) {
          MainScreen(
            onSettingsClick = { navController.navigate(SettingsRoute) }
          )
        }
      }
      composable<SettingsRoute> { SettingsScreen(onBack = { navController.popBackStack() }) }
    }
    LaunchedEffect(settings?.isValid) {
      if (settings?.isValid != true) {
        navController.navigate(SettingsRoute) { launchSingleTop = true }
      }
    }
    // Block user input during sync instead of unmounting the screen, so tab/scroll state survives.
    if (syncNow) {
      SyncBlockingOverlay()
    }
  }
}

@Composable
private fun LoadingIndicator() {
  Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(
      modifier = Modifier.size(160.dp),
      strokeWidth = 6.dp
    )
  }
}

@Composable
private fun SyncBlockingOverlay() {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black.copy(alpha = 0.3f))
      .pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            awaitPointerEvent().changes.forEach { it.consume() }
          }
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    LoadingIndicator()
  }
}
