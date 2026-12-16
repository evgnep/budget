package su.nepom.budget.mcp

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import su.nepom.budget.Global
import su.nepom.budget.accountrevision.applyRevisionState
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.sqlite.createSqliteDatabase
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.event.AiRulesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.DepositInfo
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.RevisionPeriod
import su.nepom.budget.event.RevisionSchedule
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.aiRulesDao
import su.nepom.budget.mcp.proposal.ProposalStore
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
import java.nio.file.Path

private const val TOKEN = "secret-token"

class BudgetMcpServerTest {
    // sqlite files can be still locked on Windows when JUnit removes the folder
    @TempDir(cleanup = CleanupMode.ON_SUCCESS)
    lateinit var folder: Path

    private lateinit var db: Db
    private lateinit var session: Session
    private lateinit var server: BudgetMcpServer
    private val httpClient = HttpClient(OkHttp) { install(SSE) }

    private val currency = CurrencyContent(CurrencyId(CurrencyCode("RUB")), "Рубль", 2, "RUB")
    private val card = account("Карта", AccountKind.MONEY, aiDescription = "Две банковские карты")
        .copy(revisionSchedule = RevisionSchedule(RevisionPeriod.MONTH, dayOfMonth = 1))
    private val food = account("Еда", AccountKind.BUDGET)
    private val hidden = account("Старый", AccountKind.MONEY, hidden = true)

    private val jan10 = LocalDate(2026, 1, 10)
    private val jan12 = LocalDate(2026, 1, 12)

    @BeforeEach
    fun start() {
        Global.setCurrentUser("tester")
        Global.setCurrentPlace(Place("test"))
        db = createSqliteDatabase(folder.resolve("budget.sqlite"))
        session = db.createSession("test", autoCommit = true)
        session.save(currency, card, food, hidden)
        server = BudgetMcpServer.start(db, 0, TOKEN, "1.0")
    }

    @AfterEach
    fun stop() {
        httpClient.close()
        server.close()
        session.close()
        db.close()
    }

    @Test
    fun `lists tools and gives server instructions`() = withClient { client ->
        val tools = client.listTools().tools
        assertThat(tools.map { it.name }).containsExactlyInAnyOrder(
            "get_guide", "list_accounts", "get_balances", "list_transactions", "list_deposits",
            "propose_changes", "update_change", "withdraw_changes", "list_changes",
        )
        assertThat(tools.filter { it.annotations?.readOnlyHint == false }.map { it.name })
            .containsExactlyInAnyOrder("propose_changes", "update_change", "withdraw_changes")
        assertThat(client.serverInstructions).contains("get_guide")
    }

    @Test
    fun `guide has user rules and current user`() {
        session.aiRulesDao.save(AiRulesContent("Кофе - это еда"))

        withClient { client ->
            assertThat(client.text("get_guide")).contains("двойной записью", "Кофе - это еда", "tester")
        }
    }

    @Test
    fun `lists visible accounts with revisions`() {
        val dao = session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)
        applyRevisionState(dao, card.id, jan10.toEndOfDayInstant())

