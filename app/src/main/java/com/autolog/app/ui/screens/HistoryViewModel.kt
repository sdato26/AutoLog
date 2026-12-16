package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.MileageRecord
import com.autolog.app.domain.ServiceRecord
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

data class PartItem(
    val name: String,
    val lastChangedOn: String,
    val lastChangedMileage: Int,
    val intervalKm: Int
)

class HistoryViewModel(
    private val repository: CarRepository = SupabaseCarRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow<HistoryUiState>(HistoryUiState.NoCar)
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    private val _addError = MutableStateFlow<String?>(null)
    val addError: StateFlow<String?> = _addError.asStateFlow()

    private val _mileageSaved = MutableStateFlow(false)
    val mileageSaved: StateFlow<Boolean> = _mileageSaved.asStateFlow()

    private val _parts = MutableStateFlow(emptyList<PartItem>())
    val parts: StateFlow<List<PartItem>> = _parts.asStateFlow()

    private fun matchedPartName(title: String): String? {
        val normalized = title.lowercase()
        return when {
            "салонн" in normalized -> "Салонный фильтр"
            "маслян" in normalized -> "Масляный фильтр"
            "масл" in normalized -> "Моторное масло"
            "фильтр" in normalized -> "Воздушный фильтр ДВС"
            "диск" in normalized -> "Тормозные диски"
            "задн" in normalized && "колодк" in normalized -> "Задние тормозные колодки"
            "колодк" in normalized -> "Передние тормозные колодки"
            "свеч" in normalized -> "Свечи зажигания"
            else -> null
        }
    }

    private val defaultIntervals = mapOf(
        "Моторное масло" to 10_000,
        "Масляный фильтр" to 10_000,
        "Воздушный фильтр ДВС" to 20_000,
        "Салонный фильтр" to 15_000,
        "Передние тормозные колодки" to 30_000,
        "Задние тормозные колодки" to 40_000,
        "Тормозные диски" to 60_000,
        "Свечи зажигания" to 30_000
    )

    private fun addOrUpdateTrackedPart(name: String, performedOn: String, mileage: Int) {
        val current = _parts.value
        val existing = current.firstOrNull { it.name == name }
        _parts.value = if (existing != null) {
            current.map {
                if (it.name == name) it.copy(lastChangedOn = performedOn, lastChangedMileage = mileage) else it
            }
        } else {
            current + PartItem(name, performedOn, mileage, defaultIntervals[name] ?: 15_000)
        }
    }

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
                HistoryUiState.Content(car, records, services, expenses)
            } catch (e: Exception) {
                HistoryUiState.Error
            }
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
                repository.addServiceRecord(carId, title, performedOn, mileage, costMinor)
                if (trackPart) {
                    addOrUpdateTrackedPart(matchedPartName(title) ?: title.trim(), performedOn, mileage)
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
                repository.updateServiceRecord(record.id, title, performedOn, mileage, costMinor)
                if (trackPart) {
                    addOrUpdateTrackedPart(matchedPartName(title) ?: title.trim(), performedOn, mileage)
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
