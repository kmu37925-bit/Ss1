package com.dayflow.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dayflow.app.data.ReminderLimitExceededException
import com.dayflow.app.data.*
import androidx.room.withTransaction
import com.dayflow.app.domain.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import javax.inject.Inject

typealias UndoReady = (() -> Unit) -> Unit

enum class UiMessage { BACKUP_LIMIT, SAVED, DELETED, RESTORED, BACKED_UP, IMPORTED, ERROR, REMINDER_PERMISSION, REMINDER_LIMIT }

@HiltViewModel
class DayFlowViewModel @Inject constructor(
    private val repository: TaskRepository,
    private val settings: SettingsRepository,
    private val database: TaskDatabase,
    val clock: DeviceClock,
    private val app: Application
) : ViewModel() {
    private val mutex = Mutex()
    private val dao = database.taskDao()
    val counter = dao.observeCounter().map { it ?: Counter() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val history = dao.history().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun changeCounter(expected: Counter, reset: Boolean = false, start: Long? = null) = execute(null) {
        database.withTransaction {
            if ((dao.counter() ?: Counter()) != expected) return@withTransaction
            val now = clock.now()
            val value = when {
                reset -> Counter()
                start != null -> {
                    require(start <= now.utc)
                    Counter(elapsed = now.utc - start).at(now, true)
                }
                else -> expected.at(now, !expected.running)
            }
            dao.putCounter(value)
        }
    }

    val tasks = repository.tasks.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories = repository.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val language = settings.language.stateIn(viewModelScope, SharingStarted.Eagerly, AppLanguage.AR)
    val theme = settings.theme.stateIn(viewModelScope, SharingStarted.Eagerly, AppTheme.SYSTEM)
    private val events = Channel<UiMessage>(Channel.BUFFERED)
    val messages = events.receiveAsFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init { execute(null) { repository.reconcileReminders() } }

    private var revision = 0L

    private fun execute(message: UiMessage?, action: suspend () -> Unit) {
        viewModelScope.launch {
            mutex.withLock {
                try {
                    _busy.value = true
                    action()
                    if (message != null) events.send(message)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: BackupLimitException) {
                    events.send(UiMessage.BACKUP_LIMIT)
                } catch (_: ReminderLimitExceededException) {
                    events.send(UiMessage.REMINDER_LIMIT)
                } catch (_: Exception) {
                    events.send(UiMessage.ERROR)
                } finally {
                    _busy.value = false
                }
            }
        }
    }
    fun save(item: TaskWithSubtasks, onSuccess: () -> Unit) = execute(UiMessage.SAVED) {
        repository.save(item)
        onSuccess()
    }
    private suspend fun offerUndo(item: TaskWithSubtasks, done: UndoReady) {
        val savedRevision = revision
        val expected = dao.getTask(item.task.id)
        done {
            execute(UiMessage.RESTORED) {
                check(revision == savedRevision && dao.getTask(item.task.id) == expected)
                repository.save(item)
            }
        }
    }
    fun delete(item: TaskWithSubtasks, done: UndoReady) = execute(null) {
        val prior = checkNotNull(dao.getTask(item.task.id)).toDomain()
        repository.delete(item.task.id)
        offerUndo(prior, done)
    }
    fun changeStatus(item: TaskWithSubtasks, status: TaskStatus, reason: String, done: UndoReady) =
        execute(null) {
            val prior = checkNotNull(dao.getTask(item.task.id)).toDomain()
            repository.updateStatus(item.task.id, status, reason)
            offerUndo(prior, done)
        }
    fun saveCategory(category: Category) = execute(UiMessage.SAVED) { repository.saveCategory(category) }
    fun deleteCategory(id: String) = execute(UiMessage.DELETED) { repository.deleteCategory(id) }
    fun setLanguage(value: AppLanguage) = execute(null) { settings.setLanguage(value) }
    fun setTheme(value: AppTheme) = execute(null) { settings.setTheme(value) }
    fun permissionDenied() { events.trySend(UiMessage.REMINDER_PERMISSION) }
    fun backup(uri: Uri, password: CharArray? = null) = execute(UiMessage.BACKED_UP) {
        try {
            val json = repository.exportJson()
            withContext(Dispatchers.IO) {
                val plain = json.toByteArray(Charsets.UTF_8)
                try {
                    val bytes = if (password == null) plain else Vault.seal(plain, password)
                    require(bytes.size <= MAX_BYTES)
                    app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                        ?: error("Cannot open destination")
                } finally { plain.fill(0) }
            }
        } finally { password?.fill(0.toChar()) }
    }
    fun restore(uri: Uri, password: CharArray? = null) = execute(UiMessage.IMPORTED) {
        val json = try { withContext(Dispatchers.IO) {
            app.contentResolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_BYTES) { "Backup exceeds size limit" }
                    output.write(buffer, 0, count)
                }
                val file = output.toByteArray()
                val bytes = if (password == null) file else Vault.open(file, password)
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString()
            } ?: error("Cannot open backup")
        } } finally { password?.fill(0.toChar()) }
        repository.importJson(json)
        revision++
    }
    companion object { private const val MAX_BYTES = 5 * 1024 * 1024 }
}
