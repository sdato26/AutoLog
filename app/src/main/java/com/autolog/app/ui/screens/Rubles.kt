package com.autolog.app.ui.screens

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale

internal fun rubles(kopecks: Long): String =
    NumberFormat.getCurrencyInstance(Locale.forLanguageTag("ru-RU")).format(BigDecimal.valueOf(kopecks, 2))
