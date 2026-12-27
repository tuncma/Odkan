package com.odkan.android.agent.designsystem

import androidx.annotation.StringRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odkan.android.agent.R

enum class AgentTelemetryState(@StringRes val labelRes: Int) {
    STANDBY(R.string.status_standby),
    REASONING(R.string.status_reasoning),
    VIRTUAL_DISPLAY_ACTIVE(R.string.status_virtual_active),
    HUMAN_INTERVENTION_REQUIRED(R.string.status_human_required),
    ERROR_SELF_HEALING(R.string.status_self_healing)
}

@Composable
fun AgentTelemetryHudBadge(
    state: AgentTelemetryState,
    isEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = OdkanTheme.colors
    val (fgColor, bgColor) = if (!isEnabled) {
        colors.textSecondary to colors.surfaceSubtle
    } else {
        when (state) {
            AgentTelemetryState.STANDBY -> colors.statusReady to colors.statusReadyBg
            AgentTelemetryState.REASONING -> colors.accentPrimary to colors.surfaceSelected
            AgentTelemetryState.VIRTUAL_DISPLAY_ACTIVE -> colors.accentPrimary to colors.surfaceSelected
            AgentTelemetryState.HUMAN_INTERVENTION_REQUIRED -> colors.statusAttention to colors.statusAttentionBg
            AgentTelemetryState.ERROR_SELF_HEALING -> colors.statusError to colors.statusErrorBg
        }
    }

    val isActive = isEnabled && state != AgentTelemetryState.STANDBY
    val infiniteTransition = rememberInfiniteTransition(label = "StatusPulse")
    val dotAlpha by infiniteTransition.animateFloat(
        initialValue = if (isActive) 0.4f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "DotAlpha"
    )

    Row(
        modifier = modifier
            .wrapContentWidth()
            .clip(RoundedCornerShape(50))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(fgColor.copy(alpha = dotAlpha))
        )

        Text(
            text = stringResource(id = if (isEnabled) state.labelRes else R.string.status_disabled),
            style = OdkanTheme.typography.labelMicro.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = fgColor,
            maxLines = 1,
            softWrap = false
        )
    }
}
