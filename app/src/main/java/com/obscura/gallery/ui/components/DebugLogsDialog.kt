package com.obscura.gallery.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import com.obscura.gallery.ui.designsystem.ObscuraIcons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.ui.theme.DangerCoral
import com.obscura.gallery.ui.theme.HairlineBorder
import com.obscura.gallery.ui.theme.MidnightCanvas
import com.obscura.gallery.ui.theme.MidnightCard
import com.obscura.gallery.ui.theme.MidnightCardElevated
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateMuted
import com.obscura.gallery.util.DebugLogger

/**
 * Diagnostic dialog displaying in-memory trace logs with options to copy to clipboard
 * or export as a .txt file via SAF CreateDocument.
 * Exclusively active and accessible in debug builds.
 */
@Composable
fun DebugLogsDialog(
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    var logText by remember { mutableStateOf(DebugLogger.getLogs()) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val success = DebugLogger.exportToUri(context, uri)
            if (success) {
                onShowMessage("Logs exported successfully")
            } else {
                onShowMessage("Failed to export logs to file")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Debug Trace Logs",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = PearlWhite
                )
                Row {
                    IconButton(onClick = {
                        logText = DebugLogger.getLogs()
                        onShowMessage("Logs refreshed")
                    }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = PearlBlue)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(ObscuraIcons.Close, contentDescription = "Close", tint = SlateMuted, modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    color = MidnightCanvas,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp)
                ) {
                    val scrollState = rememberScrollState()
                    Box(modifier = Modifier.padding(10.dp).verticalScroll(scrollState)) {
                        Text(
                            text = logText,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = PearlWhite,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    DebugLogger.clear()
                    logText = DebugLogger.getLogs()
                    onShowMessage("Logs cleared")
                }) {
                    Text("Clear", color = DangerCoral, fontSize = 13.sp)
                }

                Row {
                    Button(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(logText))
                            onShowMessage("Logs copied to clipboard")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MidnightCard),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = PearlWhite
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy", color = PearlWhite, fontSize = 13.sp)
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Button(
                        onClick = {
                            exportLauncher.launch("obscura_debug_logs_${System.currentTimeMillis()}.txt")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PearlBlue),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MidnightCanvas
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Download",
                            color = MidnightCanvas,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        },
        dismissButton = null,
        containerColor = MidnightCardElevated,
        shape = RoundedCornerShape(16.dp)
    )
}
