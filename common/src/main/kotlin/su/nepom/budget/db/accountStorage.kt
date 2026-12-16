package su.nepom.budget.db

import kotlinx.serialization.json.Json
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.RevisionSchedule
import su.nepom.budget.event.makeAccountCode
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RestMark
import su.nepom.budget.model.Uuid

/**
 * Value of the `content` column of the `account` table, the same for all databases.
 */
fun AccountContent.toDbJson(): String = Json.encodeToString(this)

fun accountContentFromDbJson(json: String): AccountContent {
    val content = Json.decodeFromString<AccountContent>(json)
    // codes inside ids may be out of date, so they are made again
    return content.copy(
        id = AccountId(content.id.uuid, makeAccountCode(content.name, content.kind)),
        currency = CurrencyId(content.currency.uuid),
    )
}

/**
 * Reads a row of the old `account` table, where every field had its own column.
 * Only for database migrations, so it must not change.
 *
 * @param column returns the value of a column by its name
 */
fun accountContentFromOldColumns(column: (String) -> String?): AccountContent {
    fun required(name: String) = requireNotNull(column(name)) { "No value in column account.$name" }
    fun flag(name: String) = required(name) != "0"

    val name = required("name")
    val kind = AccountKind.byCode(required("kind"))
    return AccountContent(
        id = AccountId(Uuid(required("uuid")), makeAccountCode(name, kind)),
        name = name,
        description = required("description"),
        currency = CurrencyId(Uuid(required("currency_uuid"))),
        kind = kind,
        tags = oldTags(required("tags")),
        orderNo = required("order_no").toInt(),
        hidden = flag("hidden"),
        budget = Json.decodeFromString<AccountBudget>(required("budget")),
        groupPath = Json.decodeFromString<List<String>>(required("group_path")),
        restMark = RestMark.valueOf(required("rest_mark")),
        creditLimit = RawMoney(required("credit_limit").toLong()),
        pairCurrency = column("pair_currency")?.let { CurrencyId(Uuid(it)) },
        revisionSchedule = Json.decodeFromString<RevisionSchedule>(required("revision_schedule")),
        owner = column("owner"),
        aiDescription = required("ai_description"),
        interestRole = InterestRole.valueOf(required("interest_role")),
        coverOverspend = flag("cover_overspend"),
        excludeFromCoverage = flag("exclude_from_coverage"),
        coveragePriority = required("coverage_priority").toInt(),
    )
}

// tags were stored as "<tag 1> <tag 2>"
private fun oldTags(value: String): Set<String> = value.split(">").mapNotNullTo(mutableSetOf()) {
    it.trimStart(' ', '<').replace("&lt;", "<").replace("&gt;", ">").ifBlank { null }
}
