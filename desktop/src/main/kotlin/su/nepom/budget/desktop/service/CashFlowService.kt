package su.nepom.budget.desktop.service

import jakarta.inject.Inject
import jakarta.inject.Singleton
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.model.CashFlowPlanObservable
import su.nepom.budget.desktop.model.CashFlowRowObservable
import su.nepom.budget.desktop.util.db.ObservableEntitiesList
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.Event
import su.nepom.budget.event.cashFlowPlanDao
import su.nepom.budget.event.cashFlowRowDao
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.CoverageAccount
import su.nepom.budget.utils.MoneyConverter
import su.nepom.budget.utils.ratesConverter
import su.nepom.budget.utils.toEndOfDayInstant
import java.time.LocalDate

/**
 * All cash flow plans and rows, also deleted ones. Updates live when they change. See docs/cash-flow.md.
 */
@Singleton
class CashFlowService @Inject constructor(
    dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
) {
    val plans =
        ObservableEntitiesList(
            dbService.sessionProperty,
            { session -> session.cashFlowPlanDao.getAll(withHidden = true).map { CashFlowPlanObservable(it) } },
            ::processPlanEvents,
            setOf(Db.SubscribeKind.SIMPLE_OBJECT)
        )

    val rows =
        ObservableEntitiesList(
            dbService.sessionProperty,
            { session -> session.cashFlowRowDao.getAll(withHidden = true).map { CashFlowRowObservable(it) } },
            ::processRowEvents,
            setOf(Db.SubscribeKind.SIMPLE_OBJECT)
        )

    private fun processPlanEvents(
        events: Collection<Event<*>>,
        target: ObservableEntitiesList<CashFlowPlanObservable>
    ) {
        events.forEach { event ->
            val content = event.content
            if (content is CashFlowPlanContent) {
                val current = target[event.uuid]
                if (current != null) current.contentProperty.set(content)
                else target.add(CashFlowPlanObservable(content))
            }
        }
    }

    private fun processRowEvents(
        events: Collection<Event<*>>,
        target: ObservableEntitiesList<CashFlowRowObservable>
    ) {
        events.forEach { event ->
            val content = event.content
            if (content is CashFlowRowContent) {
                val current = target[event.uuid]
                if (current != null) current.contentProperty.set(content)
                else target.add(CashFlowRowObservable(content))
            }
        }
    }

    /** All accounts with the rest on the end of [today]. Must be called on the thread of [session]. */
    fun accountsWithRests(session: Session, today: LocalDate): List<CoverageAccount> {
        val accounts = accountService.accounts.map { it.content }
        val rests = session.transactionDao.accountRest(accounts.mapTo(mutableSetOf()) { it.id }, today.toEndOfDayInstant())
        return accounts.map { CoverageAccount(it, rests[it.id] ?: RawMoney.ZERO) }
    }

    /** Converter by the rates of [today] (or of the last day before it). Must be called on the thread of [session]. */
    fun converter(session: Session, today: LocalDate): MoneyConverter {
        val rates = session.simpleObjectDao<CurrenciesExchangeRatesContent>(ObjectKind.CURRENCY_EXCHANGE_RATE)
            .getAll(withHidden = true)
            .filter { !it.date.isAfter(today) }
            .maxByOrNull { it.date }
        return ratesConverter(currencyService.currencies.map { it.content }, rates)
    }
}
