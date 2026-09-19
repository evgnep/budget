package su.nepom.budget.android.currency

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.android.createAndroidDatabase
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Place
import kotlin.time.Duration.Companion.seconds

// Runs CurrencyRepository against a real (Robolectric-backed) Room database, the same way it runs
// in the app, instead of a fake Session - so it also checks the Db.subscribe wiring, not just the
// in-memory diffing logic.
// application = Application::class: the manifest's real BudgetApplication would call startKoin()
// and open the production db, colliding across the several @Test methods in this class - this
// test builds its own isolated Db/Session per method instead, bypassing Koin entirely.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CurrencyRepositoryTest {

  private lateinit var db: Db
  private lateinit var session: Session

  private val scope = CoroutineScope(Dispatchers.IO)

  @Before
  fun setUp() {
    Global.setCurrentUser("user")
    Global.setCurrentPlace(Place("test"))
    val context = ApplicationProvider.getApplicationContext<Context>()
    val name = "currency-repo-${System.nanoTime()}.sqlite"
    context.getDatabasePath(name).also { it.parentFile?.mkdirs(); it.delete() }
    db = createAndroidDatabase(context, name, allowMainThreadQueries = true)
    session = db.createSession("ui", blockingMode = false, createEvents = true, autoCommit = true)
  }

  @After
  fun tearDown() {
    // close() must run through coroDbOp too (see CLAUDE.md) - the session is thread-bound to
    // whichever thread first ran an op on it (coroDbOp's own dedicated thread here), and calling
    // close() straight from the test thread would silently fail its thread check, leaking that
    // dedicated executor thread across tests.
    runBlocking { runCatching { session.coroDbOp { close() } } }
    runCatching { db.close() }
    scope.cancel()
  }

  private fun currency(code: String, name: String) =
    CurrencyContent(CurrencyId(CurrencyCode(code)), name, 2, code, false)

  private fun createRepository() = CurrencyRepository(session, scope)

  // AndroidSession binds itself to whichever thread runs its first operation, and coroDbOp always
  // hops to its own dedicated thread - so every session access in this test, including setup,
  // must go through coroDbOp too, exactly like CurrencyRepository itself does.
  //
  // Test method names here are kept short on purpose: Robolectric embeds the full test name into
  // its per-test sandbox tmp path, and a long name pushes that path over Windows' MAX_PATH, which
  // then makes SQLite fail to open the (perfectly valid, short) db file with a useless CANTOPEN.
  @Test
  fun `initial load reads existing currencies`() = runBlocking<Unit> {
    val rub = currency("rub", "Рубль")
    val usd = currency("usd", "Доллар")
    session.coroDbOp { save(rub, usd) }

    val repository = createRepository()

    val items = withTimeout(5.seconds) { repository.currencies.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value }).containsExactlyInAnyOrder(rub, usd)
  }

  @Test
  fun `db insert appends to the live list`() = runBlocking<Unit> {
    val rub = currency("rub", "Рубль")
    session.coroDbOp { save(rub) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.currencies.items.first { it.size == 1 } }

    val eur = currency("eur", "Евро")
    session.coroDbOp { save(eur) }

    val items = withTimeout(5.seconds) { repository.currencies.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value }).containsExactlyInAnyOrder(rub, eur)
  }

  @Test
  fun `db update refreshes the live entity in place`() = runBlocking<Unit> {
    val rub = currency("rub", "Рубль")
    session.coroDbOp { save(rub) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.currencies.items.first { it.size == 1 } }

    var lastName: String? = null
    val entityBefore = repository.currencies[rub.id.uuid]
    assertThat(entityBefore).isNotNull
    entityBefore!!.content
      .onEach { lastName = it.name }
      .launchIn(scope)

    val renamed = rub.copy(name = "Российский рубль")
    session.coroDbOp { save(renamed) }
    withTimeout(5.seconds) { entityBefore!!.content.first { it == renamed } }

    assertThat(repository.currencies.items.value).hasSize(1)
    assertThat(repository.currencies[rub.id.uuid]).isSameAs(entityBefore)
    assertThat(lastName).isEqualTo(renamed.name)
  }
}
