package su.nepom.budget.mcp.tool

import su.nepom.budget.db.Session
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.model.ContentHolder
import su.nepom.budget.model.Uuid

/**
 * Accounts and currencies, loaded once for one tool call.
 */
internal class Catalog(session: Session) {
    val currencies: Map<Uuid, CurrencyContent> = session.currencyDao.getAll().associateBy { it.id.uuid }

    val accounts: Map<Uuid, AccountContent> = session.accountDao.getAll().associateBy { it.id.uuid }

    val accountHolders: Map<Uuid, ContentHolder<AccountContent>> = accounts.mapValues { (_, account) ->
        object : ContentHolder<AccountContent> {
            override val content = account
        }
    }

    fun account(id: Uuid): AccountContent =
        accounts[id] ?: throw ToolError("Нет счёта с id '${id.id}', id счетов даёт list_accounts")

    fun currencyOf(account: AccountContent): CurrencyContent = currencies.getValue(account.currency.uuid)

    fun digitsOf(account: AccountContent): Int = currencyOf(account).digitsAfterPoint

    /**
     * Accounts with given ids, or all visible accounts if [ids] is empty
     */
    fun accountsOrAllVisible(ids: List<String>): List<AccountContent> =
        if (ids.isEmpty()) sorted(accounts.values.filterNot { it.hidden })
        else ids.distinct().map { account(Uuid(it)) }

    fun sorted(list: Collection<AccountContent>): List<AccountContent> =
        list.sortedWith(compareBy({ it.groupPath.joinToString("/") }, { it.orderNo }, { it.name }))
}
