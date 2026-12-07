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

class HistoryViewModel(
    private val repository: CarRepository = SupabaseCarRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow<HistoryUiState>(HistoryUiState.NoCar)
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    private val _addError = MutableStateFlow<String?>(null)
    val addError: StateFlow<String?> = _addError.asStateFlow()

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
                _addError.value = "Не удалось изменить запись: ${e.message}"
            }
        }
    }

    fun addService(carId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.addServiceRecord(carId, title, performedOn, mileage, costMinor)
                costMinor?.let {
                    repository.addExpenseFromService(carId, title, it, performedOn, mileage)
                }
                load(carId)
            } catch (e: Exception) {
                _addError.value = "Не удалось добавить работу: ${e.message}"
            }
        }
    }

    fun updateService(recordId: String, carId: String, title: String, performedOn: String, mileage: Int, costMinor: Long?) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.updateServiceRecord(recordId, title, performedOn, mileage, costMinor)
                load(carId)
            } catch (e: Exception) {
                _addError.value = "Не удалось изменить работу: ${e.message}"
            }
        }
    }

    fun deleteService(recordId: String, carId: String) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.deleteServiceRecord(recordId)
                load(carId)
            } catch (e: Exception) {
                _addError.value = "Не удалось удалить работу: ${e.message}"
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
                _addError.value = "Не удалось удалить расход: ${e.message}"
            }
        }
    }

    fun addMileage(carId: String, mileage: Int, recordedOn: String) {
        _addError.value = null
        viewModelScope.launch {
            try {
                repository.addMileageRecord(carId, mileage, recordedOn)
                load(carId)
            } catch (e: Exception) {
                _addError.value = "Не удалось добавить пробег: ${e.message}"
            }
        }
    }
}
