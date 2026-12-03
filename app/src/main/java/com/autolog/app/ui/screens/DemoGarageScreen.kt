package com.autolog.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.Serializable
import java.io.IOException
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val russian = Locale.forLanguageTag("ru-RU")
private val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", russian)
private val demoMonth = YearMonth.of(2026, 11)
private val demoCars = listOf("Honda Accord", "LADA Vesta")

private fun rubles(kopecks: Long): String =
    NumberFormat.getCurrencyInstance(russian).format(BigDecimal.valueOf(kopecks, 2))

private data class DemoServiceEntry(
    val title: String,
    val date: LocalDate,
    val mileage: Int,
    val cost: Long?
) : Serializable

@Composable
fun DemoGarageScreen(onExit: () -> Unit) {
    var car by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableStateOf("garage") }
    val goBack = { if (page == "garage") onExit() else page = "garage" }
    BackHandler(onBack = goBack)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = goBack) { Text(if (page == "garage") "Ко входу" else "К машине") }
        Text("Демо-гараж", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            demoCars.forEachIndexed { index, name ->
                FilterChip(selected = car == index, onClick = { car = index; page = "garage" }, label = { Text(name) })
            }
        }
        // У каждой машины свой журнал на время просмотра демо.
        val stateHolder = rememberSaveableStateHolder()
        stateHolder.SaveableStateProvider(car) {
            DemoCar(car, page, onPage = { page = it })
        }
    }
}

@Composable
private fun DemoCar(car: Int, page: String, onPage: (String) -> Unit) {
    var added by rememberSaveable { mutableStateOf(arrayListOf<DemoServiceEntry>()) }
    var monthText by rememberSaveable { mutableStateOf(demoMonth.toString()) }
    val month = YearMonth.parse(monthText)
    val honda = car == 0
    val currentMileage = if (honda) 125400 else 18400
    val inMonth = added.filter { YearMonth.from(it.date) == month }
    val serviceCost = inMonth.sumOf { it.cost ?: 0L } + if (honda && month == demoMonth) 450000L else 0L
    val otherCost = if (honda && month == demoMonth) 15000L else 0L
    val unknownCosts = inMonth.count { it.cost == null }
    val lastEntry = added.asReversed().maxByOrNull { it.date }
    Text(demoCars[car], style = MaterialTheme.typography.headlineMedium)
    when (page) {
        "document" -> DemoDocument()
        "service" -> DemoService(currentMileage) { entry ->
            added = ArrayList(added + entry)
            monthText = YearMonth.from(entry.date).toString()
            onPage("garage")
        }
        else -> {
            Text("Пробег · " + NumberFormat.getIntegerInstance(russian).format(currentMileage) + " км")
            val recent = when {
                lastEntry != null -> lastEntry.title + " · " + lastEntry.date.format(dateFormat)
                honda -> "Замена масла и фильтра · 15.11.2026"
                else -> "Записей пока нет"
            }
            Text("Последнее ТО", style = MaterialTheme.typography.titleSmall)
            Text(recent)
            Card(onClick = { onPage(if (page == "spending") "garage" else "spending") }) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Расходы за " + month.format(monthFormat))
                    Text(rubles(serviceCost + otherCost), style = MaterialTheme.typography.headlineSmall)
                }
            }
            if (page == "spending") {
                Row {
                    TextButton(onClick = { monthText = month.minusMonths(1).toString() }) { Text("Предыдущий месяц") }
                    TextButton(onClick = { monthText = month.plusMonths(1).toString() }) { Text("Следующий") }
                }
                Text("Обслуживание · " + rubles(serviceCost))
                Text("Прочие расходы · " + rubles(otherCost))
                if (unknownCosts > 0) Text("ТО без указанной стоимости · " + unknownCosts)
            }
            Button(onClick = { onPage("service") }) { Text("Записать ТО") }
            Text("История", style = MaterialTheme.typography.titleMedium)
            val history = buildList {
                for (entry in added.asReversed()) {
                    val cost = entry.cost?.let(::rubles) ?: "Стоимость не указана"
                    add(entry.date.toString() to (entry.title + " · " + entry.mileage + " км · " + cost))
                }
                if (honda) {
                    add("2026-11-16" to "Парковка · " + rubles(15000))
                    add("2026-11-15" to "Замена масла и фильтра · 125 400 км · " + rubles(450000))
                }
            }
            if (history.isEmpty()) Text("Здесь появятся записи об обслуживании")
            history.sortedByDescending { it.first }.forEach { (date, title) ->
                Text(LocalDate.parse(date).format(dateFormat) + "  " + title)
            }
            if (honda) OutlinedButton(onClick = { onPage("document") }) { Text("Открыть заказ-наряд") }
        }
    }
}

@Composable
private fun DemoService(currentMileage: Int, onSave: (DemoServiceEntry) -> Unit) {
    val today = LocalDate.now()
    var title by rememberSaveable { mutableStateOf("") }
    var mileage by rememberSaveable { mutableStateOf(currentMileage.toString()) }
    var amount by rememberSaveable { mutableStateOf("") }
    val parsedAmount = amount.trim().replace(',', '.')
    val validAmount = parsedAmount.isEmpty() || parsedAmount.matches(Regex("[0-9]{1,9}([.][0-9]{1,2})?"))
    Text("Новое ТО · " + today.format(dateFormat), style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(title, { title = it.take(160) }, label = { Text("Что сделали") }, singleLine = true)
    OutlinedTextField(mileage, { mileage = it }, label = { Text("Пробег, км") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    OutlinedTextField(amount, { amount = it }, label = { Text("Стоимость, ₽ · необязательно") }, singleLine = true,
        isError = !validAmount, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    val km = mileage.toIntOrNull()
    Button(enabled = title.isNotBlank() && km != null && km >= 0 && validAmount, onClick = {
        val entry = DemoServiceEntry(
            title = title.trim(),
            date = today,
            mileage = requireNotNull(km),
            cost = parsedAmount.takeIf { it.isNotEmpty() }?.toBigDecimal()?.movePointRight(2)?.longValueExact()
        )
        onSave(entry)
    }) { Text("Сохранить в демо") }
}

@Composable
private fun DemoDocument() {
    val context = LocalContext.current
    var error by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(context) {
        try {
            bitmap = withContext(Dispatchers.IO) {
                val file = File.createTempFile("demo-order-", ".pdf", context.cacheDir)
                try {
                    context.assets.open("demo-service-order.pdf").use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                    val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    descriptor.use { PdfRenderer(it).use { renderer ->
                        renderer.openPage(0).use { page ->
                            Bitmap.createBitmap(page.width * 2, page.height * 2, Bitmap.Config.ARGB_8888).also { target ->
                                target.eraseColor(Color.WHITE)
                                page.render(target, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    } }
                } finally { file.delete() }
            }
        } catch (_: IOException) {
            error = true
        }
    }
    val image = bitmap
    if (image != null) Image(image.asImageBitmap(), "Демонстрационный заказ-наряд на 4 500 рублей", Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height))
    else if (error) Text("Не удалось открыть заказ-наряд")
    else CircularProgressIndicator()
}
