package su.nepom.budget.mcp.proposal

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import su.nepom.budget.Global
import su.nepom.budget.accountrevision.applyRevisionState
import su.nepom.budget.accountrevision.currentRevisionState
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.db.sqlite.createSqliteDatabase
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.event.AiOrigin
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.mcp.framework.ToolArgs
import su.nepom.budget.mcp.tool.changeTools
import su.nepom.budget.mcp.tool.getBalancesTool
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.model.AccountCode
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toLocalDate
import java.nio.file.Path

private const val AGENT = "agent 1.0"

class ProposedChangesTest {
    // sqlite files can be still locked on Windows when JUnit removes the folder
    @TempDir(cleanup = CleanupMode.ON_SUCCESS)
    lateinit var folder: Path

    private lateinit var db: Db
    private lateinit var session: Session
    private val store = ProposalStore()
    private val tools by lazy {
        (changeTools(store) + getBalancesTool(store)).associateBy { it.name }
    }

    private val currency = CurrencyContent(CurrencyId(CurrencyCode("RUB")), "Рубль", 2, "RUB")
    private val card = account("Карта", AccountKind.MONEY)
    private val cash = account("Наличные", AccountKind.MONEY)
    private val food = account("Еда", AccountKind.BUDGET)
    private val fun_ = account("Отдых", AccountKind.BUDGET)
    private val hidden = account("Старый", AccountKind.MONEY, hidden = true)

    private val jan10 = LocalDate(2026, 1, 10)
    private val jan12 = LocalDate(2026, 1, 12)

    @BeforeEach
    fun start() {
        Global.setCurrentUser("tester")
        Global.setCurrentPlace(Place("test"))
        db = createSqliteDatabase(folder.resolve("budget.sqlite"))
        session = db.createSession("test", autoCommit = true)
        session.save(currency, card, cash, food, fun_, hidden)
    }

    @AfterEach
    fun stop() {
        session.close()
        db.close()
    }

    @Test
    fun `proposes operations without saving them`() {
        val answer = propose({ expense(jan10, "100.50") }, { transfer(jan12, "5") })

        assertThat(answer.getValue("changes").jsonArray.map { it.jsonObject.getValue("no").jsonPrimitive.int })
            .containsExactly(1, 2)
        assertThat(session.transactionDao.countByFilter(TransactionDao.Filter())).isZero()
        val (expense, transfer) = store.state.value.changes
        assertThat(expense.after.items).containsExactly(item(card, -10050), item(food, -10050))
        assertThat(expense.after.date).isEqualTo(jan10.toEndOfDayInstant())
        assertThat(transfer.after.items).containsExactly(item(card, -500), item(cash, 500))
    }

    @Test
    fun `summary shows description and flag of the operation`() {
        val answer = propose(
            { expense(jan10, "1"); put("description", "Магнум"); put("flag", true) },
            { expense(jan12, "2") },
        )

        val (full, plain) = answer.getValue("changes").jsonArray
            .map { it.jsonObject.getValue("summary").jsonPrimitive.content }
        assertThat(full).startsWith("Новая операция: 2026-01-10 EXPENSE \"Магнум\" (с пометкой): ")
        assertThat(plain).startsWith("Новая операция: 2026-01-12 EXPENSE: ")
    }

    @Test
    fun `adds nothing if one operation is wrong`() {
        assertThatThrownBy {
            propose(
                { expense(jan10, "100") },
                { expense(jan10, "-1") },
                { expense(jan10, "1.005") },
                { expense(jan10, "1", money = hidden) },
                { expense(jan10, "1", money = food) },
            )
        }.isInstanceOf(ToolError::class.java)
            .hasMessageContaining("operations[1]")
            .hasMessageContaining("operations[2]")
            .hasMessageContaining("operations[3]")
            .hasMessageContaining("operations[4]")

        assertThat(store.state.value.changes).isEmpty()
    }