        withClient { client ->
            val answer = client.json("list_accounts")
            val currencies = answer.getValue("currencies").jsonArray.map { it.jsonObject }
            assertThat(currencies.single().string("code")).isEqualTo("RUB")
            assertThat(currencies.single().string("digitsAfterPoint")).isEqualTo("2")
            val accounts = answer.getValue("accounts").jsonArray.map { it.jsonObject }
            assertThat(accounts.map { it.string("name") }).containsExactlyInAnyOrder("Карта", "Еда")
            assertThat(accounts.map { it.string("currencyCode") }).containsOnly("RUB")
            val found = accounts.single { it.string("name") == "Карта" }
            assertThat(found.string("aiDescription")).isEqualTo("Две банковские карты")
            assertThat(found.string("checkedDate")).isEqualTo("2026-01-10")
            assertThat(accounts.single { it.string("name") == "Еда" }["checkedDate"]).isEqualTo(JsonNull)
        }
    }

    @Test
    fun `cancelled revision gives no date`() {
        val dao = session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)
        applyRevisionState(dao, card.id, jan10.toEndOfDayInstant())
        applyRevisionState(dao, card.id, null)

        withClient { client ->
            val found = client.json("list_accounts").getValue("accounts").jsonArray
                .map { it.jsonObject }.single { it.string("name") == "Карта" }
            assertThat(found["checkedDate"]).isEqualTo(JsonNull)
        }
    }

    @Test
    fun `lists deposits without plain subaccounts`() {
        val dao = session.simpleObjectDao<SubaccountContent>(ObjectKind.SUBACCOUNT)
        val deposit = DepositInfo(LocalDate(2030, 3, 1), autoRenewal = true)
        dao.save(SubaccountContent(Uuid("d1"), card.id, "Вклад 1", RawMoney(12345), deposit = deposit))
        dao.save(SubaccountContent(Uuid("p1"), card.id, "Карта 1", RawMoney(100)))

        withClient { client ->
            val found = client.json("list_deposits").getValue("deposits").jsonArray.single().jsonObject
            assertThat(found.string("name")).isEqualTo("Вклад 1")
            assertThat(found.string("accountName")).isEqualTo("Карта")
            assertThat(found.string("amount")).isEqualTo("123.45")
            assertThat(found.string("endDate")).isEqualTo("2030-03-01")
            assertThat(found.string("autoRenewal")).isEqualTo("true")
            val soon = client.json("list_deposits") { put("endingWithinDays", 0) }
            assertThat(soon.getValue("deposits").jsonArray).isEmpty()
        }
    }

    @Test
    fun `computes the amount of a deposit with automatic rest`() {
        income(jan10, 10000)
        val dao = session.simpleObjectDao<SubaccountContent>(ObjectKind.SUBACCOUNT)
        val deposit = DepositInfo(LocalDate(2030, 3, 1))
        dao.save(SubaccountContent(Uuid("d1"), card.id, "Вклад 1", RawMoney(0), deposit = deposit, autoRest = true))
        dao.save(SubaccountContent(Uuid("p1"), card.id, "Карта 1", RawMoney(100)))

        withClient { client ->
            val found = client.json("list_deposits").getValue("deposits").jsonArray.single().jsonObject
            assertThat(found.string("amount")).isEqualTo("99.00")
        }
    }

    @Test
    fun `gives balances at the end of days`() {
        income(jan10, 10000)
        income(jan12, 550)

        withClient { client ->
            val accounts = client.json("get_balances") {
                putJsonArray("accountIds") { add(card.id.uuid.id) }
                putJsonArray("dates") { add("2026-01-09"); add("2026-01-10"); add("2026-01-12") }
            }.getValue("accounts").jsonArray
            val balances = accounts.single().jsonObject.getValue("balances").jsonObject
            assertThat(balances.string("2026-01-09")).isEqualTo("0.00")
            assertThat(balances.string("2026-01-10")).isEqualTo("100.00")
            assertThat(balances.string("2026-01-12")).isEqualTo("105.50")
        }
    }

    @Test
    fun `gives pages of operations inside one day`() {
        income(jan10, 10000)
        income(jan12, 100, id = "a")
        income(jan12, 20, id = "b")
        income(jan12, 3, id = "c")

        withClient { client ->
            val page = client.json("list_transactions") {
                putJsonArray("accountIds") { add(card.id.uuid.id) }
                put("from", "2026-01-12")
                put("offset", 1)
                put("limit", 1)
            }
            assertThat(page.getValue("total").jsonPrimitive.int).isEqualTo(3)
            val transaction = page.getValue("transactions").jsonArray.single().jsonObject
            assertThat(transaction.string("id")).isEqualTo("b")
            assertThat(transaction.string("type")).isEqualTo("INCOME")
            val item = transaction.getValue("items").jsonArray.map { it.jsonObject }
                .single { it.string("account") == "Карта" }
            assertThat(item.string("amount")).isEqualTo("0.20")
        }
    }

    @Test
    fun `filters operations by amount and does not round it`() {
        income(jan10, 10000)
        income(jan12, 550)

        withClient { client ->
            val found = client.json("list_transactions") {
                putJsonArray("accountIds") { add(card.id.uuid.id) }
                put("amountMax", "5.50")
            }
            assertThat(found.getValue("total").jsonPrimitive.int).isEqualTo(1)

            val error = client.call("list_transactions") {
                putJsonArray("accountIds") { add(card.id.uuid.id) }
                put("amountMax", "5.505")
            }
            assertThat(error.isError).isTrue()
            assertThat(error.text).contains("5.505")
        }
    }

    @Test
    fun `tells about wrong arguments`() = withClient { client ->
        assertThat(client.call("get_balances") { put("date", "2026-01-01") }.text).contains("Неизвестные параметры")
        assertThat(client.call("list_transactions") { put("from", "01.02.2026") }.text).contains("ГГГГ-ММ-ДД")
        assertThat(client.call("list_transactions") { put("limit", "5") }.isError).isTrue()
    }

    @Test
    fun `refuses requests without the token or from a foreign site`(): Unit = runBlocking {
        suspend fun initialize(token: String?, origin: String? = null) = httpClient.post(server.url) {
            token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            origin?.let { header(HttpHeaders.Origin, it) }
            header(HttpHeaders.Accept, "application/json, text/event-stream")
            contentType(ContentType.Application.Json)
            setBody(
                """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",""" +
                        """"capabilities":{},"clientInfo":{"name":"raw","version":"1"}}}"""
            )
        }

        assertThat(initialize(null).status.value).isEqualTo(401)
        assertThat(initialize("wrong").status.value).isEqualTo(401)
        assertThat(initialize(TOKEN, "http://evil.example").status.value).isEqualTo(403)
        val accepted = initialize(TOKEN)
        assertThat(accepted.status.value).isEqualTo(200)
        assertThat(accepted.bodyAsText()).contains("serverInfo")
    }

    @Test
    fun `proposed change knows the client which proposed it`() {
        val proposals = ProposalStore()
        server.close()
        server = BudgetMcpServer.start(db, 0, TOKEN, "1.0", proposals)

        withClient { client ->
            client.text("propose_changes") {
                putJsonArray("operations") {
                    addJsonObject {
                        put("action", "create_expense")
                        put("comment", "из выписки")
                        put("date", jan10.toString())
                        put("moneyAccountId", card.id.uuid.id)
                        put("budgetAccountId", food.id.uuid.id)
                        put("amount", "1")
                    }
                }
            }
        }

        assertThat(proposals.state.value.changes.single().client).isEqualTo("test-client 1.0")
    }

    @Test
    fun `fails on a busy port and can be started again`() {
        assertThatThrownBy { BudgetMcpServer.start(db, server.port, TOKEN, "1.0") }.isNotNull()

        val port = server.port
        server.close()
        server = BudgetMcpServer.start(db, port, TOKEN, "1.0")
        assertThat(server.port).isEqualTo(port)
    }

    private fun account(name: String, kind: AccountKind, aiDescription: String = "", hidden: Boolean = false) =
        AccountContent(
            AccountId(AccountCode(name)), name, "", currency.id, kind, emptySet(), 0,
            hidden = hidden, aiDescription = aiDescription,
        )

    private fun income(date: LocalDate, amount: Long, id: String = Uuid.generate().id) {
        session.save(
            TransactionContent(
                Uuid(id), date.toEndOfDayInstant(), "приход",
                listOf(
                    TransactionContentItem(card.id, RawMoney(amount)),
                    TransactionContentItem(food.id, RawMoney(amount)),
                ),
            )
        )
    }

    private fun withClient(block: suspend (Client) -> Unit): Unit = runBlocking {
        val client = Client(Implementation("test-client", "1.0"))
        client.connect(
            StreamableHttpClientTransport(httpClient, server.url, requestBuilder = {
                header(HttpHeaders.Authorization, "Bearer $TOKEN")
            })
        )
        try {
            block(client)
        } finally {
            client.close()
        }
    }

    private suspend fun Client.call(
        tool: String,
        args: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ): CallToolResult = callTool(CallToolRequest(CallToolRequestParams(tool, buildJsonObject(args))))

    private val CallToolResult.text get() = (content.single() as TextContent).text

    private suspend fun Client.text(
        tool: String,
        args: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ): String = call(tool, args).also { assertThat(it.isError).describedAs(it.text).isNotEqualTo(true) }.text

    private suspend fun Client.json(
        tool: String,
        args: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ): JsonObject = Json.parseToJsonElement(text(tool, args)).jsonObject

    private fun JsonObject.string(name: String) = getValue(name).jsonPrimitive.content
}
