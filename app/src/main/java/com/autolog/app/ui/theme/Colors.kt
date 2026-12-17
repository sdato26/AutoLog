package com.autolog.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

val BluePrimary = Color(0xFF1D4ED8)
val BluePrimaryDark = Color(0xFF1E40AF)
val BlueContainer = Color(0xFFE5EEFF)
val OnBlueContainer = Color(0xFF173F9D)

val ScreenBackground = Color(0xFFF4F6FA)
val CardSurface = Color.White
val SurfaceVariant = Color(0xFFEBEFF6)
val TextPrimary = Color(0xFF151E30)
val TextSecondary = Color(0xFF52617A)
val BorderLight = Color(0xFFDFE5EF)
val ErrorRed = Color(0xFFB4232D)
val ErrorContainer = Color(0xFFFFEBEA)

val DarkBackground = Color(0xFF101318)
val DarkSurface = Color(0xFF1A1F28)
val DarkSurfaceVariant = Color(0xFF252C39)
val DarkTextPrimary = Color(0xFFF0F4FA)
val DarkTextSecondary = Color(0xFFB2BFD2)
val DarkBluePrimary = Color(0xFF9CBEFF)
val DarkBlueContainer = Color(0xFF203968)
val DarkOnBlueContainer = Color(0xFFC9DDFF)
val DarkErrorRed = Color(0xFFFFB4B5)
val DarkBorder = Color(0xFF303A49)

val ColorScheme.soon: Color
    get() = if (surface.luminance() < 0.5f) Color(0xFFFFD978) else Color(0xFF845000)

val ColorScheme.due: Color
    get() = if (surface.luminance() < 0.5f) Color(0xFFFFB786) else Color(0xFFA63F06)