    @Test
    fun `every required field of an operation is checked`() {
        val saved = saved(jan10, item(card, -100), item(food, -100))
        val operations: List<Pair<JsonObjectBuilder.() -> Unit, List<String>>> = listOf(
            expense(jan10) to listOf("action", "comment", "date", "amount", "moneyAccountId", "budgetAccountId"),
            income(jan10) to listOf("action", "comment", "date", "amount", "moneyAccountId", "budgetAccountId"),
            transferOf(jan10) to listOf("action", "comment", "date", "amount", "fromAccountId", "toAccountId"),
            updateOf(saved) to listOf("action", "comment", "transactionId"),
        )

        operations.forEach { (operation, required) ->
            required.forEach { field ->
                val incomplete = JsonObject(buildJsonObject(operation) - field)
                assertThatThrownBy {
                    call("propose_changes") { putJsonArray("operations") { add(incomplete) } }
                }.isInstanceOf(ToolError::class.java).hasMessageContaining("Нужен параметр $field")
            }
        }
        assertThatThrownBy { propose({ update(saved) {} }) }.hasMessageContaining("ничего не меняет")
        assertThat(store.state.value.changes).isEmpty()
    }

    private fun expense(date: LocalDate): JsonObjectBuilder.() -> Unit = { expense(date, "1") }

    private fun income(date: LocalDate): JsonObjectBuilder.() -> Unit = {
        expense(date, "1")
        put("action", "create_income")
    }

    private fun transferOf(date: LocalDate): JsonObjectBuilder.() -> Unit = { transfer(date, "1") }

    private fun updateOf(transaction: TransactionContent): JsonObjectBuilder.() -> Unit =
        { update(transaction) { put("description", "другое") } }

    @Test
    fun `update keeps details of items and the time of the operation`() {
        val saved = saved(
            jan10,
            item(card, -100).copy(description = "строка", flag = true),
            item(food, -100).copy(reservedUntil = jan12),
        )

        propose({ update(saved) { put("amount", "2.00"); put("budgetAccountId", fun_.id.uuid.id) } })

        val change = store.state.value.changes.single()
        assertThat(change.type).isEqualTo(ChangeType.CHANGED)
        assertThat(change.after.date).isEqualTo(saved.date)
        assertThat(change.after.items).containsExactly(
            item(card, -200).copy(description = "строка", flag = true),
            item(fun_, -200).copy(reservedUntil = jan12),
        )
    }

    @Test
    fun `update changes type of operation`() {
        val saved = saved(jan10, item(card, -100), item(food, -100))

        propose({ update(saved) { put("type", "INCOME") } })

        assertThat(store.state.value.changes.single().after.items).containsExactly(item(card, 100), item(food, 100))
    }

    @Test
    fun `complex operation can be only deleted or described`() {
        val saved = saved(jan10, item(card, -100), item(food, -60), item(fun_, -40))

        assertThatThrownBy { propose({ update(saved) { put("amount", "2") } }) }.hasMessageContaining("MIXED")
        propose({ update(saved) { put("deleted", true) } })

        val change = store.state.value.changes.single()
        assertThat(change.type).isEqualTo(ChangeType.DELETED)
        assertThat(change.after.items).isEqualTo(saved.items)
    }

    @Test
    fun `allows one change of an operation and never repeats numbers`() {
        val saved = saved(jan10, item(card, -100), item(food, -100))
        propose({ update(saved) { put("deleted", true) } })

        assertThatThrownBy { propose({ update(saved) { put("description", "x") } }) }.hasMessageContaining("№1")

        val updated = call("update_change") {
            put("no", 1)
            putJsonObject("operation") { update(saved) { put("description", "x") } }
        }
        assertThat(updated.getValue("pending").jsonPrimitive.int).isEqualTo(1)
        assertThat(store.state.value.changes.single().after.description).isEqualTo("x")

        call("withdraw_changes") { putJsonArray("nos") { add(1) } }
        propose({ expense(jan10, "1") })
        assertThat(store.state.value.changes.single().no).isEqualTo(2)
    }

