package com.autolog.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autolog.app.domain.Car
import com.autolog.app.ui.components.AddButton
import com.autolog.app.ui.components.AppCard
import com.autolog.app.ui.components.CarPlaceholder
import com.autolog.app.ui.components.DangerButton
import com.autolog.app.ui.components.EmptyState
import com.autolog.app.ui.components.PrimaryButton
import com.autolog.app.ui.components.ScreenHeader
import kotlinx.coroutines.launch

@Composable
fun CarsScreen(
    onAddCarClick: () -> Unit,
    onCarClick: (String) -> Unit,
    onEditCarClick: (String) -> Unit,
    onOsagoClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val viewModel: CarsViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val deleteError by viewModel.deleteError.collectAsState()
    val photos by viewModel.photos.collectAsState()
    val carToDelete = remember { mutableStateOf<Car?>(null) }

    LaunchedEffect(Unit) {
        viewModel.refresh()
    }

    carToDelete.value?.let { car ->
        AlertDialog(
            onDismissRequest = { carToDelete.value = null },
            title = { Text(text = "Удалить автомобиль") },
            text = { Text(text = "Удалить ${car.brand} ${car.model}? Восстановить данные машины не получится.") },
            confirmButton = {
                DangerButton(text = "Удалить", onClick = {
                    viewModel.deleteCar(car.id)
                    carToDelete.value = null
                })
            },
            dismissButton = {
                TextButton(onClick = { carToDelete.value = null }) {
                    Text(text = "Отмена")
                }
            }
        )
    }
    Scaffold(
        topBar = { ScreenHeader("Мои авто") },
        floatingActionButton = {
            AddButton("Добавить автомобиль", onClick = onAddCarClick)
        }
    ) { padding ->
        when (val state = uiState) {
            is CarsUiState.Loading -> {
                Box(
                    modifier = modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            is CarsUiState.Empty, is CarsUiState.Error -> {
                Column(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(padding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                        .padding(bottom = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (state is CarsUiState.Empty) {
                        EmptyState(
                            title = "Пока нет автомобилей",
                            subtitle = "Добавьте первую машину по VIN или вручную",
                            actionLabel = "Добавить автомобиль",
                            onAction = onAddCarClick
                        )
                    } else {
                        Text(
                            text = "Не удалось загрузить автомобили",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        PrimaryButton("Повторить", onClick = { viewModel.refresh() })
                    }
                }
            }
            is CarsUiState.Content -> {
                LazyColumn(
                    modifier = modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    deleteError?.let { message ->
                        item { Text(text = message, color = MaterialTheme.colorScheme.error) }
                    }
                    items(state.cars, key = { it.id }) { car ->
                        CarCard(
                            car = car,
                            photo = photos[car.id],
                            onClick = { onCarClick(car.id) },
                            onEditClick = { onEditCarClick(car.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CarCard(
    car: Car,
    photo: CarPhotoData?,
    onClick: () -> Unit,
    onEditClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val name = "${car.brand} ${car.model}"
    val largeText = LocalDensity.current.fontScale >= 1.4f
    AppCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val thumbnail = Modifier
                .width(if (largeText) 64.dp else 84.dp)
                .aspectRatio(0.82f)
                .clip(MaterialTheme.shapes.medium)
            if (photo != null) {
                Image(
                    bitmap = photo.bitmap,
                    contentDescription = "Фото автомобиля",
                    contentScale = ContentScale.Crop,
                    modifier = thumbnail
                )
            } else {
                CarPlaceholder(thumbnail)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${car.year} год",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onEditClick) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Редактировать $name",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier.align(Alignment.CenterVertically).padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        car.licensePlate?.takeIf { it.isNotBlank() }?.let { plate ->
                            Text(
                                text = plate,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier
                                    .border(1.dp, colors.outlineVariant, MaterialTheme.shapes.extraSmall)
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Text(
                            text = "${formatSpaces(car.currentMileage.toLong())} км",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primary
                        )
                    }
                    OsagoButton(car)
                }
            }
        }
    }
}

@Composable
private fun OsagoButton(car: Car) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var osagoBusy by remember { mutableStateOf(false) }
    val osagoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                osagoBusy = true
                try {
                    val repo = com.autolog.app.data.SupabaseCarRepository()
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    if (bytes == null) return@launch
                    val documentId = java.util.UUID.randomUUID().toString()
                    val fileName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                    } ?: "osago.pdf"
                    val (bucket, path) = repo.beginDocumentUpload(
                        carId = car.id,
                        documentId = documentId,
                        name = "ОСАГО",
                        originalFilename = fileName,
                        sizeBytes = bytes.size.toLong()
                    )
                    repo.uploadDocument(bucket, path, bytes)
                    repo.completeDocumentUpload(documentId)
                    val doc = com.autolog.app.domain.Document(
                        id = documentId,
                        carId = car.id,
                        name = "ОСАГО",
                        originalFilename = fileName,
                        mimeType = "application/pdf",
                        sizeBytes = bytes.size.toLong(),
                        status = "ready"
                    )
                    openPdf(context, repo, doc)
                } catch (e: Exception) {
                    android.widget.Toast.makeText(
                        context,
                        ErrorMessages.friendly(e, "Не удалось загрузить документ"),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                } finally {
                    osagoBusy = false
                }
            }
        }
    }
    TextButton(
        onClick = {
            if (osagoBusy) return@TextButton
            scope.launch {
                osagoBusy = true
                try {
                    val repo = com.autolog.app.data.SupabaseCarRepository()
                    val docs = repo.getDocuments(car.id)
                    if (docs.isEmpty()) {
                        osagoPicker.launch(arrayOf("application/pdf"))
                    } else {
                        openPdf(context, repo, docs.first())
                    }
                } catch (e: Exception) {
                    android.widget.Toast.makeText(
                        context,
                        ErrorMessages.friendly(e, "Не удалось открыть документ"),
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                } finally {
                    osagoBusy = false
                }
            }
        },
        enabled = !osagoBusy,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.textButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        contentPadding = PaddingValues(horizontal = 8.dp),
        modifier = Modifier.heightIn(min = 48.dp)
    ) {
        if (osagoBusy) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Text("ОСАГО", style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun openPdf(
    context: android.content.Context,
    repo: com.autolog.app.data.SupabaseCarRepository,
    document: com.autolog.app.domain.Document
) {
    kotlinx.coroutines.MainScope().launch {
        try {
            val bytes = repo.downloadDocument(document.id)
            val dir = java.io.File(context.cacheDir, "pdf")
            dir.mkdirs()
            val safeName = document.originalFilename.replace(Regex("[^A-Za-z0-9_.-]"), "_") + ".pdf"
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
            if (e !is kotlinx.coroutines.CancellationException) {
                android.widget.Toast.makeText(
                    context,
                    ErrorMessages.friendly(e, "Не удалось открыть документ"),
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
