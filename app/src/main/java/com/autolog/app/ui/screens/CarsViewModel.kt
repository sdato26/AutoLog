package com.autolog.app.ui.screens

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface CarsUiState {
    data object Loading : CarsUiState
    data object Empty : CarsUiState
    data class Content(val cars: List<Car>) : CarsUiState
    data class Error(val message: String? = null) : CarsUiState
}

data class CarPhotoData(val updatedAt: String, val bitmap: ImageBitmap)

class CarsViewModel(
    application: Application,
    private val repository: CarRepository = SupabaseCarRepository()
) : AndroidViewModel(application) {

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
                val cacheDir = File(getApplication<Application>().filesDir, "car_photos").apply { mkdirs() }
                val loaded = coroutineScope {
                    withPhotos.map { info ->
                        async {
                            val cached = current[info.carId]
                            if (cached != null && cached.updatedAt == info.updatedAt) {
                                return@async info.carId to cached
                            }
                            val stamp = info.updatedAt.filter { it.isLetterOrDigit() }
                            val cacheFile = File(cacheDir, "${info.carId}_$stamp.jpg")
                            val bitmap = withContext(Dispatchers.IO) {
                                if (cacheFile.exists()) {
                                    decodeScaled(cacheFile)
                                } else {
                                    val bytes = repository.downloadCarPhoto(info.carId) ?: return@withContext null
                                    cacheDir.listFiles { file -> file.name.startsWith("${info.carId}_") }?.forEach { it.delete() }
                                    cacheFile.writeBytes(bytes)
                                    decodeScaled(cacheFile)
                                }
                            } ?: return@async null
                            info.carId to CarPhotoData(info.updatedAt, bitmap)
                        }
                    }.awaitAll()
                }
                _photos.value = loaded.filterNotNull().toMap()
            } catch (_: Exception) {
            }
        }
    }

    private fun decodeScaled(file: File): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1280 || bounds.outHeight / (sample * 2) >= 1280) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
    }
}
