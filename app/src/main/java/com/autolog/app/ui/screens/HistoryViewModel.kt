package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.MileageRecord
import com.autolog.app.domain.ServiceRecord
import com.autolog.app.domain.ServiceReminderPreset
import com.autolog.app.domain.ServiceReminderStatus
import com.autolog.app.domain.Expense
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface HistoryUiState {
    data object NoCar : HistoryUiState
    data object Loading : HistoryUiState
    data object Error : HistoryUiState
    data class Content(
        val car: Car,
        val records: List<MileageRecord>,
        val services: List<ServiceRecord>,
        val expenses: List<Expense>
    ) : HistoryUiState
}

class HistoryViewModel(
    private val repository: CarRepository = SupabaseCarRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow<HistoryUiState>(HistoryUiState.NoCar)
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    private val _addError = MutableStateFlow<String?>(null)
    val addError: StateFlow<String?> = _addError.asStateFlow()

    private val _mileageSaved = MutableStateFlow(false)
    val mileageSaved: StateFlow<Boolean> = _mileageSaved.asStateFlow()

    private val _reminderStatuses = MutableStateFlow(emptyList<ServiceReminderStatus>())
    val reminderStatuses: StateFlow<List<ServiceReminderStatus>> = _reminderStatuses.asStateFlow()

    private val _partSuggestions = MutableStateFlow(defaultPartCatalog)
    val partSuggestions: StateFlow<List<String>> = _partSuggestions.asStateFlow()

    private var presets: List<ServiceReminderPreset> = emptyList()

    fun resetMileageSaved() {
        _mileageSaved.value = false
    }

    fun load(carId: String?) {
        if (carId == null) {
            _uiState.value = HistoryUiState.NoCar
            return
        }
        _uiState.value = HistoryUiState.Loading
        viewModelScope.launch {
            _uiState.value = try {
                val car = repository.getCar(carId)
                val records = repository.getMileageRecords(carId)
                val services = repository.getServiceRecords(carId)
                val expenses = repository.getExpenses(carId)
                loadReminderData(carId)
                HistoryUiState.Content(car, records, services, expenses)
            } catch (e: Exception) {
                HistoryUiState.Error
            }
        }
    }

    private suspend fun loadReminderData(carId: String) {
        _reminderStatuses.value = try {
            repository.getServiceReminderStatuses(carId)
        } catch (e: Exception) {
            emptyList()
        }
        try {
            presets = repository.getServiceReminderPresets()
            if (presets.isNotEmpty()) {
                _partSuggestions.value = presets.map { it.title }
            }
        } catch (e: Exception) {
            presets = emptyList()
        }
    }

    private fun presetCodeFor(title: String): String? {
        val normalized = title.lowercase()
        return when {
            "салонн" in normalized -> "cabin_filter"
            "маслян" in normalized -> "oil_filter"
            "масл" in normalized -> "engine_oil"
            "воздушн" in normalized -> "air_filter"
            "жидкост" in normalized && "тормозн" in normalized -> "brake_fluid"
            "охлажда" in normalized -> "coolant"
            "свеч" in normalized -> "spark_plugs"
            "аккумулятор" in normalized -> "battery"
            "шин" in normalized -> "tires"
            "диск" in normalized -> "brake_discs"
            "колодк" in normalized -> "brake_pads"
            else -> null
        }
    }

    private suspend fun ensureReminder(carId: String, record: ServiceRecord) {
        val code = presetCodeFor(record.title)
        val preset = presets.firstOrNull { it.code == code }
        val existing = _reminderStatuses.value.firstOrNull {
            (code != null && it.preset_code == code) ||
                it.title.equals(record.title.trim(), ignoreCase = true)
        }
        when {
            existing != null && existing.service_record_id != record.id ->
                repository.rebindServiceReminder(existing.id, carId, record.id)
            existing != null -> Unit
            preset != null ->
                repository.createServiceReminder(carId, record.id, preset.code, record.title.trim(), "replace", null, null)
            else -> repository.createServiceReminder(
                carId = carId,
                serviceRecordId = record.id,
                presetCode = null,
                title = record.title.trim(),
                action = "replace",
                intervalKm = 15_000L,
                intervalMonths = null
            )
        }
    }

    fun updateMileageRecord(record: MileageRecord, mileage: Int, recordedOn: String) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.updateMileageRecord(record.id, mileage, recordedOn)
                load(record.carId)
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось изменить запись")
            }
        }
    }

    fun addService(carId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?, trackPart: Boolean) {
        _addError.value = null
        viewModelScope.launch {
            try {
                val record = repository.addServiceRecord(carId, title, performedOn, mileage, costMinor)
                if (trackPart) {
                    try {
                        ensureReminder(carId, record)
                    } catch (e: Exception) {
                        _addError.value = "Работа сохранена, но напоминание не создалось: " +
                            ErrorMessages.friendly(e, "попробуйте ещё раз")
                    }
                }
                if (costMinor != null) {
                    try {
                        repository.addExpenseFromService(carId, title, costMinor, performedOn, mileage)
                    } catch (e: Exception) {
                        _addError.value = "Работа сохранена, но расход не создался: " +
                            ErrorMessages.friendly(e, "попробуйте ещё раз")
                    }
                }
                load(carId)
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось добавить работу")
            }
        }
    }

    fun updateService(record: ServiceRecord, carId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?, trackPart: Boolean) {
        _addError.value = null
        viewModelScope.launch {
            try {
                val updated = record.copy(title = title, performedOn = performedOn, mileage = mileage)
                repository.updateServiceRecord(record.id, title, performedOn, mileage, costMinor)
                if (trackPart) {
                    try {
                        ensureReminder(carId, updated)
                    } catch (e: Exception) {
                        _addError.value = "Работа сохранена, но напоминание не обновилось: " +
                            ErrorMessages.friendly(e, "попробуйте ещё раз")
                    }
                }
                val linked = repository.getExpenses(carId).firstOrNull {
                    it.description == record.title && it.spentOn == record.performedOn && it.mileage == record.mileage
                }
                when {
                    costMinor == null -> linked?.let { repository.deleteExpense(it.id) }
                    linked != null -> repository.updateExpense(linked.id, title, costMinor, performedOn, mileage)
                    else -> repository.addExpenseFromService(carId, title, costMinor, performedOn, mileage)
                }
                load(carId)
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось изменить работу")
            }
        }
    }

    fun deleteService(record: ServiceRecord, carId: String) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.deleteServiceRecord(record.id)
                val linked = repository.getExpenses(carId).firstOrNull {
                    it.description == record.title && it.spentOn == record.performedOn && it.mileage == record.mileage
                }
                linked?.let { repository.deleteExpense(it.id) }
                load(carId)
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось удалить работу")
            }
        }
    }

    fun deleteExpense(expenseId: String, carId: String) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.deleteExpense(expenseId)
                load(carId)
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось удалить расход")
            }
        }
    }

    fun updateReminder(
        item: ServiceReminderStatus,
        carId: String,
        title: String,
        intervalKm: Long?,
        intervalMonths: Long?,
        notificationsEnabled: Boolean
    ) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.updateServiceReminder(item.id, carId, title, intervalKm, intervalMonths, notificationsEnabled)
                load(carId)
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось сохранить напоминание")
            }
        }
    }

    fun deleteReminder(item: ServiceReminderStatus, carId: String) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.deleteServiceReminder(item.id, carId)
                load(carId)
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось удалить напоминание")
            }
        }
    }

    fun addMileage(carId: String, mileage: Int, recordedOn: String) {
        _addError.value = null
        _mileageSaved.value = false
        viewModelScope.launch {
            try {
                repository.addMileageRecord(carId, mileage, recordedOn)
                load(carId)
                _mileageSaved.value = true
            } catch (e: Exception) {
                _addError.value = ErrorMessages.friendly(e, "Не удалось добавить пробег")
            }
        }
    }
}

private val defaultPartCatalog = listOf(
    "Моторное масло",
    "Масляный фильтр",
    "Воздушный фильтр ДВС",
    "Салонный фильтр",
    "Передние тормозные колодки",
    "Задние тормозные колодки",
    "Тормозные диски",
    "Свечи зажигания"
)
