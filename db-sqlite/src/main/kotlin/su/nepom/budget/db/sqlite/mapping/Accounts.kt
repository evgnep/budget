package su.nepom.budget.db.sqlite.mapping

import org.ktorm.database.Database
import org.ktorm.entity.Entity
import org.ktorm.entity.sequenceOf
import org.ktorm.schema.Table
import org.ktorm.schema.long
import org.ktorm.schema.varchar
import su.nepom.budget.db.accountContentFromDbJson
import su.nepom.budget.db.sqlite.utils.DatabaseHolder
import su.nepom.budget.db.toDbJson
import su.nepom.budget.db.sqlite.utils.uuidCode
import su.nepom.budget.event.AccountContent
import su.nepom.budget.model.uuidCode

internal object Accounts : Table<AccountEntity>("account") {
    val uuid = varchar("uuid").primaryKey().bindTo { it.uuid }
    val name = varchar("name").bindTo { it.name }
    val currencyUuid = varchar("currency_uuid").bindTo { it.currencyUuid }
    val kind = varchar("kind").bindTo { it.kind }
    val pairCurrency = varchar("pair_currency").bindTo { it.pairCurrency }
    val content = varchar("content").bindTo { it.content }
}

/**
 * All fields of an account are in [content], other columns are copies for SQL queries.
 */
internal interface AccountEntity : Entity<AccountEntity> {
    var uuid: String
    var name: String
    var currencyUuid: String
    var kind: String
    var pairCurrency: String?
    var content: String

    companion object : Entity.Factory<AccountEntity>()

    fun toAccountContent() = accountContentFromDbJson(content)
}

internal fun AccountContent.toEntity() = AccountEntity {
    val s = this@toEntity
    uuid = s.uuidCode()
    name = s.name
    currencyUuid = s.currency.uuidCode()
    kind = s.kind.code
    pairCurrency = s.pairCurrency?.uuidCode()
    content = s.toDbJson()
}

internal val Database.accounts get() = this.sequenceOf(Accounts)

internal val DatabaseHolder.accounts get() = this.getDb().accounts

internal object AccountRests : Table<AccountRestEntity>("account_rest") {
    val uuid = varchar("uuid").primaryKey().bindTo { it.uuid }
    val name = varchar("name").bindTo { it.name }
    val rest = long("rest").bindTo { it.rest }
}

internal interface AccountRestEntity : Entity<AccountRestEntity> {
    var uuid: String
    var name: String
    var rest: Long

    companion object : Entity.Factory<AccountRestEntity>()
}

internal val Database.accountRests get() = this.sequenceOf(AccountRests)

internal val DatabaseHolder.accountRests get() = this.getDb().accountRests