package su.nepom.budget.db.android.room

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import su.nepom.budget.db.accountContentFromOldColumns
import su.nepom.budget.db.android.mapping.toRow

@Database(
  entities = [
    CurrencyRow::class,
    AccountRow::class,
    AccountRestRow::class,
    TransactionRow::class,
    TransactionItemRow::class,
    EventRow::class,
    PropertyRow::class,
    SimpleObjectRow::class,
  ],
  version = 8,
  exportSchema = false,
)
internal abstract class BudgetRoomDb : RoomDatabase() {
  abstract fun currencies(): CurrencyRoomDao
  abstract fun accounts(): AccountRoomDao
  abstract fun accountRests(): AccountRestRoomDao
  abstract fun transactions(): TransactionRoomDao
  abstract fun events(): EventRoomDao
  abstract fun properties(): PropertyRoomDao
  abstract fun simpleObjects(): SimpleObjectRoomDao
}

/**
 * One entry per schema change: bump `version` above and add a `Migration(old, new)` here
 * with the matching `ALTER TABLE` / etc. Without this, Room crashes on open for anyone who
 * already has a DB file from a previous schema version (see AndroidDatabase.kt).
 */
internal val MIGRATIONS: Array<Migration> = arrayOf(
  object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE account ADD COLUMN ai_description TEXT NOT NULL DEFAULT ''")
    }
  },
  object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_currency_official_code ON currency (official_code)")
    }
  },
  object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE account ADD COLUMN interest_role TEXT NOT NULL DEFAULT 'NONE'")
    }
  },
  object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE account ADD COLUMN cover_overspend INTEGER NOT NULL DEFAULT 0")
    }
  },
  object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE account ADD COLUMN exclude_from_coverage INTEGER NOT NULL DEFAULT 0")
    }
  },
  object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
      db.execSQL("ALTER TABLE account ADD COLUMN coverage_priority INTEGER NOT NULL DEFAULT 0")
    }
  },
  object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) = moveAccountFieldsToContent(db)
  },
)

// the table is made again, because old Android versions can't drop columns
private fun moveAccountFieldsToContent(db: SupportSQLiteDatabase) {
  db.execSQL(
    "CREATE TABLE account_new (uuid TEXT NOT NULL, name TEXT NOT NULL, currency_uuid TEXT NOT NULL, " +
        "kind TEXT NOT NULL, pair_currency TEXT, content TEXT NOT NULL, PRIMARY KEY(uuid))"
  )
  db.query("SELECT * FROM account").use { rows ->
    while (rows.moveToNext()) {
      val account = accountContentFromOldColumns { rows.getString(rows.getColumnIndexOrThrow(it)) }.toRow()
      db.execSQL(
        "INSERT INTO account_new (uuid, name, currency_uuid, kind, pair_currency, content) VALUES (?, ?, ?, ?, ?, ?)",
        arrayOf(account.uuid, account.name, account.currencyUuid, account.kind, account.pairCurrency, account.content),
      )
    }
  }
  db.execSQL("DROP TABLE account")
  db.execSQL("ALTER TABLE account_new RENAME TO account")
}

@Dao
internal interface CurrencyRoomDao {
  @Query("SELECT * FROM currency")
  fun getAll(): List<CurrencyRow>

  @Query("SELECT * FROM currency WHERE uuid = :uuid")
  fun getById(uuid: String): CurrencyRow?

  @Query("SELECT count(*) FROM currency")
  fun count(): Int

  // no REPLACE here, it deletes another currency with the same code
  @Insert
  fun insert(row: CurrencyRow)

  @Update
  fun update(row: CurrencyRow)
}

@Dao
internal interface AccountRoomDao {
  @Query("SELECT * FROM account")
  fun getAll(): List<AccountRow>

  @Query("SELECT * FROM account WHERE uuid = :uuid")
  fun getById(uuid: String): AccountRow?

  @Query("SELECT count(*) FROM account")
  fun count(): Int

  @Query("SELECT * FROM account WHERE currency_uuid = :currencyUuid AND pair_currency = :pairCurrencyUuid")
  fun byCurrencyAndPair(currencyUuid: String, pairCurrencyUuid: String): List<AccountRow>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  fun upsert(row: AccountRow)
}

@Dao
internal interface AccountRestRoomDao {
  @Query("SELECT * FROM account_rest")
  fun getAll(): List<AccountRestRow>

  @Query("SELECT * FROM account_rest WHERE uuid IN (:uuids)")
  fun getByIds(uuids: Collection<String>): List<AccountRestRow>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  fun upsert(row: AccountRestRow)

  @Query("DELETE FROM account_rest")
  fun clear()
}

@Dao
internal interface TransactionRoomDao {
  @Insert(onConflict = OnConflictStrategy.REPLACE)
  fun insert(row: TransactionRow)

  @Query("DELETE FROM `transaction` WHERE uuid = :uuid")
  fun deleteById(uuid: String)

  @Query("SELECT count(*) FROM `transaction`")
  fun count(): Int

  @Insert
  fun insertItems(rows: List<TransactionItemRow>)

  @Query("DELETE FROM transaction_item WHERE transaction_uuid = :uuid")
  fun deleteItemsByTransaction(uuid: String)
}

@Dao
internal interface EventRoomDao {
  @Insert
  fun insert(row: EventRow): Long

  @Update
  fun update(row: EventRow)

  @Query("SELECT * FROM event ORDER BY id")
  fun getAll(): List<EventRow>

  @Query("SELECT * FROM event WHERE source = :source AND no IS NULL ORDER BY id")
  fun localWithoutNo(source: String): List<EventRow>

  @Query("SELECT source, max(no) as maxNo FROM event WHERE no IS NOT NULL GROUP BY source")
  fun lastCoords(): List<SourceMaxNo>

  @Query("SELECT * FROM event WHERE object_uuid = :uuid AND object_kind = :kind ORDER BY id DESC LIMIT 1")
  fun lastForObject(uuid: String, kind: String): EventRow?

  @Query("SELECT * FROM event WHERE object_uuid = :uuid AND object_kind = :kind ORDER BY id DESC")
  fun forObject(uuid: String, kind: String): List<EventRow>

  @Query("SELECT * FROM event WHERE source = :source AND no >= :from AND no <= :to ORDER BY id")
  fun forSourceRange(source: String, from: Int, to: Int): List<EventRow>
}

internal data class SourceMaxNo(val source: String, val maxNo: Int?)

@Dao
internal interface PropertyRoomDao {
  @Query("SELECT value FROM property WHERE key = :key")
  fun get(key: String): String?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  fun upsert(row: PropertyRow)

  @Query("DELETE FROM property WHERE key = :key")
  fun delete(key: String)
}

@Dao
internal interface SimpleObjectRoomDao {
  @Query("SELECT * FROM simple_object WHERE kind = :kind")
  fun getAllOfKind(kind: String): List<SimpleObjectRow>

  @Query("SELECT * FROM simple_object WHERE kind = :kind AND hidden = 0")
  fun getVisibleOfKind(kind: String): List<SimpleObjectRow>

  @Query("SELECT * FROM simple_object WHERE kind = :kind AND uuid = :uuid")
  fun getById(kind: String, uuid: String): SimpleObjectRow?

  @Query("SELECT count(*) FROM simple_object WHERE kind = :kind")
  fun countOfKind(kind: String): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  fun upsert(row: SimpleObjectRow)
}
