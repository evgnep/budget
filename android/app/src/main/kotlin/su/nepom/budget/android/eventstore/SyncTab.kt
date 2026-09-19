package su.nepom.budget.android.eventstore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.toJavaInstant
import org.koin.compose.koinInject
import su.nepom.budget.android.settings.MainSettingsRepository
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

// вкладка синхронизации для SettingsScreen
@Composable
fun SyncTab(
  eventStoreInteractor: EventStoreInteractor = koinInject(),
  settingsRepository: MainSettingsRepository = koinInject(),
) {
  val unsavedEventsCount by eventStoreInteractor.unsavedEventsCount.collectAsStateWithLifecycle()
  val placesInfo by eventStoreInteractor.placesInfo.collectAsStateWithLifecycle()
  val syncInProgress by eventStoreInteractor.syncState.collectAsStateWithLifecycle()
  val notification by eventStoreInteractor.notifications.collectAsStateWithLifecycle(initialValue = null)
  val settings by settingsRepository.settings.collectAsStateWithLifecycle()

  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Card(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Ещё не сохранённые события", style = MaterialTheme.typography.bodyMedium)
        Text(
          formatCount(unsavedEventsCount),
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
        )
      }
    }

    Card(modifier = Modifier.fillMaxWidth()) {
      Column(modifier = Modifier.padding(16.dp)) {
        Text(
          "ХРАНИЛИЩЕ СОБЫТИЙ",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
          "Источник (Syncthing)",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(settings?.eventsFolder?.toString() ?: "-", style = MaterialTheme.typography.bodyMedium)

        val otherPlaces = placesInfo.filter { it.place != settings?.place }
        if (otherPlaces.isNotEmpty()) {
          Spacer(modifier = Modifier.size(16.dp))
          Row(modifier = Modifier.fillMaxWidth()) {
            Text(
              "Место",
              modifier = Modifier.weight(1f),
              style = MaterialTheme.typography.labelMedium,
            )
            Text(
              "На диске",
              modifier = Modifier.weight(1f),
              style = MaterialTheme.typography.labelMedium,
            )
            Text(
              "Импорт.",
              modifier = Modifier.weight(1f),
              style = MaterialTheme.typography.labelMedium,
            )
          }
          HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
          otherPlaces.forEach { place ->
            Row(modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 4.dp)) {
              Text(
                place.place.code,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium
              )
              Text(
                formatCount(place.onDisk),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
              )
              Text(
                formatCount(place.inDb),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
              )
            }
          }
        }

        Spacer(modifier = Modifier.size(16.dp))
        Button(
          onClick = eventStoreInteractor::syncNow,
          enabled = !syncInProgress,
          modifier = Modifier.fillMaxWidth(),
        ) {
          if (syncInProgress) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp))
          } else {
            Text("Синхронизировать")
          }
        }
        Spacer(modifier = Modifier.size(8.dp))
        Text(
          formatNotification(notification),
          style = MaterialTheme.typography.bodySmall,
          color = if (notification is EventStoreNotification.Error) {
            MaterialTheme.colorScheme.error
          } else {
            MaterialTheme.colorScheme.onSurfaceVariant
          },
        )
      }
    }
  }
}

private fun formatCount(count: Int): String =
  String.format(Locale.US, "%,d", count).replace(',', ' ')

fun formatNotification(notification: EventStoreNotification?): String =
  when (notification) {
    null -> "Синхронизация ещё не выполнялась"
    is EventStoreNotification.SyncOk ->
      "Последняя синхронизация: ${
        dateTimeFormat.format(
          notification.time.toJavaInstant().atZone(ZoneId.systemDefault())
        )
      }" +
          " · импортировано ${notification.imported}"

    is EventStoreNotification.SavedOk -> "Сохранено событий: ${notification.count}"
    is EventStoreNotification.Error -> "Ошибка: ${notification.message}"
  }
