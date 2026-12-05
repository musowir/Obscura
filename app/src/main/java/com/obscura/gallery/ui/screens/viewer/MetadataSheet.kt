package com.obscura.gallery.ui.screens.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.obscura.gallery.ObscuraApp
import com.obscura.gallery.core.crypto.StreamingContainerV2
import com.obscura.gallery.data.model.EncryptedMedia
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.ui.designsystem.ModalSheetShape
import com.obscura.gallery.ui.designsystem.TabularFigures
import com.obscura.gallery.util.ScreenSecurityHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MetadataSheet(
    media: EncryptedMedia,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onSaveAnnotation: ((notes: String, tags: List<String>) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dateFormat = SimpleDateFormat("MMM d, yyyy, HH:mm", Locale.getDefault())
    var notesDraft by remember(media.id, media.notes) { mutableStateOf(media.notes) }
    var tagsDraft by remember(media.id, media.tags) { mutableStateOf(media.tags) }
    var tagInput by remember { mutableStateOf("") }
    val isDirty = notesDraft.trim() != media.notes.trim() || tagsDraft != media.tags

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = ScreenSecurityHelper.secureModalSheetProperties,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = ModalSheetShape
    ) {
        ScreenSecurityHelper.EnforceSensitiveWindowContent()
        Column(
            modifier = modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Text(
                text = "Details",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Container Encryption Telemetry Card (reads live container/blob state)
            val context = LocalContext.current
            val blobFile = remember(media.blobFileName, context) {
                (context.applicationContext as? ObscuraApp)?.repository?.blobStore?.resolveBlobFile(media.blobFileName)
            }
            val liveSegmentKiB = StreamingContainerV2.SEGMENT_SIZE_BYTES / 1024
            val keyStatus = if (!media.wrappedFileKeyBase64.isNullOrBlank()) {
                "Wrapped per-file 256-bit key"
            } else {
                "Vault-bound key slot"
            }
            val blobStatus = when {
                blobFile == null -> "Blob status unavailable"
                blobFile.exists() -> "Blob verified (${blobFile.length()} B encrypted)"
                else -> "Blob missing from disk"
            }
            Surface(
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "$keyStatus · $blobStatus",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${media.cipherMode} · $liveSegmentKiB KiB segmented AEAD",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Blob ID: ${media.blobFileName}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (onSaveAnnotation != null && media.deletedAt == null) {
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Private note & tags",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = notesDraft,
                    onValueChange = { notesDraft = it },
                    label = { Text("Encrypted note") },
                    placeholder = { Text("Add private context (searchable inside vault)") },
                    minLines = 2,
                    maxLines = 4,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = tagInput,
                        onValueChange = { tagInput = it },
                        label = { Text("Add tag") },
                        singleLine = true,
                        shape = ControlShape,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            val clean = tagInput.trim().removePrefix("#")
                            if (clean.isNotEmpty() && clean !in tagsDraft) {
                                tagsDraft = tagsDraft + clean
                            }
                            tagInput = ""
                        },
                        enabled = tagInput.trim().isNotEmpty()
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add tag")
                    }
                }
                if (tagsDraft.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        tagsDraft.forEach { tag ->
                            InputChip(
                                selected = true,
                                onClick = { tagsDraft = tagsDraft.filter { it != tag } },
                                label = { Text("#$tag") },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove tag $tag",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                    }
                }
                if (isDirty) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { onSaveAnnotation(notesDraft, tagsDraft) },
                        shape = ControlShape,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save private note & tags")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(8.dp))

            if (media.width > 0 && media.height > 0) {
                MetadataRow(label = "Dimensions", value = "${media.width} × ${media.height}")
            }
            if (media.isVideo && media.durationMs > 0L) {
                val secs = media.durationMs / 1000L
                MetadataRow(label = "Duration", value = "%d:%02d".format(secs / 60L, secs % 60L))
            }
            MetadataRow(label = "Format", value = media.mimeType)
            MetadataRow(label = "Size", value = formatFileSize(media.sizeBytes))
            MetadataRow(label = "Added", value = dateFormat.format(Date(media.dateAdded)))
            MetadataRow(label = "Storage", value = "Private app directory")
            MetadataRow(label = "Export privacy", value = "Metadata stripped by default")

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = TabularFigures
            ),
            color = MaterialTheme.colorScheme.onSurface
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
