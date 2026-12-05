package com.obscura.gallery.util

import android.os.Build
import android.view.View
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

/**
 * Centralises window exposure protections (FLAG_SECURE on dialogs/sheets and API 34+
 * accessibility-data-sensitive view markings) per Workstream A (A7).
 */
object ScreenSecurityHelper {

    val secureDialogProperties: DialogProperties = DialogProperties(
        securePolicy = SecureFlagPolicy.SecureOn
    )

    @OptIn(ExperimentalMaterial3Api::class)
    val secureModalSheetProperties: ModalBottomSheetProperties = ModalBottomSheetProperties(
        securePolicy = SecureFlagPolicy.SecureOn,
        shouldDismissOnBackPress = true
    )

    fun markAccessibilitySensitive(view: View?) {
        if (view != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            view.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        }
    }

    @Composable
    fun EnforceSensitiveWindowContent() {
        val view = LocalView.current
        LaunchedEffect(view) {
            markAccessibilitySensitive(view)
            var p = view.parent
            while (p is View) {
                markAccessibilitySensitive(p)
                p = p.parent
            }
        }
    }
}
