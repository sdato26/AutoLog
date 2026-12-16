package com.autolog.app.ui.screens

import com.autolog.app.ui.components.DangerButton

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.filled.DirectionsCar
import com.autolog.app.ui.components.EmptyState
import com.autolog.app.domain.Car
import androidx.compose.runtime.setValue
import java.util.Locale
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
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
            text = { Text(text = "Удалить ${car.brand} ${car.model}? Данные машины не восстановимы.") },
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
        topBar = {
            TopAppBar(
                title = { Text(text = "Мои авто", color = MaterialTheme.colorScheme.primary) },
                windowInsets = WindowInsets(0))
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddCarClick,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 80.dp)
            ) {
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
                        .padding(24.dp)
                        .padding(bottom = 100.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    EmptyState(
                        title = "Пока нет автомобилей",
                        subtitle = "Добавьте первую машину по VIN"
                    )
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
                        .padding(24.dp)
                        .padding(bottom = 100.dp),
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
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                LazyColumn(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(state.cars) { car ->
                        CarCard(
                            car = car,
                            photo = photos[car.id],
                            onClick = { onCarClick(car.id) },
                            onEditClick = { onEditCarClick(car.id) },
                            onOsagoClick = { onOsagoClick(car.id) },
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
    photo: com.autolog.app.ui.screens.CarPhotoData?,
    onClick: () -> Unit,
    onEditClick: () -> Unit,
    onOsagoClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(20.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (photo != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(photo.bitmap)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Фото автомобиля",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(76.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .background(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(16.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DirectionsCar,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${car.brand} ${car.model}",
                        fontSize = 20.sp
                    )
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
                Spacer(modifier = Modifier.width(12.dp))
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
                Card(
                    onClick = {
                        if (osagoBusy) return@Card
                        scope.launch {
                            osagoBusy = true
                            try {
                                val repo = com.autolog.app.data.SupabaseCarRepository()
                                val docs = repo.getDocuments(car.id)
                                if (docs.isEmpty()) {
                                    osagoBusy = false
                                    osagoPicker.launch(arrayOf("application/pdf"))
                                } else {
                                    openPdf(context, repo, docs.first())
                                }
                            } catch (e: Exception) {
                                osagoBusy = false
                                android.widget.Toast.makeText(
                                    context,
                                    ErrorMessages.friendly(e, "Не удалось открыть документ"),
                                    android.widget.Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.Bottom).size(64.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = androidx.compose.material3.CardDefaults.cardColors(
                        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        if (osagoBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        } else {
                            Text(text = "ОСАГО", fontSize = 14.sp)
                        }
                    }
                }
            }
            IconButton(
                onClick = onEditClick,
                modifier = Modifier.align(Alignment.TopEnd)
            ) {
                Icon(imageVector = Icons.Filled.Edit, contentDescription = "Редактировать")
            }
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
