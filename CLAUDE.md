# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build and test

Multi-module Gradle project (Kotlin DSL). 

- Java `z:\jdk\jdk-21.0.2`, add `JAVA_HOME='...'` to every gradle command below 
- Build everything: `./gradlew gradlew build`
- Run all tests: `./gradlew test`
- Test one module: `./gradlew :db-sqlite:test`
- Run one test class: `./gradlew :events:test --tests "su.nepom.budget.events.synchronizer.EventSynchronizerTest"`
- Run one test method: `./gradlew :db-sqlite:test --tests "*SqliteAccountsDaoTest.some test name"`
- Run the desktop app: `./gradlew :desktop:run`
- Run the Access importer: `./gradlew :access-ingester:run` (reads `access-ingester/src/main/resources/application.yml`)

All modules use JUnit 5 (`useJUnitPlatform()`) and JVM toolchain / JavaFX version `21` (see
`gradle/libs.versions.toml`). Kotlin `2.4.0`. Base package for every module is `su.nepom.budget`
(group `su.nepom`), so test filters look like `--tests "su.nepom.budget.<...>"`.

Dependencies are declared through the `libs` version catalog in `gradle/libs.versions.toml`.

CI (`.github/workflows/build.yml`) runs `./gradlew build --stacktrace` on push to `master` and on
every PR (Temurin JDK 21), and uploads `**/build/reports/tests/` as an artifact.

### Packaging the desktop app

`./gradlew :desktop:jpackageImage` -> `desktop/build/jpackage/budget/` - a self-contained app-image
(trimmed JRE via the `org.beryx.runtime` plugin, no installer, windowless `budget.exe` launcher).
Main class is `su.nepom.budget.desktop.BudgetApplicationKt`. The explicit JVM `modules` / `runtime`
option list lives in `desktop/build.gradle.kts`; re-check it with `gradle :desktop:suggestModules`.

### Not part of the build

- `budget.sqlite`, `logs/`, `_data/`, `db-sqlite/test-db.sqlite` - local runtime artifacts, not sources.

## Architecture

This is a personal double-entry budgeting app. Data lives in a local **SQLite** file, but the source of
truth is an **append-only event log** that can be synced between machines ("places") through a shared
folder of JSON files. SQLite is a materialized projection of the events.

### Modules (dependency order)

- **common** - domain model, DB-facing interfaces, and cross-platform (desktop/Android) implementations
  that need no platform-specific API (no JavaFX, no Android SDK). Key types:
  - `event/` - `Event<T>` (immutable, with `EventCoords` = `Place` + sequence `no`, `EventType.NEW/UPDATE`,
    `basedOn`/`conflictResolve` links, `ai: AiOrigin?` for changes proposed by an agent, passed through
    `CrudDao.save(entity, ai)`), `StorableContent` / `ActualVersionContent` sealed hierarchies,
    per-kind content (`CurrencyContent`, `AccountContent`, `TransactionContent`).
  - `db/` - `Db`, `Session`, per-entity `*Dao` (extending `CrudDao<T>`), `DbListener` subscription API.
  - `model/` - value classes: `Uuid`, `Place`, `Id`/`ObjectKind`, `AccountCode`, `CurrencyCode`,
    `RawMoney`/`RawTurnover` (integer minor units), `AccountKind`.
  - `Global` - process-wide mutable `currentUser` and `currentPlace`. Must be set before DB/event work
    (`Global.setCurrentPlace(...)`); tests and `main` set it explicitly.
  - `currenciesexchangerates/` - `CurrenciesExchangeRatesProvider` interface plus its cross-platform
    HTTP implementation (`Fawazahmed0CurrenciesExchangeRatesProvider`, using Ktor's OkHttp engine - works on
    both desktop and Android), and `CurrenciesExchangeRatesService`, which keeps daily rates saved
    through a `Db` session, retrying on failure.

