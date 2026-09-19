package su.nepom.budget.android.settings

import su.nepom.budget.model.Place
import su.nepom.budget.model.userValidationError
import java.nio.file.Files
import java.nio.file.Path

data class MainSettingsDto(
  val eventsFolder: Path,
  val user: String,
  val place: Place,
) {
  val nameError = userValidationError(user)

  val placeError = place.validationError

  val eventsFolderError =
    if (isFolderAccessible(eventsFolder)) null
    else "Папка несуществует или недоступна на чтение или запись"

  val isValid: Boolean = nameError == null && placeError == null && eventsFolderError == null
}

private fun isFolderAccessible(path: Path): Boolean =
  path.toString().isNotBlank() && Files.isDirectory(path) &&
      Files.isReadable(path) && Files.isWritable(path)