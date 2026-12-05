package com.obscura.gallery.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.obscura.gallery.R
import com.obscura.gallery.util.ScreenSecurityHelper

/**
 * Shared confirmation dialog offering both soft-delete (Recently deleted) and immediate
 * permanent crypto-erasure for multi-selected media items.
 */
@Composable
fun DeleteMediaSelectionDialog(
    count: Int,
    onDismiss: () -> Unit,
    onMoveToTrash: () -> Unit,
    onDeleteForever: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = ScreenSecurityHelper.secureDialogProperties,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = "Delete $count item${if (count == 1) "" else "s"}?",
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Move to Recently deleted for 30 days, or permanently erase the files and encryption keys now.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(
                    onClick = onMoveToTrash,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.action_move_to_trash))
                }
                Button(
                    onClick = onDeleteForever,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.action_delete_forever))
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