- **db-sqlite** - the only `Db` implementation. `createSqliteDatabase(path)` -> `SqliteDatabase`.
  - Flyway migrations in `src/main/resources/db/migration/` (`FlywayShouldRunFirst` base class runs them
    before anything else). One `SqliteDatabase` per absolute path is enforced globally.
  - Only **one write transaction** at a time (SQLite limit); `blockingMode` sessions get exclusive write
    access. Sessions are thread-bound; coroutine callers must wrap every call (and `close()`) in
    `session.coroDbOp { ... }` without switching dispatcher.
  - `EventProcessor` assigns local sequence numbers (`event.no`) to current-place events on commit.
  - `impl/` caches (`TableCopy`, `AccountRestCache`) and `EventsNotifier` / `ListenersStorage` implement
    the `Db.subscribe` change-notification feature, flushed on transaction commit.
  - `impl/EventProcessor` + `SqliteEventDao` maintain the `event` table; `account_rest` and
    `transaction_item` denormalize balances for querying.

- **events** - the file-based event store and cross-place synchronization.
  - `EventStoreWriter` / `EventStoreReader` - serialize events to
    `<root>/<place>/<yyyy>/<mm>/<dd>/<00000001-NNN>.json` (`FileContent` = list of `StorableEvent`),
    paged by `maxEventsPerFile`.
  - `synchronizer/` - `EventSynchronizer` replays remote events into the DB in a blocking, no-new-events
    session, per `ObjectKind` in order (CURRENCY -> ACCOUNT -> TRANSACTION), delegating conflicts to a
    `ConflictResolver`. `EventStorage` (currently `InMemoryEventStorage`) buffers events during a sync.
    Events of the current place are skipped, except the first import into a new database: desktop
    `DbService` sets `Db.localEventsLocked` when the db has no events, then changes can't be saved
    until the synchronizer has imported all events of the current place from the store and clears it.

- **mcp** - MCP server for AI agents (Streamable HTTP on `127.0.0.1` with a Bearer token; depends only
  on `common`, tests use `db-sqlite`). Setup of clients and the user flow are described in `docs/mcp.md`.
  - `BudgetMcpServer` - starts the server over a `Db` with its own `createEvents = false` session; all
    tool calls go through `coroDbOp` and one common logging wrapper.
  - Packages: `BudgetMcpServer` is in the root one, `framework/` - `BudgetTool`, typed tools and reading
    of arguments, `tool/` - the tools and operation building, `proposal/` - proposed changes, `util/` -
    HTTP security, formats and `ToolError`.
  - Tools are `BudgetTool` values (`tool/guide.kt`, `tool/accountTools.kt`, `tool/transactionTools.kt`,
    `tool/changeTools.kt`). Errors for the agent are `ToolError`. Texts for agents are in Russian; keep
    `src/main/resources/guide.md`, tool descriptions and `SERVER_INSTRUCTIONS` in line with behaviour.
  - A tool with arguments is made by `typedTool` (or `clientTool` if it needs the name of the client):
    arguments and answer are `@Serializable` classes, the input schema and the checks are built from
    the class of arguments. Do not write schemas or answers as JSON by hand.
    - Every argument needs `@Description`; a property without a default value is required.
    - Supported types: `String`, `Int`, `Boolean`, enums (names come from `@SerialName`), lists of
      `String` or `Int`, and objects or lists of objects. An object must be wrapped in `Unparsed<T>`,
      the tool reads it with `decode()` (so errors of all objects of a list can be reported).
    - In answers a `null` property is written, but it is skipped if it has the default value `null`.
  - Agents never write to the DB: changes wait in the in-memory `proposal/ProposalStore` until the user
    accepts them in desktop, then `applyChanges` (`proposal/pendingChanges.kt`) saves them in one
    transaction with `AiOrigin` in the events.
  - Exchange format: amounts are decimal strings (extra digits are an error, no rounding), dates are
    ISO local dates.

