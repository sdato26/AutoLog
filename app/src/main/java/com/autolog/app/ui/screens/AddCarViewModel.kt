package com.autolog.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.data.VinAlreadyExistsException
import com.autolog.app.domain.CarRepository
import com.autolog.app.domain.VinFormatError
import com.autolog.app.domain.VinPreview
import com.autolog.app.domain.VinValidator
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AddCarForm(
    val vin: String = "",
    val licensePlate: String = "",
    val initialMileage: String = "",
    val brand: String = "",
    val model: String = "",
    val year: String = ""
)

sealed interface AddCarUiState {
    data object InputVin : AddCarUiState
    data object Decoding : AddCarUiState
    data class Preview(val preview: VinPreview) : AddCarUiState
    data class ManualInput(val prefilledVin: String? = null) : AddCarUiState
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

    private val _brandError = MutableStateFlow<String?>(null)
    val brandError: StateFlow<String?> = _brandError.asStateFlow()

    private val _modelError = MutableStateFlow<String?>(null)
    val modelError: StateFlow<String?> = _modelError.asStateFlow()

    private val _yearError = MutableStateFlow<String?>(null)
    val yearError: StateFlow<String?> = _yearError.asStateFlow()

    private val _manualError = MutableStateFlow<String?>(null)
    val manualError: StateFlow<String?> = _manualError.asStateFlow()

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

    fun onBrandChanged(value: String) {
        _form.value = _form.value.copy(brand = value.take(120))
        _brandError.value = null
    }

    fun onModelChanged(value: String) {
        _form.value = _form.value.copy(model = value.take(120))
        _modelError.value = null
    }

    fun onYearChanged(value: String) {
        _form.value = _form.value.copy(year = value.filter { it.isDigit() }.take(4))
        _yearError.value = null
    }

    fun startManualFlow(prefilledVin: String? = null) {
        _form.value = AddCarForm(
            vin = prefilledVin?.let { VinValidator.normalize(it) }.orEmpty(),
            initialMileage = _form.value.initialMileage
        )
        decodedPreview = null
        _vinError.value = null
        _manualError.value = null
        _uiState.value = AddCarUiState.ManualInput(prefilledVin)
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
                val alreadyExists = repository.getCars()
                    .any { it.vin != null && it.vin.equals(vin, ignoreCase = true) }
                if (alreadyExists) {
                    _vinError.value = "Этот VIN уже зарегистрирован"
                    _uiState.value = AddCarUiState.InputVin
                    return@launch
                }
                _uiState.value = AddCarUiState.Preview(decodedPreview!!)
            } catch (e: Exception) {
                if (e.message?.contains("VIN_INCOMPLETE") == true) {
                    startManualFlow(vin)
                    _manualError.value = ErrorMessages.friendly(e, "Не удалось распознать VIN")
                    _uiState.value = AddCarUiState.ManualInput(vin)
                } else {
                    _vinError.value = ErrorMessages.friendly(e, "Не удалось распознать VIN. Проверьте номер и попробуйте ещё раз")
                    _uiState.value = AddCarUiState.InputVin
                }
            }
        }
    }

    fun backToVinInput() {
        decodedPreview = null
        _uiState.value = AddCarUiState.InputVin
    }

    private fun parseMileage(): Int? {
        val mileageText = _form.value.initialMileage
        val mileage = mileageText.toIntOrNull()
        when {
            mileageText.isEmpty() -> {
                _mileageError.value = "Введите пробег"
                return null
            }
            mileage == null || mileage < 0 -> {
                _mileageError.value = "Пробег должен быть неотрицательным числом"
                return null
            }
        }
        return mileage
    }

    fun saveCar() {
        val mileage = parseMileage() ?: return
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
_mileageError.value = ErrorMessages.friendly(e, "Не удалось сохранить автомобиль")
                _uiState.value = AddCarUiState.Preview(preview)
                }
            }
        }
    }

    fun saveCarManually() {
        val form = _form.value
        val brand = form.brand.trim()
        val model = form.model.trim()
        var hasError = false
        if (brand.isEmpty()) {
            _brandError.value = "Введите марку"
            hasError = true
        }
        if (model.isEmpty()) {
            _modelError.value = "Введите модель"
            hasError = true
        }
        val maxYear = minOf(LocalDate.now(ZoneOffset.UTC).year + 1, 2100)
        val year = form.year.toIntOrNull()
        when {
            form.year.isEmpty() -> {
                _yearError.value = "Введите год"
                hasError = true
            }
            year == null || year < 1980 || year > maxYear -> {
                _yearError.value = "Год должен быть от 1980 до $maxYear"
                hasError = true
            }
        }
        val mileage = parseMileage()
        if (mileage == null) {
            hasError = true
        }
        val vin = form.vin.trim().uppercase().ifEmpty { null }
        if (vin != null) {
            when (VinValidator.validate(vin)) {
                VinFormatError.WRONG_LENGTH -> {
                    _vinError.value = "VIN должен содержать 17 символов"
                    hasError = true
                }
                VinFormatError.INVALID_CHARACTERS -> {
                    _vinError.value = "VIN содержит недопустимые символы"
                    hasError = true
                }
                null, VinFormatError.EMPTY -> {}
            }
        }
        if (hasError) return
        _uiState.value = AddCarUiState.Saving
        viewModelScope.launch {
            try {
                repository.createCarManually(
                    brand = brand,
                    model = model,
                    year = year!!,
                    vin = vin,
                    licensePlate = form.licensePlate.ifBlank { null },
                    initialMileage = mileage!!,
                    recordedOn = LocalDate.now().toString()
                )
                _uiState.value = AddCarUiState.Done
            } catch (e: VinAlreadyExistsException) {
                _manualError.value = "Этот VIN уже зарегистрирован"
                _uiState.value = AddCarUiState.ManualInput(form.vin)
            } catch (e: Exception) {
                _manualError.value = ErrorMessages.friendly(e, "Не удалось сохранить автомобиль")
                _uiState.value = AddCarUiState.ManualInput(form.vin)
            }
        }
    }
}
