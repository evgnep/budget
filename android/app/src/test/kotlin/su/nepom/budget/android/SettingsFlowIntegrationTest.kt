package su.nepom.budget.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import su.nepom.budget.db.Db
import java.nio.file.Files

// Runs the settings screen against a freshly created, empty database, exactly like a first launch
// on a new device: the app must land on the settings screen, and after entering valid settings and
// saving it must return to the main screen.
@RunWith(RobolectricTestRunner::class)
@Config(application = TestBudgetApplication::class, sdk = [34])
class SettingsFlowIntegrationTest {

  @get:Rule
  val composeTestRule = createAndroidComposeRule<MainActivity>()

  // Simulates picking a folder in the SAF dialog: it is the tree Uri the fake result below reports.
  private val fakeFolderUri: Uri =
    DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents", "primary:BudgetTest")

  @Before
  fun setUp() {
    shadowOf(composeTestRule.activity).grantPermissions(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
    Files.createDirectories(Environment.getExternalStorageDirectory().toPath().resolve("BudgetTest"))
  }

  @Test
  fun `empty db opens settings, save returns to main`() {
    // Empty settings are invalid, so the app must land on the settings screen.
    composeTestRule.waitUntil(timeoutMillis = 10_000) {
      composeTestRule.onAllNodesWithText("Настройки").fetchSemanticsNodes().isNotEmpty()
    }

    composeTestRule.onNodeWithTag("settings_events_folder").performClick()
    // The folder picker launches ACTION_OPEN_DOCUMENT_TREE; Robolectric only records it instead of
    // showing a real system picker, so answer it here as if the user picked "BudgetTest".
    shadowOf(composeTestRule.activity).receiveResult(
      Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),
      Activity.RESULT_OK,
      Intent().setData(fakeFolderUri),
    )

    composeTestRule.onNodeWithTag("settings_user").performTextInput("Тест")
    composeTestRule.onNodeWithTag("settings_place").performTextInput("test1")

    // The sync-in-progress overlay (MainScreen.kt) briefly blocks all clicks while a background
    // sync runs, so retry the click until it actually lands and the settings screen is left.
    composeTestRule.waitUntil(timeoutMillis = 10_000) {
      val stillOnSettings = composeTestRule.onAllNodesWithText("Настройки").fetchSemanticsNodes().isNotEmpty()
      if (stillOnSettings) {
        runCatching { composeTestRule.onNodeWithText("Сохранить").performClick() }
      }
      !stillOnSettings
    }

    // After a successful save the app must go back to the main screen.
    composeTestRule.waitUntil(timeoutMillis = 10_000) {
      composeTestRule.onAllNodesWithText("Дашборд").fetchSemanticsNodes().isNotEmpty()
    }
    composeTestRule.onNodeWithText("Бюджет").assertExists()

    GlobalContext.get().get<Db>().close()
  }
}
