package vn.atbm.park.feature.tickets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.atbm.park.core.data.TicketRepository
import vn.atbm.park.core.model.Ticket
import javax.inject.Inject

data class TicketsUiState(
    val tickets: List<Ticket> = emptyList(),
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val message: String? = null,
)

private data class Transient(val refreshing: Boolean = false, val error: String? = null, val message: String? = null)

@HiltViewModel
internal class TicketsViewModel @Inject constructor(
    private val repository: TicketRepository,
) : ViewModel() {

    private val transient = MutableStateFlow(Transient())

    val uiState: StateFlow<TicketsUiState> = combine(repository.tickets, transient) { list, t ->
        TicketsUiState(list, t.refreshing, t.error, t.message)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TicketsUiState(isRefreshing = true))

    init {
        refresh()
    }

    fun refresh() {
        transient.update { it.copy(refreshing = true, error = null) }
        viewModelScope.launch {
            val result = repository.refreshTickets()
            transient.update { it.copy(refreshing = false, error = result.exceptionOrNull()?.message) }
        }
    }

    fun cancel(ticketId: Long) {
        viewModelScope.launch {
            repository.cancel(ticketId)
                .onSuccess { transient.update { it.copy(message = "Đã huỷ vé #$ticketId và hoàn tiền vào ví") } }
                .onFailure { e -> transient.update { it.copy(error = e.message) } }
        }
    }

    fun messageShown() = transient.update { it.copy(message = null) }
}
