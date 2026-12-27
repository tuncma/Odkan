package com.odkan.android.agent.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Odkan "Sıcak Taş & Derin Kobalt" tasarım token'ları.
 * Açık tema gündüz varsayılanıdır; koyu tema sistem tercihine göre otomatik seçilir.
 */
@Immutable
data class OdkanColors(
    val isDark: Boolean = false,

    // Yeni Semantik Yüzeyler
    val bgCanvas: Color = Color(0xFFF6F4EF),
    val surfacePrimary: Color = Color(0xFFFFFFFF),
    val surfaceSubtle: Color = Color(0xFFEDEAE2),
    val surfaceSelected: Color = Color(0xFFE3E9F5),
    val outlineHairline: Color = Color(0xFFE2DDD2),

    // Metin Hiyerarşisi
    val textPrimary: Color = Color(0xFF191B1F),
    val textSecondary: Color = Color(0xFF5C5A54),
    val textTertiary: Color = Color(0xFF8A867E),

    // Vurgu Renkleri
    val accentPrimary: Color = Color(0xFF23479B),
    val onAccentPrimary: Color = Color(0xFFFFFFFF),
    val accentWarm: Color = Color(0xFFB3582D),

    // Durum Renkleri (Ön Plan + Yumuşak Arka Plan)
    val statusReady: Color = Color(0xFF2E6F52),
    val statusReadyBg: Color = Color(0xFFE6F2EC),
    val statusAttention: Color = Color(0xFF945310),
    val statusAttentionBg: Color = Color(0xFFFBF1E3),
    val statusError: Color = Color(0xFFB5382A),
    val statusErrorBg: Color = Color(0xFFFAEAE8),

    // Mevcut bileşenlerle uyumluluk için eşlenen takma adlar
    val bgOledPure: Color = bgCanvas,
    val surfaceObsidian: Color = surfacePrimary,
    val surfaceContainerLowest: Color = surfacePrimary,
    val surfaceContainerLow: Color = surfaceSubtle,
    val surfaceContainer: Color = surfaceSubtle,
    val surfaceContainerHigh: Color = surfaceSelected,
    val surfaceContainerHighest: Color = outlineHairline,
    val outlineSubtle: Color = outlineHairline,
    val outlineMilled: Color = outlineHairline,
    val outlineHighlight: Color = accentPrimary,
    val textTitanium: Color = textPrimary,
    val textTitaniumMuted: Color = textSecondary,
    val textTitaniumDark: Color = textTertiary,
    val statusStandby: Color = statusReady,
    val statusStandbyGlow: Color = statusReadyBg,
    val statusReasoning: Color = accentPrimary,
    val statusReasoningGlow: Color = surfaceSelected,
    val statusVirtualDisplay: Color = statusReady,
    val statusVirtualDisplayGlow: Color = statusReadyBg,
    val statusHumanRequired: Color = statusAttention,
    val statusHumanRequiredGlow: Color = statusAttentionBg,
    val statusErrorSelfHealing: Color = statusError,
    val statusErrorGlow: Color = statusErrorBg,
    val accentLaserCyan: Color = accentPrimary,
    val accentPhosphorAmber: Color = accentWarm
)

val OdkanLightColors = OdkanColors(isDark = false)

val OdkanDarkColors = OdkanColors(
    isDark = true,
    bgCanvas = Color(0xFF141413),
    surfacePrimary = Color(0xFF1C1C1A),
    surfaceSubtle = Color(0xFF262522),
    surfaceSelected = Color(0xFF242D42),
    outlineHairline = Color(0xFF31302C),
    textPrimary = Color(0xFFF0EDE6),
    textSecondary = Color(0xFFB3AEA4),
    textTertiary = Color(0xFF837E75),
    accentPrimary = Color(0xFF7C9BF2),
    onAccentPrimary = Color(0xFF111827),
    accentWarm = Color(0xFFDF8E64),
    statusReady = Color(0xFF6EB894),
    statusReadyBg = Color(0xFF1B2B23),
    statusAttention = Color(0xFFE0A85B),
    statusAttentionBg = Color(0xFF2E2417),
    statusError = Color(0xFFE57A6D),
    statusErrorBg = Color(0xFF331D1A)
)

val LocalOdkanColors = staticCompositionLocalOf { OdkanLightColors }
