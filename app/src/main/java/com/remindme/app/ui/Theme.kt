package com.remindme.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

enum class AppTheme(val label: String, val isLight: Boolean) {
    LIGHT("Light", true),
    DARK("Dark", false),
    MIDNIGHT("Midnight", false),
    OCEAN("Ocean", true),
    SAGE("Sage", true),
    MURUGAR("Murugar Vel", false)
}

private fun c(hex: Long) = Color(0xFF000000 or hex)

fun schemeFor(t: AppTheme): ColorScheme = when (t) {
    AppTheme.LIGHT -> lightColorScheme(
        primary = c(0x3F51B5), onPrimary = c(0xFFFFFF),
        background = c(0xFFFFFF), onBackground = c(0x18181B),
        surface = c(0xFFFFFF), onSurface = c(0x18181B),
        surfaceVariant = c(0xF1F1F3), onSurfaceVariant = c(0x5B5B63),
        surfaceContainer = c(0xF6F6F8), surfaceContainerHigh = c(0xEFEFF2),
        secondaryContainer = c(0xE3E6F7), onSecondaryContainer = c(0x1B2257),
        outline = c(0xC7C7CE), error = c(0xB3261E)
    )
    AppTheme.DARK -> darkColorScheme(
        primary = c(0xA3ADFF), onPrimary = c(0x10143A),
        background = c(0x121212), onBackground = c(0xE8E8EA),
        surface = c(0x121212), onSurface = c(0xE8E8EA),
        surfaceVariant = c(0x232326), onSurfaceVariant = c(0xA0A0A8),
        surfaceContainer = c(0x1A1A1C), surfaceContainerHigh = c(0x242427),
        secondaryContainer = c(0x30334F), onSecondaryContainer = c(0xDDE0FF),
        outline = c(0x48484E), error = c(0xF2B8B5)
    )
    AppTheme.MIDNIGHT -> darkColorScheme(
        primary = c(0x6BA4FF), onPrimary = c(0x06142E),
        background = c(0x0B1426), onBackground = c(0xDCE6F5),
        surface = c(0x0B1426), onSurface = c(0xDCE6F5),
        surfaceVariant = c(0x15233E), onSurfaceVariant = c(0x93A4C0),
        surfaceContainer = c(0x101D35), surfaceContainerHigh = c(0x182A49),
        secondaryContainer = c(0x1F3A66), onSecondaryContainer = c(0xD6E4FF),
        outline = c(0x34476B), error = c(0xF2B8B5)
    )
    AppTheme.OCEAN -> lightColorScheme(
        primary = c(0x00796B), onPrimary = c(0xFFFFFF),
        background = c(0xE6F1F7), onBackground = c(0x0F2F3B),
        surface = c(0xE6F1F7), onSurface = c(0x0F2F3B),
        surfaceVariant = c(0xD3E6EF), onSurfaceVariant = c(0x426270),
        surfaceContainer = c(0xDAEAF2), surfaceContainerHigh = c(0xCCE2ED),
        secondaryContainer = c(0xBFE3DE), onSecondaryContainer = c(0x00332D),
        outline = c(0xA5C3D1), error = c(0xB3261E)
    )
    AppTheme.SAGE -> lightColorScheme(
        primary = c(0x62826A), onPrimary = c(0xFFFFFF),
        background = c(0xF7F4EB), onBackground = c(0x2A2E25),
        surface = c(0xF7F4EB), onSurface = c(0x2A2E25),
        surfaceVariant = c(0xECE8DA), onSurfaceVariant = c(0x636656),
        surfaceContainer = c(0xF0EDE0), surfaceContainerHigh = c(0xE6E2D2),
        secondaryContainer = c(0xDCE5D5), onSecondaryContainer = c(0x1F3022),
        outline = c(0xCFCBBA), error = c(0xB3261E)
    )
    AppTheme.MURUGAR -> darkColorScheme(
        primary = c(0xF2BE54), onPrimary = c(0x261800),
        background = c(0x0E0B09), onBackground = c(0xF7EFE0),
        surface = c(0x0E0B09), onSurface = c(0xF7EFE0),
        surfaceVariant = c(0x211912), onSurfaceVariant = c(0xCBB99D),
        surfaceContainer = c(0x16110D), surfaceContainerHigh = c(0x261D15),
        secondaryContainer = c(0x3D2C13), onSecondaryContainer = c(0xFFE3A8),
        tertiary = c(0xD9483B), onTertiary = c(0xFFFFFF),
        outline = c(0x554229), error = c(0xF2B8B5)
    )
}
