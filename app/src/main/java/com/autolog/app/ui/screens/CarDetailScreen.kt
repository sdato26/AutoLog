package com.autolog.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.autolog.app.domain.Car
import com.autolog.app.domain.Document
import com.autolog.app.ui.components.AppCard
import com.autolog.app.ui.components.CarPlaceholder
import com.autolog.app.ui.components.DangerButton
import com.autolog.app.ui.components.IconTile
import com.autolog.app.ui.components.PrimaryButton
import com.autolog.app.ui.components.ScreenHeader
import java.util.Locale

@Composable
fun CarDetailScreen(
    carId: String?,
    modifier: Modifier = Modifier,
    onCarDeleted: () -> Unit = {}
) {
    val viewModel: CarDetailViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val error by viewModel.error.collectAsState()
    val carPhoto by viewModel.photoBytes.collectAsState()
    val photoBusy by viewModel.photoBusy.collectAsState()
    val showEditDialog = remember { mutableStateOf(false) }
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
            runCatching {
                com.autolog.app.data.ImageUtils.prepareJpegForUpload(context, uri)
            }.onSuccess { bytes ->
                viewModel.uploadCarPhoto(bytes)
            }.onFailure { e ->
                val message = (e as? com.autolog.app.data.ImageUtils.ImageReadException)
                    ?.userMessage ?: "Не удалось прочитать фото. Попробуйте другое фото"
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(carId) {
        viewModel.load(carId)
    }

    Scaffold(topBar = { ScreenHeader("Автомобиль") }) { padding ->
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
                    PrimaryButton("Повторить", onClick = { viewModel.load(carId) })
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
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            AppCard {
                                Box(modifier = Modifier.fillMaxWidth().heightIn(min = 208.dp)) {
                                    val photo = carPhoto
                                    if (photo != null) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(photo).crossfade(true).build(),
                                            contentDescription = "Фото автомобиля",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize()
                                        )
                                    } else {
                                        CarPlaceholder(Modifier.matchParentSize(), contentPadding = PaddingValues(bottom = 48.dp))
                                    }
                                    if (photoBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier
                                                .align(Alignment.Center)
                                                .background(MaterialTheme.colorScheme.surface, CircleShape)
                                                .padding(10.dp)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (photo != null && !photoBusy) {
                                            IconButton(
                                                onClick = { viewModel.deleteCarPhoto() },
                                                modifier = Modifier.background(MaterialTheme.colorScheme.surface, CircleShape)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.Delete,
                                                    contentDescription = "Удалить фото",
                                                    tint = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = { photoPicker.launch("image/*") },
                                            enabled = !photoBusy,
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text(
                                                text = if (photo == null) "Добавить фото" else "Заменить фото",
                                                textAlign = TextAlign.Center
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            CarInfo(state.car, onEdit = { showEditDialog.value = true })
                        }
                        item {
                            Text(
                                text = "Документы",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.padding(top = 8.dp, start = 4.dp)
                            )
                        }
                        items(state.documents, key = { it.id }) { document ->
                            AppCard(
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
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconTile(Icons.Outlined.Description)
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(text = document.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = document.originalFilename,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = formatSize(document.sizeBytes),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { documentToDelete.value = document }) {
                                        Icon(
                                            imageVector = Icons.Outlined.Delete,
                                            contentDescription = "Удалить ${document.name}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            PrimaryButton(
                                label = "Загрузить ОСАГО (PDF)",
                                onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                                modifier = Modifier.fillMaxWidth()
                            )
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
                        text = { Text(text = "Удалить ${state.car.brand} ${state.car.model}? Восстановить данные машины не получится.") },
                        confirmButton = {
                            DangerButton(text = "Удалить", onClick = {
                                viewModel.deleteCar(state.car.id)
                                showDeleteCarDialog.value = false
                                onCarDeleted()
                            })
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
                            DangerButton(text = "Удалить", onClick = {
                                viewModel.deleteDocument(document.id)
                                documentToDelete.value = null
                            })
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
}

@Composable
private fun CarInfo(car: Car, onEdit: () -> Unit) {
    AppCard {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${car.brand} ${car.model}", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "${car.year} год",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Редактировать",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            CarInfoLine("VIN", car.vin ?: "Не указан")
            CarInfoLine("Госномер", car.licensePlate ?: "Не указан")
            CarInfoLine("Пробег", "${formatSpaces(car.currentMileage.toLong())} км")
        }
    }
}

@Composable
private fun CarInfoLine(label: String, value: String) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp)
        )
        Text(value, style = MaterialTheme.typography.labelLarge)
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
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(text = "Изменить можно только госномер", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    shape = MaterialTheme.shapes.small,
                    value = plate,
                    onValueChange = { plate = it },
                    label = { Text(text = "Госномер") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                DangerButton(text = "Удалить автомобиль", onClick = onDeleteClick)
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
