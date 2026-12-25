package com.dayflow.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dayflow.app.data.ReminderLimitExceededException
import com.dayflow.app.data.SettingsRepository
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

enum class UiMessage { SAVED, DELETED, RESTORED, BACKED_UP, IMPORTED, ERROR, REMINDER_PERMISSION, REMINDER_LIMIT }

@HiltViewModel
class DayFlowViewModel @Inject constructor(
    private val repository: TaskRepository,
    private val settings: SettingsRepository,
    private val app: Application
) : ViewModel() {
    private val mutex = Mutex()
    val tasks = repository.tasks.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories = repository.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val language = settings.language.stateIn(viewModelScope, SharingStarted.Eagerly, AppLanguage.AR)
    val theme = settings.theme.stateIn(viewModelScope, SharingStarted.Eagerly, AppTheme.SYSTEM)
    private val events = Channel<UiMessage>(Channel.BUFFERED)
    val messages = events.receiveAsFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init { execute(null) { repository.reconcileReminders() } }

    private fun execute(message: UiMessage?, action: suspend () -> Unit) {
        viewModelScope.launch {
            mutex.withLock {
                try {
                    _busy.value = true
                    action()
                    if (message != null) events.send(message)
                } catch (cancelled: CancellationException) {
                    throw cancelled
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
    fun delete(item: TaskWithSubtasks) = execute(null) { repository.delete(item.task.id) }
    fun changeStatus(item: TaskWithSubtasks, status: TaskStatus, reason: String) =
        execute(null) { repository.updateStatus(item.task.id, status, reason) }
    fun undo(item: TaskWithSubtasks) = execute(UiMessage.RESTORED) { repository.save(item) }
    fun saveCategory(category: Category) = execute(UiMessage.SAVED) { repository.saveCategory(category) }
    fun deleteCategory(id: String) = execute(UiMessage.DELETED) { repository.deleteCategory(id) }
    fun setLanguage(value: AppLanguage) = execute(null) { settings.setLanguage(value) }
    fun setTheme(value: AppTheme) = execute(null) { settings.setTheme(value) }
    fun permissionDenied() { events.trySend(UiMessage.REMINDER_PERMISSION) }
    fun backup(uri: Uri) = execute(UiMessage.BACKED_UP) {
        val json = repository.exportJson()
        withContext(Dispatchers.IO) {
            val bytes = json.toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_BYTES)
            app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                ?: error("Cannot open destination")
        }
    }
    fun restore(uri: Uri) = execute(UiMessage.IMPORTED) {
        val json = withContext(Dispatchers.IO) {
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
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(output.toByteArray())).toString()
            } ?: error("Cannot open backup")
        }
        repository.importJson(json)
    }
    companion object { private const val MAX_BYTES = 5 * 1024 * 1024 }
}
