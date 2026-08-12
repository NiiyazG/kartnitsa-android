package ru.nc777.kartnitsa.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import ru.nc777.kartnitsa.KartnitsaApplication
import ru.nc777.kartnitsa.data.*
import ru.nc777.kartnitsa.domain.*

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app=application as KartnitsaApplication
    private val repo=app.repository
    private val query=MutableStateFlow("")
    private val category=MutableStateFlow<CardCategory?>(null)
    private val favoritesOnly=MutableStateFlow(false)
    private val _busy=MutableStateFlow(false)
    val busy=_busy.asStateFlow()
    private val _message=MutableSharedFlow<String>(extraBufferCapacity=4)
    val messages=_message.asSharedFlow()
    private val _deleted=MutableSharedFlow<CardEntity>(extraBufferCapacity=1)
    val deleted=_deleted.asSharedFlow()

    val listState: StateFlow<CardListState> = combine(repo.cards,query,category,favoritesOnly) { cards,q,c,f ->
        val filtered=cards.filter { card ->
            (!f || card.favorite) && (c==null || card.category==c.name) &&
                (q.isBlank() || card.name.contains(q,true) || card.organization.contains(q,true))
        }
        CardListState(cards,filtered,q,c,f)
    }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(5000),CardListState())

    fun card(id: Long)=repo.card(id)
    fun setQuery(value:String){query.value=value}
    fun setCategory(value:CardCategory?){category.value=value}
    fun setFavoritesOnly(value:Boolean){favoritesOnly.value=value}
    fun toggleFavorite(card:CardEntity)=viewModelScope.launch { repo.toggleFavorite(card) }
    suspend fun loadDraft(id:Long)=if(id==0L) CardDraft() else repo.get(id)?.toDraft() ?: CardDraft()
    fun save(draft:CardDraft,onDone:(Long)->Unit)=viewModelScope.launch {
        if(_busy.value)return@launch; _busy.value=true
        runCatching { repo.save(draft) }.onSuccess { onDone(if(draft.id==0L) it else draft.id) }.onFailure { _message.emit(it.message ?: "Не удалось сохранить карту") }
        _busy.value=false
    }
    fun delete(card:CardEntity,onDone:()->Unit)=viewModelScope.launch { repo.delete(card); onDone(); _deleted.emit(card) }
    fun restore(card:CardEntity)=viewModelScope.launch { repo.restore(card); _message.emit("Карта восстановлена") }
    fun export(uri:Uri)=viewModelScope.launch { runBusy { "Экспортировано карт: ${app.backupService.export(uri)}" } }
    fun import(uri:Uri)=viewModelScope.launch { runBusy { "Импортировано карт: ${app.backupService.import(uri)}" } }
    private suspend fun runBusy(block:suspend()->String){ if(_busy.value)return; _busy.value=true; runCatching { block() }.onSuccess { _message.emit(it) }.onFailure { _message.emit(it.message ?: "Операция не выполнена") }; _busy.value=false }
}

data class CardListState(
    val all:List<CardEntity> = emptyList(), val visible:List<CardEntity> = emptyList(),
    val query:String="", val category:CardCategory?=null, val favoritesOnly:Boolean=false
)
