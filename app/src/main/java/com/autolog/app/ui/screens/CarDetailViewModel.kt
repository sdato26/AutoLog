package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.domain.Car
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.Document
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface CarDetailUiState {
    data object Loading : CarDetailUiState
    data object Error : CarDetailUiState
    data class Content(
        val car: Car,
        val documents: List<Document>
    ) : CarDetailUiState
}

class CarDetailViewModel(
    private val repository: CarRepository = SupabaseCarRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow<CarDetailUiState>(CarDetailUiState.Loading)
    val uiState: StateFlow<CarDetailUiState> = _uiState.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _photoBytes = MutableStateFlow<ByteArray?>(null)
    val photoBytes: StateFlow<ByteArray?> = _photoBytes.asStateFlow()

    private val _photoBusy = MutableStateFlow(false)
    val photoBusy: StateFlow<Boolean> = _photoBusy.asStateFlow()

    private var carId: String? = null

    fun load(carId: String?) {
        this.carId = carId
        if (carId == null) {
            _uiState.value = CarDetailUiState.Error
            return
        }
        _uiState.value = CarDetailUiState.Loading
        viewModelScope.launch {
            _uiState.value = try {
                val car = repository.getCar(carId)
                val documents = repository.getDocuments(carId)
                loadPhoto(carId)
                CarDetailUiState.Content(car, documents)
            } catch (e: Exception) {
                CarDetailUiState.Error
            }
        }
    }

    private fun loadPhoto(id: String) {
        viewModelScope.launch {
            _photoBytes.value = try {
                repository.downloadCarPhoto(id)
            } catch (_: Exception) {
                null
            }
        }
    }

    fun uploadCarPhoto(bytes: ByteArray) {
        val id = carId ?: return
        _error.value = null
        _photoBusy.value = true
        viewModelScope.launch {
            try {
                repository.uploadCarPhoto(id, bytes)
                loadPhoto(id)
            } catch (e: Exception) {
                _error.value = ErrorMessages.friendly(e, "Не удалось загрузить фото")
            } finally {
                _photoBusy.value = false
            }
        }
    }

    fun deleteCarPhoto() {
        val id = carId ?: return
        _error.value = null
        _photoBusy.value = true
        viewModelScope.launch {
            try {
                repository.deleteCarPhoto(id)
                _photoBytes.value = null
            } catch (e: Exception) {
                _error.value = ErrorMessages.friendly(e, "Не удалось удалить фото")
            } finally {
                _photoBusy.value = false
            }
        }
    }

    fun updateLicensePlate(plate: String?) {
        val id = carId ?: return
        _error.value = null
        viewModelScope.launch {
            try {
                repository.updateLicensePlate(id, plate)
                load(id)
            } catch (e: Exception) {
                _error.value = ErrorMessages.friendly(e, "Не удалось сохранить госномер")
            }
        }
    }

    fun deleteCar(carId: String) {
        _error.value = null
        viewModelScope.launch {
            try {
                repository.deleteCar(carId)
            } catch (e: Exception) {
                _error.value = ErrorMessages.friendly(e, "Не удалось удалить автомобиль")
            }
        }
    }

    fun deleteDocument(documentId: String) {
        _error.value = null
        viewModelScope.launch {
            try {
                repository.deleteDocument(documentId)
                carId?.let { load(it) }
            } catch (e: Exception) {
                _error.value = ErrorMessages.friendly(e, "Не удалось удалить документ")
            }
        }
    }

    fun openDocument(document: Document, onReady: (ByteArray) -> Unit) {
        _error.value = null
        viewModelScope.launch {
            try {
                val bytes = repository.downloadDocument(document.id)
                onReady(bytes)
            } catch (e: Exception) {
                _error.value = ErrorMessages.friendly(e, "Не удалось открыть документ")
            }
        }
    }

    fun uploadDocument(carId: String, name: String, originalFilename: String, bytes: ByteArray) {
        _error.value = null
        viewModelScope.launch {
            try {
                val documentId = java.util.UUID.randomUUID().toString()
                val (bucket, path) = repository.beginDocumentUpload(
                    carId = carId,
                    documentId = documentId,
                    name = name,
                    originalFilename = originalFilename,
                    sizeBytes = bytes.size.toLong()
                )
                repository.uploadDocument(bucket, path, bytes)
                repository.completeDocumentUpload(documentId)
                load(carId)
            } catch (e: Exception) {
                _error.value = ErrorMessages.friendly(e, "Не удалось загрузить документ")
            }
        }
    }
}
