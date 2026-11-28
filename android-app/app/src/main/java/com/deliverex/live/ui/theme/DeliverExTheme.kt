package com.deliverex.live.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import java.text.NumberFormat
import java.util.Locale

data class DeliverExBrandSpec(
    val key: String,
    val label: String,
    val subtitle: String,
    val lightPrimary: Color,
    val lightSecondary: Color,
    val lightTertiary: Color,
    val darkPrimary: Color,
    val darkSecondary: Color,
    val darkTertiary: Color,
    val lightBubbleSent: Color = Color(0xFFD9FDD3),
    val darkBubbleSent: Color = Color(0xFF005C4B)
)

data class DeliverExPalette(
    val key: String,
    val label: String,
    val isDark: Boolean,
    val primary: Color,
    val onPrimary: Color,
    val secondary: Color,
    val tertiary: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
    val cyan: Color,
    val bgDeep: Color,
    val surfaceGlass: Color,
    val surfaceCard: Color,
    val surfaceTopBar: Color,
    val surfaceNavBar: Color,
    val surfaceInput: Color,
    val borderGlass: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val chatBg: Color,
    val bubbleSentBg: Color,
    val bubbleSentText: Color,
    val bubbleRecvBg: Color,
    val bubbleRecvText: Color
)

val DELIVEREX_BRAND_SPECS: List<DeliverExBrandSpec> = listOf(
    DeliverExBrandSpec(
        key = "khatabook",
        label = "Daylight Pro",
        subtitle = "Khatabook Clean",
        lightPrimary = Color(0xFF2563EB),
        lightSecondary = Color(0xFF059669),
        lightTertiary = Color(0xFF4F46E5),
        darkPrimary = Color(0xFF60A5FA),
        darkSecondary = Color(0xFF34D399),
        darkTertiary = Color(0xFF818CF8),
        lightBubbleSent = Color(0xFFD9FDD3),
        darkBubbleSent = Color(0xFF005C4B)
    ),
    DeliverExBrandSpec(
        key = "whatsapp",
        label = "WhatsApp Green",
        subtitle = "Fresh Emerald",
        lightPrimary = Color(0xFF075E54),
        lightSecondary = Color(0xFF128C7E),
        lightTertiary = Color(0xFF25D366),
        darkPrimary = Color(0xFF10B981),
        darkSecondary = Color(0xFF34D399),
        darkTertiary = Color(0xFF38BDF8),
        lightBubbleSent = Color(0xFFD9FDD3),
        darkBubbleSent = Color(0xFF005C4B)
    ),
    DeliverExBrandSpec(
        key = "phonepe",
        label = "PhonePe Royal",
        subtitle = "Fintech Purple",
        lightPrimary = Color(0xFF5F259F),
        lightSecondary = Color(0xFF7C3AED),
        lightTertiary = Color(0xFF059669),
        darkPrimary = Color(0xFFA78BFA),
        darkSecondary = Color(0xFFC4B5FD),
        darkTertiary = Color(0xFF34D399),
        lightBubbleSent = Color(0xFFEDE9FE),
        darkBubbleSent = Color(0xFF3B1D6E)
    ),
    DeliverExBrandSpec(
        key = "stripe",
        label = "Ocean Blue",
        subtitle = "Modern Crisp",
        lightPrimary = Color(0xFF0284C7),
        lightSecondary = Color(0xFF4F46E5),
        lightTertiary = Color(0xFF059669),
        darkPrimary = Color(0xFF38BDF8),
        darkSecondary = Color(0xFF818CF8),
        darkTertiary = Color(0xFF34D399),
        lightBubbleSent = Color(0xFFE0F2FE),
        darkBubbleSent = Color(0xFF0C4A6E)
    ),
    DeliverExBrandSpec(
        key = "gold",
        label = "Royal Gold",
        subtitle = "Business Classic",
        lightPrimary = Color(0xFFB45309),
        lightSecondary = Color(0xFFD97706),
        lightTertiary = Color(0xFF059669),
        darkPrimary = Color(0xFFFBBF24),
        darkSecondary = Color(0xFFFDE68A),
        darkTertiary = Color(0xFF34D399),
        lightBubbleSent = Color(0xFFFEF3C7),
        darkBubbleSent = Color(0xFF543909)
    ),
    DeliverExBrandSpec(
        key = "terracotta",
        label = "Saffron Warm",
        subtitle = "Vibrant India",
        lightPrimary = Color(0xFFEA580C),
        lightSecondary = Color(0xFFD97706),
        lightTertiary = Color(0xFF059669),
        darkPrimary = Color(0xFFFB923C),
        darkSecondary = Color(0xFFFBBF24),
        darkTertiary = Color(0xFF34D399),
        lightBubbleSent = Color(0xFFFFEDD5),
        darkBubbleSent = Color(0xFF6B2D0C)
    )
)

