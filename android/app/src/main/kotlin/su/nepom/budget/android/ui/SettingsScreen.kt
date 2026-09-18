package su.nepom.budget.android.ui

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import su.nepom.budget.android.model.SettingsState
import su.nepom.budget.android.model.SettingsViewModel
import su.nepom.budget.android.model.rememberSettingsState
import su.nepom.budget.android.util.borderError
import su.nepom.budget.android.util.colorError
import su.nepom.budget.android.util.supportingTextError
import su.nepom.budget.model.Place
import java.nio.file.Path
import java.nio.file.Paths

private val tabTitles = listOf("Общие", "Синхронизация")

// Syncthing only exposes plain folders on primary external storage, so this is enough for now.
private fun treeUriToPath(uri: Uri): Path? {
    val docId = DocumentsContract.getTreeDocumentId(uri)
    val (volume, relativePath) = docId.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
    if (!volume.equals("primary", ignoreCase = true)) return null
    return Paths.get(Environment.getExternalStorageDirectory().absolutePath, relativePath)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, viewModel: SettingsViewModel = viewModel()) {
    var selectedTab by remember { mutableIntStateOf(0) }

    val settingsState = rememberSettingsState()
    // Настройки нельзя отменить, если они были невалидны уже при открытии формы.
    val canCancel = remember { settingsState.isValid() }
    BackHandler(enabled = canCancel, onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    if (canCancel) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (selectedTab == 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (canCancel) {
                        TextButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                            Text("Отмена")
                        }
                    }
                    Button(
                        onClick = {
                            viewModel.save(settingsState)
                            onBack()
                        },
                        enabled = settingsState.isValid(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Сохранить")
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding)) {
            TabRow(selectedTabIndex = selectedTab) {
                tabTitles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) },
                    )
                }
            }
            if (selectedTab == 0) {
                GeneralTab(settingsState)
            }
        }
    }
}

@Composable
private fun GeneralTab(settingsState: SettingsState) {
    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            treeUriToPath(uri)?.let { settingsState.eventsFolder.value = it }
        }
    }

    val folderError = settingsState.eventsFolderError
    Column(modifier = Modifier.padding(16.dp)) {
        Text("СИНХРОНИЗАЦИЯ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.size(8.dp))
        Text("Папка с событиями (Syncthing)", style = MaterialTheme.typography.bodyMedium)
        Spacer(modifier = Modifier.size(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .borderError(
                    folderError,
                    shape = RoundedCornerShape(8.dp),
                )
                .clickable { folderPickerLauncher.launch(null) }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Folder, contentDescription = null)
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                settingsState.eventsFolder.value.toString(),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
            )
            Icon(Icons.Filled.ChevronRight, contentDescription = null)
        }
        Spacer(modifier = Modifier.size(4.dp))
        Text(
            folderError ?:
                "Укажите папку, которую уже настроили как общую в Syncthing на этом устройстве. Приложение только читает и пишет файлы туда - саму синхронизацию между устройствами делает Syncthing.",
            style = MaterialTheme.typography.bodySmall,
            color = colorError(folderError, MaterialTheme.colorScheme.onSurfaceVariant),
        )

        Spacer(modifier = Modifier.size(24.dp))
        Text("ПРОФИЛЬ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.size(8.dp))
        val nameError = settingsState.nameError
        OutlinedTextField(
            value = settingsState.name.value,
            onValueChange = { settingsState.name.value = it.trim() },
            label = { Text("Ваше имя") },
            isError = nameError != null,
            supportingText = supportingTextError(nameError),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.size(12.dp))
        val placeError = settingsState.placeError
        OutlinedTextField(
            value = settingsState.place.value.code,
            onValueChange = { settingsState.place.value = Place(it.trim()) },
            label = { Text("Текущее место") },
            isError = placeError != null,
            supportingText = {
                Text(placeError
                    ?: "Латинские буквы и цифры - используется, чтобы отличать это устройство от других при синхронизации")
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
