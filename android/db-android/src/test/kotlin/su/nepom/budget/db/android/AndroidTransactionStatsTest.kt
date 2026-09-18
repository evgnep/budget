package su.nepom.budget.db.android

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RawTurnover
import kotlin.time.Duration.Companion.seconds

class AndroidTransactionStatsTest : AndroidDbTestBase() {
    private val currency1 = currency("rub", "rubles")
    private val currency2 = currency("usd", "dollars")

    private val c1Money = account("c1Money", currency1, AccountKind.MONEY)
    private val c1Budget = account("c1Budget", currency1, AccountKind.BUDGET)
    private val c1Money2 = account("c1Money2", currency1, AccountKind.MONEY)
    private val c1Budget2 = account("c1Budget2", currency1, AccountKind.BUDGET)
    private val c2Money = account("c2Money", currency2, AccountKind.MONEY)
    private val c2Budget = account("c2Budget", currency2, AccountKind.BUDGET)

    private val dao get() = session.transactionDao

    private val items = arrayOf(
        c1Money to 10, c1Budget2 to 3, c1Budget to 7, c2Money to -4, c2Budget to -4,
    )

    @Before
    fun setUp() {
        session.save(currency1, currency2, c1Money, c1Budget, c1Money2, c1Budget2, c2Money, c2Budget)
        repeat(50) { session.save(transaction(*items, secondsDiff = -it * 2)) }
        session.save(transaction(*items, secondsDiff = -200, deleted = true))
        session.commit()
    }

    @Test
    fun accountRest() {
        assertThat(dao.accountRest(setOf())).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                c1Money.id to RawMoney(10 * 50),
                c1Budget2.id to RawMoney(3 * 50),
                c1Budget.id to RawMoney(7 * 50),
                c2Money.id to RawMoney(-4 * 50),
                c2Budget.id to RawMoney(-4 * 50),
            )
        )
        assertThat(dao.accountRest(setOf(c1Budget2.id, c1Money2.id)))
            .containsExactlyInAnyOrderEntriesOf(mapOf(c1Budget2.id to RawMoney(3 * 50)))

        assertThat(dao.accountRest(setOf(), TIME_MOMENT - 20.seconds)).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                c1Money.id to RawMoney(10 * 40),
                c1Budget2.id to RawMoney(3 * 40),
                c1Budget.id to RawMoney(7 * 40),
                c2Money.id to RawMoney(-4 * 40),
                c2Budget.id to RawMoney(-4 * 40),
            )
        )
    }

    @Test
    fun accountTurnover() {
        assertThat(dao.accountTurnover(setOf())).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                c1Money.id to RawTurnover.fromInt(10 * 50, 0),
                c1Budget2.id to RawTurnover.fromInt(3 * 50, 0),
                c1Budget.id to RawTurnover.fromInt(7 * 50, 0),
                c2Money.id to RawTurnover.fromInt(0, -4 * 50),
                c2Budget.id to RawTurnover.fromInt(0, -4 * 50),
            )
        )
        assertThat(
            dao.accountTurnover(setOf(c1Money.id, c1Budget2.id), TIME_MOMENT - 30.seconds..TIME_MOMENT - 20.seconds)
        ).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                c1Money.id to RawTurnover.fromInt(10 * 6, 0),
                c1Budget2.id to RawTurnover.fromInt(3 * 6, 0),
            )
        )
    }

    @Test
    fun currencyRest() {
        assertThat(dao.currencyRest(setOf())).containsExactlyInAnyOrderEntriesOf(
            mapOf(currency1.id to RawMoney(10 * 50), currency2.id to RawMoney(-4 * 50))
        )
        assertThat(dao.currencyRest(setOf(currency2.id)))
            .containsExactlyInAnyOrderEntriesOf(mapOf(currency2.id to RawMoney(-4 * 50)))
        assertThat(dao.currencyRest(setOf(), TIME_MOMENT - 20.seconds)).containsExactlyInAnyOrderEntriesOf(
            mapOf(currency1.id to RawMoney(10 * 40), currency2.id to RawMoney(-4 * 40))
        )
    }

    @Test
    fun currencyTurnover() {
        assertThat(dao.currencyTurnover(setOf())).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                currency1.id to RawTurnover.fromInt(10 * 50, 0),
                currency2.id to RawTurnover.fromInt(0, -4 * 50),
            )
        )
        assertThat(
            dao.currencyTurnover(setOf(currency2.id), TIME_MOMENT - 30.seconds..TIME_MOMENT - 20.seconds)
        ).containsExactlyInAnyOrderEntriesOf(mapOf(currency2.id to RawTurnover.fromInt(0, -4 * 6)))
    }

    @Test
    fun accountRestInTransactionRollback() {
        session.save(transaction(*items, secondsDiff = -150))
        assertThat(dao.accountRest(setOf())).containsEntry(c1Money.id, RawMoney(10 * 51))
        session.rollback()
        assertThat(dao.accountRest(setOf())).containsEntry(c1Money.id, RawMoney(10 * 50))
    }
}
