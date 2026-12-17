package com.autolog.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autolog.app.R
import com.autolog.app.data.SupabaseCarRepository
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.autolog.app.domain.Car
import com.autolog.app.domain.Expense
import com.autolog.app.domain.MileageRecord
import com.autolog.app.domain.ServiceRecord
import com.autolog.app.domain.ServiceReminderStatus
import com.autolog.app.ui.components.AddButton
import com.autolog.app.ui.components.AppCard
import com.autolog.app.ui.components.BrandPanel
import com.autolog.app.ui.components.DangerButton
import com.autolog.app.ui.components.EmptyState
import com.autolog.app.ui.components.IconTile
import com.autolog.app.ui.components.PrimaryButton
import com.autolog.app.ui.components.ScreenHeader
import com.autolog.app.ui.theme.due
import com.autolog.app.ui.theme.soon
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    carId: String?,
    modifier: Modifier = Modifier
) {
    val viewModel: HistoryViewModel = viewModel()
    val uiState by viewModel.uiState.collectAsState()
    val addError by viewModel.addError.collectAsState()
    val reminderStatuses by viewModel.reminderStatuses.collectAsState()
    val partSuggestions by viewModel.partSuggestions.collectAsState()
    val mileageSaved by viewModel.mileageSaved.collectAsState()
    val showAddDialog = remember { mutableStateOf(false) }
    val editingRecord = remember { mutableStateOf<MileageRecord?>(null) }
    val showServiceDialog = remember { mutableStateOf(false) }
    val editingService = remember { mutableStateOf<ServiceRecord?>(null) }
    val expenseToDelete = remember { mutableStateOf<Expense?>(null) }
    val editingReminder = remember { mutableStateOf<ServiceReminderStatus?>(null) }

    LaunchedEffect(carId) {
        viewModel.load(carId)
    }

    val context = LocalContext.current
    LaunchedEffect(reminderStatuses) {
        if (reminderStatuses.isNotEmpty()) {
            com.autolog.app.data.ReminderNotifier.process(context, reminderStatuses)
        }
    }

    editingRecord.value?.let { record ->
        EditMileageDialog(
            carId = carId!!,
            record = record,
            onDismiss = { editingRecord.value = null },
            onSaved = {
                editingRecord.value = null
                viewModel.load(carId)
            }
        )
    }

    showServiceDialog.value.let { show ->
        if (show) {
            (uiState as? HistoryUiState.Content)?.let { content ->
                ServiceDialog(
                    carId = content.car.id,
                    currentMileage = content.car.currentMileage,
                    existing = null,
                    suggestions = partSuggestions,
                    onDismiss = { showServiceDialog.value = false },
                    onSave = { title, date, mileage, costMinor, trackPart ->
                        viewModel.addService(content.car.id, title, date, mileage, costMinor, trackPart)
                        showServiceDialog.value = false
                    }
                )
            }
        }
    }

    editingService.value?.let { svc ->
        (uiState as? HistoryUiState.Content)?.let { content ->
            ServiceDialog(
                carId = content.car.id,
                currentMileage = content.car.currentMileage,
                existing = svc,
                suggestions = partSuggestions,
                onDismiss = { editingService.value = null },
                onSave = { title, date, mileage, costMinor, trackPart ->
                    viewModel.updateService(svc, content.car.id, title, date, mileage, costMinor, trackPart)
                    editingService.value = null
                },
                onDelete = {
                    viewModel.deleteService(svc, content.car.id)
                    editingService.value = null
                }
            )
        }
    }

    editingReminder.value?.let { item ->
        (uiState as? HistoryUiState.Content)?.let { content ->
            ReminderEditDialog(
                item = item,
                onDismiss = { editingReminder.value = null },
                onSave = { title, km, months, notif ->
                    editingReminder.value = null
                    viewModel.updateReminder(item, content.car.id, title, km, months, notif)
                },
                onDelete = {
                    editingReminder.value = null
                    viewModel.deleteReminder(item, content.car.id)
                }
            )
        }
    }

    expenseToDelete.value?.let { expense ->
        (uiState as? HistoryUiState.Content)?.let { content ->
            AlertDialog(
                onDismissRequest = { expenseToDelete.value = null },
                title = { Text(text = "Удалить расход") },
                text = { Text(text = "Удалить расход на ${formatMoney(expense.amountMinor)}?") },
                confirmButton = {
                    DangerButton(text = "Удалить", onClick = {
                        viewModel.deleteExpense(expense.id, content.car.id)
                        expenseToDelete.value = null
                    })
                },
                dismissButton = {
                    TextButton(onClick = { expenseToDelete.value = null }) {
                        Text(text = "Отмена")
                    }
                }
            )
        }
    }

    if (showAddDialog.value) {
        val current = (uiState as? HistoryUiState.Content)
        if (current != null) {
            AddMileageDialog(
                car = current.car,
                onDismiss = { showAddDialog.value = false },
                onConfirm = { mileage, date ->
                    viewModel.addMileage(carId = current.car.id, mileage = mileage, recordedOn = date)
                },
                serverError = addError
            )
        }
    }

    LaunchedEffect(mileageSaved) {
        if (mileageSaved) {
            showAddDialog.value = false
            viewModel.resetMileageSaved()
        }
    }

    val tabNames = listOf("Пробег", "Работы", "Расходы", "Запчасти")
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0) { tabNames.size }
    val selectedTab = pagerState.currentPage

    Scaffold(
        topBar = { ScreenHeader("История") },
        floatingActionButton = {
            val content = uiState as? HistoryUiState.Content
            val showFab = when (selectedTab) {
                0 -> content != null && content.records.isNotEmpty()
                1 -> content != null && content.services.isNotEmpty()
                else -> false
            }
            if (showFab) {
                AddButton(
                    description = if (selectedTab == 0) "Добавить пробег" else "Добавить работу"
                ) {
                    if (selectedTab == 0) showAddDialog.value = true else showServiceDialog.value = true
                }
            }
        }
    ) { padding ->
        when (val state = uiState) {
            is HistoryUiState.NoCar -> {
                Box(
                    modifier = modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Выберите машину в разделе «Мои авто»",
                        modifier = Modifier.padding(24.dp),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
            is HistoryUiState.Loading -> {
                Box(
                    modifier = modifier.fillMaxSize().padding(padding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            is HistoryUiState.Error -> {
                Column(
                    modifier = modifier.fillMaxSize().padding(padding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(text = "Не удалось загрузить историю")
                    Spacer(modifier = Modifier.height(8.dp))
                    PrimaryButton("Повторить", onClick = { viewModel.load(carId) })
                }
            }
            is HistoryUiState.Content -> {
                Column(modifier = modifier.fillMaxSize().padding(padding)) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        PrimaryScrollableTabRow(
                            selectedTabIndex = selectedTab,
                            minTabWidth = maxWidth / tabNames.size,
                            edgePadding = 0.dp,
                            containerColor = MaterialTheme.colorScheme.background
                        ) {
                            tabNames.forEachIndexed { index, name ->
                                Tab(
                                    selected = selectedTab == index,
                                    onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                                    selectedContentColor = MaterialTheme.colorScheme.primary,
                                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.labelMedium,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                    val urgentParts = remember(reminderStatuses) { reminderStatuses.filter { it.priority >= 1 } }
                    if (urgentParts.isNotEmpty() && selectedTab != 3) {
                        val upcoming = urgentParts.all { it.priority == 1 }
                        val urgentText = remember(urgentParts) { reminderSummary(urgentParts) }
                        val colors = MaterialTheme.colorScheme
                        Surface(
                            onClick = { scope.launch { pagerState.animateScrollToPage(3) } },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                            color = if (upcoming) colors.soon.copy(alpha = 0.10f) else colors.errorContainer,
                            contentColor = if (upcoming) colors.soon else colors.onErrorContainer,
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Icon(Icons.Outlined.Build, contentDescription = null, modifier = Modifier.size(20.dp))
                                Text(
                                    text = urgentText,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "К запчастям")
                            }
                        }
                    }
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f)
                    ) { page ->
                        when (page) {
                            0 -> MileageTab(
                                car = state.car,
                                records = state.records,
                                onRecordEdit = { record -> editingRecord.value = record },
                                showAdd = { showAddDialog.value = true }
                            )
                            1 -> ServiceTab(
                                services = state.services,
                                addError = addError,
                                onRecordEdit = { record -> editingService.value = record },
                                showAdd = { showServiceDialog.value = true }
                            )
                            2 -> ExpensesTab(
                                expenses = state.expenses,
                                addError = addError,
                                onExpenseClick = { expense -> expenseToDelete.value = expense }
                            )
                            3 -> PartsTab(statuses = reminderStatuses, onEdit = { editingReminder.value = it })
                        }
                    }
                }
            }

        }
    }
}

@Composable
private fun MileageList(
    car: Car,
    records: List<MileageRecord>,
    onRecordEdit: (MileageRecord) -> Unit,
    showAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (records.isEmpty()) {
        Column(
            modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            EmptyState(
                title = "Пока нет записей пробега",
                actionLabel = "Добавить пробег",
                onAction = showAdd
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            BrandPanel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) {
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                    Text(
                        text = "${car.brand} ${car.model}",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "Текущий пробег",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "${formatSpaces(car.currentMileage.toLong())} км",
                        color = Color.White,
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
            }
        }
        items(records, key = { it.id }) { record ->
            AppCard(onClick = { onRecordEdit(record) }) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarToday,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = formatIsoDate(record.recordedOn),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = "${formatSpaces(record.mileage.toLong())} км",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "Изменить показание",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddMileageDialog(
    car: Car,
    serverError: String?,
    onDismiss: () -> Unit,
    onConfirm: (Int, String) -> Unit
) {
    var mileageText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    var dateCursor by remember { mutableStateOf(androidx.compose.ui.text.TextRange(0)) }
    var errorText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun submit() {
        val mileage = mileageText.toIntOrNull()
        when {
            mileageText.isEmpty() -> errorText = "Введите пробег"
            mileage == null || mileage < 0 -> errorText = "Пробег должен быть неотрицательным числом"

            else -> {
                val isoDate = toIsoDate(dateText)
                if (isoDate == null) errorText = "Введите существующую дату"
                else onConfirm(mileage!!, isoDate)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Новое показание пробега") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Текущий пробег: ${formatSpaces(car.currentMileage.toLong())} км",
                    style = MaterialTheme.typography.bodyMedium
                )
                GroupedIntegerField(
                    value = mileageText,
                    onValueChange = { mileageText = it },
                    label = { Text(text = "Пробег, км") },
                    isError = errorText != null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    shape = MaterialTheme.shapes.small,
                    value = androidx.compose.ui.text.input.TextFieldValue(text = dateText, selection = dateCursor),
                    onValueChange = { tfv ->
                        val digits = tfv.text.filter { it.isDigit() }.take(8)
                        val formatted = formatDateInput(digits)
                        dateText = formatted
                        dateCursor = androidx.compose.ui.text.TextRange(formatted.length)
                    },
                    label = { Text(text = "Дата") },
                    placeholder = { Text(text = "ДД-ММ-ГГГГ") },
                    isError = errorText != null,
                    supportingText = {
                        if (errorText != null) {
                            Text(text = errorText!!)
                        } else if (serverError != null) {
                            Text(text = serverError, color = MaterialTheme.colorScheme.error)
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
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

private fun formatDateInput(input: String): String {
    // Always rebuild the whole text from digits: separators are never user-editable.
    // Backspace removes the last digit (separators disappear with it).
    val digits = input.filter { it.isDigit() }.take(8)
    val sb = StringBuilder()
    digits.forEachIndexed { index, ch ->
        sb.append(ch)
        if (index == 1 && digits.length > 2) sb.append('-')
        if (index == 3 && digits.length > 4) sb.append('-')
    }
    return sb.toString()
}

private fun toIsoDate(value: String): String? {
    if (!value.matches(Regex("[0-9]{2}-[0-9]{2}-[0-9]{4}"))) return null
    return runCatching {
        java.time.LocalDate.parse(
            value,
            java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu")
                .withResolverStyle(java.time.format.ResolverStyle.STRICT)
        ).toString()
    }.getOrNull()
}

private fun formatIsoDate(iso: String): String {
    if (!iso.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) return iso
    val parts = iso.split("-")
    return "${parts[2]}-${parts[1]}-${parts[0]}"
}

@Composable
private fun EditMileageDialog(
    carId: String,
    record: MileageRecord,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    var mileageText by remember { mutableStateOf(record.mileage.toString()) }
    var dateText by remember { mutableStateOf(formatIsoDate(record.recordedOn)) }
    var dateCursor by remember { mutableStateOf(androidx.compose.ui.text.TextRange(record.recordedOn.length)) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun submit() {
        val mileage = mileageText.toIntOrNull()
        val isoDate = toIsoDate(dateText)
        when {
            mileageText.isEmpty() -> errorText = "Введите пробег"
            mileage == null || mileage < 0 -> errorText = "Пробег должен быть неотрицательным числом"
            isoDate == null -> errorText = "Введите существующую дату"
            else -> {
                saving = true
                errorText = null
                scope.launch {
                    try {
                        SupabaseCarRepository().updateMileageRecord(record.id, mileage!!, isoDate)
                        onSaved()
                    } catch (e: Exception) {
                        saving = false
                        errorText = ErrorMessages.friendly(e, "Не удалось сохранить запись")
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(text = "Изменить показание") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                GroupedIntegerField(
                    value = mileageText,
                    onValueChange = { mileageText = it },
                    label = { Text(text = "Пробег, км") },
                    isError = errorText != null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    shape = MaterialTheme.shapes.small,
                    value = androidx.compose.ui.text.input.TextFieldValue(text = dateText, selection = dateCursor),
                    onValueChange = { tfv ->
                        val digits = tfv.text.filter { it.isDigit() }.take(8)
                        val formatted = formatDateInput(digits)
                        dateText = formatted
                        dateCursor = androidx.compose.ui.text.TextRange(formatted.length)
                    },
                    label = { Text(text = "Дата") },
                    placeholder = { Text(text = "ДД-ММ-ГГГГ") },
                    isError = errorText != null,
                    supportingText = { if (errorText != null) Text(text = errorText!!) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                                DangerButton(
                    text = "Удалить запись",
                    onClick = {
                        deleting = true
                        scope.launch {
                            try {
                                SupabaseCarRepository().deleteMileageRecord(record.id)
                                onSaved()
                            } catch (e: Exception) {
                                deleting = false
                                errorText = ErrorMessages.friendly(e, "Не удалось удалить запись")
                            }
                        }
                    },
                    enabled = !saving && !deleting
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }, enabled = !saving) {
                Text(text = "Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text(text = "Отмена")
            }
        }
    )
}

@Composable
private fun MileageTab(
    car: Car,
    records: List<MileageRecord>,
    onRecordEdit: (MileageRecord) -> Unit,
    showAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        MileageList(
            car = car,
            records = records,
            onRecordEdit = onRecordEdit,
            showAdd = showAdd,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ServiceTab(
    services: List<ServiceRecord>,
    addError: String?,
    onRecordEdit: (ServiceRecord) -> Unit,
    showAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        addError?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (services.isEmpty()) {
            Column(
                modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EmptyState(
                    title = "Пока нет работ",
                    actionLabel = "Добавить работу",
                    onAction = showAdd
                )
            }
            return
        }
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(services, key = { it.id }) { record ->
                JournalEntry(
                    icon = Icons.Outlined.Build,
                    title = record.title,
                    detail = "${formatIsoDate(record.performedOn)} · ${formatSpaces(record.mileage.toLong())} км",
                    costMinor = record.costMinor,
                    onClick = { onRecordEdit(record) }
                )
            }
        }
    }
}

@Composable
private fun PartsTab(
    statuses: List<ServiceReminderStatus>,
    onEdit: (ServiceReminderStatus) -> Unit,
    modifier: Modifier = Modifier
) {
    if (statuses.isEmpty()) {
        Column(
            modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            EmptyState(
                title = "Пока не отслеживаем запчасти",
                subtitle = "Добавьте работу и включите отслеживание, чтобы видеть сроки проверки и замены.",
                animationRes = R.raw.empty_parts,
                animationOffsetY = (-28).dp
            )
        }
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(statuses, key = { it.id }) { item ->
            ReminderStatusCard(item = item, onClick = { onEdit(item) })
        }
        item {
            Text(
                text = "Сроки замены рассчитаны по усреднённым интервалам. Ориентируйтесь на регламент производителя вашей машины.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun ReminderEditDialog(
    item: ServiceReminderStatus,
    onDismiss: () -> Unit,
    onSave: (String, Long?, Long?, Boolean) -> Unit,
    onDelete: () -> Unit
) {
    var title by remember { mutableStateOf(item.title) }
    var kmText by remember { mutableStateOf(item.interval_km?.toString() ?: "") }
    var monthsText by remember { mutableStateOf(item.interval_months?.toString() ?: "") }
    var notificationsEnabled by remember { mutableStateOf(item.notifications_enabled) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun submit() {
        val titleTrimmed = title.trim()
        val km = kmText.toLongOrNull()
        val months = monthsText.toLongOrNull()
        when {
            titleTrimmed.isEmpty() -> errorText = "Введите название"
            kmText.isEmpty() && monthsText.isEmpty() ->
                errorText = "Укажите хотя бы один интервал"
            kmText.isNotEmpty() && (km == null || km < 1 || km > 2_147_483_647) ->
                errorText = "Интервал в км: число от 1"
            monthsText.isNotEmpty() && (months == null || months < 1 || months > 1200) ->
                errorText = "Интервал в месяцах: число от 1 до 1200"
            else -> onSave(titleTrimmed, km, months, notificationsEnabled)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Настройки напоминания") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    shape = MaterialTheme.shapes.small,
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(text = "Название") },
                    isError = errorText != null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupedIntegerField(
                        value = kmText,
                        onValueChange = { kmText = it },
                        label = { Text(text = "Интервал, км") },
                        isError = errorText != null,
                        modifier = Modifier.weight(1f)
                    )
                    GroupedIntegerField(
                        value = monthsText,
                        onValueChange = { monthsText = it },
                        label = { Text(text = "Интервал, мес.") },
                        isError = errorText != null,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = notificationsEnabled,
                        onCheckedChange = { notificationsEnabled = it }
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Системные уведомления", style = MaterialTheme.typography.bodyMedium)
                }
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text(text = "Сохранить")
            }
        },
        dismissButton = {
            DangerButton(text = "Удалить", onClick = { confirmDelete = true })
        }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(text = "Удалить напоминание?") },
            text = { Text(text = "Отслеживание будет отключено. История работ останется.") },
            confirmButton = {
                TextButton(onClick = onDelete) {
                    Text(text = "Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(text = "Отмена")
                }
            }
        )
    }
}

@Composable
private fun ReminderStatusCard(item: ServiceReminderStatus, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (status, tint) = when (item.status) {
        "overdue" -> "Просрочено" to colors.error
        "due" -> "Пора сейчас" to colors.due
        "soon" -> "Скоро" to colors.soon
        "ok" -> "В порядке" to colors.tertiary
        else -> "Нет данных" to colors.onSurfaceVariant
    }
    val percent = item.interval_used_percent.coerceIn(0, 100)
    AppCard(onClick = onClick) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title,
                    modifier = Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = status,
                    modifier = Modifier
                        .background(tint.copy(alpha = 0.09f), MaterialTheme.shapes.extraSmall)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = tint
                )
            }
            Text(
                text = if (item.action == "inspect") "Проверить по регламенту" else "Заменить по регламенту",
                style = MaterialTheme.typography.bodyMedium
            )
            item.performed_on?.let { date ->
                Text(
                    text = "Последнее ТО · ${formatIsoDate(date)}" +
                        (item.service_mileage?.let { " · ${formatSpaces(it)} км" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            Text(
                text = "Пройдено $percent% интервала",
                modifier = Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
            LinearProgressIndicator(
                progress = { percent / 100f },
                color = tint,
                trackColor = colors.surfaceVariant,
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(MaterialTheme.shapes.extraSmall),
                drawStopIndicator = {}
            )
            item.remaining_km?.let { km ->
                Text(
                    text = remainingDistanceText(km),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (km < 0) colors.error else colors.onSurface
                )
            }
            item.remaining_days?.let { days ->
                Text(
                    text = remainingDaysText(days),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (days < 0) colors.error else colors.onSurface
                )
            }
        }
    }
}

private fun formatCostDisplay(raw: String): String {
    val separatorIndex = raw.indexOf('.')
    return if (separatorIndex >= 0)
        formatGrouped(raw.take(separatorIndex)) + "," + raw.drop(separatorIndex + 1)
    else
        formatGrouped(raw)
}

@Composable
private fun GroupedIntegerField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val display = formatGrouped(value)
    OutlinedTextField(
        shape = MaterialTheme.shapes.small,
        value = androidx.compose.ui.text.input.TextFieldValue(
            text = display,
            selection = androidx.compose.ui.text.TextRange(display.length)
        ),
        onValueChange = { tfv -> onValueChange(tfv.text.filter { it.isDigit() }) },
        label = label,
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}

@Composable
private fun CostField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val display = formatCostDisplay(value)
    OutlinedTextField(
        shape = MaterialTheme.shapes.small,
        value = androidx.compose.ui.text.input.TextFieldValue(
            text = display,
            selection = androidx.compose.ui.text.TextRange(display.length)
        ),
        onValueChange = { tfv ->
            val cleaned = tfv.text.filter { it.isDigit() || it == '.' || it == ',' }
            val separatorIndex = cleaned.indexOfFirst { it == '.' || it == ',' }
            onValueChange(
                if (separatorIndex >= 0)
                    cleaned.take(separatorIndex).filter { it.isDigit() } + "." +
                        cleaned.drop(separatorIndex + 1).filter { it.isDigit() }.take(2)
                else
                    cleaned.filter { it.isDigit() }
            )
        },
        label = label,
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}

@Composable
private fun ServiceDialog(
    carId: String,
    currentMileage: Int,
    existing: ServiceRecord?,
    suggestions: List<String>,
    onDismiss: () -> Unit,
    onSave: (String, String, Int, Long?, Boolean) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var dateText by remember { mutableStateOf(existing?.performedOn?.let { formatIsoDate(it) } ?: "") }
    var mileageText by remember { mutableStateOf(existing?.mileage?.toString() ?: currentMileage.toString()) }
    var costText by remember { mutableStateOf(existing?.costMinor?.let { String.format(java.util.Locale.US, "%.2f", it / 100.0) } ?: "") }
    var trackPart by remember { mutableStateOf(false) }
    var showSuggestions by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun submit() {
        when {
            title.isBlank() -> errorText = "Введите название работ"
            toIsoDate(dateText) == null -> errorText = "Введите существующую дату"
            mileageText.toIntOrNull() == null || mileageText.toInt() < 0 -> errorText = "Пробег должен быть неотрицательным числом"
            else -> {
                val costMinor = if (costText.isBlank()) null else {
                    val normalized = costText.replace(",", ".")
                    val value = normalized.toDoubleOrNull()
                    if (value == null || value < 0) {
                        errorText = "Стоимость должна быть неотрицательной"
                        return
                    }
                    (value * 100).toLong()
                }
                onSave(title.trim(), toIsoDate(dateText)!!, mileageText.toInt(), costMinor, trackPart)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = if (existing == null) "Новая работа" else "Изменить работу") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box {
                    OutlinedTextField(
                        shape = MaterialTheme.shapes.small,
                        value = title,
                        onValueChange = {
                            title = it
                            showSuggestions = true
                        },
                        label = { Text(text = "Какие работы выполнены") },
                        isError = errorText != null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val matched = suggestions.filter {
                        it.contains(title.trim(), ignoreCase = true) && !it.equals(title.trim(), ignoreCase = true)
                    }
                    if (showSuggestions && title.isNotBlank() && matched.isNotEmpty()) {
                        DropdownMenu(
                            expanded = true,
                            onDismissRequest = { showSuggestions = false },
                            properties = PopupProperties(focusable = false),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            matched.forEach { suggestion ->
                                DropdownMenuItem(
                                    text = { Text(text = suggestion) },
                                    onClick = {
                                        title = suggestion
                                        trackPart = true
                                        showSuggestions = false
                                    }
                                )
                            }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = trackPart,
                        onCheckedChange = { trackPart = it }
                    )
                    Text(text = "Отслеживать запчасть", style = MaterialTheme.typography.bodyMedium)
                }
                OutlinedTextField(
                    shape = MaterialTheme.shapes.small,
                    value = androidx.compose.ui.text.input.TextFieldValue(text = dateText, selection = androidx.compose.ui.text.TextRange(dateText.length)),
                    onValueChange = { tfv ->
                        val digits = tfv.text.filter { it.isDigit() }.take(8)
                        val formatted = formatDateInput(digits)
                        dateText = formatted
                    },
                    label = { Text(text = "Дата работ") },
                    placeholder = { Text(text = "ДД-ММ-ГГГГ") },
                    isError = errorText != null,
                    supportingText = { if (errorText != null) Text(text = errorText!!) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                GroupedIntegerField(
                    value = mileageText,
                    onValueChange = { mileageText = it },
                    label = { Text(text = "Пробег на момент работ, км") },
                    isError = errorText != null,
                    modifier = Modifier.fillMaxWidth()
                )
                CostField(
                    value = costText,
                    onValueChange = { costText = it },
                    label = { Text(text = "Стоимость, ₽ (необязательно)") },
                    isError = errorText != null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text(text = "Сохранить")
            }
        },
        dismissButton = {
            if (onDelete != null) {
                DangerButton(text = "Удалить", onClick = { confirmDelete = true })
            } else {
                TextButton(onClick = onDismiss) {
                    Text(text = "Отмена")
                }
            }
        }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(text = "Удалить работу?") },
            text = { Text(text = "Напоминания, привязанные к этой работе, тоже будут удалены.") },
            confirmButton = {
                TextButton(onClick = onDelete!!) {
                    Text(text = "Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(text = "Отмена")
                }
            }
        )
    }
}

@Composable
private fun ExpensesTab(
    expenses: List<Expense>,
    addError: String?,
    onExpenseClick: (Expense) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedMonthText by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val selectedMonth = YearMonth.parse(selectedMonthText)
    val monthExpenses = expenses.filter { YearMonth.from(LocalDate.parse(it.spentOn)) == selectedMonth }
    val monthTotal = monthExpenses.sumOf { it.amountMinor }
    val monthLabel = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru-RU"))
        .format(selectedMonth.atDay(1))
        .replaceFirstChar { it.uppercase() }

    Column(modifier = modifier.fillMaxSize()) {
        addError?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (expenses.isEmpty()) {
            Column(
                modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                EmptyState(
                    title = "Пока нет расходов",
                    subtitle = "Расходы появляются из работ со стоимостью",
                    animationRes = R.raw.empty_expenses
                )
            }
            return
        }
        LazyColumn(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                AppCard(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { selectedMonthText = selectedMonth.minusMonths(1).toString() }) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Предыдущий месяц")
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Расходы за " + monthLabel,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatMoney(monthTotal),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(
                            enabled = selectedMonth < YearMonth.now(),
                            onClick = { selectedMonthText = selectedMonth.plusMonths(1).toString() }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Следующий месяц")
                        }
                    }
                }
            }
            if (monthExpenses.isEmpty()) {
                item {
                    Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            title = "За этот месяц нет расходов",
                            subtitle = "Выберите другой месяц или добавьте работу со стоимостью",
                            animationRes = R.raw.empty_expenses
                        )
                    }
                }
            }
            items(monthExpenses, key = { it.id }) { expense ->
                JournalEntry(
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    title = expense.description ?: "Расход",
                    detail = formatIsoDate(expense.spentOn),
                    costMinor = expense.amountMinor,
                    onClick = { onExpenseClick(expense) }
                )
            }
        }
    }
}

@Composable
private fun JournalEntry(
    icon: ImageVector,
    title: String,
    detail: String,
    costMinor: Long?,
    onClick: () -> Unit
) {
    AppCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconTile(icon)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    costMinor?.let {
                        Text(
                            text = formatMoney(it),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