fun buildPalette(themeKey: String, darkMode: Boolean): DeliverExPalette {
    val spec = DELIVEREX_BRAND_SPECS.firstOrNull { it.key == themeKey } ?: DELIVEREX_BRAND_SPECS.first()
    return if (darkMode) {
        DeliverExPalette(
            key = spec.key,
            label = spec.label,
            isDark = true,
            primary = spec.darkPrimary,
            onPrimary = Color(0xFF090E17),
            secondary = spec.darkSecondary,
            tertiary = spec.darkTertiary,
            danger = Color(0xFFFB7185),
            success = Color(0xFF10B981),
            warning = Color(0xFFF59E0B),
            cyan = Color(0xFF38BDF8),
            bgDeep = Color(0xFF0F141E),
            surfaceGlass = Color(0xFF171F2E),
            surfaceCard = Color(0xFF202B3F),
            surfaceTopBar = Color(0xFF131A27),
            surfaceNavBar = Color(0xFF131A27),
            surfaceInput = Color(0xFF1E293B),
            borderGlass = Color(0xFF28354D),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFFCBD5E1),
            textMuted = Color(0xFF94A3B8),
            chatBg = Color(0xFF0B141A),
            bubbleSentBg = spec.darkBubbleSent,
            bubbleSentText = Color(0xFFF8FAFC),
            bubbleRecvBg = Color(0xFF1F2C34),
            bubbleRecvText = Color(0xFFF1F5F9)
        )
    } else {
        DeliverExPalette(
            key = spec.key,
            label = spec.label,
            isDark = false,
            primary = spec.lightPrimary,
            onPrimary = Color.White,
            secondary = spec.lightSecondary,
            tertiary = spec.lightTertiary,
            danger = Color(0xFFDC2626),
            success = Color(0xFF059669),
            warning = Color(0xFFD97706),
            cyan = Color(0xFF0284C7),
            bgDeep = Color(0xFFF4F6FA),
            surfaceGlass = Color(0xFFFFFFFF),
            surfaceCard = Color(0xFFF1F5F9),
            surfaceTopBar = Color(0xFFFFFFFF),
            surfaceNavBar = Color(0xFFFFFFFF),
            surfaceInput = Color(0xFFF1F5F9),
            borderGlass = Color(0xFFE2E8F0),
            textPrimary = Color(0xFF0F172A),
            textSecondary = Color(0xFF334155),
            textMuted = Color(0xFF64748B),
            chatBg = Color(0xFFEFEAE2),
            bubbleSentBg = spec.lightBubbleSent,
            bubbleSentText = Color(0xFF0F172A),
            bubbleRecvBg = Color(0xFFFFFFFF),
            bubbleRecvText = Color(0xFF0F172A)
        )
    }
}

val DELIVEREX_PALETTES: Map<String, DeliverExPalette> =
    DELIVEREX_BRAND_SPECS.associate { it.key to buildPalette(it.key, darkMode = false) }

val LocalDeliverExPalette = staticCompositionLocalOf { buildPalette("khatabook", darkMode = false) }

@Composable
fun DeliverExTheme(
    themeKey: String = "khatabook",
    darkMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val palette = buildPalette(themeKey, darkMode)
    val colorScheme = if (darkMode) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.secondary,
            onSecondary = Color(0xFF090E17),
            tertiary = palette.tertiary,
            background = palette.bgDeep,
            onBackground = palette.textPrimary,
            surface = palette.surfaceGlass,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceCard,
            onSurfaceVariant = palette.textSecondary,
            error = palette.danger,
            outline = palette.borderGlass
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.onPrimary,
            secondary = palette.secondary,
            onSecondary = Color.White,
            tertiary = palette.tertiary,
            background = palette.bgDeep,
            onBackground = palette.textPrimary,
            surface = palette.surfaceGlass,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceCard,
            onSurfaceVariant = palette.textSecondary,
            error = palette.danger,
            outline = palette.borderGlass
        )
    }

    CompositionLocalProvider(LocalDeliverExPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

fun formatInr(amount: Int): String {
    val fmt = NumberFormat.getNumberInstance(Locale("en", "IN"))
    return "₹${fmt.format(amount)}"
}

fun formatInrLong(amount: Long): String {
    val fmt = NumberFormat.getNumberInstance(Locale("en", "IN"))
    return "₹${fmt.format(amount)}"
}
