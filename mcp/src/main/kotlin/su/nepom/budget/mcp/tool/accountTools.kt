@file:Suppress("UNUSED_PARAMETER")

package su.nepom.budget.mcp.tool

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import su.nepom.budget.accountrevision.currentRevisionState
import su.nepom.budget.db.Session
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.mcp.framework.Description
import su.nepom.budget.mcp.framework.typedTool
import su.nepom.budget.mcp.proposal.ProposalStore
import su.nepom.budget.mcp.proposal.balanceDeltas
import su.nepom.budget.mcp.proposal.staleReasons
import su.nepom.budget.mcp.util.formatAmount
import su.nepom.budget.mcp.util.parseDate
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toLocalDate

@Serializable
private class ListAccountsArgs(
    @Description("Показать и скрытые счета, по умолчанию false")
    val includeHidden: Boolean = false,
)

@Serializable
private class ListAccountsAnswer(
    val currencies: List<CurrencyDto>,
    val accounts: List<AccountDto>,
)

@Serializable
private class CurrencyDto(
    val code: String,
    val name: String,
    val symbol: String,
    val digitsAfterPoint: Int,
    val hidden: Boolean,
)

@Serializable
private class AccountDto(
    val id: String,
    val name: String,
    val group: List<String>,
    val kind: AccountKind,
    val currencyCode: String,
    val owner: String?,
    val hidden: Boolean,
    val description: String,
    val aiDescription: String,
    val checkedDate: LocalDate?,
)

internal val listAccountsTool = typedTool(
    name = "list_accounts",
    description = "Счета бюджета: id, имя, группа, вид (MONEY - деньги, BUDGET - статья бюджета), код валюты, " +
            "владелец, описание, пояснения для агентов (aiDescription) и дата действующей проверки остатка " +
            "(checkedDate). " +
            "В currencies - валюты этих счетов, в том числе число знаков после точки в суммах " +
            "(digitsAfterPoint). Прежде прочитай get_guide.",
) { args: ListAccountsArgs ->
    val catalog = Catalog(this)
    val accounts = catalog.sorted(catalog.accounts.values.filter { args.includeHidden || !it.hidden })
    val currencies = accounts.map { catalog.currencyOf(it) }.distinct().sortedBy { it.officialCode }
    ListAccountsAnswer(
        currencies = currencies.map { it.toDto() },
        accounts = accounts.map { toDto(it, catalog) },
    )
}

private fun CurrencyContent.toDto() = CurrencyDto(officialCode, name, symbol, digitsAfterPoint, hidden)

private fun Session.toDto(account: AccountContent, catalog: Catalog) = AccountDto(
    id = account.id.uuid.id,
    name = account.name,
    group = account.groupPath.toList(),
    kind = account.kind,
    currencyCode = catalog.currencyOf(account).officialCode,
    owner = account.owner,
    hidden = account.hidden,
    description = account.description,
    aiDescription = account.aiDescription,
    checkedDate = checkedDateOf(account),
)

private fun Session.checkedDateOf(account: AccountContent): LocalDate? {
    if (!account.revisionSchedule.isActive) return null
    val dao = simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)
    return currentRevisionState(dao, account.id)?.checkedAt?.toLocalDate()
}

@Serializable
private class GetBalancesArgs(
    @Description("id счетов из list_accounts; по умолчанию все не скрытые")
    val accountIds: List<String> = emptyList(),
    @Description("Даты ГГГГ-ММ-ДД; по умолчанию сегодня")
    val dates: List<String> = emptyList(),
    @Description("Остатки такие, какими они станут, если пользователь примет предложенные изменения; по умолчанию false")
    val includePending: Boolean = false,
)

@Serializable
private class GetBalancesAnswer(
    // properties with a default value are not written when they have this value
    val includedChanges: List<Int>? = null,
    // these changes can't be accepted, so they are not counted
    val staleChanges: List<Int>? = null,
    val accounts: List<AccountBalancesDto>,
)

@Serializable
private class AccountBalancesDto(
    val id: String,
    val name: String,
    val kind: AccountKind,
    val currencyCode: String,
    val balances: Map<LocalDate, String>,
)

internal fun getBalancesTool(proposals: ProposalStore) = typedTool(
    name = "get_balances",
    description = "Остатки счетов на конец заданных дней. Операции более поздних дней в остаток не входят. " +
            "Прежде прочитай get_guide.",
) { args: GetBalancesArgs ->
    val catalog = Catalog(this)
    val accounts = catalog.accountsOrAllVisible(args.accountIds)
    val dates: List<LocalDate> = args.dates.map(::parseDate)
        .ifEmpty { listOf(SecondsClock.now().toLocalDate()) }
        .distinct()
    val ids: Set<AccountId> = accounts.mapTo(mutableSetOf()) { it.id }
    val pending = if (args.includePending) proposals.state.value.changes else emptyList()
    val stale = staleReasons(pending)
    val applied = pending.filterNot { it.no in stale }
    val rests: Map<LocalDate, Map<AccountId, RawMoney>> = dates.associateWith { date ->
        val end = date.toEndOfDayInstant()
        // empty set means "all accounts" for the dao
        val saved = if (ids.isEmpty()) emptyMap() else transactionDao.accountRest(ids, end)
        val deltas = balanceDeltas(applied, end)
        ids.associateWith { RawMoney((saved[it]?.value ?: 0) + (deltas[it] ?: 0)) }
    }
    GetBalancesAnswer(
        includedChanges = if (args.includePending) applied.map { it.no } else null,
        staleChanges = if (args.includePending) stale.keys.toList() else null,
        accounts = accounts.map { account ->
            AccountBalancesDto(
                id = account.id.uuid.id,
                name = account.name,
                kind = account.kind,
                currencyCode = catalog.currencyOf(account).officialCode,
                balances = dates.associateWith { date ->
                    val rest = rests.getValue(date)[account.id] ?: RawMoney.ZERO
                    formatAmount(rest, catalog.digitsOf(account))
                },
            )
        },
    )
}
