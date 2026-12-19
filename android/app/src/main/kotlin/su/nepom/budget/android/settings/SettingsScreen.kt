package su.nepom.budget.android.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import su.nepom.budget.android.eventstore.SyncTab
import su.nepom.budget.android.util.borderError
import su.nepom.budget.android.util.collectAsMutableStateWithLifecycle
import su.nepom.budget.android.util.colorError
import su.nepom.budget.android.util.set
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
fun SettingsScreen(
  onBack: () -> Unit,
  viewModel: SettingsViewModel = koinViewModel(),
) {
  val context = LocalContext.current
  val mainSettingsState = viewModel.repository.settings.collectAsMutableStateWithLifecycle().let {
    remember(it.value) {
      // neverEqualPolicy: MainSettingsDto - data class, its equals() only sees constructor
      // fields, so recalcAccess()'s copy() (same fields, new derived hasFullFileAccess) would
      // look "equal" to structural equality and Compose would skip recomposition.
      mutableStateOf(
        it.value ?: MainSettingsDto(Paths.get(""), "", Place.NULL, context),
        neverEqualPolicy(),
      )
    }
  }
  SettingsScreenContent(
    onBack = onBack,
    onSave = viewModel::save,
    mainSettingsState = mainSettingsState
  )
}

@Preview//(device = "spec:width=640px,height=300px,dpi=120,orientation=landscape")
@Composable
private fun SettingsScreenPreview() {
  val state = remember {
    mutableStateOf(MainSettingsDto(Paths.get("z:"), "Иван", Place("preview"), null))
  }
  MaterialTheme {
    SettingsScreenContent(mainSettingsState = state, onBack = {}, onSave = {})
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreenContent(
  onBack: () -> Unit,
  onSave: suspend (MainSettingsDto) -> Unit,
  mainSettingsState: MutableState<MainSettingsDto>
) {
  val coroutineScope = rememberCoroutineScope()
  var selectedTab by remember { mutableIntStateOf(1) }
  var saving by remember { mutableStateOf(false) }

  // Настройки нельзя отменить, если они были невалидны уже при открытии формы.
  val canCancel = remember { mainSettingsState.value.isValid }
  if (!canCancel) selectedTab = 0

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
              // A second tap while saving would call onBack() twice and pop the main screen too.
              if (!saving) {
                saving = true
                coroutineScope.launch {
                  onSave(mainSettingsState.value)
                  // onSave() suspends through a DB dispatcher; force back onto the main thread before
                  // navigating, since NavController requires it (Lifecycle.setCurrentState check).
                  withContext(Dispatchers.Main.immediate) { onBack() }
                }
              }
            },
            enabled = mainSettingsState.value.isValid && !saving,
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
          if (index == 0 || canCancel) {
            Tab(
              selected = selectedTab == index,
              onClick = { selectedTab = index },
              text = { Text(title) },
            )
          }
        }
      }
      Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        if (selectedTab == 0) {
          GeneralTab(mainSettingsState)
        } else {
          SyncTab()
        }
      }
    }
  }
}

@Composable
private fun GeneralTab(mainSettingsState: MutableState<MainSettingsDto>) {
  val context = LocalContext.current
  val manageStorageLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.StartActivityForResult(),
  ) { mainSettingsState.set { recalcAccess() } }
  val legacyPermissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { mainSettingsState.set { recalcAccess() } }
  val folderPickerLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.OpenDocumentTree(),
  ) { uri ->
    if (uri != null) {
      treeUriToPath(uri)?.let { mainSettingsState.set { copy(eventsFolder = it) } }
    }
  }
  val mainSettings by mainSettingsState
  val folderError = mainSettings.eventsFolderError
  Column(modifier = Modifier.padding(16.dp)) {
    Text(
      "СИНХРОНИЗАЦИЯ",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.size(8.dp))
    if (!mainSettings.hasFullFileAccess) {
      Text(
        "Приложению нужен доступ ко всем файлам, чтобы читать и писать папку с событиями.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
      )
      Spacer(modifier = Modifier.size(8.dp))
      Button(onClick = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          manageStorageLauncher.launch(
            Intent(
              Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
              Uri.parse("package:${context.packageName}"),
            )
          )
        } else {
          legacyPermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
      }) {
        Text("Дать доступ к файлам")
      }
      Spacer(modifier = Modifier.size(16.dp))
    }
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
        .padding(12.dp)
        .testTag("settings_events_folder"),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(Icons.Filled.Folder, contentDescription = null)
      Spacer(modifier = Modifier.size(8.dp))
      Text(
        mainSettings.eventsFolder.toString(),
        modifier = Modifier.weight(1f),
        style = MaterialTheme.typography.bodySmall,
      )
      Icon(Icons.Filled.ChevronRight, contentDescription = null)
    }
    Spacer(modifier = Modifier.size(4.dp))
    Text(
      folderError
        ?: "Укажите папку, которую уже настроили как общую в Syncthing на этом устройстве. Приложение только читает и пишет файлы туда - саму синхронизацию между устройствами делает Syncthing.",
      style = MaterialTheme.typography.bodySmall,
      color = colorError(folderError, MaterialTheme.colorScheme.onSurfaceVariant),
    )

    Spacer(modifier = Modifier.size(24.dp))
    Text(
      "ПРОФИЛЬ",
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.size(8.dp))
    val nameError = mainSettings.nameError
    OutlinedTextField(
      value = mainSettings.user,
      onValueChange = { mainSettingsState.set { copy(user = it.trim()) } },
      label = { Text("Ваше имя") },
      isError = nameError != null,
      supportingText = supportingTextError(nameError),
      modifier = Modifier.fillMaxWidth().testTag("settings_user"),
    )
    Spacer(modifier = Modifier.size(12.dp))
    val placeError = mainSettings.placeError
    OutlinedTextField(
      value = mainSettings.place.code,
      onValueChange = { mainSettingsState.set { copy(place = Place(it.trim())) } },
      label = { Text("Текущее место") },
      isError = placeError != null,
      supportingText = {
        Text(
          placeError
            ?: "Латинские буквы и цифры - используется, чтобы отличать это устройство от других при синхронизации"
        )
      },
      modifier = Modifier.fillMaxWidth().testTag("settings_place"),
    )
  }
}
