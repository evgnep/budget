package su.nepom.budget.db.sqlite

import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.event.MonthlyCashFlowSchedule
import su.nepom.budget.event.OnceCashFlowSchedule
import su.nepom.budget.event.cashFlowPlanDao
import su.nepom.budget.event.cashFlowRowDao
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

internal class SqliteCashFlowTest : AbstractDbTest() {
    private val currency = createCurrency("C1", "Валюта 1")
    private val account = createAccount("Счёт 1", currency)

    private fun prepare() {
        session.currencyDao.save(currency)
        session.accountDao.save(account)
        session.commit()
    }

    private fun plan() = CashFlowPlanContent(Uuid.generate(), "Ремонт", currency.id, listOf(account.id), RawMoney(100))

    private fun row(plan: CashFlowPlanContent) = CashFlowRowContent(
        Uuid.generate(), plan.id, "Зарплата", account.id, RawMoney(1000),
        schedule = MonthlyCashFlowSchedule(31, LocalDate(2027, 1, 1)),
    )

    @Test
    fun `plan and row are saved with events`() {
        prepare()
        val plan = plan()
        val row = row(plan)
        // when
        session.cashFlowPlanDao.save(plan)
        session.cashFlowRowDao.save(row)
        session.commit()
        // then
        assertThat(session.cashFlowPlanDao.getById(plan.id)).isEqualTo(plan)
        assertThat(session.cashFlowRowDao.getById(row.id)).isEqualTo(row)
        assertThat(eventDao.getEventsForObject(plan.id, ObjectKind.CASH_FLOW_PLAN)).hasSize(1)
        assertThat(eventDao.getEventsForObject(row.id, ObjectKind.CASH_FLOW_ROW)).hasSize(1)
    }

    @Test
    fun `plans and rows do not mix, deleted ones are hidden`() {
        prepare()
        val plan = plan()
        val row = row(plan)
        session.cashFlowPlanDao.save(plan)
        session.cashFlowRowDao.save(row)
        session.cashFlowRowDao.save(row.copy(isHidden = true))
        session.commit()
        assertThat(session.cashFlowPlanDao.getAll(withHidden = true)).containsExactly(plan)
        assertThat(session.cashFlowRowDao.getAll(withHidden = false)).isEmpty()
        assertThat(session.cashFlowRowDao.getAll(withHidden = true)).hasSize(1)
    }

    @Test
    fun `invalid plan and row are not saved`() {
        prepare()
        val plan = plan()
        assertThatThrownBy { session.cashFlowPlanDao.save(plan.copy(name = "")) }.hasMessageContaining("name is empty")
        assertThatThrownBy { session.cashFlowRowDao.save(row(plan).copy(amount = RawMoney(0))) }
            .hasMessageContaining("must not be zero")
        assertThatThrownBy {
            session.cashFlowRowDao.save(row(plan).copy(schedule = OnceCashFlowSchedule(LocalDate(2027, 1, 1)), ruleId = Uuid("r")))
        }.hasMessageContaining("both")
    }
}
