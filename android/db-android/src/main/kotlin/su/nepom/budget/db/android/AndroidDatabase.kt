package su.nepom.budget.db.android

import android.content.Context
import androidx.room.Room
import io.github.oshai.kotlinlogging.KotlinLogging
import su.nepom.budget.db.Db
import su.nepom.budget.db.DbListener
import su.nepom.budget.db.Session
import su.nepom.budget.db.android.impl.AccountRestCache
import su.nepom.budget.db.android.impl.EventProcessor
import su.nepom.budget.db.android.impl.EventsNotifier
import su.nepom.budget.db.android.impl.ListenersStorage
import su.nepom.budget.db.android.impl.SimpleObjectCache
import su.nepom.budget.db.android.impl.TableCopy
import su.nepom.budget.db.android.mapping.toContent
import su.nepom.budget.db.android.room.BudgetRoomDb
import su.nepom.budget.db.android.room.MIGRATIONS
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Uuid
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private val logger = KotlinLogging.logger { }

private val activeDatabases = ConcurrentHashMap<String, AndroidDatabase>()

/**
 * Opens (or reuses) the budget database named [name] in the app database dir. Only one instance per
 * absolute path is allowed, mirroring the db-sqlite contract.
 */
fun createAndroidDatabase(
  context: Context,
  name: String = "budget.sqlite",
  allowMainThreadQueries: Boolean = false,
  logQueries: Boolean = false,
): Db {
  val app = context.applicationContext
  val path = app.getDatabasePath(name).absolutePath
  return activeDatabases.compute(path) { _, existing ->
    if (existing != null) throw IllegalStateException("Database already open for path $path")
    val room = Room.databaseBuilder(app, BudgetRoomDb::class.java, name)
      .addMigrations(*MIGRATIONS)
      .apply { if (allowMainThreadQueries) allowMainThreadQueries() }
      .apply {
        if (logQueries) {
          setQueryCallback(
            { sqlQuery, bindArgs -> logger.debug { "SQL: $sqlQuery args=$bindArgs" } },
            Executors.newSingleThreadExecutor(),
          )
        }
      }
      .build()
    AndroidDatabase(path, room)
  }!!
}

internal class AndroidDatabase(
  private val path: String,
  val room: BudgetRoomDb,
) : Db {
  private val lock = ReentrantLock()
  private val sessionByThread = HashMap<Thread, AndroidSession>()
  private var sessionInBlockingMode: AndroidSession? = null
  private var sessionWithWriteTransaction: AndroidSession? = null
  private var closed = false

  // not supported here yet: the lock is never set, so the first import skips events of the current place
  override var localEventsLocked: Boolean
    get() = false
    set(_) {}

  private val writable = room.openHelper.writableDatabase

  val currencyCache = TableCopy<CurrencyId, CurrencyContent>("currency") {
    room.currencies().getAll().associate { CurrencyId(Uuid(it.uuid)) to it.toContent() }
  }
  val accountCache = TableCopy<AccountId, AccountContent>("account") {
    room.accounts().getAll().associate { AccountId(Uuid(it.uuid)) to it.toContent() }
  }
  val accountRestCache = AccountRestCache(room, accountCache)
  val simpleObjectCache = SimpleObjectCache(room)
  val eventProcessor = EventProcessor(room)

  private val listenersStorage = ListenersStorage()
  val eventsNotifier = EventsNotifier(listenersStorage)

  private val catalogCaches = listOf(currencyCache, accountCache, accountRestCache)

  override fun createSession(
    name: String,
    blockingMode: Boolean,
    createEvents: Boolean,
    autoCommit: Boolean,
  ): Session = lock.withLock {
    if (closed) throw IllegalStateException("Database is closed")
    if (blockingMode) {
      if (sessionInBlockingMode != null) {
        throw IllegalStateException("$sessionInBlockingMode in blocking mode already exists")
      }
      if (sessionWithWriteTransaction != null) {
        throw IllegalStateException("$sessionWithWriteTransaction already writes to db")
      }
    }
    AndroidSession(name, this, createEvents, autoCommit).also {
      if (blockingMode) sessionInBlockingMode = it
    }
  }

  fun registerSessionInThread(session: AndroidSession, thread: Thread) = lock.withLock {
    if (closed) throw IllegalStateException("Database is closed")
    val current = sessionByThread[thread]
    if (current != null) throw IllegalStateException("$current is already registered for thread $thread")
    sessionByThread[thread] = session
  }

  fun isSessionOwnsWriteTransaction(session: AndroidSession): Boolean =
    sessionWithWriteTransaction === session

  fun checkAndStartTransaction(session: AndroidSession) {
    if (sessionWithWriteTransaction === session) return
    lock.withLock {
      if (sessionWithWriteTransaction != null) {
        throw IllegalStateException("$sessionWithWriteTransaction has active transaction")
      }
      if (sessionInBlockingMode != null && sessionInBlockingMode !== session) {
        throw IllegalStateException("$sessionInBlockingMode is in blocking mode")
      }
      sessionWithWriteTransaction = session
    }
    catalogCaches.forEach { it.onTransactionStart() }
    simpleObjectCache.onTransactionStart()
    eventsNotifier.onTransactionStart()
    writable.beginTransaction()
  }

  fun finishTransaction(
    session: AndroidSession,
    commit: Boolean,
    closeTransaction: Boolean = true
  ) {
    if (!isSessionOwnsWriteTransaction(session)) {
      throw IllegalStateException("Session does not own active transaction")
    }
    catalogCaches.forEach { if (commit) it.onTransactionCommit() else it.onTransactionRollback() }
    if (commit) simpleObjectCache.onTransactionCommit() else simpleObjectCache.onTransactionRollback()

    if (commit) writable.setTransactionSuccessful()
    writable.endTransaction()
    if (commit && !closeTransaction) writable.beginTransaction()

    if (commit) eventProcessor.onTransactionFinished()
    if (commit) eventsNotifier.onTransactionCommit() else eventsNotifier.onTransactionRollback()

    if (!commit || closeTransaction) {
      lock.withLock { sessionWithWriteTransaction = null }
    }
  }

  fun onSessionClosed(session: AndroidSession) = lock.withLock {
    val prev = sessionByThread.remove(Thread.currentThread())
    require(prev === session || prev == null) { "$session is not equal to $prev" }
    if (sessionWithWriteTransaction === session) sessionWithWriteTransaction = null
    if (sessionInBlockingMode === session) sessionInBlockingMode = null
  }

  override fun subscribe(kinds: Set<Db.SubscribeKind>, listener: DbListener): Db.Subscription =
    listenersStorage.addSubscribe(kinds, listener)

  override fun close() {
    lock.withLock {
      closed = true
      if (sessionByThread.isNotEmpty()) {
        logger.warn { "There are still sessions open: " + sessionByThread.values.joinToString() }
      }
    }
    room.close()
    activeDatabases.remove(path)
    logger.info { "Closed database at $path" }
  }
}
