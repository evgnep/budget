package su.nepom.budget.mcp.tool

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import su.nepom.budget.accountrevision.currentRevisionState
import su.nepom.budget.db.Session
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.mcp.proposal.ProposalStore
import su.nepom.budget.mcp.proposal.balanceDeltas
import su.nepom.budget.mcp.util.formatAmount
import su.nepom.budget.mcp.util.parseDate
import su.nepom.budget.mcp.proposal.staleReasons
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toLocalDate

internal val listAccountsTool = BudgetTool(
    name = "list_accounts",
    description = "Счета бюджета: id, имя, группа, вид (MONEY - деньги, BUDGET - статья бюджета), код валюты, " +
            "владелец, описание, пояснения для агентов (aiDescription) и дата действующей проверки остатка " +
            "(checkedDate). " +
            "В currencies - валюты этих счетов, в том числе число знаков после точки в суммах " +
            "(digitsAfterPoint). Прежде прочитай get_guide.",
    params = listOf(booleanParam("includeHidden", "Показать и скрытые счета, по умолчанию false")),
) { args ->
    val catalog = Catalog(this)
    val includeHidden = args.boolean("includeHidden") ?: false
    val accounts = catalog.sorted(catalog.accounts.values.filter { includeHidden || !it.hidden })
    val currencies = accounts.map { catalog.currencyOf(it) }.distinct().sortedBy { it.officialCode }
    buildJsonObject {
        putJsonArray("currencies") {
            currencies.forEach { currency ->
                addJsonObject {
                    put("code", currency.officialCode)
                    put("name", currency.name)
                    put("symbol", currency.symbol)
                    put("digitsAfterPoint", currency.digitsAfterPoint)
                    put("hidden", currency.hidden)
                }
            }
        }
        putJsonArray("accounts") {
            accounts.forEach { account ->
                addJsonObject {
                    put("id", account.id.uuid.id)
                    put("name", account.name)
                    putJsonArray("group") { account.groupPath.forEach { add(it) } }
                    put("kind", account.kind.name)
                    put("currencyCode", catalog.currencyOf(account).officialCode)
                    put("owner", account.owner)
                    put("hidden", account.hidden)
                    put("description", account.description)
                    put("aiDescription", account.aiDescription)
                    put("checkedDate", checkedDateOf(account))
                }
            }
        }
    }.toString()
}

private fun Session.checkedDateOf(account: AccountContent): String? {
    if (!account.revisionSchedule.isActive) return null
    val dao = simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)
    return currentRevisionState(dao, account.id)?.checkedAt?.toLocalDate()?.toString()
}

internal fun getBalancesTool(proposals: ProposalStore) = BudgetTool(
    name = "get_balances",
    description = "Остатки счетов на конец заданных дней. Операции более поздних дней в остаток не входят. " +
            "Прежде прочитай get_guide.",
    params = listOf(
        stringsParam("accountIds", "id счетов из list_accounts; по умолчанию все не скрытые"),
        stringsParam("dates", "Даты ГГГГ-ММ-ДД; по умолчанию сегодня"),
        booleanParam(
            "includePending",
            "Остатки такие, какими они станут, если пользователь примет предложенные изменения; по умолчанию false"
        ),
    ),
) { args ->
    val catalog = Catalog(this)
    val accounts = catalog.accountsOrAllVisible(args.strings("accountIds"))
    val dates: List<LocalDate> = args.strings("dates").map(::parseDate)
        .ifEmpty { listOf(SecondsClock.now().toLocalDate()) }
        .distinct()
    val ids: Set<AccountId> = accounts.mapTo(mutableSetOf()) { it.id }
    val includePending = args.boolean("includePending") ?: false
    val pending = if (includePending) proposals.state.value.changes else emptyList()
    val stale = staleReasons(pending)
    val applied = pending.filterNot { it.no in stale }
    val rests: Map<LocalDate, Map<AccountId, RawMoney>> = dates.associateWith { date ->
        val end = date.toEndOfDayInstant()
        // empty set means "all accounts" for the dao
        val saved = if (ids.isEmpty()) emptyMap() else transactionDao.accountRest(ids, end)
        val deltas = balanceDeltas(applied, end)
        ids.associateWith { RawMoney((saved[it]?.value ?: 0) + (deltas[it] ?: 0)) }
    }
    buildJsonObject {
        if (includePending) {
            putJsonArray("includedChanges") { applied.forEach { add(it.no) } }
            // these changes can't be accepted, so they are not counted
            putJsonArray("staleChanges") { stale.keys.forEach { add(it) } }
        }
        putJsonArray("accounts") {
            accounts.forEach { account ->
                addJsonObject {
                    put("id", account.id.uuid.id)
                    put("name", account.name)
                    put("kind", account.kind.name)
                    put("currencyCode", catalog.currencyOf(account).officialCode)
                    putJsonObject("balances") {
                        dates.forEach { date ->
                            val rest = rests.getValue(date)[account.id] ?: RawMoney.ZERO
                            put(date.toString(), formatAmount(rest, catalog.digitsOf(account)))
                        }
                    }
                }
            }
        }
    }.toString()
}
