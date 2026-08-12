package ru.nc777.kartnitsa.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import ru.nc777.kartnitsa.KartnitsaApplication
import ru.nc777.kartnitsa.data.CardEntity
import ru.nc777.kartnitsa.data.CardQuery
import ru.nc777.kartnitsa.domain.CardCategory
import ru.nc777.kartnitsa.domain.CardDraft

class MainViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
) : AndroidViewModel(application) {
    private val app = application as KartnitsaApplication
    private val repository = app.repository
    private val photoAccess = app.photoAccessManager
    private val json = Json
    private val query = MutableStateFlow("")
    private val category = MutableStateFlow<CardCategory?>(null)
    private val favoritesOnly = MutableStateFlow(false)
    private val _busy = MutableStateFlow(false)
    private val _message = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private val _deleted = MutableSharedFlow<CardEntity>(extraBufferCapacity = 1)
    private val _editorState = MutableStateFlow<EditorState>(EditorState.Loading)

    val busy = _busy.asStateFlow()
    val messages = _message.asSharedFlow()
    val deleted = _deleted.asSharedFlow()
    val editorState = _editorState.asStateFlow()

    val listState: StateFlow<CardListState> = combine(
        repository.cards,
        query,
        category,
        favoritesOnly,
    ) { cards, currentQuery, currentCategory, onlyFavorites ->
        CardListState(
            all = cards,
            visible = CardQuery.filterAndSort(cards, currentQuery, currentCategory, onlyFavorites),
            query = currentQuery,
            category = currentCategory,
            favoritesOnly = onlyFavorites,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CardListState())

    fun card(id: Long) = repository.card(id)

    fun setQuery(value: String) {
        query.value = value
    }

    fun setCategory(value: CardCategory?) {
        category.value = value
    }

    fun setFavoritesOnly(value: Boolean) {
        favoritesOnly.value = value
    }

    fun toggleFavorite(card: CardEntity) = viewModelScope.launch {
        repository.toggleFavorite(card)
    }

    fun startEditor(id: Long) {
        val savedId = savedStateHandle.get<Long>(EDITOR_ID)
        val savedDraft = savedStateHandle.get<String>(EDITOR_DRAFT)
        val savedOriginal = savedStateHandle.get<String>(EDITOR_ORIGINAL)
        if (savedId == id && savedDraft != null && savedOriginal != null) {
            runCatching {
                EditorState.Ready(
                    draft = json.decodeFromString<CardDraft>(savedDraft),
                    original = json.decodeFromString<CardDraft>(savedOriginal),
                )
            }.onSuccess {
                setEditorDraft(id, it.draft, it.original)
                return
            }
        }
        _editorState.value = EditorState.Loading
        viewModelScope.launch {
            val draft = if (id == 0L) CardDraft() else repository.get(id)?.toDraft()
            if (draft == null) {
                clearEditor()
                _editorState.value = EditorState.NotFound
            } else {
                setEditorDraft(id, draft, draft)
            }
        }
    }

    fun updateDraft(draft: CardDraft): Boolean {
        val ready = _editorState.value as? EditorState.Ready ?: return false
        return setEditorDraft(draft.id, draft, ready.original)
    }

    fun clearEditor() {
        savedStateHandle.remove<Long>(EDITOR_ID)
        savedStateHandle.remove<String>(EDITOR_DRAFT)
        savedStateHandle.remove<String>(EDITOR_ORIGINAL)
        photoAccess.clearDraft()
        viewModelScope.launch { repository.reconcilePhotoAccess() }
    }

    fun save(draft: CardDraft, onDone: (Long) -> Unit) = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        runCatching { repository.save(draft) }
            .onSuccess {
                clearEditor()
                onDone(if (draft.id == 0L) it else draft.id)
            }
            .onFailure { _message.emit(it.message ?: "Не удалось сохранить карту") }
        _busy.value = false
    }

    fun delete(card: CardEntity, onDone: () -> Unit) = viewModelScope.launch {
        if (!photoAccess.retainForUndo(card)) {
            _message.emit("Не удалось подготовить безопасное удаление")
            return@launch
        }
        repository.delete(card)
        onDone()
        _deleted.emit(card)
    }

    fun restore(card: CardEntity) = viewModelScope.launch {
        repository.restore(card)
        photoAccess.releaseUndo(card)
        _message.emit("Карта восстановлена")
    }

    fun finalizeDelete(card: CardEntity) = viewModelScope.launch {
        photoAccess.releaseUndo(card)
        repository.reconcilePhotoAccess()
    }

    fun export(uri: Uri) = viewModelScope.launch {
        runBusy { "Экспортировано карт: ${app.backupService.export(uri)}" }
    }

    fun import(uri: Uri) = viewModelScope.launch {
        runBusy { "Импортировано карт: ${app.backupService.import(uri)}" }
    }

    fun showMessage(message: String) {
        _message.tryEmit(message)
    }

    fun reconcilePhotoAccess() {
        viewModelScope.launch { repository.reconcilePhotoAccess() }
    }

    private fun setEditorDraft(id: Long, draft: CardDraft, original: CardDraft): Boolean {
        if (!photoAccess.updateDraft(setOfNotNull(draft.frontPhotoUri, draft.backPhotoUri))) {
            _message.tryEmit("Не удалось безопасно сохранить черновик")
            return false
        }
        savedStateHandle[EDITOR_ID] = id
        savedStateHandle[EDITOR_DRAFT] = json.encodeToString(draft)
        savedStateHandle[EDITOR_ORIGINAL] = json.encodeToString(original)
        _editorState.value = EditorState.Ready(draft, original)
        return true
    }

    private suspend fun runBusy(block: suspend () -> String) {
        if (_busy.value) return
        _busy.value = true
        runCatching { block() }
            .onSuccess { _message.emit(it) }
            .onFailure { _message.emit(it.message ?: "Операция не выполнена") }
        _busy.value = false
    }

    companion object {
        private const val EDITOR_ID = "editor_id"
        private const val EDITOR_DRAFT = "editor_draft"
        private const val EDITOR_ORIGINAL = "editor_original"
    }
}

sealed interface EditorState {
    data object Loading : EditorState
    data object NotFound : EditorState
    data class Ready(val draft: CardDraft, val original: CardDraft) : EditorState {
        val dirty: Boolean get() = draft != original
    }
}

data class CardListState(
    val all: List<CardEntity> = emptyList(),
    val visible: List<CardEntity> = emptyList(),
    val query: String = "",
    val category: CardCategory? = null,
    val favoritesOnly: Boolean = false,
)
