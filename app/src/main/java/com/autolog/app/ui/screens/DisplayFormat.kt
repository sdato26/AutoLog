package com.autolog.app.ui.screens

import com.autolog.app.domain.ServiceReminderStatus

internal fun formatGrouped(digits: String): String =
    digits.reversed().chunked(3).joinToString(" ").reversed()

internal fun formatSpaces(value: Long): String = formatGrouped(value.toString())

internal fun formatMoney(minor: Long): String =
    formatSpaces(minor / 100) + "," + (minor % 100).toString().padStart(2, '0') + " ₽"

internal fun remainingDistanceText(km: Long): String = when {
    km < 0 -> "Пробег превышен на ${formatSpaces(-km)} км"
    km == 0L -> "Срок по пробегу наступил"
    else -> "Осталось ≈ ${formatSpaces(km)} км"
}

internal fun remainingDaysText(days: Long): String = when {
    days < 0 -> "Просрочено на ${-days} дн."
    days == 0L -> "Срок наступает сегодня"
    else -> "Осталось $days дн."
}

internal fun reminderSummary(items: List<ServiceReminderStatus>): String =
    items.sortedByDescending { it.priority }
        .groupBy { it.action to (it.priority == 1) }
        .entries.joinToString("  •  ") { (group, parts) ->
            val (action, soon) = group
            val verb = if (action == "inspect") "проверить" else "заменить"
            val timing = if (soon) "Скоро нужно" else "Пора"
            "$timing $verb · " + parts.joinToString(", ") { it.title }
        }
