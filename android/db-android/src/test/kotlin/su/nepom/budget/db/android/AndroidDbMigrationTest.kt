package su.nepom.budget.db.android

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import su.nepom.budget.model.InterestRole

class AndroidDbMigrationTest : AndroidDbTestBase() {

  @Test
  fun `database of version 1 is migrated and keeps accounts`() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val name = "migration-${System.nanoTime()}.sqlite"
    val currency = currency("RUB", "rubles")
    val account = account("cash", currency)
    createAndroidDatabase(ctx, name, allowMainThreadQueries = true).use { old ->
      old.createSession("fill", autoCommit = true).use {
        it.currencyDao.save(currency)
        it.accountDao.save(account)
      }
    }
    downgradeToVersion1(ctx.getDatabasePath(name).absolutePath)

    createAndroidDatabase(ctx, name, allowMainThreadQueries = true).use { migrated ->
      migrated.createSession("read").use {
        assertThat(it.accountDao.getById(account.uuid)?.name).isEqualTo("cash")
        assertThat(it.accountDao.getById(account.uuid)?.aiDescription).isEmpty()
        assertThat(it.accountDao.getById(account.uuid)?.interestRole).isEqualTo(InterestRole.NONE)
        assertThat(it.accountDao.getById(account.uuid)?.coverOverspend).isFalse()
        assertThat(it.accountDao.getById(account.uuid)?.excludeFromCoverage).isFalse()
        assertThat(it.accountDao.getById(account.uuid)?.coveragePriority).isZero()
      }
    }
  }

  // makes the database look like it was before new account columns and the unique currency code appeared
  private fun downgradeToVersion1(path: String) {
    SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP INDEX index_currency_official_code")
      val createSql = db.rawQuery("SELECT sql FROM sqlite_master WHERE name = 'account'", null).use {
        it.moveToFirst()
        it.getString(0)
      }
      val oldSql = listOf("ai_description", "interest_role", "cover_overspend", "exclude_from_coverage",
        "coverage_priority").fold(createSql) { sql, column ->
        sql.replace(Regex(",\\s*`$column`[^,)]*"), "").also { check(it != sql) { "$column not found in: $sql" } }
      }
      val columns = "uuid, name, description, currency_uuid, kind, tags, order_no, hidden, budget, " +
          "group_path, rest_mark, credit_limit, pair_currency, revision_schedule, owner"
      db.execSQL("ALTER TABLE account RENAME TO account_new")
      db.execSQL(oldSql)
      db.execSQL("INSERT INTO account ($columns) SELECT $columns FROM account_new")
      db.execSQL("DROP TABLE account_new")
      db.version = 1
    }
  }
}
