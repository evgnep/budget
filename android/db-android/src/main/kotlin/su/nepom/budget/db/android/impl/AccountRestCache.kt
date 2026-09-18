package su.nepom.budget.db.android.impl

import io.github.oshai.kotlinlogging.KotlinLogging
import su.nepom.budget.db.android.room.AccountRestRow
import su.nepom.budget.db.android.room.BudgetRoomDb
import su.nepom.budget.event.AccountContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.uuidCode

private val logger = KotlinLogging.logger { }

internal class AccountRestCache(
    room: BudgetRoomDb,
    accountCache: TableCopy<AccountId, AccountContent>,
) : TableCopy<AccountId, RawMoney>(
    "account rest",
    { room.accountRests().getAll().associate { AccountId(Uuid(it.uuid)) to RawMoney(it.rest) } },
) {
    init {
        checkRests(room, accountCache)
    }

    private fun checkRests(room: BudgetRoomDb, accountCache: TableCopy<AccountId, AccountContent>) {
        val realRests = room.rows(
            "SELECT account_uuid, sum(money) FROM transaction_item WHERE transaction_deleted = 0 GROUP BY account_uuid"
        ) { AccountId(Uuid(it.getString(0))) to RawMoney(it.getLong(1)) }.toMap()
        if (realRests == committed) {
            logger.info { "Rests are correct" }
            return
        }
        logger.warn { "Rests are incorrect\nExpected: $committed\nActual: $realRests" }
        room.runInTransaction {
            room.accountRests().clear()
            realRests.forEach { (accountId, rest) ->
                room.accountRests().upsert(
                    AccountRestRow(
                        uuid = accountId.uuidCode(),
                        name = accountCache[accountId]?.name ?: "",
                        rest = rest.value,
                    )
                )
            }
        }
        committed.clear()
        committed.putAll(realRests)
        logger.info { "Rests are updated" }
    }
}
