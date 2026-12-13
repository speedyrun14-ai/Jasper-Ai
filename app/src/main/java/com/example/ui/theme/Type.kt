package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

val InstrumentSansFontFamily = FontFamily(
    Font(R.font.instrument_sans, FontWeight.Normal),
    Font(R.font.instrument_sans, FontWeight.Medium),
    Font(R.font.instrument_sans, FontWeight.SemiBold),
    Font(R.font.instrument_sans, FontWeight.Bold)
)

val PlayfairDisplayFontFamily = FontFamily(
    Font(R.font.playfair_display, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.playfair_display, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.playfair_display, FontWeight.Medium, FontStyle.Italic),
    Font(R.font.playfair_display, FontWeight.SemiBold, FontStyle.Italic)
)

val RedHatMonoFontFamily = FontFamily(
    Font(R.font.red_hat_mono, FontWeight.Normal),
    Font(R.font.red_hat_mono, FontWeight.Medium)
)

// Backwards-compatible aliases pointing to the new typography families
val OutfitFontFamily = InstrumentSansFontFamily
val PlusJakartaFontFamily = InstrumentSansFontFamily
val JetBrainsMonoFontFamily = RedHatMonoFontFamily

fun jasperTypography(scale: Float = 1.0f): Typography {
    val s = scale.coerceIn(0.85f, 1.35f)
    return Typography(
        displaySmall = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (28 * s).sp,
            lineHeight = (34 * s).sp,
            letterSpacing = (-0.3).sp
        ),
        headlineMedium = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (22 * s).sp,
            lineHeight = (30 * s).sp,
            letterSpacing = (-0.2).sp
        ),
        headlineSmall = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (18 * s).sp,
            lineHeight = (24 * s).sp,
            letterSpacing = (-0.1).sp
        ),
        titleLarge = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (17 * s).sp,
            lineHeight = (22 * s).sp
        ),
        titleMedium = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (15 * s).sp,
            lineHeight = (20 * s).sp
        ),
        titleSmall = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (14 * s).sp,
            lineHeight = (19 * s).sp
        ),
        bodyLarge = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (14 * s).sp,
            lineHeight = (20 * s).sp
        ),
        bodyMedium = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (14 * s).sp,
            lineHeight = (20 * s).sp
        ),
        bodySmall = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = (12 * s).sp,
            lineHeight = (17 * s).sp
        ),
        labelLarge = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (13 * s).sp,
            lineHeight = (18 * s).sp,
            letterSpacing = 0.1.sp
        ),
        labelMedium = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (13 * s).sp,
            lineHeight = (18 * s).sp,
            letterSpacing = 0.1.sp
        ),
        labelSmall = TextStyle(
            fontFamily = InstrumentSansFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (11 * s).sp,
            lineHeight = (14 * s).sp,
            letterSpacing = 0.2.sp
        )
    )
}