    @Test
    fun `warns about a similar operation`() {
        saved(jan10, item(card, -100), item(food, -100))

        val answer = propose({ expense(jan12, "1") })

        assertThat(answer.getValue("changes").jsonArray.single().jsonObject.getValue("warnings").jsonArray)
            .hasSize(1)
    }

    @Test
    fun `agent can't change a locked list`() {
        propose({ expense(jan10, "1") })
        store.lock()

        assertThatThrownBy { propose({ expense(jan10, "2") }) }.hasMessageContaining("не повторяй")
        assertThatThrownBy { call("withdraw_changes") { putJsonArray("nos") { add(1) } } }
            .hasMessageContaining("не повторяй")
        assertThat(call("list_changes") {}.getValue("locked").jsonPrimitive.boolean).isTrue()

        store.remove(1)
        assertThat(store.state.value.locked).isFalse()
    }

    @Test
    fun `tells how the previous list ended`() {
        propose({ expense(jan10, "1") })
        store.reject()

        val answer = call("list_changes") {}

        assertThat(answer.getValue("changes").jsonArray).isEmpty()
        assertThat(answer.getValue("previousList").jsonObject.getValue("result").jsonPrimitive.content)
            .isEqualTo("rejected")
    }

    @Test
    fun `balances can include pending changes`() {
        val saved = saved(jan10, item(card, 1000), item(food, 1000))
        propose({ expense(jan12, "3.00") }, { update(saved) { put("amount", "20") } })

        fun balances(pending: Boolean) = call("get_balances") {
            putJsonArray("accountIds") { add(card.id.uuid.id) }
            putJsonArray("dates") { add("2026-01-11"); add("2026-01-12") }
            put("includePending", pending)
        }.getValue("accounts").jsonArray.single().jsonObject.getValue("balances").jsonObject
            .values.map { it.jsonPrimitive.content }

        assertThat(balances(false)).containsExactly("10.00", "10.00")
        assertThat(balances(true)).containsExactly("20.00", "17.00")
        assertThat(session.balanceEffects(store.state.value.changes).first { it.account == card.id })
            .isEqualTo(BalanceEffect(card.id, RawMoney(1000), RawMoney(1700)))
    }

    @Test
    fun `change of a changed operation is stale and nothing is saved`() {
        val saved = saved(jan10, item(card, -100), item(food, -100))
        propose({ expense(jan12, "1") }, { update(saved) { put("deleted", true) } })
        session.save(saved.copy(description = "изменена в приложении"))
        val changes = store.state.value.changes

        assertThat(session.staleReasons(changes).keys).containsExactly(2)
        assertThatThrownBy { session.applyChanges(changes) }.hasMessageContaining("№2")
        assertThat(session.transactionDao.getById(changes.first().after.id)).isNull()
    }

    @Test
    fun `applies all changes and invalidates a revision`() {
        val saved = saved(jan10, item(card, -100), item(food, -100))
        val revisions = revisions()
        applyRevisionState(revisions, card.id, jan12.toEndOfDayInstant())
        propose({ expense(jan10, "1.50") }, { update(saved) { put("deleted", true) } })

        session.applyChanges(store.state.value.changes)

        assertThat(session.transactionDao.accountRest(setOf(card.id), null)[card.id]).isEqualTo(RawMoney(-150))
        assertThat(currentRevisionState(revisions, card.id)?.checkedAt).isNull()
    }

