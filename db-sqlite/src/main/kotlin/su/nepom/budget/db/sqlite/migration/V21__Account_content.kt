package su.nepom.budget.db.sqlite.migration

import org.flywaydb.core.api.migration.BaseJavaMigration
import org.flywaydb.core.api.migration.Context
import su.nepom.budget.db.accountContentFromOldColumns
import su.nepom.budget.db.toDbJson

private val OLD_COLUMNS = listOf(
    "description", "tags", "order_no", "hidden", "budget", "group_path", "rest_mark", "credit_limit",
    "revision_schedule", "owner", "ai_description", "interest_role", "cover_overspend",
    "exclude_from_coverage", "coverage_priority",
)

/**
 * Moves fields of accounts, which are not used in SQL, to one JSON column.
 */
@Suppress("ClassName")
internal class V21__Account_content : BaseJavaMigration() {
    override fun migrate(context: Context) {
        context.connection.createStatement().use { statement ->
            statement.execute("ALTER TABLE account ADD COLUMN content TEXT NOT NULL DEFAULT ''")

            val contents = statement.executeQuery("SELECT * FROM account").use { rows ->
                buildList {
                    while (rows.next()) add(accountContentFromOldColumns(rows::getString))
                }
            }
            context.connection.prepareStatement("UPDATE account SET content = ? WHERE uuid = ?").use { update ->
                contents.forEach {
                    update.setString(1, it.toDbJson())
                    update.setString(2, it.id.uuid.id)
                    update.executeUpdate()
                }
            }

            OLD_COLUMNS.forEach { statement.execute("ALTER TABLE account DROP COLUMN $it") }
        }
    }
}
