package su.nepom.budget.db.android.mapping

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import su.nepom.budget.db.android.room.AccountRow
import su.nepom.budget.db.android.room.CurrencyRow
import su.nepom.budget.db.android.room.EventRow
import su.nepom.budget.db.android.room.SimpleObjectRow
import su.nepom.budget.db.android.room.TransactionItemRow
import su.nepom.budget.db.android.room.TransactionRow
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.event.ActualVersionContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.RevisionSchedule
import su.nepom.budget.event.StorableContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.TransactionRecord
import su.nepom.budget.event.makeAccountCode
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RestMark
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.uuidCode

internal val json = Json

internal fun StorableContent.uuidCode(): String = id.uuid.id

internal fun Instant.toMillis(): Long = toEpochMilliseconds()

internal fun Long.toInstant(): Instant = Instant.fromEpochMilliseconds(this)

// --- currency ---

internal fun CurrencyRow.toContent() = CurrencyContent(
  CurrencyId(Uuid(uuid), CurrencyCode(officialCode)),
  name,
  digitsAfterPoint,
  officialCode,
  hidden,
  symbol,
)

internal fun CurrencyContent.toRow() = CurrencyRow(
  uuid = uuidCode(),
  name = name,
  digitsAfterPoint = digitsAfterPoint,
  officialCode = officialCode,
  hidden = hidden,
  symbol = symbol,
)

// --- account ---

internal fun AccountRow.toContent() = AccountContent(
  AccountId(Uuid(uuid), makeAccountCode(name, AccountKind.byCode(kind))),
  name,
  description,
  CurrencyId(Uuid(currencyUuid), CurrencyCode.NULL),
  AccountKind.byCode(kind),
  tags.tagsFromDb(),
  orderNo,
  hidden,
  json.decodeFromString<AccountBudget>(budget),
  json.decodeFromString<List<String>>(groupPath),
  RestMark.valueOf(restMark),
  RawMoney(creditLimit),
  pairCurrency?.let { CurrencyId(Uuid(it)) },
  json.decodeFromString<RevisionSchedule>(revisionSchedule),
  owner,
  aiDescription,
  InterestRole.valueOf(interestRole),
  coverOverspend,
  excludeFromCoverage,
  coveragePriority,
)

internal fun AccountContent.toRow() = AccountRow(
  uuid = uuidCode(),
  name = name,
  description = description,
  currencyUuid = currency.uuidCode(),
  kind = kind.code,
  tags = tags.tagsToDb(),
  orderNo = orderNo,
  hidden = hidden,
  budget = json.encodeToString(budget),
  groupPath = json.encodeToString(groupPath),
  restMark = restMark.name,
  creditLimit = creditLimit.value,
  pairCurrency = pairCurrency?.uuidCode(),
  revisionSchedule = json.encodeToString(revisionSchedule),
  owner = owner,
  aiDescription = aiDescription,
  interestRole = interestRole.name,
  coverOverspend = coverOverspend,
  excludeFromCoverage = excludeFromCoverage,
  coveragePriority = coveragePriority,
)

internal fun Set<String>.tagsToDb(): String = joinToString(separator = " ") {
  val encoded = it.replace("<", "&lt;").replace(">", "&gt;")
  "<$encoded>"
}

internal fun String.tagsFromDb(): Set<String> = split(">").mapNotNullTo(mutableSetOf()) {
  val value = it.trimStart(' ', '<').replace("&lt;", "<").replace("&gt;", ">")
  value.ifBlank { null }
}

// --- transaction ---

internal fun TransactionContent.toRow(modifiedAt: Instant, modifiedBy: String) = TransactionRow(
  uuid = uuidCode(),
  date = date.toMillis(),
  description = description,
  flag = flag,
  deleted = deleted,
  modifiedAt = modifiedAt.toMillis(),
  modifiedBy = modifiedBy,
)

internal fun TransactionContent.toItemRows(): List<TransactionItemRow> {
  val millis = date.toMillis()
  return items.mapIndexed { index, item ->
    TransactionItemRow(
      transactionUuid = uuidCode(),
      transactionDate = millis,
      transactionDeleted = deleted,
      accountUuid = item.account.uuidCode(),
      no = index,
      money = item.money.value,
      description = item.description,
      flag = item.flag,
      reservedUntil = item.reservedUntil?.toString(),
    )
  }
}

internal fun TransactionRow.toContent(items: List<TransactionItemRow>) = TransactionContent(
  Uuid(uuid),
  date.toInstant(),
  description,
  items.sortedBy { it.no }.map { it.toItem() },
  flag,
  deleted,
)

internal fun TransactionRow.toRecord(items: List<TransactionItemRow>) = TransactionRecord(
  toContent(items),
  modifiedAt.toInstant(),
  modifiedBy,
)

internal fun TransactionItemRow.toItem() = TransactionContentItem(
  AccountId(Uuid(accountUuid)),
  RawMoney(money),
  description,
  flag,
  reservedUntil?.let { LocalDate.parse(it) },
)

// --- event ---

internal fun EventRow.toEvent(): ActualEvent {
  val event = json.decodeFromString<ActualEvent>(serialized)
  val n = no ?: throw IllegalStateException("Event no isn't assigned yet")
  return if (event.coords.no == 0) event.copy(coords = event.coords.copy(no = n)) else event
}

internal fun ActualEvent.toRow() = EventRow(
  source = coords.source.code,
  no = coords.no.takeIf { it != 0 },
  created = created.toMillis(),
  creator = creator,
  objectUuid = uuid.id,
  objectKind = content.objectKind.name,
  serialized = json.encodeToString(this),
)

// --- simple object ---

internal fun SimpleObjectRow.toContent(): ActualVersionContent =
  json.decodeFromString<ActualVersionContent>(content)

internal fun ActualVersionContent.toSimpleObjectRow() = SimpleObjectRow(
  uuid = uuid.id,
  kind = objectKind.name,
  hidden = isHidden,
  content = json.encodeToString<ActualVersionContent>(this),
)
