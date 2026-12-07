package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.data.VinAlreadyExistsException
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.VinFormatError
import com.autolog.app.domain.VinPreview
import com.autolog.app.domain.VinValidator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AddCarForm(
    val vin: String = "",
    val licensePlate: String = "",
    val initialMileage: String = ""
)

sealed interface AddCarUiState {
    data object InputVin : AddCarUiState
    data object Decoding : AddCarUiState
    data class Preview(val preview: VinPreview) : AddCarUiState
    data object Saving : AddCarUiState
    data object Done : AddCarUiState
}

class AddCarViewModel(
    private val repository: CarRepository = SupabaseCarRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow<AddCarUiState>(AddCarUiState.InputVin)
    val uiState: StateFlow<AddCarUiState> = _uiState.asStateFlow()

    private val _form = MutableStateFlow(AddCarForm())
    val form: StateFlow<AddCarForm> = _form.asStateFlow()

    private val _vinError = MutableStateFlow<String?>(null)
    val vinError: StateFlow<String?> = _vinError.asStateFlow()

    private val _mileageError = MutableStateFlow<String?>(null)
    val mileageError: StateFlow<String?> = _mileageError.asStateFlow()

    private var decodedPreview: VinPreview? = null

    fun onVinChanged(value: String) {
        _form.value = _form.value.copy(vin = VinValidator.normalize(value))
        _vinError.value = null
    }

    fun onLicensePlateChanged(value: String) {
        _form.value = _form.value.copy(licensePlate = value.trim())
    }

    fun onInitialMileageChanged(value: String) {
        _form.value = _form.value.copy(initialMileage = value.filter { it.isDigit() })
        _mileageError.value = null
    }

    fun decodeVin() {
        val vin = _form.value.vin
        val error = when (VinValidator.validate(vin)) {
            VinFormatError.EMPTY -> "Введите VIN"
            VinFormatError.WRONG_LENGTH -> "VIN должен содержать 17 символов"
            VinFormatError.INVALID_CHARACTERS -> "VIN содержит недопустимые символы"
            null -> null
        }
        if (error != null) {
            _vinError.value = error
            return
        }
        _uiState.value = AddCarUiState.Decoding
        viewModelScope.launch {
            try {
                decodedPreview = repository.decodeVin(vin)
                val alreadyExists = repository.getCars().any { it.vin.equals(vin, ignoreCase = true) }
                if (alreadyExists) {
                    _vinError.value = "Этот VIN уже зарегистрирован"
                    _uiState.value = AddCarUiState.InputVin
                    return@launch
                }
                _uiState.value = AddCarUiState.Preview(decodedPreview!!)
            } catch (e: Exception) {
                                val code = Regex("\"code\":\"([A-Z_]+)\"").find(e.message ?: "")?.groupValues?.get(1)
_vinError.value = "Не удалось расшифровать VIN: ${code}"
                _uiState.value = AddCarUiState.InputVin
            }
        }
    }

    fun backToVinInput() {
        decodedPreview = null
        _uiState.value = AddCarUiState.InputVin
    }

    fun saveCar() {
        val mileageText = _form.value.initialMileage
        val mileage = mileageText.toIntOrNull()
        when {
            mileageText.isEmpty() -> {
                _mileageError.value = "Введите пробег"
                return
            }
            mileage == null || mileage < 0 -> {
                _mileageError.value = "Пробег должен быть неотрицательным числом"
                return
            }
        }
        val preview = decodedPreview ?: run {
            _uiState.value = AddCarUiState.InputVin
            return
        }
        _uiState.value = AddCarUiState.Saving
        viewModelScope.launch {
            try {
                val plate = _form.value.licensePlate.ifBlank { null }
                repository.createCar(
                    vin = preview.vin,
                    licensePlate = plate,
                    initialMileage = mileage
                )
                _uiState.value = AddCarUiState.Done
            } catch (e: VinAlreadyExistsException) {
                _vinError.value = "Этот VIN уже зарегистрирован"
                _uiState.value = AddCarUiState.InputVin
            } catch (e: Exception) {
                val saved = runCatching { repository.getCars().any { it.vin == preview.vin } }
                    .getOrDefault(false)
                if (saved) {
                    _uiState.value = AddCarUiState.Done
                } else {
_mileageError.value = "Не удалось сохранить автомобиль: ${e.message}"
                _uiState.value = AddCarUiState.Preview(preview)
                }
            }
        }
    }
}
