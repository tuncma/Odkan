package com.odkan.android.agent.designsystem

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Tüm uygulama genelinde tek dilli Material Rounded vektör ikon seti.
 * Emoji veya keskin köşeli özel çizimler kullanılmaz.
 */
object OdkanIcons {
    val Assistant: ImageVector = Icons.Rounded.GraphicEq
    val Activities: ImageVector = Icons.AutoMirrored.Rounded.FormatListBulleted
    val Settings: ImageVector = Icons.Rounded.Settings

    val Mic: ImageVector = Icons.Rounded.Mic
    val Send: ImageVector = Icons.Rounded.ArrowUpward
    val Stop: ImageVector = Icons.Rounded.Stop

    val VirtualDisplay: ImageVector = Icons.Rounded.Layers
    val PrimaryDisplay: ImageVector = Icons.Rounded.Smartphone
    val AccessibilityTap: ImageVector = Icons.Rounded.TouchApp
    val HeuristicCache: ImageVector = Icons.Rounded.AutoAwesome
    val ShieldRollback: ImageVector = Icons.Rounded.VerifiedUser
    val TriageFilter: ImageVector = Icons.Rounded.History
    val ArrowBack: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack
    val ArrowUp: ImageVector = Icons.Rounded.ArrowUpward
    val ArrowDown: ImageVector = Icons.Rounded.ArrowDownward

    val CheckCircle: ImageVector = Icons.Rounded.CheckCircle
    val Warning: ImageVector = Icons.Rounded.WarningAmber
    val Error: ImageVector = Icons.Rounded.ErrorOutline
    val Voice: ImageVector = Icons.Rounded.RecordVoiceOver
    val Volume: ImageVector = Icons.AutoMirrored.Rounded.VolumeUp
    val Tune: ImageVector = Icons.Rounded.Tune
    val Key: ImageVector = Icons.Rounded.Key
    val Delete: ImageVector = Icons.Rounded.DeleteOutline
    val Copy: ImageVector = Icons.Rounded.ContentCopy
    val Add: ImageVector = Icons.Rounded.Add
    val Search: ImageVector = Icons.Rounded.Search
    val Close: ImageVector = Icons.Rounded.Close
    val ChevronRight: ImageVector = Icons.Rounded.ChevronRight
}