- **access-ingester** - one-shot tool that reads a legacy MS Access `.mdb` (UCanAccess driver) plus a
  "processed" SQLite bookkeeping DB, and generates the initial event stream. `Reader` + per-table
  readers under `access/dao/`, `EventsGenerator` + `generator/mapper/` produce events. Config is YAML.

- **desktop** - JavaFX UI, wired with **Dagger** (`kapt` runs the compiler). Entry point
  `BudgetApplication` (a JavaFX `Application`); `main()` sets `Global.setCurrentUser("")` then builds
  `DaggerBudgetComponent` with the main `Stage` (`@Component.Builder.mainStage(...)`). The main window
  is a `BorderPane` with a vertical nav `ToolBar`; the accounts / currencies / sync screens swap into
  its center, while "Операции", "Остатки", history and dialogs open as separate windows. Closing the
  main window calls `Platform.exit()`; `BudgetApplication.stop()` calls `EventStoreService.onStop()`.

  - **DI shape.** `BudgetComponent` (`@Singleton`) pulls in `UiModule` (which `includes` one module
    per feature package, e.g. `configuration`, `currency`, `account`, `ai`, `conflict`, `balance`,
    `transaction`, `history`, `sync`) and `UtilModule`. Each feature `*Module` binds its controllers
    `@IntoMap @ClassKey(...)` into a `ControllerMap` (`Map<Class<*>, Provider<Controller>>`).
    `FxmlService.load("<pkg>/<file>.fxml", stage, stageOwner, controllerSetup)` loads from `/fxml/`, takes
    the instance of the class named in `fx:controller` from that map (without the attribute no controller
    is connected), runs `controllerSetup`, then calls `StageOwnerAwareController` /
    `StageAwareController.initialize(...)` if implemented.

  - `service/` (all `@Singleton`):
    - `DbService` - opens `./budget.sqlite` (absolute, normalized) and exposes the UI `Session`
      (`autoCommit = true`) as a `ReadOnlyObjectProperty<Session?>`; `openExisting()` / `create()`.
    - `SettingsService` - `creator` and `place` are `CheckableDatabaseStringProperty`s (persisted via
      `session.propertyDao`); on change they push into `Global.setCurrentUser` / `setCurrentPlace`.
    - `EventStoreService` - the autosave + sync engine. Runs on a background `CoroutineScope(
      Dispatchers.Default)` under a `Mutex`; opens its own `createEvents = false` session for writing
      the file store. Subscribes to `Db` changes and, after local (non-`AccountRest`) events, schedules
      a debounced flush (10 min "if no new events", hard 30 min cap); `saveNow()` / `syncNow()` force
      it. Sync delegates to `events`' `EventSynchronizer`. Publishes read-only FX properties
      `hasEventsToSync`, `syncInProgress`, `firstImportInProgress`, `syncProgress`, `savingGap`, `storeInfo`,
      `lastSyncResult` (`ui/sync/FirstImportDialog` shows the first import as a modal window); `eventStoreFolder`
      is a checkable DB property; `onStop()` does a final flush with `runBlocking`.
    - `LocalSettingsService` - settings of this computer in `./settings.json`: window bounds +
      maximized flag, split panes, table columns - order, widths, visibility (debounced 400 ms) and the `mcp` section (saved at
      once). Call `bindWindowBounds(stage, key)` before `stage.show()`; off-screen positions are not
      restored.
    - `AccountService` / `CurrencyService` - in-memory lookups used by pickers and formatters.
    - `McpService` - runs the `mcp` server inside the app (it must share the `Db` object with the UI),
      restarts it when the session changes and owns the `ProposalStore`. FX thread only.

  - `ui/WindowManager` (`@Singleton`) - opens detached, ownerless `Stage`s. Every call makes a fresh
    instance, so the same screen can be open several times; titles are auto-numbered ("Операции (2)");
    controllers implementing `Disposable` are disposed on hide. `openTransactions(initialFilter?)`,
    `openBalances()`, `openHistory(uuid, kind, title)`.

  - `ui/ai/` - MCP settings dialog (client configs are in `McpClientConfigs.kt`, keep `docs/mcp.md` the
    same), the window of proposed changes (`ChangesController`: lock, then accept or reject all) and the
    editor of common rules for agents. Accepting runs on the FX thread through the UI session: a
    background session would lose errors of db listeners.

  - `ui/conflict/DesktopConflictResolver` - implements `events`' `ConflictResolver`; the sync loop runs
    off the FX thread, so it marshals a modal dialog per conflict via `Platform.runLater` +
    `CompletableDeferred`.

  - `ui/dashboard/` - dashboards (`ObjectKind.DASHBOARD`, `simpleObject`, no own DAO). `DashboardContentV1`
    has `owner`, `order`, `showEverywhere`/`showAtPlaces`/`hideAtPlaces` and `widgets: List<Widget>` (a
    `@Serializable sealed interface`, currently just `AccountsRestWidget`). `DashboardsController` +
    `DashboardDetailController` (`fxml/dashboard/dashboards.fxml`) is a master/detail form like `Account*`;
    `widgets` is one more `FormDriver` field, staged until Save/Cancel like other fields (add/edit/remove/
    reorder only mutate that field, nothing is written per click) - it is wrapped in a `WidgetsHolder` with
    no `equals()` so two equal lists still fire a change event and repaint the widget cards. Widget cards
    are rendered by `AccountsRestWidgetController` (`setWidget`), which is also reused as the plain
    single-account card on "Остатки" and the main screen (`setAccount`); with one account it looks like
    that card, with several it groups rests by kind/currency, and an optional "Итого" row converts through
    `CurrenciesExchangeRatesAppService.ratesFor`. Creating/editing a widget opens `WidgetEditHostController`
    (type picker), which loads the matching form implementing the `WidgetEditController` interface
    (`configure`/`getWidget`) - adding a widget type means adding one such controller + fxml and a
    `WidgetEditHostController.WidgetType` entry.

  - `util/db/` - `ObservableEntity<C>` wraps one DB row as JavaFX `Observable`s plus its `content`.
    `ObservableEntitiesList<T>` is an `ObservableListWrapper` kept live from the DB: it loads initial
    rows from the `Session`, subscribes per `Db.SubscribeKind`, applies change events on the FX thread,
    and only mutates during internal ops (keyed by `Uuid`). The concrete entities are
    `model/{Account,Currency,Transaction}Observable`. `CheckableDatabaseProperty<T>` is a single value
    stored through `propertyDao`, validated on set and reloaded when the session changes.

  - `util/fx/` - reusable form/table plumbing. `FormDriver` is a state machine
    (`EMPTY`/`VIEW`/`EDIT`/`NEW`) over validatorfx-checked fields: OK validates, shows error/warning
    alerts, then either `builder.saveAndUpdate(session)` or (conflict-resolution mode) hands the built
    `ActualVersionContent` to a `contentSink`; `editItem` / `showReadOnly` cover the history form.
    `MasterDetailFormDriver` ties a table `SelectionModel` + a "new" button to a `FormDriver`, reverting
    the selection when the form refuses to leave edit state. Also `ValidatorHelper`, `runAndShowError`,
    `WeakListeners`. FXML lives in `src/main/resources/fxml/`.

  - Runtime files land next to the working dir: `./budget.sqlite`, `./settings.json`, `logs/`
    (logback).

