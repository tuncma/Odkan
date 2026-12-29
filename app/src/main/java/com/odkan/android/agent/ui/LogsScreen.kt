package com.odkan.android.agent.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.odkan.android.agent.R
import com.odkan.android.agent.designsystem.OdkanIcons
import com.odkan.android.agent.designsystem.OdkanTheme
import com.odkan.android.agent.engine.AgentLogEntry
import com.odkan.android.agent.engine.AgentLogger
import com.odkan.android.agent.engine.LogCategory

@Composable
fun LogsScreen() {
    val logs by AgentLogger.logs.collectAsState()
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(id = R.string.logs_title),
                style = typography.displayMedium,
                color = colors.textPrimary
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("OdkanLogs", AgentLogger.exportAsText()))
                        Toast.makeText(context, context.getString(R.string.logs_copied_toast), Toast.LENGTH_SHORT).show()
                    },
                    enabled = logs.isNotEmpty(),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceSubtle)
                ) {
                    Icon(
                        imageVector = OdkanIcons.Copy,
                        contentDescription = stringResource(id = R.string.logs_copy),
                        tint = if (logs.isNotEmpty()) colors.accentPrimary else colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = {
                        try {
                            val text = AgentLogger.exportAsText()
                            val shareIntent = try {
                                val outFile = File(context.cacheDir, "odkan_logs.txt")
                                outFile.writeText(text, Charsets.UTF_8)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    outFile
                                )
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Odkan Logs")
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            } catch (_: Exception) {
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Odkan Logs")
                                    putExtra(Intent.EXTRA_TEXT, text.take(100_000))
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            }
                            val chooser = Intent.createChooser(shareIntent, null).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(chooser)
                        } catch (e: Exception) {
                            Toast.makeText(context, e.localizedMessage ?: "Share failed", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = logs.isNotEmpty(),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceSubtle)
                ) {
                    Icon(
                        imageVector = OdkanIcons.Send,
                        contentDescription = "Share",
                        tint = if (logs.isNotEmpty()) colors.accentPrimary else colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = { AgentLogger.clear() },
                    enabled = logs.isNotEmpty(),
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceSubtle)
                ) {
                    Icon(
                        imageVector = OdkanIcons.Delete,
                        contentDescription = stringResource(id = R.string.logs_clear),
                        tint = if (logs.isNotEmpty()) colors.textSecondary else colors.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = OdkanIcons.TriageFilter,
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = stringResource(id = R.string.logs_empty),
                        style = typography.bodyLarge,
                        color = colors.textSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    LogEntryCard(entry = entry)
                }
            }
        }
    }
}

@Composable
private fun LogEntryCard(entry: AgentLogEntry) {
    val colors = OdkanTheme.colors
    val typography = OdkanTheme.typography
    var expanded by remember { mutableStateOf(entry.category == LogCategory.ERROR || entry.category == LogCategory.LLM_RES) }

    val (badgeFg, badgeBg) = when (entry.category) {
        LogCategory.SESSION -> colors.statusReady to colors.statusReadyBg
        LogCategory.LLM_REQ -> colors.accentPrimary to colors.surfaceSelected
        LogCategory.LLM_RES -> colors.accentPrimary to colors.surfaceSelected
        LogCategory.TOOL -> colors.accentWarm to colors.statusAttentionBg
        LogCategory.ERROR -> colors.statusError to colors.statusErrorBg
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surfacePrimary)
            .clickable { expanded = !expanded }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = entry.category.name,
                        style = typography.labelMicro.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = badgeFg
                    )
                }
                Text(
                    text = entry.timestamp,
                    style = typography.labelMicro,
                    color = colors.textTertiary
                )
            }

            if (entry.durationMs != null) {
                Text(
                    text = "${entry.durationMs} ms",
                    style = typography.labelMicro.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accentPrimary
                )
            }
        }

        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = entry.title,
                    style = typography.bodyLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    color = colors.textPrimary
                )

                if (expanded && entry.detail.isNotBlank()) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = entry.detail,
                        style = typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
                        color = colors.textSecondary
                    )
                }
            }
        }
    }
}