    @Test
    fun `events of accepted changes keep comment and client of the agent`() {
        val revisions = revisions()
        applyRevisionState(revisions, card.id, jan12.toEndOfDayInstant())
        propose({ expense(jan10, "1") })
        val change = store.state.value.changes.single()

        session.applyChanges(listOf(change))

        assertThat(session.eventDao.getEventsForObject(change.after.id, ObjectKind.TRANSACTION).single().ai)
            .isEqualTo(AiOrigin("из выписки", AGENT))
        // the reset of the revision is made by the application
        assertThat(session.eventDao.getEventsForObject(card.id.uuid, ObjectKind.ACCOUNT_REVISION_STATE))
            .hasSize(2)
            .allMatch { it.ai == null }
    }

    @Test
    fun `saves nothing if one of changes fails`() {
        val revisions = revisions()
        applyRevisionState(revisions, card.id, jan12.toEndOfDayInstant())
        propose({ expense(jan10, "1") })
        val good = store.state.value.changes.single()
        // an unknown account can't pass the check before saving
        val broken = good.copy(
            no = 2,
            after = good.after.copy(
                id = Uuid.generate(),
                items = listOf(TransactionContentItem(AccountId(AccountCode("нет")), RawMoney(1))),
            ),
        )
        var notified = 0
        val subscription = db.subscribe(setOf(Db.SubscribeKind.TRANSACTION), { notified++ })

        assertThatThrownBy { session.applyChanges(listOf(good, broken)) }.isInstanceOf(Exception::class.java)
        assertThatThrownBy {
            session.inTransaction {
                session.transactionDao.save(good.after)
                error("fails after the first save")
            }
        }.hasMessage("fails after the first save")

        subscription.unsubscribe()
        assertThat(notified).isZero()
        assertThat(session.transactionDao.getById(good.after.id)).isNull()
        assertThat(currentRevisionState(revisions, card.id)?.checkedAt).isEqualTo(jan12.toEndOfDayInstant())

        // the session still works
        session.applyChanges(listOf(good))
        assertThat(session.transactionDao.getById(good.after.id)?.date?.toLocalDate()).isEqualTo(jan10)
        assertThat(currentRevisionState(revisions, card.id)?.checkedAt).isNull()
    }

    private fun revisions() =
        session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)

    private fun account(name: String, kind: AccountKind, hidden: Boolean = false) =
        AccountContent(AccountId(AccountCode(name)), name, "", currency.id, kind, emptySet(), 0, hidden = hidden)

    private fun item(account: AccountContent, amount: Long) = TransactionContentItem(account.id, RawMoney(amount))

    private fun saved(date: LocalDate, vararg items: TransactionContentItem): TransactionContent {
        val content = TransactionContent(Uuid.generate(), date.toEndOfDayInstant(), "была", items.toList())
        session.save(content)
        return requireNotNull(session.transactionDao.getById(content.id))
    }

    private fun JsonObjectBuilder.expense(date: LocalDate, amount: String, money: AccountContent = card) {
        put("action", "create_expense")
        put("comment", "из выписки")
        put("date", date.toString())
        put("moneyAccountId", money.id.uuid.id)
        put("budgetAccountId", food.id.uuid.id)
        put("amount", amount)
    }

    private fun JsonObjectBuilder.transfer(date: LocalDate, amount: String) {
        put("action", "create_transfer")
        put("comment", "из выписки")
        put("date", date.toString())
        put("fromAccountId", card.id.uuid.id)
        put("toAccountId", cash.id.uuid.id)
        put("amount", amount)
    }

    private fun JsonObjectBuilder.update(transaction: TransactionContent, changes: JsonObjectBuilder.() -> Unit) {
        put("action", "update")
        put("comment", "исправление")
        put("transactionId", transaction.id.id)
        changes()
    }

    private fun propose(vararg operations: JsonObjectBuilder.() -> Unit): JsonObject = call("propose_changes") {
        putJsonArray("operations") { operations.forEach { addJsonObject(it) } }
    }

    private fun call(tool: String, args: JsonObjectBuilder.() -> Unit): JsonObject {
        val run = tools.getValue(tool).run
        return Json.parseToJsonElement(session.run(ToolArgs(buildJsonObject(args), AGENT))).jsonObject
    }
}
