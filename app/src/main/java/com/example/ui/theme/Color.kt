package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// =============================================================================
// SAMYGRAPHER — Automatic Light & Dark Adaptive Color Palettes
// =============================================================================

@Immutable
data class TrackerColorPalette(
    val pageBackground: Color,
    val cardSurface: Color,
    val surfaceSoft: Color,
    val cardBorder: Color,
    val dashedLine: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,

    // Action Colors
    val orangePrimary: Color,
    val orangePrimaryPressed: Color,
    val orangeSoftBg: Color,
    val orangeBorder: Color,

    val shootBlue: Color,
    val shootBlueSoftBg: Color,
    val shootBlueBorder: Color,

    val paidGreen: Color,
    val paidGreenSoftBg: Color,
    val paidGreenBorder: Color,

    // Stage Badge Colors
    val stageEditingText: Color,
    val stageEditingBg: Color,
    val stageEditedText: Color,
    val stageEditedBg: Color,
    val stageSentText: Color,
    val stageSentBg: Color,
    val stageChangesText: Color,
    val stageChangesBg: Color,
    val stageChangesDoneText: Color,
    val stageChangesDoneBg: Color,
    val stageClosedText: Color,
    val stageClosedBg: Color,

    // Payment Badge Colors
    val paymentPaidText: Color,
    val paymentPaidBg: Color,
    val paymentPartialText: Color,
    val paymentPartialBg: Color,
    val paymentUnpaidText: Color,
    val paymentUnpaidBg: Color,

    // Danger & Accents
    val dangerRed: Color,
    val dangerSoftBg: Color,
    val dangerBorder: Color,
    val advanceTeal: Color,
    val pendingAmber: Color,
    val snackbarBg: Color,
    val snackbarContent: Color
)

val LightTrackerColors = TrackerColorPalette(
    pageBackground = Color(0xFFFAF7F2),
    cardSurface = Color(0xFFFFFFFF),
    surfaceSoft = Color(0xFFF4EFE6),
    cardBorder = Color(0xFFE6E0D6),
    dashedLine = Color(0xFFD5CEC2),
    inkPrimary = Color(0xFF1C1917),
    inkSecondary = Color(0xFF57534E),
    inkMuted = Color(0xFF78716C),

    orangePrimary = Color(0xFFEA580C),
    orangePrimaryPressed = Color(0xFFC2410C),
    orangeSoftBg = Color(0xFFFFF7ED),
    orangeBorder = Color(0xFFFED7AA),

    shootBlue = Color(0xFF2563EB),
    shootBlueSoftBg = Color(0xFFEFF6FF),
    shootBlueBorder = Color(0xFFBFDBFE),

    paidGreen = Color(0xFF16A34A),
    paidGreenSoftBg = Color(0xFFF0FDF4),
    paidGreenBorder = Color(0xFFBBF7D0),

    stageEditingText = Color(0xFFB45309),
    stageEditingBg = Color(0xFFFEF3C7),
    stageEditedText = Color(0xFF0F766E),
    stageEditedBg = Color(0xFFCCFBF1),
    stageSentText = Color(0xFF1D4ED8),
    stageSentBg = Color(0xFFDBEAFE),
    stageChangesText = Color(0xFFB91C1C),
    stageChangesBg = Color(0xFFFEE2E2),
    stageChangesDoneText = Color(0xFF6D28D9),
    stageChangesDoneBg = Color(0xFFEDE9FE),
    stageClosedText = Color(0xFF15803D),
    stageClosedBg = Color(0xFFDCFCE7),

    paymentPaidText = Color(0xFF15803D),
    paymentPaidBg = Color(0xFFDCFCE7),
    paymentPartialText = Color(0xFFB45309),
    paymentPartialBg = Color(0xFFFEF3C7),
    paymentUnpaidText = Color(0xFF57534E),
    paymentUnpaidBg = Color(0xFFF3F0EA),

    dangerRed = Color(0xFFDC2626),
    dangerSoftBg = Color(0xFFFEF2F2),
    dangerBorder = Color(0xFFFECACA),
    advanceTeal = Color(0xFF0F766E),
    pendingAmber = Color(0xFFD97706),
    snackbarBg = Color(0xFF1C1917),
    snackbarContent = Color(0xFFFFFFFF)
)

val DarkTrackerColors = TrackerColorPalette(
    pageBackground = Color(0xFF121110),
    cardSurface = Color(0xFF1C1A18),
    surfaceSoft = Color(0xFF262320),
    cardBorder = Color(0xFF332F2A),
    dashedLine = Color(0xFF443F38),
    inkPrimary = Color(0xFFF5F3EF),
    inkSecondary = Color(0xFFBEB7AD),
    inkMuted = Color(0xFF91897E),

    orangePrimary = Color(0xFFF97316),
    orangePrimaryPressed = Color(0xFFEA580C),
    orangeSoftBg = Color(0xFF331D0E),
    orangeBorder = Color(0xFF6B3410),

    shootBlue = Color(0xFF3B82F6),
    shootBlueSoftBg = Color(0xFF13223D),
    shootBlueBorder = Color(0xFF1E3A6E),

    paidGreen = Color(0xFF22C55E),
    paidGreenSoftBg = Color(0xFF0F291A),
    paidGreenBorder = Color(0xFF1A4D2E),

    stageEditingText = Color(0xFFFBBF24),
    stageEditingBg = Color(0xFF33250A),
    stageEditedText = Color(0xFF5EEAD4),
    stageEditedBg = Color(0xFF0F2E2C),
    stageSentText = Color(0xFF93C5FD),
    stageSentBg = Color(0xFF152542),
    stageChangesText = Color(0xFFFCA5A5),
    stageChangesBg = Color(0xFF3B1717),
    stageChangesDoneText = Color(0xFFC4B5FD),
    stageChangesDoneBg = Color(0xFF251A40),
    stageClosedText = Color(0xFF86EFAC),
    stageClosedBg = Color(0xFF112E1C),

    paymentPaidText = Color(0xFF86EFAC),
    paymentPaidBg = Color(0xFF112E1C),
    paymentPartialText = Color(0xFFFBBF24),
    paymentPartialBg = Color(0xFF33250A),
    paymentUnpaidText = Color(0xFFBEB7AD),
    paymentUnpaidBg = Color(0xFF2A2723),

    dangerRed = Color(0xFFF87171),
    dangerSoftBg = Color(0xFF3A1616),
    dangerBorder = Color(0xFF6E2626),
    advanceTeal = Color(0xFF2DD4BF),
    pendingAmber = Color(0xFFFBBF24),
    snackbarBg = Color(0xFF2B2824),
    snackbarContent = Color(0xFFF5F3EF)
)
