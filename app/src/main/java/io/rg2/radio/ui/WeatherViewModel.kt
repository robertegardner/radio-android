package io.rg2.radio.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.rg2.radio.RadioApp
import io.rg2.radio.data.WxAlertApi
import io.rg2.radio.data.WxAlertRepository
import io.rg2.radio.data.WxAlertState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WeatherViewModel(
    private val wxAlertApi: WxAlertApi,
    private val wxAlertRepo: WxAlertRepository = WxAlertRepository(wxAlertApi),
) : ViewModel() {

    private val _manualRefresh = MutableStateFlow<WxAlertState?>(null)
    val manualState: StateFlow<WxAlertState?> = _manualRefresh.asStateFlow()

    val alertState: StateFlow<Polled<WxAlertState>> =
        wxAlertRepo.alertState()
            .runningFold(Polled<WxAlertState>()) { prev, result ->
                result.fold(
                    onSuccess = { prev.copy(data = it, error = null) },
                    onFailure = { prev.copy(error = it.message ?: "Weather alert feed offline") },
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), Polled())

    fun refresh() {
        viewModelScope.launch {
            runCatching { wxAlertApi.alertState() }.onSuccess { _manualRefresh.value = it }
        }
    }

    companion object {
        fun factory(app: RadioApp): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val c = app.container
                return WeatherViewModel(c.wxAlertApi, c.wxAlertRepository) as T
            }
        }
    }
}
