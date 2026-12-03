package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.data.VinLookupException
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

    private data class SaveRequest(
        val form: AddCarForm,
        val id: String = java.util.UUID.randomUUID().toString(),
        val date: String = java.time.LocalDate.now().toString()
    )
    private var pendingSave: SaveRequest? = null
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
                val alreadyExists = repository.getCars().any { it.vin.equals(vin, ignoreCase = true) }
                if (alreadyExists) {
                    _vinError.value = "Этот VIN уже зарегистрирован"
                    _uiState.value = AddCarUiState.InputVin
                    return@launch
                }
                val preview = repository.decodeVin(vin)
                decodedPreview = preview
                _uiState.value = AddCarUiState.Preview(preview)
            } catch (e: Exception) {
                _vinError.value = if (e is VinLookupException) e.message
                    else "Не удалось проверить VIN. Попробуйте ещё раз."
                _uiState.value = AddCarUiState.InputVin
            }
        }
    }

    fun backToVinInput() {
        decodedPreview = null
        _uiState.value = AddCarUiState.InputVin
    }

    fun saveCar() {
        if (_uiState.value !is AddCarUiState.Preview) return
        val form = _form.value
        val mileageText = form.initialMileage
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
        val request = pendingSave?.takeIf { it.form == form } ?: SaveRequest(form)
        pendingSave = request
        _uiState.value = AddCarUiState.Saving
        viewModelScope.launch {
            try {
                val plate = form.licensePlate.ifBlank { null }
                repository.createCar(
                    vin = preview.vin,
                    licensePlate = plate,
                    initialMileage = mileage,
                    requestId = request.id,
                    recordedOn = request.date
                )
                _uiState.value = AddCarUiState.Done
            } catch (e: VinAlreadyExistsException) {
                _vinError.value = "Этот VIN уже зарегистрирован"
                _uiState.value = AddCarUiState.InputVin
            } catch (e: Exception) {
                _mileageError.value = if (e is VinLookupException) e.message
                    else "Не удалось сохранить автомобиль. Попробуйте ещё раз."
                _uiState.value = AddCarUiState.Preview(preview)
            }
        }
    }
}
