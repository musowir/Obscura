package com.obscura.gallery.ui.screens.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.ui.theme.HairlineBorder
import com.obscura.gallery.ui.theme.MidnightCard
import com.obscura.gallery.ui.theme.MidnightCardElevated
import com.obscura.gallery.ui.theme.PearlBlue
import com.obscura.gallery.ui.theme.PearlWhite
import com.obscura.gallery.ui.theme.SlateMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataSheet(
    media: EncryptedMedia,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFormat = SimpleDateFormat("MMM dd, yyyy • HH:mm:ss", Locale.getDefault())

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MidnightCardElevated,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Media & Security Telemetry",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = PearlWhite
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Security Badge
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MidnightCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "AUTHENTICATED ENCRYPTED CONTAINER",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = PearlBlue,
                            letterSpacing = 0.5.sp
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "${media.cipherMode} • 96-bit Random Nonce • 128-bit MAC",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = PearlWhite
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Blob: ${media.blobFileName}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = SlateMuted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Metadata items
            MetadataRow(label = "Resolution", value = "${media.width} × ${media.height}")
            MetadataRow(label = "MIME Type", value = media.mimeType)
            MetadataRow(label = "Blob Size", value = formatFileSize(media.sizeBytes))
            MetadataRow(label = "Date Encrypted", value = dateFormat.format(Date(media.dateAdded)))
            MetadataRow(
                label = "Filesystem Isolation",
                value = "Private App Filesystem (No MediaStore Indexing)"
            )
            MetadataRow(
                label = "Export Privacy",
                value = "EXIF GPS & Hardware Scrubbing Active"
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = SlateMuted
        )
        Text(
            text = value,
            fontSize = 13.sp,
            color = PearlWhite,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        String.format(Locale.US, "%.1f KB", kb)
    }
}
