package su.nepom.budget.android

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.android.createAndroidDatabase

class BudgetApplication : Application() {
    @Volatile
    private var db: Db? = null

    @Volatile
    private var uiSession: Session? = null

    private val dbMutex = Mutex()

    private val sessionMutex = Mutex()

    suspend fun db(): Db {
        db?.let { return it }

        dbMutex.withLock {
            if (db == null) {
                withContext(Dispatchers.IO) {
                    db = createAndroidDatabase(this@BudgetApplication)
                }
            }
        }
        return db!!
    }

    suspend fun uiSession(): Session {
        uiSession?.let { return it }

        sessionMutex.withLock {
            if (uiSession == null) {
                uiSession = db().createSession(
                    "ui",
                    blockingMode = false,
                    createEvents = true,
                    autoCommit = true
                )
            }
        }
        return uiSession!!
    }

}

suspend fun AndroidViewModel.uiSession(): Session = getApplication<BudgetApplication>().uiSession()

suspend fun <T> AndroidViewModel.uiSessionOp(block: suspend Session.() -> T): T =
    uiSession().coroDbOp(block)