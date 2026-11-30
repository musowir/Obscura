package com.obscura.gallery.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.obscura.gallery.data.model.VaultSession
import com.obscura.gallery.ui.theme.BorderActive
import com.obscura.gallery.ui.theme.BorderDanger
import com.obscura.gallery.ui.theme.BorderSubsurface
import com.obscura.gallery.ui.theme.CyberEmerald
import com.obscura.gallery.ui.theme.ObsidianBase
import com.obscura.gallery.ui.theme.PhosphorAmber
import com.obscura.gallery.ui.theme.SurfaceContainerLowest
import com.obscura.gallery.ui.theme.ThermalCrimson
import com.obscura.gallery.ui.theme.TitaniumMuted
import com.obscura.gallery.ui.theme.TitaniumSmoke

/**
 * Top App Bar featuring real-time cryptographic status pill and quick actions.
 */
@Composable
fun ObscuraTopAppBar(
    title: String,
    onLockClick: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {}
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ObsidianBase
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TitaniumSmoke,
                    letterSpacing = (-0.5).sp
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    val isDecoy = VaultSession.isDecoyMode.value
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = SurfaceContainerLowest,
                        border = BorderStroke(
                            1.dp,
                            if (isDecoy) BorderDanger else BorderSubsurface
                        )
                    ) {
                        Text(
                            text = if (isDecoy) "DECOY MODE" else "AES-256-GCM • OFFLINE",
                            fontSize = 9.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = if (isDecoy) ThermalCrimson else CyberEmerald,
                            letterSpacing = 0.5.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                actions()

                Spacer(modifier = Modifier.width(6.dp))

                TextButton(
                    onClick = onLockClick
                ) {
                    Text(
                        text = "LOCK",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = PhosphorAmber
                    )
                }
            }
        }
    }
}