### Working with the domain

- Money is always integer minor units (`RawMoney`); `desktop/util/money.kt` handles formatting/parsing.
- To change data, save `ActualVersionContent` through a `Session` (`session.save(...)` dispatches by
  `ObjectKind`); with `createEvents = true` (the default) the DB writes a corresponding `Event`.
- Entity identity is a `Uuid`; codes like `AccountCode`/`CurrencyCode` are deterministic UUID sources
  used for imported/seed data.
- Account budgeting ("остаток на день" for `AccountKind.BUDGET` accounts) is specified in
  `docs/budget.md` - read it before touching that feature.
- Distribution of interest between budget accounts (`AccountContent.interestRole`, `desktop` `ui/interest`)
  is specified in `docs/interest.md`.
- Distribution of the budget between articles (`ObjectKind.DISTRIBUTION`, `AccountContent.coverOverspend`,
  `common` `utils/distribution*.kt`, `desktop` `ui/distribution`) is specified in `docs/distribution.md`.
- Tag groups (`ObjectKind.TAG_GROUP`, one value per group in `AccountContent.tags`, `desktop`
  `ui/taggroup`) are specified in `docs/tag-groups.md`.
- Deposits (`SubaccountContent.deposit`, `common` `utils/deposits.kt`, `desktop` `ui/deposit`, the
  `DepositsWidget`, MCP `list_deposits`) are specified in `docs/deposits.md`.
