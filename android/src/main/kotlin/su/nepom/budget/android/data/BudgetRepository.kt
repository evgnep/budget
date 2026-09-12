package su.nepom.budget.android.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

data class AccountWithRest(
    val account: AccountContent,
    val currency: CurrencyContent?,
    val rest: RawMoney,
)

/**
 * Single entry point for the UI. Owns a background thread that all DB work runs on (the [Session]
 * is thread-bound), and re-publishes DB change notifications as [changes].
 */
class BudgetRepository(
    private val db: Db,
    scope: CoroutineScope,
) {
    private val session: Session = db.createSession("ui", autoCommit = true)

    private val changesFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val changes: SharedFlow<Unit> = changesFlow

    init {
        db.subscribe(Db.SubscribeKind.ALL) {
            scope.launch { changesFlow.emit(Unit) }
        }
    }

    private suspend fun <T> dbOp(block: suspend Session.() -> T): T =
        session.coroDbOp(block)

    suspend fun accountsWithRests(): List<AccountWithRest> = dbOp {
        val currencies = currencyDao.getAll().associateBy { it.id.uuid }
        val accounts = accountDao.getAll().filterNot { it.hidden }
        val rests = transactionDao.accountRest(accounts.map { AccountId(it.id.uuid) }.toSet())
        accounts
            .sortedBy { it.orderNo }
            .map {
                AccountWithRest(
                    it,
                    currencies[it.currency.uuid],
                    rests[AccountId(it.id.uuid)] ?: RawMoney.ZERO,
                )
            }
    }

    suspend fun moneyAccounts(): List<AccountContent> = dbOp {
        accountDao.getAll().filterNot { it.hidden }.sortedBy { it.orderNo }
    }

    suspend fun currencies(): List<CurrencyContent> = dbOp { currencyDao.getAll() }

    suspend fun recentTransactions(limit: Int = 100): List<TransactionContent> = dbOp {
        transactionDao.getByQuery(TransactionDao.Query(limit = limit))
    }

    suspend fun localEventsFrom(place: su.nepom.budget.model.Place, from: Int): List<ActualEvent> = dbOp {
        eventDao.getEventsForSourceFrom(place, from)
    }

    suspend fun saveTransaction(
        description: String,
        items: List<Pair<AccountId, RawMoney>>,
    ) = dbOp {
        save(
            TransactionContent(
                id = Uuid.generate(),
                date = Clock.System.now(),
                description = description,
                items = items.map { (account, money) -> TransactionContentItem(account, money) },
            )
        )
    }
}
