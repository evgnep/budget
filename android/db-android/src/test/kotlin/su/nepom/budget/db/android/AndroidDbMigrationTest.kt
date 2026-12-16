package su.nepom.budget.db.android

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.RawMoney

class AndroidDbMigrationTest : AndroidDbTestBase() {

  @Test
  fun `database of version 1 is migrated and keeps accounts`() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val name = "migration-${System.nanoTime()}.sqlite"
    val currency = currency("C1", "Валюта 1")
    createAndroidDatabase(ctx, name, allowMainThreadQueries = true).use { old ->
      old.createSession("fill", autoCommit = true).use { it.currencyDao.save(currency) }
    }
    downgradeToVersion1(ctx.getDatabasePath(name).absolutePath, currency.id.uuid.id)

    createAndroidDatabase(ctx, name, allowMainThreadQueries = true).use { migrated ->
      migrated.createSession("read").use {
        val account = it.accountDao.getAll().single()
        assertThat(account.name).isEqualTo("Счёт 1")
        assertThat(account.tags).containsExactly("метка 1")
        assertThat(account.groupPath).containsExactly("Группа 1")
        assertThat(account.hidden).isTrue()
        assertThat(account.creditLimit).isEqualTo(RawMoney(5000))
        assertThat(account.pairCurrency).isNull()
        assertThat(account.owner).isEqualTo("Владелец 1")
        assertThat(account.aiDescription).isEmpty()
        assertThat(account.interestRole).isEqualTo(InterestRole.NONE)
        assertThat(account.coverOverspend).isFalse()
        assertThat(account.excludeFromCoverage).isFalse()
        assertThat(account.coveragePriority).isZero()
      }
    }
  }

  // makes the database look like it was before new account columns and the unique currency code appeared
  private fun downgradeToVersion1(path: String, currencyUuid: String) {
    SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
      db.execSQL("DROP INDEX index_currency_official_code")
      db.execSQL("DROP TABLE account")
      db.execSQL(
        "CREATE TABLE account (uuid TEXT NOT NULL, name TEXT NOT NULL, description TEXT NOT NULL, " +
            "currency_uuid TEXT NOT NULL, kind TEXT NOT NULL, tags TEXT NOT NULL, order_no INTEGER NOT NULL, " +
            "hidden INTEGER NOT NULL, budget TEXT NOT NULL, group_path TEXT NOT NULL, rest_mark TEXT NOT NULL, " +
            "credit_limit INTEGER NOT NULL, pair_currency TEXT, revision_schedule TEXT NOT NULL, owner TEXT, " +
            "PRIMARY KEY(uuid))"
      )
      db.execSQL(
        "INSERT INTO account VALUES ('a1', 'Счёт 1', '', '$currencyUuid', 'M', '<метка 1>', 1, 1, '{}', " +
            "'[\"Группа 1\"]', 'IF_NEGATIVE', 5000, NULL, '{}', 'Владелец 1')"
      )
      db.version = 1
    }
  }
}
