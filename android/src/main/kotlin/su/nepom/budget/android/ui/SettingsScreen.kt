package su.nepom.budget.android.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import su.nepom.budget.android.AppContainer

@Composable
fun SettingsScreen(container: AppContainer, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var folder by remember { mutableStateOf(container.settings.eventsFolder ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }

    val hasAllFiles = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("place: ${container.settings.place}", style = MaterialTheme.typography.bodyMedium)

        OutlinedTextField(
            value = folder,
            onValueChange = { folder = it },
            label = { Text("Папка событий, напр. /storage/emulated/0/Budget") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = { container.settings.eventsFolder = folder.trim().ifBlank { null }; status = "Путь сохранён" },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Сохранить путь") }

        if (!hasAllFiles) {
            Button(
                onClick = {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        .setData(Uri.parse("package:" + context.packageName))
                    context.startActivity(intent)
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Разрешить доступ ко всем файлам") }
        } else {
            Text("Доступ к файлам: есть", style = MaterialTheme.typography.bodySmall)
        }

        Button(
            onClick = {
                syncing = true
                status = "Синхронизация..."
                scope.launch {
                    val r = container.events.sync()
                    status = r.error?.let { "Ошибка: $it" }
                        ?: "Импортировано ${r.imported}, экспортировано ${r.exported}"
                    syncing = false
                }
            },
            enabled = !syncing,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Синхронизировать") }

        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}
