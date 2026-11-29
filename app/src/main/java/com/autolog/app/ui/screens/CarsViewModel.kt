package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.FakeCarRepository
import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface CarsUiState {
    data object Loading : CarsUiState
    data object Empty : CarsUiState
    data class Content(val cars: List<Car>) : CarsUiState
    data class Error(val message: String? = null) : CarsUiState
}

class CarsViewModel(
    private val repository: CarRepository = FakeCarRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<CarsUiState>(CarsUiState.Loading)
    val uiState: StateFlow<CarsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _uiState.value = CarsUiState.Loading
        viewModelScope.launch {
            _uiState.value = try {
                val cars = repository.getCars()
                if (cars.isEmpty()) CarsUiState.Empty else CarsUiState.Content(cars)
            } catch (e: Exception) {
                CarsUiState.Error()
            }
        }
    }
}
