package su.nepom.budget.android.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import su.nepom.budget.model.Place
import su.nepom.budget.model.userValidationError
import java.nio.file.Files
import java.nio.file.Path

data class MainSettingsDto(
  val eventsFolder: Path,
  val user: String,
  val place: Place,
  val context: Context?,
) {
  val nameError = userValidationError(user)

  val placeError = place.validationError

  val eventsFolderError =
    if (isFolderAccessible(eventsFolder)) null
    else "Папка несуществует или недоступна на чтение или запись"

  val hasFullFileAccess: Boolean = context?.let { hasFullFileAccess(it) } ?: true

  fun recalcAccess(): MainSettingsDto = copy()

  val isValid: Boolean = nameError == null && placeError == null && eventsFolderError == null
      && hasFullFileAccess
}

// treeUriToPath returns a plain filesystem path, not a content:// uri, so we need
// broad filesystem access (not just the SAF grant from the folder picker) to read/write it.
fun hasFullFileAccess(context: Context): Boolean =
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    Environment.isExternalStorageManager()
  } else {
    ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.WRITE_EXTERNAL_STORAGE,
    ) == PackageManager.PERMISSION_GRANTED
  }


private fun isFolderAccessible(path: Path): Boolean =
  path.toString().isNotBlank() && Files.isDirectory(path) &&
      Files.isReadable(path) && Files.isWritable(path)