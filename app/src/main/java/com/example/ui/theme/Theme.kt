package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val ExamGuardLightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = OnCobaltContainer,
    secondary = AcademicNavy800,
    onSecondary = Color.White,
    secondaryContainer = SlateSurfaceVariant,
    onSecondaryContainer = AcademicNavy900,
    tertiary = SecurityEmerald,
    onTertiary = Color.White,
    tertiaryContainer = SecurityEmeraldContainer,
    onTertiaryContainer = OnSecurityEmeraldContainer,
    background = AlabasterSurface,
    onBackground = AcademicNavy900,
    surface = PureSurface,
    onSurface = AcademicNavy900,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = SlateTextSecondary,
    outline = SlateOutline,
    outlineVariant = Color(0xFFE2E8F0),
    error = LockdownCrimson,
    onError = Color.White,
    errorContainer = LockdownCrimsonContainer,
    onErrorContainer = OnLockdownCrimsonContainer
)

private val ExamGuardDarkColorScheme = darkColorScheme(
    primary = CobaltPrimaryLight,
    onPrimary = AcademicNavy950,
    primaryContainer = OnCobaltContainer,
    onPrimaryContainer = CobaltContainer,
    secondary = Color(0xFF94A3B8),
    onSecondary = AcademicNavy950,
    secondaryContainer = AcademicNavy800,
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = Color(0xFF34D399),
    onTertiary = AcademicNavy950,
    tertiaryContainer = OnSecurityEmeraldContainer,
    onTertiaryContainer = SecurityEmeraldContainer,
    background = AcademicNavy950,
    onBackground = Color(0xFFF1F5F9),
    surface = AcademicNavy900,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = AcademicNavy800,
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = AcademicNavy700,
    outlineVariant = Color(0xFF1E293B),
    error = Color(0xFFF87171),
    onError = LockdownCrimsonDeep,
    errorContainer = LockdownCrimsonDark,
    onErrorContainer = LockdownCrimsonContainer
)

@Composable
fun ExamGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ExamGuardDarkColorScheme else ExamGuardLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ExamGuardTypography,
        content = content
    )
}
