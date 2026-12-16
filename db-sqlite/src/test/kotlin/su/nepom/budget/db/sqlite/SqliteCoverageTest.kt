package su.nepom.budget.db.sqlite

import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import su.nepom.budget.event.CoveragePoolContent
import su.nepom.budget.event.DepositInfo
import su.nepom.budget.event.SpreadCoverageRule
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.coveragePoolDao
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid

internal class SqliteCoverageTest : AbstractDbTest() {
    private val currency = createCurrency("C1", "Валюта 1")
    private val budget = createAccount("Подушка", currency, kind = AccountKind.BUDGET)
    private val money = createAccount("Счёт 1", currency)

    private fun prepare() {
        session.currencyDao.save(currency)
        session.accountDao.save(budget)
        session.accountDao.save(money)
        session.commit()
    }

    @Test
    fun `pool is saved with an event`() {
        prepare()
        val pool = CoveragePoolContent(
            id = Uuid.generate(),
            name = "Подушка",
            accounts = listOf(budget.id),
            rule = SpreadCoverageRule(afterMonths = 1, day = 10, months = 12),
            allowedTags = setOf("Страна 1"),
        )
        // when
        session.coveragePoolDao.save(pool)
        session.commit()
        // then
        assertThat(session.coveragePoolDao.getById(pool.id)).isEqualTo(pool)
        assertThat(eventDao.getEventsForObject(pool.id, ObjectKind.COVERAGE_POOL)).hasSize(1)
    }

    @Test
    fun `invalid pool is not saved`() {
        prepare()
        val pool = CoveragePoolContent(Uuid.generate(), "Подушка", listOf(budget.id), SpreadCoverageRule(1, 31, 12))
        assertThatThrownBy { session.coveragePoolDao.save(pool) }.hasMessageContaining("1..28")
    }

    @Test
    fun `subaccount coverage fields are saved`() {
        prepare()
        val deposit = createSubaccount(money, "Вклад 1", rest = 1000)
            .copy(deposit = DepositInfo(LocalDate(2027, 3, 1), earlyWithdrawal = true))
        val dao = session.simpleObjectDao<SubaccountContent>(ObjectKind.SUBACCOUNT)
        // when
        dao.save(deposit)
        session.commit()
        // then
        assertThat(dao.getById(deposit.uuid)).isEqualTo(deposit)
    }
}
