package su.nepom.budget.db.sqlite

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.sqlite.SQLiteDataSource
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.DailyAllowance
import su.nepom.budget.event.Reserve
import su.nepom.budget.event.RevisionPeriod
import su.nepom.budget.event.RevisionSchedule
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RestMark
import su.nepom.budget.model.Uuid
import java.nio.file.Path

internal class SqliteAccountMigrationTest {

    @Test
    fun `fields of old columns are moved to content`(@TempDir dir: Path) {
        val path = dir.resolve("migration.sqlite")
        val datasource = SQLiteDataSource().apply { url = "jdbc:sqlite:$path" }
        Flyway.configure().dataSource(datasource).target("20").load().migrate()
        datasource.connection.use { connection ->
            connection.createStatement().use {
                it.execute(
                    "INSERT INTO currency (uuid, name, digits_after_point, official_code, hidden) " +
                            "VALUES ('c1', 'Валюта 1', 2, 'C1', 0)"
                )
                it.execute(
                    """INSERT INTO account (uuid, name, description, currency_uuid, kind, tags, order_no, hidden,
                        budget, group_path, rest_mark, credit_limit, pair_currency, revision_schedule, owner,
                        ai_description, interest_role, cover_overspend, exclude_from_coverage, coverage_priority)
                    VALUES ('a1', 'Счёт 1', 'Описание', 'c1', 'B', '<метка 1> <a &lt; b>', 7, 1,
                        '{"replenishDay":5,"dailyAllowances":[{"amount":100}],"reserves":[{"amount":200,"to":"2026-01-31"}]}',
                        '["Группа 1","Группа 2"]', 'IF_ZERO', 5000, 'c2',
                        '{"period":"WEEK","dayOfWeek":"MONDAY"}', 'Владелец 1', 'Для агента', 'SOURCE', 1, 1, 3)"""
                )
                it.execute("INSERT INTO account_rest (uuid, name, rest) VALUES ('a1', 'Счёт 1', 10)")
            }
        }

        val db = SqliteDatabase(path)
        val account = try {
            db.createSession("read").use { it.accountDao.getById(Uuid("a1")) }
        } finally {
            db.close()
        }

        val expected = AccountContent(
            id = AccountId(Uuid("a1")),
            name = "Счёт 1",
            description = "Описание",
            currency = CurrencyId(Uuid("c1")),
            kind = AccountKind.BUDGET,
            tags = setOf("метка 1", "a < b"),
            orderNo = 7,
            hidden = true,
            budget = AccountBudget(
                replenishDay = 5,
                dailyAllowances = listOf(DailyAllowance(RawMoney(100))),
                reserves = listOf(Reserve(RawMoney(200), to = LocalDate(2026, 1, 31))),
            ),
            groupPath = listOf("Группа 1", "Группа 2"),
            restMark = RestMark.IF_ZERO,
            creditLimit = RawMoney(5000),
            pairCurrency = CurrencyId(Uuid("c2")),
            revisionSchedule = RevisionSchedule(period = RevisionPeriod.WEEK, dayOfWeek = DayOfWeek.MONDAY),
            owner = "Владелец 1",
            aiDescription = "Для агента",
            interestRole = InterestRole.SOURCE,
            coverOverspend = true,
            excludeFromCoverage = true,
            coveragePriority = 3,
        )
        assertThat(account).isEqualTo(expected)
    }
}
