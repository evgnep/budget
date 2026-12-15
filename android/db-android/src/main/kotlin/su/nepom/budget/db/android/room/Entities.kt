package su.nepom.budget.db.android.room

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Tables mirror the final desktop schema (db-sqlite migrations V1..V7). The Android app keeps its
// own database lineage, so the schema starts here at version 1 in its final shape.
// Later changes are in MIGRATIONS.

@Entity(tableName = "currency", indices = [Index("official_code", unique = true)])
internal data class CurrencyRow(
  @PrimaryKey val uuid: String,
  val name: String,
  @ColumnInfo(name = "digits_after_point") val digitsAfterPoint: Int,
  @ColumnInfo(name = "official_code") val officialCode: String,
  val hidden: Boolean,
  val symbol: String = "",
)

@Entity(tableName = "account")
internal data class AccountRow(
  @PrimaryKey val uuid: String,
  val name: String,
  val description: String,
  @ColumnInfo(name = "currency_uuid") val currencyUuid: String,
  val kind: String,
  val tags: String,
  @ColumnInfo(name = "order_no") val orderNo: Int,
  val hidden: Boolean,
  val budget: String,
  @ColumnInfo(name = "group_path") val groupPath: String,
  @ColumnInfo(name = "rest_mark") val restMark: String,
  @ColumnInfo(name = "credit_limit") val creditLimit: Long = 0,
  @ColumnInfo(name = "pair_currency") val pairCurrency: String? = null,
  @ColumnInfo(name = "revision_schedule") val revisionSchedule: String = "{}",
  val owner: String? = null,
  @ColumnInfo(name = "ai_description") val aiDescription: String = "",
  @ColumnInfo(name = "interest_role") val interestRole: String = "NONE",
  @ColumnInfo(name = "cover_overspend") val coverOverspend: Boolean = false,
  @ColumnInfo(name = "exclude_from_coverage") val excludeFromCoverage: Boolean = false,
  @ColumnInfo(name = "coverage_priority") val coveragePriority: Int = 0,
)

@Entity(tableName = "account_rest")
internal data class AccountRestRow(
  @PrimaryKey val uuid: String,
  val name: String,
  val rest: Long,
)

@Entity(tableName = "transaction")
internal data class TransactionRow(
  @PrimaryKey val uuid: String,
  val date: Long,
  val description: String,
  val flag: Boolean,
  val deleted: Boolean,
  @ColumnInfo(name = "modified_at") val modifiedAt: Long = 0,
  @ColumnInfo(name = "modified_by") val modifiedBy: String = "",
)

@Entity(
  tableName = "transaction_item",
  indices = [Index("transaction_uuid"), Index("account_uuid")],
)
internal data class TransactionItemRow(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(name = "transaction_uuid") val transactionUuid: String,
  @ColumnInfo(name = "transaction_date") val transactionDate: Long,
  @ColumnInfo(name = "transaction_deleted") val transactionDeleted: Boolean,
  @ColumnInfo(name = "account_uuid") val accountUuid: String,
  val no: Int,
  val money: Long,
  val description: String,
  val flag: Boolean,
  @ColumnInfo(name = "reserved_until") val reservedUntil: String?,
)

@Entity(
  tableName = "event",
  indices = [
    Index(value = ["source", "no"], unique = true),
    Index(value = ["object_uuid", "object_kind"]),
  ],
)
internal data class EventRow(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val source: String,
  val no: Int?,
  val created: Long,
  val creator: String,
  @ColumnInfo(name = "object_uuid") val objectUuid: String,
  @ColumnInfo(name = "object_kind") val objectKind: String,
  val serialized: String,
)

@Entity(tableName = "property")
internal data class PropertyRow(
  @PrimaryKey val key: String,
  val value: String,
)

@Entity(tableName = "simple_object")
internal data class SimpleObjectRow(
  @PrimaryKey val uuid: String,
  val kind: String,
  val hidden: Boolean,
  val content: String,
)
