package com.autolog.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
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
            TopAppBar(
                title = { Text(text = "Новый автомобиль", color = MaterialTheme.colorScheme.primary) },
                navigationIcon = {
                    TextButton(onClick = onCancel) {
                        Text(text = "Отмена")
                    }
                },
                windowInsets = WindowInsets(0))
        }
    ) { padding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (state) {
                is AddCarUiState.InputVin -> InputVinStep(viewModel = viewModel)
                is AddCarUiState.Decoding -> DecodingStep()
                is AddCarUiState.Preview -> PreviewStep(
                    state = state as AddCarUiState.Preview,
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

    Text(
        text = "Введите VIN",
        fontSize = 20.sp
    )
    Text(
        text = "17 символов, без букв I, O, Q",
        fontSize = 14.sp
    )
    OutlinedTextField(
        value = form.vin,
        onValueChange = viewModel::onVinChanged,
        label = { Text(text = "VIN") },
        isError = vinError != null,
        supportingText = {
            if (vinError != null) {
                Text(text = vinError!!)
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            keyboardType = KeyboardType.Ascii
        ),
        modifier = Modifier.fillMaxWidth()
    )
    Button(
        onClick = viewModel::decodeVin,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text = "Продолжить")
    }
}

@Composable
private fun DecodingStep() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(text = "Расшифровываем VIN...")
    }
}

@Composable
private fun PreviewStep(
    state: AddCarUiState.Preview,
    viewModel: AddCarViewModel
) {
    val preview = state.preview
    val form by viewModel.form.collectAsState()
    val mileageError by viewModel.mileageError.collectAsState()

        Text(text = "Проверьте данные", fontSize = 20.sp)
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = "${preview.brand} ${preview.model}", fontSize = 20.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "${preview.year} год", fontSize = 14.sp)
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "VIN: ${preview.vin}", fontSize = 12.sp)
        }
    }
    OutlinedTextField(
        value = form.licensePlate,
        onValueChange = viewModel::onLicensePlateChanged,
        label = { Text(text = "Госномер (необязательно)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedTextField(
        value = form.initialMileage,
        onValueChange = viewModel::onInitialMileageChanged,
        label = { Text(text = "Текущий пробег, км") },
        isError = mileageError != null,
        supportingText = {
            if (mileageError != null) {
                Text(text = mileageError!!)
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth()
    )
    Button(
        onClick = viewModel::saveCar,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text = "Сохранить автомобиль")
    }
    TextButton(onClick = viewModel::backToVinInput) {
        Text(text = "Изменить VIN")
    }
}

@Composable
private fun SavingStep() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.height(16.dp))
        Text(text = "Сохраняем автомобиль...")
    }
}
