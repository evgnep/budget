package su.nepom.budget.db.android

import kotlinx.datetime.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Test
import su.nepom.budget.Global
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.db.model.AccountRest
import su.nepom.budget.event.EventType
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class AndroidDbConformanceTest : AndroidDbTestBase() {
    private val rub = currency("rub", "rubles")
    private val cash = account("cash", rub, AccountKind.MONEY)
    private val food = account("food", rub, AccountKind.BUDGET)

    @Test
    fun `currency and account round-trip with events`() {
        session.save(rub, cash)
        session.commit()

        assertThat(session.currencyDao.getById(rub.id.uuid)).isEqualTo(rub)
        assertThat(session.accountDao.getById(cash.id.uuid)?.name).isEqualTo("cash")
        assertThat(session.accountDao.count()).isEqualTo(1)
        assertThat(session.eventDao.getLastEventCoords()[Global.currentPlace]).isEqualTo(2)
    }

    @Test
    fun `budget income transaction updates rest, query and emits events`() {
        session.save(rub, cash, food)
        session.commit()
        received.clear()

        val tx = TransactionContent(
            Uuid.generate(),
            Instant.fromEpochSeconds(1_700_000_000),
            "salary",
            listOf(
                TransactionContentItem(cash.id, RawMoney(10_00)),
                TransactionContentItem(food.id, RawMoney(10_00)),
            ),
        )
        session.save(tx)
        session.commit()

        assertThat(session.transactionDao.getById(tx.id))
            .usingRecursiveComparison().ignoringFields("items.account.readable").isEqualTo(tx)
        assertThat(session.transactionDao.accountRest(setOf()))
            .containsEntry(AccountId(cash.id.uuid), RawMoney(10_00))
            .containsEntry(AccountId(food.id.uuid), RawMoney(10_00))
        assertThat(session.transactionDao.getByQuery(TransactionDao.Query()).map { it.transaction.id })
            .containsExactly(tx.id)
        assertThat(session.transactionDao.countByFilter(TransactionDao.Filter())).isEqualTo(1)

        val txEvent = session.eventDao.getEventsForSourceFrom(Global.currentPlace, 4).single()
        assertThat(txEvent.type).isEqualTo(EventType.NEW)
        assertThat(txEvent.coords.no).isEqualTo(4)
        assertThat(received.count { it.content is AccountRest }).isEqualTo(2)
    }

    @Test
    fun `rollback reverts rest`() {
        session.save(rub, cash, food)
        session.commit()

        session.save(
            TransactionContent(
                Uuid.generate(), Instant.fromEpochSeconds(1_700_000_000), "x",
                listOf(
                    TransactionContentItem(cash.id, RawMoney(5_00)),
                    TransactionContentItem(food.id, RawMoney(5_00)),
                ),
            )
        )
        assertThat(session.transactionDao.accountRest(setOf(AccountId(cash.id.uuid))))
            .containsEntry(AccountId(cash.id.uuid), RawMoney(5_00))
        session.rollback()
        assertThat(session.transactionDao.accountRest(setOf())).isEmpty()
    }

    @Test
    fun `validate rejects unbalanced budget transaction`() {
        session.save(rub, cash, food)
        session.commit()
        assertThatThrownBy {
            session.save(transaction(cash to 10, food to 9))
        }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
