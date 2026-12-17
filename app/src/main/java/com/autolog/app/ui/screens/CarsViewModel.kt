package com.autolog.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CarsUiState {
    data object Loading : CarsUiState
    data object Empty : CarsUiState
    data class Content(val cars: List<Car>) : CarsUiState
    data class Error(val message: String? = null) : CarsUiState
}

data class CarPhotoData(val updatedAt: String, val bitmap: ImageBitmap)

class CarsViewModel(
    private val repository: CarRepository = SupabaseCarRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow<CarsUiState>(CarsUiState.Loading)
    val uiState: StateFlow<CarsUiState> = _uiState.asStateFlow()

    private val _photos = MutableStateFlow<Map<String, CarPhotoData>>(emptyMap())
    val photos: StateFlow<Map<String, CarPhotoData>> = _photos.asStateFlow()

    private val _deleteError = MutableStateFlow<String?>(null)
    val deleteError: StateFlow<String?> = _deleteError.asStateFlow()

    init {
        refresh()
    }

    fun deleteCar(carId: String) {
        _deleteError.value = null
        viewModelScope.launch {
            try {
                repository.deleteCar(carId)
                refresh()
            } catch (e: Exception) {
                _deleteError.value = ErrorMessages.friendly(e, "Не удалось удалить автомобиль")
            }
        }
    }

    fun refresh() {
        _uiState.value = CarsUiState.Loading
        viewModelScope.launch {
            _uiState.value = try {
                val cars = repository.getCars()
                if (cars.isEmpty()) {
                    _photos.value = emptyMap()
                    CarsUiState.Empty
                } else {
                    loadPhotos()
                    CarsUiState.Content(cars)
                }
            } catch (e: Exception) {
                CarsUiState.Error()
            }
        }
    }

    private fun loadPhotos() {
        viewModelScope.launch {
            try {
                val withPhotos = repository.listCarsWithPhotos()
                val current = _photos.value
                val result = mutableMapOf<String, CarPhotoData>()
                for (info in withPhotos) {
                    val cached = current[info.carId]
                    if (cached != null && cached.updatedAt == info.updatedAt) {
                        result[info.carId] = cached
                        continue
                    }
                    val bytes = repository.downloadCarPhoto(info.carId) ?: continue
                    val bitmap = withContext(Dispatchers.IO) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    } ?: continue
                    result[info.carId] = CarPhotoData(info.updatedAt, bitmap)
                }
                _photos.value = result
            } catch (_: Exception) {
            }
        }
    }
}
