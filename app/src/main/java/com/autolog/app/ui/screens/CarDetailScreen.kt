package com.autolog.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autolog.app.domain.Car
import com.autolog.app.domain.Document
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarDetailScreen(
    carId: String?,
    onCarDeleted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val viewModel: CarDetailViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val error by viewModel.error.collectAsState()
    val carPhoto by viewModel.photoBytes.collectAsState()
    val photoBusy by viewModel.photoBusy.collectAsState()
    val showEditDialog = remember { mutableStateOf(false) }
    val showUploadDialog = remember { mutableStateOf(false) }
    val documentToDelete = remember { mutableStateOf<Document?>(null) }
    val showDeleteCarDialog = remember { mutableStateOf(false) }
    val context = LocalContext.current

    val pdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && uiState is CarDetailUiState.Content) {
            val content = uiState as CarDetailUiState.Content
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
            if (bytes != null) {
                val fileName = runCatching {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        cursor.moveToFirst()
                        cursor.getString(nameIndex)
                    }
                }.getOrNull() ?: "осаго.pdf"
                viewModel.uploadDocument(content.car.id, "ОСАГО", fileName, bytes)
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val bytes = com.autolog.app.data.ImageUtils.prepareJpegForUpload(context, uri)
            if (bytes != null) {
                viewModel.uploadCarPhoto(bytes)
            } else {
                android.widget.Toast.makeText(
                    context,
                    "Не удалось прочитать фото",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    LaunchedEffect(carId) {
        viewModel.load(carId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = "Автомобиль", color = MaterialTheme.colorScheme.primary) },
                windowInsets = WindowInsets(0)
            )
        }
    ) { padding ->
        when (val state = uiState) {
            is CarDetailUiState.Loading -> {
                Box(
                    modifier = modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            is CarDetailUiState.Error -> {
                Column(
                    modifier = modifier.fillMaxSize().padding(padding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(text = "Не удалось загрузить машину")
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = { viewModel.load(carId) }) {
                        Text(text = "Повторить")
                    }
                }
            }
            is CarDetailUiState.Content -> {
                Column(modifier = modifier.fillMaxSize().padding(padding)) {
                    error?.let { message ->
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                                Box(modifier = Modifier.fillMaxWidth().height(190.dp)) {
                                    val photo = carPhoto
                                    if (photo != null) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(photo)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = "Фото автомобиля",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DirectionsCar,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(56.dp)
                                            )
                                        }
                                    }
                                    if (photoBusy) {
                                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                                    }
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (photo != null && !photoBusy) {
                                            IconButton(
                                                onClick = { viewModel.deleteCarPhoto() },
                                                modifier = Modifier
                                                    .background(
                                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                                                        shape = CircleShape
                                                    )
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = "Удалить фото",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = { photoPicker.launch("image/*") },
                                            enabled = !photoBusy
                                        ) {
                                            Text(text = if (photo == null) "Добавить фото" else "Заменить фото")
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                                Box(modifier = Modifier.padding(8.dp).fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(top = 8.dp, start = 8.dp, end = 48.dp, bottom = 8.dp)) {
                                        Text(text = "${state.car.brand} ${state.car.model}", fontSize = 22.sp)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(text = "${state.car.year} год", fontSize = 14.sp)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(text = "VIN: ${state.car.vin}", fontSize = 13.sp)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = state.car.licensePlate?.let { "Госномер: $it" } ?: "Госномер не указан",
                                            fontSize = 14.sp
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = String.format(Locale.US, "Пробег: %,d км", state.car.currentMileage),
                                            fontSize = 14.sp
                                        )
                                    }
                                    IconButton(
                                        onClick = { showEditDialog.value = true },
                                        modifier = Modifier.align(Alignment.TopEnd)
                                    ) {
                                        Icon(imageVector = Icons.Filled.Edit, contentDescription = "Редактировать")
                                    }
                                }
                            }
                        }
                        item {
                            Text(text = "Документы", fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
                        }
                        items(state.documents) { document ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    viewModel.openDocument(document) { bytes ->
                                        try {
                                            val dir = java.io.File(context.cacheDir, "pdf")
                                            dir.mkdirs()
                                            val safeName = document.name.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".pdf"
                                            val file = java.io.File(dir, safeName)
                                            file.writeBytes(bytes)
                                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                                context,
                                                context.packageName + ".fileprovider",
                                                file
                                            )
                                            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                                                .setDataAndType(uri, "application/pdf")
                                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            android.widget.Toast.makeText(
                                                context,
                                                "Нет приложения для PDF",
                                                android.widget.Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(text = document.name, fontSize = 16.sp)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(text = document.originalFilename, fontSize = 13.sp)
                                    }
                                    Text(
                                        text = formatSize(document.sizeBytes),
                                        fontSize = 13.sp
                                    )
                                    IconButton(onClick = { documentToDelete.value = document }) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Удалить"
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            Button(
                                onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(text = "Загрузить ОСАГО (PDF)")
                            }
                        }
                    }
                }
                if (showEditDialog.value) {
                    EditCarDialog(
                        car = state.car,
                        onDismiss = { showEditDialog.value = false },
                        onSave = { plate ->
                            viewModel.updateLicensePlate(plate.ifBlank { null })
                            showEditDialog.value = false
                        },
                        onDeleteClick = {
                            showEditDialog.value = false
                            showDeleteCarDialog.value = true
                        }
                    )
                }
                if (showDeleteCarDialog.value) {
                    AlertDialog(
                        onDismissRequest = { showDeleteCarDialog.value = false },
                        title = { Text(text = "Удалить автомобиль") },
                        text = { Text(text = "Удалить ${state.car.brand} ${state.car.model}? Данные машины не восстановимы.") },
                        confirmButton = {
                            TextButton(onClick = {
                                viewModel.deleteCar(state.car.id)
                                showDeleteCarDialog.value = false
                                onCarDeleted()
                            }) {
                                Text(text = "Удалить", color = MaterialTheme.colorScheme.error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showDeleteCarDialog.value = false }) {
                                Text(text = "Отмена")
                            }
                        }
                    )
                }
                documentToDelete.value?.let { document ->
                    AlertDialog(
                        onDismissRequest = { documentToDelete.value = null },
                        title = { Text(text = "Удалить документ") },
                        text = { Text(text = "Удалить ${document.name}?") },
                        confirmButton = {
                            TextButton(onClick = {
                                viewModel.deleteDocument(document.id)
                                documentToDelete.value = null
                            }) {
                                Text(text = "Удалить", color = MaterialTheme.colorScheme.error)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { documentToDelete.value = null }) {
                                Text(text = "Отмена")
                            }
                        }
                    )
                }
            }
        }
    }
    if (showUploadDialog.value) {
        showUploadDialog.value = false
    }
}

@Composable
private fun EditCarDialog(
    car: Car,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onDeleteClick: () -> Unit
) {
    var plate by remember { mutableStateOf(car.licensePlate ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Редактировать машину") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = "Изменить можно только госномер", fontSize = 13.sp)
                OutlinedTextField(
                    value = plate,
                    onValueChange = { plate = it },
                    label = { Text(text = "Госномер") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = onDeleteClick) {
                    Text(
                        text = "Удалить автомобиль",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(plate) }) {
                Text(text = "Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Отмена")
            }
        }
    )
}

private fun formatSize(bytes: Long): String {
    return if (bytes >= 1_048_576) {
        String.format(Locale.US, "%.1f МБ", bytes / 1_048_576.0)
    } else {
        String.format(Locale.US, "%d КБ", bytes / 1024)
    }
}
