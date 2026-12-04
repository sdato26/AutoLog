package com.autolog.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.autolog.app.data.HISTORY_PAGE_SIZE
import com.autolog.app.data.HistoryEvent
import com.autolog.app.data.SupabaseCarRepository
import com.autolog.app.data.loadCarHistory
import com.autolog.app.domain.Car
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

@Composable
fun HistoryScreen(modifier: Modifier = Modifier) {
    val cars = remember { SupabaseCarRepository() }
    HistoryJournal(cars::getCars, ::loadCarHistory, modifier)
}

@Composable
internal fun HistoryJournal(
    loadCars: suspend () -> List<Car>,
    loadPage: suspend (String, HistoryEvent?) -> List<HistoryEvent>,
    modifier: Modifier = Modifier,
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text("История", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = { refresh++ }) { Text("Обновить") }
        }
        key(refresh) {
            var cars by remember { mutableStateOf<List<Car>?>(null) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                try {
                    cars = loadCars()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                }
            }
            val available = cars
            when {
                failed -> RetryHistory("Не удалось загрузить машины") { refresh++ }
                available == null -> CircularProgressIndicator()
                available.isEmpty() -> Text("Добавьте машину в гараж, чтобы увидеть её историю.")
                else -> {
                    val car = available.firstOrNull { it.id == selectedId } ?: available.first()
                    CarSelector(car, available) { selectedId = it.id }
                    key(car.id) { HistoryList(car.id, loadPage) }
                }
            }
        }
    }
}

@Composable
private fun CarSelector(selected: Car, cars: List<Car>, onSelect: (Car) -> Unit) {
    fun label(car: Car): String = "${car.brand} ${car.model} · " + (car.licensePlate ?: "VIN …${car.vin.takeLast(6)}")
    if (cars.size == 1) {
        Text(label(selected), style = MaterialTheme.typography.titleMedium)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(label(selected)) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            cars.forEach { car ->
                DropdownMenuItem(text = { Text(label(car)) }, onClick = {
                    expanded = false
                    onSelect(car)
                })
            }
        }
    }
}

@Composable
private fun HistoryList(carId: String, loadPage: suspend (String, HistoryEvent?) -> List<HistoryEvent>) {
    var events by remember { mutableStateOf(emptyList<HistoryEvent>()) }
    var after by remember { mutableStateOf<HistoryEvent?>(null) }
    var next by remember { mutableStateOf<HistoryEvent?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(after, retry) {
        loading = true
        failed = false
        try {
            val result = loadPage(carId, after)
            val page = result.take(HISTORY_PAGE_SIZE)
            events = (events + page).distinctBy { it.key }
            next = if (result.size > HISTORY_PAGE_SIZE) page.last() else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 16.dp)) {
        items(events, key = { it.key }) { event -> HistoryRow(event) }
        item {
            when {
                loading -> CircularProgressIndicator()
                failed -> RetryHistory("Не удалось загрузить историю") { retry++ }
                events.isEmpty() -> Text("В истории этой машины пока нет записей.")
                next != null -> OutlinedButton(onClick = { after = next }) { Text("Показать ещё") }
            }
        }
    }
}

private val historyDate = DateTimeFormatter.ofPattern("d MMMM uuuu", Locale.forLanguageTag("ru-RU"))
private val expenseLabels = mapOf(
    "fuel" to "Топливо", "parking" to "Парковка", "washing" to "Мойка", "insurance" to "Страховка",
    "tax" to "Налог", "accessories" to "Аксессуары", "other" to "Прочие расходы",
)

@Composable
private fun HistoryRow(event: HistoryEvent) {
    val date = remember(event.date) {
        try {
            LocalDate.parse(event.date).format(historyDate)
        } catch (_: DateTimeParseException) {
            event.date
        }
    }
    val title = when (event.type) {
        "mileage" -> "Показание пробега"
        "service" -> event.title ?: "Обслуживание"
        "expense" -> expenseLabels[event.category] ?: "Расход"
        else -> "Запись журнала"
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(date, style = MaterialTheme.typography.labelMedium)
            Text(title, style = MaterialTheme.typography.titleMedium)
            event.description?.takeIf { it.isNotBlank() }?.let { Text(it) }
            event.mileage?.let { Text("$it км") }
            if (event.amountMinor != null) Text(rubles(event.amountMinor))
            else if (event.type == "service") Text("Стоимость не указана")
        }
    }
}

@Composable
private fun RetryHistory(message: String, onRetry: () -> Unit) {
    Column {
        Text(message)
        TextButton(onClick = onRetry) { Text("Повторить") }
    }
}
