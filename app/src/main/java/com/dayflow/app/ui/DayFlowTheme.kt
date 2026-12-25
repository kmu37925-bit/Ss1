package com.dayflow.app.ui

import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.dayflow.app.domain.AppLanguage
import com.dayflow.app.domain.AppTheme
import java.util.Locale

fun tr(language: AppLanguage, ar: String, en: String): String =
    if (language == AppLanguage.AR) ar else en

private val Light = lightColorScheme(
    primary = Color(0xFF176B58),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8F0DF),
    onPrimaryContainer = Color(0xFF064B3D),
    secondary = Color(0xFF51685F),
    secondaryContainer = Color(0xFFE1EBE3),
    onSecondaryContainer = Color(0xFF193C30),
    tertiary = Color(0xFF805600),
    tertiaryContainer = Color(0xFFFFE3B5),
    background = Color(0xFFF5F7F3),
    onBackground = Color(0xFF172720),
    surface = Color(0xFFF9FBF7),
    onSurface = Color(0xFF172720),
    surfaceVariant = Color(0xFFE1E8DF),
    onSurfaceVariant = Color(0xFF43564B),
    outline = Color(0xFF788B7F),
    error = Color(0xFFB3261E)
)
private val Dark = darkColorScheme(
    primary = Color(0xFF89DEBF),
    onPrimary = Color(0xFF00382B),
    primaryContainer = Color(0xFF145644),
    onPrimaryContainer = Color(0xFFC8F0DF),
    secondary = Color(0xFFB5CDC0),
    secondaryContainer = Color(0xFF32473E),
    onSecondaryContainer = Color(0xFFE1EBE3),
    tertiary = Color(0xFFFFC96E),
    tertiaryContainer = Color(0xFF654600),
    background = Color(0xFF10201B),
    surface = Color(0xFF162821),
    onSurface = Color(0xFFE2ECE4),
    onBackground = Color(0xFFE2ECE4),
    surfaceVariant = Color(0xFF30463C),
    onSurfaceVariant = Color(0xFFC0D0C5),
    outline = Color(0xFF91A79A),
    error = Color(0xFFFFB4AB)
)
private val DayTypography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 31.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 26.sp, lineHeight = 33.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 14.sp)
)

@Composable
fun DayFlowTheme(language: AppLanguage, theme: AppTheme, content: @Composable () -> Unit) {
    val dark = when (theme) {
        AppTheme.DARK -> true
        AppTheme.LIGHT -> false
        AppTheme.SYSTEM -> isSystemInDarkTheme()
    }
    val base = LocalContext.current
    val original = LocalConfiguration.current
    val locale = remember(language) { if (language == AppLanguage.AR) Locale("ar") else Locale.ENGLISH }
    val config = remember(language, dark, original) {
        Configuration(original).apply {
            setLocale(locale)
            setLayoutDirection(locale)
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
    }
    val localized: Context = remember(base, config, dark) {
        ContextThemeWrapper(base, if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
            .apply { applyOverrideConfiguration(Configuration(config)) }
    }
    CompositionLocalProvider(
        LocalContext provides localized,
        LocalConfiguration provides config,
        LocalLayoutDirection provides (if (language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr)
    ) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = DayTypography, content = content)
    }
}
