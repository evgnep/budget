package su.nepom.budget.desktop.ui.sync

import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.ProgressBar
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import javafx.stage.Modality
import javafx.stage.Stage
import javafx.stage.StageStyle
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.EventStoreService
import su.nepom.budget.events.synchronizer.SyncProgress

/**
 * Modal window with the progress of the first import of events into a new database. The app can't save
 * changes until it is done, so the main window is blocked. FX thread only.
 */
@Singleton
class FirstImportDialog @Inject constructor(
    private val eventStoreService: EventStoreService,
    private val dbService: DbService,
    private val mainStage: Stage,
) {
    private val statusLabel = Label()
    private val progressBar = ProgressBar().apply { prefWidth = 400.0 }
    private val errorLabel = Label().apply {
        isWrapText = true
        style = "-fx-text-fill: -color-danger-fg;"
        managedProperty().bind(visibleProperty())
        isVisible = false
    }
    private val closeButton = Button("Закрыть").apply {
        managedProperty().bind(visibleProperty())
        isVisible = false
        setOnAction { stage.hide() }
    }
    private var finished = false

    private val stage: Stage by lazy {
        Stage().apply {
            initOwner(mainStage)
            initModality(Modality.APPLICATION_MODAL)
            initStyle(StageStyle.UTILITY)
            title = "Загрузка событий"
            isResizable = false
            scene = Scene(
                VBox(
                    10.0,
                    Label("Первая загрузка событий из хранилища в новую БД").apply {
                        style = "-fx-font-weight: bold;"
                    },
                    statusLabel,
                    progressBar,
                    errorLabel,
                    HBox(closeButton).apply { alignment = Pos.CENTER_RIGHT },
                ).apply {
                    padding = Insets(16.0)
                    prefWidth = 540.0
                }
            )
            // the import can't be stopped from here
            setOnCloseRequest { if (!finished) it.consume() }
        }
    }

    // call once, after the main window is created
    fun bind() {
        eventStoreService.firstImportInProgress.addListener { _, _, inProgress ->
            if (inProgress) onStarted() else onFinished()
        }
        eventStoreService.syncProgress.addListener { _, _, progress -> showProgress(progress) }
        if (eventStoreService.firstImportInProgress.get()) onStarted()
    }

    private fun onStarted() {
        finished = false
        errorLabel.isVisible = false
        closeButton.isVisible = false
        showProgress(eventStoreService.syncProgress.get())
        if (!stage.isShowing) stage.show()
    }

    private fun showProgress(progress: SyncProgress?) {
        if (finished) return
        val total = progress?.total
        if (progress == null || total == null) {
            statusLabel.text = "Чтение файлов..."
            progressBar.progress = ProgressBar.INDETERMINATE_PROGRESS
        } else {
            statusLabel.text = "Загружено событий: ${progress.imported} из $total"
            progressBar.progress = if (total == 0) 1.0 else progress.imported.toDouble() / total
        }
    }

    private fun onFinished() {
        finished = true
        if (!stage.isShowing) return
        if (dbService.db?.localEventsLocked != true) {
            stage.hide()
            return
        }
        val outcome = eventStoreService.lastSyncResult.get()
        progressBar.progress = 0.0
        statusLabel.text = "Загрузка не завершена"
        errorLabel.text = buildString {
            outcome?.error?.let { append("Ошибка: $it\n") }
            if ((outcome?.readingErrors ?: 0) > 0) append("Ошибок чтения файлов: ${outcome?.readingErrors}\n")
            append("Изменения нельзя сохранять, пока все события не загружены. ")
            append("Исправьте проблему и запустите загрузку на странице \"Синхронизация\".")
        }
        errorLabel.isVisible = true
        closeButton.isVisible = true
        stage.sizeToScene()
    }
}
