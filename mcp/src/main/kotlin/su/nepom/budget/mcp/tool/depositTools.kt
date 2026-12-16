@file:Suppress("UNUSED_PARAMETER")

package su.nepom.budget.mcp.tool

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable
import su.nepom.budget.event.InterestPayment
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.mcp.framework.Description
import su.nepom.budget.mcp.framework.typedTool
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.mcp.util.formatAmount
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.daysLeft
import su.nepom.budget.utils.toLocalDate
import su.nepom.budget.utils.withAutoRests

@Serializable
private class ListDepositsArgs(
    @Description("Только вклады, которые закончатся не позже чем через столько дней, и уже закончившиеся")
    val endingWithinDays: Int? = null,
    @Description("Показать и скрытые (закрытые) вклады, по умолчанию false")
    val includeHidden: Boolean = false,
)

@Serializable
private class ListDepositsAnswer(
    val deposits: List<DepositDto>,
)

@Serializable
private class DepositDto(
    val accountId: String,
    val accountName: String,
    val name: String,
    val amount: String,
    val currencyCode: String,
    val endDate: LocalDate,
    // negative if the end date has passed
    val daysLeft: Int,
    val openDate: LocalDate?,
    val rate: Double?,
    val floatingRate: Boolean,
    val interestPayment: InterestPayment?,
    val interestToDeposit: Boolean,
    val autoRenewal: Boolean,
    val replenishment: Boolean,
    val freeWithdrawal: Boolean,
    val earlyWithdrawal: Boolean,
    val comment: String,
    val hidden: Boolean,
)

internal val listDepositsTool = typedTool(
    name = "list_deposits",
    description = "Вклады и накопительные счета с датой окончания: счёт, название, сумма, дата окончания, " +
            "сколько дней осталось (меньше нуля - срок прошёл), ставка в процентах годовых и условия. " +
            "Отсортированы по дате окончания. Изменить вклад через сервер нельзя. Прежде прочитай get_guide.",
) { args: ListDepositsArgs ->
    val days = args.endingWithinDays
    if (days != null && days < 0) throw ToolError("endingWithinDays не может быть меньше нуля")
    val catalog = Catalog(this)
    val today = SecondsClock.now().toLocalDate()
    val lastDate = days?.let { today.plus(it, DateTimeUnit.DAY) }
    val subaccounts = simpleObjectDao<SubaccountContent>(ObjectKind.SUBACCOUNT)
        .getAll(withHidden = args.includeHidden)
    val deposits = withAutoRests(subaccounts) { transactionDao.accountRest(it, null) }
        .mapNotNull { subaccount ->
            val deposit = subaccount.deposit ?: return@mapNotNull null
            if (lastDate != null && deposit.endDate > lastDate) return@mapNotNull null
            val account = catalog.account(subaccount.accountId.uuid)
            DepositDto(
                accountId = account.id.uuid.id,
                accountName = account.name,
                name = subaccount.name,
                amount = formatAmount(subaccount.rest, catalog.digitsOf(account)),
                currencyCode = catalog.currencyOf(account).officialCode,
                endDate = deposit.endDate,
                daysLeft = deposit.daysLeft(today),
                openDate = deposit.openDate,
                rate = deposit.rate,
                floatingRate = deposit.floatingRate,
                interestPayment = deposit.interestPayment,
                interestToDeposit = deposit.interestToDeposit,
                autoRenewal = deposit.autoRenewal,
                replenishment = deposit.replenishment,
                freeWithdrawal = deposit.freeWithdrawal,
                earlyWithdrawal = deposit.earlyWithdrawal,
                comment = deposit.comment,
                hidden = subaccount.isHidden,
            )
        }
    ListDepositsAnswer(deposits.sortedWith(compareBy({ it.endDate }, { it.accountName }, { it.name })))
}
