package com.autolog.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autolog.app.ui.components.AppCard
import com.autolog.app.ui.components.BrandPanel
import com.autolog.app.ui.components.IconTile
import com.autolog.app.ui.components.PrimaryButton
import com.autolog.app.ui.components.ScreenHeader

@Composable
fun AddCarScreen(
    onSaved: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: AddCarViewModel = viewModel()
    val state by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            ScreenHeader("Новый автомобиль") {
                TextButton(onClick = onCancel) { Text("Отмена") }
            }
        }
    ) { padding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (state) {
                is AddCarUiState.InputVin -> InputVinStep(viewModel = viewModel)
                is AddCarUiState.Decoding -> DecodingStep()
                is AddCarUiState.Preview -> PreviewStep(
                    state = state as AddCarUiState.Preview,
                    viewModel = viewModel
                )
                is AddCarUiState.ManualInput -> ManualInputStep(
                    state = state as AddCarUiState.ManualInput,
                    viewModel = viewModel
                )
                is AddCarUiState.Saving -> SavingStep()
                is AddCarUiState.Done -> {
                    LaunchedEffect(Unit) {
                        onSaved()
                    }
                }
            }
        }
    }
}

@Composable
private fun InputVinStep(viewModel: AddCarViewModel) {
    val form by viewModel.form.collectAsState()
    val vinError by viewModel.vinError.collectAsState()

    AppCard {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconTile(Icons.Outlined.DirectionsCar)
                Column(modifier = Modifier.weight(1f)) {
                    Text("Введите VIN", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "17 символов без букв I, O и Q",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            CarField(
                label = "VIN",
                value = form.vin,
                onValueChange = viewModel::onVinChanged,
                error = vinError,
                keyboard = vinKeyboard,
                hint = "${form.vin.length} из 17"
            )
        }
    }
    PrimaryButton("Продолжить", onClick = viewModel::decodeVin, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = { viewModel.startManualFlow() }) {
        Text(text = "Добавить вручную")
    }
}

@Composable
private fun DecodingStep() {
    LoadingStep("Расшифровываем VIN…")
}

@Composable
private fun PreviewStep(
    state: AddCarUiState.Preview,
    viewModel: AddCarViewModel
) {
    val preview = state.preview
    val form by viewModel.form.collectAsState()
    val mileageError by viewModel.mileageError.collectAsState()
    Text(text = "Проверьте данные", style = MaterialTheme.typography.titleMedium)
    BrandPanel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${preview.brand} ${preview.model}", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Text("${preview.year} год", style = MaterialTheme.typography.bodyMedium, color = Color.White)
            Text("VIN  ${preview.vin}", style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
    AppCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Пробег и госномер", style = MaterialTheme.typography.titleMedium)
            CarField("Госномер (необязательно)", form.licensePlate, viewModel::onLicensePlateChanged)
            CarField(
                label = "Текущий пробег, км",
                value = form.initialMileage,
                onValueChange = viewModel::onInitialMileageChanged,
                error = mileageError,
                keyboard = numberKeyboard
            )
        }
    }
    PrimaryButton("Сохранить автомобиль", onClick = viewModel::saveCar, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = viewModel::backToVinInput) {
        Text("Изменить VIN")
    }
}

@Composable
private fun SavingStep() {
    LoadingStep("Сохраняем автомобиль…")
}

@Composable
private fun LoadingStep(label: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ManualInputStep(
    state: AddCarUiState.ManualInput,
    viewModel: AddCarViewModel
) {
    val form by viewModel.form.collectAsState()
    val brandError by viewModel.brandError.collectAsState()
    val modelError by viewModel.modelError.collectAsState()
    val yearError by viewModel.yearError.collectAsState()
    val mileageError by viewModel.mileageError.collectAsState()
    val vinError by viewModel.vinError.collectAsState()
    val manualError by viewModel.manualError.collectAsState()
    Text("Добавление вручную", style = MaterialTheme.typography.titleMedium)
    Text(
        text = "VIN и госномер можно пропустить.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    manualError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    AppCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CarField("Марка", form.brand, viewModel::onBrandChanged, brandError)
            CarField("Модель", form.model, viewModel::onModelChanged, modelError)
            CarField("Год выпуска", form.year, viewModel::onYearChanged, yearError, numberKeyboard)
            CarField(
                label = "Текущий пробег, км",
                value = form.initialMileage,
                onValueChange = viewModel::onInitialMileageChanged,
                error = mileageError,
                keyboard = numberKeyboard
            )
            CarField(
                label = "VIN (необязательно)",
                value = form.vin,
                onValueChange = viewModel::onVinChanged,
                error = vinError,
                keyboard = vinKeyboard,
                hint = if (state.prefilledVin != null) "Сервис не распознал VIN. Проверьте номер." else null
            )
            CarField("Госномер (необязательно)", form.licensePlate, viewModel::onLicensePlateChanged)
        }
    }
    PrimaryButton("Сохранить автомобиль", onClick = viewModel::saveCarManually, modifier = Modifier.fillMaxWidth())
    TextButton(onClick = viewModel::backToVinInput) {
        Text("Вернуться к VIN")
    }
}

private val vinKeyboard = KeyboardOptions(
    capitalization = KeyboardCapitalization.Characters,
    keyboardType = KeyboardType.Ascii
)
private val numberKeyboard = KeyboardOptions(keyboardType = KeyboardType.Number)

@Composable
private fun CarField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    hint: String? = null
) {
    val support = error ?: hint
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = if (support != null) { { Text(support) } } else null,
        singleLine = true,
        keyboardOptions = keyboard,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth()
    )
}
