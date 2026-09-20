package su.nepom.budget.android.testutils

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Instant
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.android.createAndroidDatabase
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Place
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.rawMoney


// Runs XxxRepository against a real (Robolectric-backed) Room database, the same way it runs
// in the app, instead of a fake Session - so it also checks the Db.subscribe wiring, not just the
// in-memory diffing logic.
// application = Application::class: the manifest's real BudgetApplication would call startKoin()
// and open the production db, colliding across the several @Test methods in this class - this
// test builds its own isolated Db/Session per method instead, bypassing Koin entirely.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
abstract class AbstractRepositoryTest {

  protected lateinit var db: Db
  protected lateinit var session: Session

  protected val scope = CoroutineScope(Dispatchers.IO)

  @Before
  fun setUp() {
    Global.setCurrentUser("user")
    Global.setCurrentPlace(Place("test"))
    val context = ApplicationProvider.getApplicationContext<Context>()
    val name = "repo-${System.nanoTime()}.sqlite"
    context.getDatabasePath(name).also { it.parentFile?.mkdirs(); it.delete() }
    db = createAndroidDatabase(context, name, allowMainThreadQueries = true, logQueries = true)
    session = db.createSession("ui", blockingMode = false, createEvents = true, autoCommit = true)
  }

  @After
  fun tearDown() {
    runBlocking { runCatching { session.coroDbOp { close() } } }
    runCatching { db.close() }
    scope.cancel()
  }
}

object Mocks {
  fun currency(code: String, name: String) =
    CurrencyContent(CurrencyId(CurrencyCode(code)), name, 2, code, false)

  val rub = currency("rub", "Рубль")
  val usd = currency("usd", "Доллар")
  val eur = currency("eur", "Евро")

  fun account(
    name: String,
    currency: CurrencyContent = rub,
    kind: AccountKind = AccountKind.MONEY,
    budget: AccountBudget = AccountBudget.EMPTY,
  ) = AccountContent(
    AccountId(
      Uuid.generate()
    ),
    name = name,
    description = "",
    kind = kind,
    currency = currency.id,
    tags = setOf(),
    orderNo = 0,
    budget = budget,
  )

  val accountRubMoney1 = account("account rub money 1")
  val accountRubMoney2 = account("account rub money 2")
  val accountRubBudget1 = account("account rub budget 1", kind = AccountKind.BUDGET)
  val accountUsdMoney1 = account("account usd money 1", usd)
  val accountUsdMoney2 = account("account usd money 2", usd)
  val accountUsdBudget1 = account("account usd budget 1", usd, kind = AccountKind.BUDGET)

  fun transactionSimple(
    account1: AccountContent,
    account2: AccountContent,
    money1: Int,
    money2: Int = money1,
    date: Instant = Instant.fromEpochSeconds(0),
  ) = TransactionContent(Uuid.generate(), date, items = listOf(
    TransactionContentItem(account1.id, money1.rawMoney),
    TransactionContentItem(account2.id, money2.rawMoney),
  ))
}