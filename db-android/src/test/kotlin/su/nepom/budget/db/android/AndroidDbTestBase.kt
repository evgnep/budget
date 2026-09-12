package su.nepom.budget.db.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.datetime.Instant
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.Event
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountCode
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Place
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import kotlin.time.Duration.Companion.seconds

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
abstract class AndroidDbTestBase {
    protected lateinit var db: Db
    protected lateinit var session: Session
    protected val received = mutableListOf<Event<*>>()

    @Before
    fun baseSetUp() {
        Global.setCurrentUser("user")
        Global.setCurrentPlace(Place("test"))
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val name = "test-${System.nanoTime()}.sqlite"
        ctx.getDatabasePath(name).also { it.parentFile?.mkdirs(); it.delete() }
        db = createAndroidDatabase(ctx, name, allowMainThreadQueries = true)
        db.subscribe(Db.SubscribeKind.ALL) { received.addAll(it) }
        session = db.createSession("test")
    }

    @After
    fun baseTearDown() {
        runCatching { session.close() }
        runCatching { db.close() }
    }

    companion object {
        val TIME_MOMENT: Instant = Instant.fromEpochSeconds(365L * 24 * 60 * 60 * 50)

        fun currency(code: String, name: String) =
            CurrencyContent(CurrencyId(CurrencyCode(code)), name, 2, code, false)

        fun account(name: String, currency: CurrencyContent, kind: AccountKind = AccountKind.MONEY) =
            AccountContent(AccountId(AccountCode(name)), name, "", currency.id, kind, setOf(), 4242)

        fun transaction(
            vararg items: Pair<AccountContent, Int>,
            description: String = "",
            secondsDiff: Int = 0,
            deleted: Boolean = false,
            flag: Boolean = false,
        ) = TransactionContent(
            Uuid.generate(),
            TIME_MOMENT + secondsDiff.seconds,
            description,
            items.map { (account, money) -> TransactionContentItem(account.id, RawMoney(money)) },
            flag = flag,
            deleted = deleted,
        )
    }
}
