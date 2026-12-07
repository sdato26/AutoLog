package com.autolog.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autolog.app.domain.Car
import androidx.compose.runtime.setValue
import java.util.Locale
import androidx.compose.runtime.LaunchedEffect

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarsScreen(
    onAddCarClick: () -> Unit,
    onCarClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: CarsViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val deleteError by viewModel.deleteError.collectAsState()
    val carToDelete = remember { mutableStateOf<Car?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    carToDelete.value?.let { car ->
        AlertDialog(
            onDismissRequest = { carToDelete.value = null },
            title = { Text(text = "Удалить автомобиль") },
            text = { Text(text = "Удалить ${car.brand} ${car.model}? Данные машины не восстановимы.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCar(car.id)
                    carToDelete.value = null
                }) {
                    Text(text = "Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { carToDelete.value = null }) {
                    Text(text = "Отмена")
                }
            }
        )
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "Мои авто") },
                windowInsets = WindowInsets(0))
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddCarClick) {
                Icon(Icons.Filled.Add, contentDescription = "Добавить автомобиль")
            }
        }
    ) { padding ->
        when (val state = uiState) {
            is CarsUiState.Loading -> {
                Box(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            is CarsUiState.Empty -> {
                Column(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Пока нет автомобилей",
                        fontSize = 20.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = "Добавьте первую машину по VIN")
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onAddCarClick) {
                        Text(text = "Добавить автомобиль")
                    }
                }
            }
            is CarsUiState.Error -> {
                Column(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "Не удалось загрузить автомобили",
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = { viewModel.refresh() }) {
                        Text(text = "Повторить")
                    }
                }
            }
            is CarsUiState.Content -> {
                Column {
                    deleteError?.let { message ->
                        Text(
                            text = message,
                            color = androidx.compose.ui.graphics.Color.Red,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                LazyColumn(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.cars) { car ->
                        CarCard(
                            car = car,
                            onClick = { onCarClick(car.id) },
                            onDeleteClick = { carToDelete.value = car }
                        )
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun CarCard(
    car: Car,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${car.brand} ${car.model}",
                    fontSize = 20.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDeleteClick) {
                    Icon(imageVector = Icons.Filled.Delete, contentDescription = "Удалить")
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${car.year} год",
                fontSize = 14.sp
            )
            car.licensePlate?.let { plate ->
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = plate, fontSize = 14.sp)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = String.format(Locale.US, "Пробег: %,d км", car.currentMileage),
                fontSize = 14.sp
            )
        }
    }
}