- The "Разрезы" window (money on a date split by currency, owner and tag groups; `common`
  `utils/slices.kt`, `desktop` `ui/slices`) is specified in `docs/slices.md`.
- Coverage of the budget by money ("Обеспеченность": `ObjectKind.COVERAGE_POOL`, dates of
  subaccounts, `AccountContent.excludeFromCoverage` / `coveragePriority`, `common` `utils/coverage.kt`, `desktop`
  `ui/coverage`) is specified in `docs/coverage.md`.
- Cash flow plans ("Денежный поток": `ObjectKind.CASH_FLOW_PLAN` / `CASH_FLOW_ROW`, `common`
  `utils/cashFlow.kt`, `desktop` `ui/cashflow`, `CashFlowService`, `CashFlowReconciler` after saving a transaction)
  are specified in `docs/cash-flow.md`.

## Conventions

- Comments only when they add understanding, do not prefix with `TODO`; English at <= B1 level; use `-` not
  `–`/`—`. UI strings are in Russian.
- No real user data in docs, comments, tests, commit messages and so on: no real bank, country,
  account or person names, amounts and so on. Use neutral examples ("Банк А", "Страна 1",
  "Счёт 1"). Data from the user's DB, screenshots or the MCP server is private.
- When you create a new file for a task, `git add` it immediately (stage only) so it shows in diffs.

## Review checklist

- **Sessions and threads.** A `Session` is used only on the thread it was created on. The UI session
  (`DbService.session`) only on the FX thread; background work opens its own session and keeps it on
  one thread (coroutines: every call and `close()` inside `coroDbOp`).
- **Transactions.** Changes that belong together (an object and the accounts or transactions it
  changes) are saved in one transaction, so a failure leaves no half-done state.
- **Stored formats.** `*ContentV1` classes are stored in events and synced between places: a new
  field needs a default value; fields and `@SerialName` values are never renamed or removed. Old
  events must still be read.
- **Sync.** Think what happens if the same object (or the accounts it touches) was changed at
  another place at the same time: the result after sync must be visible and fixable by the user.
- **Money.** Amounts are `RawMoney` / minor units. `Double` only for rates and display, never for
  stored amounts.
- **FX.** UI is changed only on the FX thread (`Platform.runLater` from background). A controller
  that listens to singleton lists or services uses weak listeners or removes them in `dispose()`.
- **Account storage.** The `account` tables keep all fields as JSON in `content`, so a new field in
  `AccountContent` needs no migration. A column is added only if SQL uses the field.
- **Other platforms.** A new field in other content with a Room entity also needs `android/db-android`
  (entity, converters, migration).
- **Docs.** If behaviour differs from the spec in `docs/`, the spec is updated in the same change.
  MCP texts (`guide.md`, tool descriptions, `SERVER_INSTRUCTIONS`) match the behaviour.
- **Private data.** No real user data in code, comments, tests or docs (see Conventions).
