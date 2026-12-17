package com.autolog.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autolog.app.BuildConfig
import com.autolog.app.data.MileageReminder
import com.autolog.app.data.MileageReminderPeriod
import com.autolog.app.data.SupabaseProvider
import com.autolog.app.ui.components.AppCard
import com.autolog.app.ui.components.BrandPanel
import com.autolog.app.ui.components.ChoiceRow
import com.autolog.app.ui.components.IconTile
import com.autolog.app.ui.components.ScreenHeader
import com.autolog.app.ui.theme.ThemeController
import com.autolog.app.ui.theme.ThemeMode
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    onSignOut: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var email by remember { mutableStateOf<String?>(null) }
    var showSignOutDialog by remember { mutableStateOf(false) }
    var appearanceExpanded by remember { mutableStateOf(false) }
    var isSigningOut by remember { mutableStateOf(false) }
    var mileageReminderPeriod by remember {
        mutableStateOf(MileageReminder.getPeriod(context))
    }
    var remindersExpanded by remember { mutableStateOf(false) }
    var reminderTime by remember {
        mutableStateOf(MileageReminder.getTime(context))
    }
    var showTimePicker by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        email = SupabaseProvider.client.auth.currentUserOrNull()?.email
    }

    Scaffold(topBar = { ScreenHeader("Настройки") }) { innerPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            BrandPanel(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(56.dp).background(Color.White.copy(alpha = 0.18f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = email?.firstOrNull()?.uppercase() ?: "?",
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = email ?: "Почта не указана",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Личный гараж",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                    }
                }
            }

            val themes = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
            val themeNames = listOf("Системная", "Светлая", "Тёмная")
            val themeIndex = themes.indexOf(ThemeController.mode)
            SettingsSection(
                title = "Тема",
                subtitle = themeNames[themeIndex],
                icon = Icons.Outlined.Palette,
                expanded = appearanceExpanded,
                onToggle = { appearanceExpanded = !appearanceExpanded }
            ) {
                ChoiceRow(themeNames, themeIndex) { ThemeController.setMode(themes[it], context) }
            }

            val periods = MileageReminderPeriod.entries
            val time = "%02d:%02d".format(reminderTime.first, reminderTime.second)
            SettingsSection(
                title = "Напоминания о пробеге",
                subtitle = when (mileageReminderPeriod) {
                    MileageReminderPeriod.DAILY -> "Каждый день · $time"
                    MileageReminderPeriod.WEEKLY -> "Раз в неделю · $time"
                    MileageReminderPeriod.MONTHLY -> "Раз в 30 дней · $time"
                    null -> "Выключены"
                },
                icon = Icons.Outlined.Notifications,
                expanded = remindersExpanded,
                onToggle = { remindersExpanded = !remindersExpanded }
            ) {
                ChoiceRow(
                    options = periods.map { it.title },
                    selected = periods.indexOfFirst { it == mileageReminderPeriod }
                ) { index ->
                    val period = periods[index]
                    mileageReminderPeriod = if (mileageReminderPeriod == period) null else period
                    MileageReminder.setPeriod(context, mileageReminderPeriod)
                }
                Text(
                    text = "Нажмите на выбранный период ещё раз, чтобы отключить напоминания.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Время напоминания", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showTimePicker = true }) {
                        Text(time, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }

            AppCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IconTile(Icons.Outlined.MailOutline)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Почта",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(text = email ?: "Почта не указана", style = MaterialTheme.typography.titleSmall)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { showSignOutDialog = true }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Logout,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .size(42.dp)
                            .background(MaterialTheme.colorScheme.errorContainer, MaterialTheme.shapes.small)
                            .padding(10.dp)
                    )
                    Text(
                        text = "Выйти",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            Text(
                text = "AutoLog · версия ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                textAlign = TextAlign.Center
            )
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = { Text("Выйти из аккаунта?") },
            text = { Text("Вы сможете войти снова, используя почту и пароль.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        isSigningOut = true
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Выйти")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (showTimePicker) {
        val timeState = androidx.compose.material3.rememberTimePickerState(
            initialHour = reminderTime.first,
            initialMinute = reminderTime.second,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Время напоминания") },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WheelPickerColumn(
                        values = (0..23).map { it.toString().padStart(2, '0') },
                        selectedIndex = timeState.hour,
                        onSelect = { timeState.hour = it }
                    )
                    Text(
                        text = ":",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    WheelPickerColumn(
                        values = (0..59).map { it.toString().padStart(2, '0') },
                        selectedIndex = timeState.minute,
                        onSelect = { timeState.minute = it }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    reminderTime = timeState.hour to timeState.minute
                    MileageReminder.setTime(context, timeState.hour, timeState.minute)
                    showTimePicker = false
                }) { Text("Готово") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("Отмена") }
            }
        )
    }

    if (isSigningOut) {
        LaunchedEffect(Unit) {
            try {
                SupabaseProvider.client.auth.signOut()
            } finally {
                onSignOut()
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    subtitle: String,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit
) {
    AppCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто" }
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconTile(icon)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (expanded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun WheelPickerColumn(
    values: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val itemHeight = 48.dp
    val itemHeightPx = with(LocalDensity.current) { itemHeight.roundToPx() }
    val spacerHeightPx = itemHeightPx * 2
    val halfItemHeightPx = itemHeightPx / 2

    fun targetFor(index: Int): Pair<Int, Int> = when {
        index <= 0 -> 0 to 0
        index == 1 -> 0 to itemHeightPx
        else -> (index - 1) to 0
    }

    val initialState = targetFor(selectedIndex)
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialState.first,
        initialFirstVisibleItemScrollOffset = initialState.second
    )
    val scope = rememberCoroutineScope()

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .filter { !it }
            .collect {
                val first = listState.firstVisibleItemIndex
                val offset = listState.firstVisibleItemScrollOffset
                val scroll = if (first == 0) offset else spacerHeightPx + (first - 1) * itemHeightPx + offset
                val centered = ((scroll + halfItemHeightPx) / itemHeightPx)
                    .coerceIn(0, values.size - 1)
                onSelect(centered)
                val target = targetFor(centered)
                if (listState.firstVisibleItemIndex != target.first ||
                    listState.firstVisibleItemScrollOffset != target.second
                ) {
                    listState.animateScrollToItem(target.first, target.second)
                }
            }
    }
    Box(modifier = Modifier.height(itemHeight * 5)) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(76.dp)
                .height(itemHeight)
                .background(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp)
                )
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.width(76.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item { Spacer(modifier = Modifier.height(itemHeight * 2)) }
            items(values.size) { index ->
                val selected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .width(76.dp)
                        .height(itemHeight)
                        .clickable {
                            onSelect(index)
                            scope.launch {
                                val target = targetFor(index)
                                listState.animateScrollToItem(target.first, target.second)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = values[index],
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            item { Spacer(modifier = Modifier.height(itemHeight * 2)) }
        }
    }
}
