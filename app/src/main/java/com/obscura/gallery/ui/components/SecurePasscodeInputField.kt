package com.obscura.gallery.ui.components

import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.method.PasswordTransformationMethod
import android.util.TypedValue
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.obscura.gallery.crypto.SecureMemory
import com.obscura.gallery.ui.designsystem.ControlShape
import com.obscura.gallery.util.ScreenSecurityHelper
import java.util.Arrays

/**
 * Mutable, wipeable character buffer for passcodes and recovery keys.
 * Never allocates immutable String objects and overwrites backing storage with zeroes on clear (A7).
 */
class SecureSecretBuffer(private val maxCapacity: Int = 64) {

    private val chars = CharArray(maxCapacity)
    var length: Int by mutableIntStateOf(0)
        private set

    fun syncFromEditable(editable: Editable?) {
        Arrays.fill(chars, '\u0000')
        if (editable == null) {
            length = 0
            return
        }
        val count = editable.length.coerceAtMost(maxCapacity)
        if (count > 0) {
            editable.getChars(0, count, chars, 0)
        }
        length = count
    }

    fun setFromChars(input: CharArray) {
        Arrays.fill(chars, '\u0000')
        val count = input.size.coerceAtMost(maxCapacity)
        System.arraycopy(input, 0, chars, 0, count)
        length = count
    }

    fun copyToCharArray(): CharArray = chars.copyOf(length)

    fun contentEquals(other: SecureSecretBuffer): Boolean {
        if (length != other.length) return false
        var diff = 0
        for (i in 0 until length) {
            diff = diff or (chars[i].code xor other.chars[i].code)
        }
        return diff == 0
    }

    fun clear(editable: Editable? = null) {
        SecureMemory.wipe(chars)
        length = 0
        if (editable != null && editable.isNotEmpty()) {
            // Overwrite underlying SpannableStringBuilder characters before removing span
            val zeroes = CharArray(editable.length) { '0' }
            editable.replace(0, editable.length, String(zeroes))
            Arrays.fill(zeroes, '\u0000')
            editable.clear()
        }
    }
}

class SecureSecretInputHandle(val maxCapacity: Int = 64) {
    val buffer = SecureSecretBuffer(maxCapacity)
    internal var editableRef: Editable? = null

    val length: Int get() = buffer.length

    fun extractChars(): CharArray = buffer.copyToCharArray()

    fun contentEquals(other: SecureSecretInputHandle): Boolean = buffer.contentEquals(other.buffer)

    fun clear() {
        buffer.clear(editableRef)
    }
}

@Composable
fun rememberSecureSecretInputHandle(maxCapacity: Int = 64): SecureSecretInputHandle {
    val handle = remember(maxCapacity) { SecureSecretInputHandle(maxCapacity) }
    DisposableEffect(handle) {
        onDispose { handle.clear() }
    }
    return handle
}

/**
 * Passcode/secret input backed natively by Android [EditText] + mutable [SecureSecretBuffer]:
 * - Zero Compose String state
 * - Keyboard learning disabled ([EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING])
 * - API 34+ `ACCESSIBILITY_DATA_SENSITIVE_YES` applied directly to the View
 */
@Composable
fun SecurePasscodeInputField(
    handle: SecureSecretInputHandle,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maskInput: Boolean = true,
    imeAction: Int = EditorInfo.IME_ACTION_DONE,
    onDone: (() -> Unit)? = null
) {
    val textColorArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val hintColorArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()

    Surface(
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { ctx ->
                    EditText(ctx).apply {
                        background = null
                        setPadding(0, 8, 0, 4)
                        setTextColor(textColorArgb)
                        setHintTextColor(hintColorArgb)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        isSingleLine = true
                        filters = arrayOf(InputFilter.LengthFilter(handle.maxCapacity))
                        imeOptions = imeAction or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        inputType = if (maskInput) {
                            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                        } else {
                            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        }
                        if (maskInput) {
                            transformationMethod = PasswordTransformationMethod.getInstance()
                        }
                        ScreenSecurityHelper.markAccessibilitySensitive(this)
                        handle.editableRef = editableText
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                            override fun afterTextChanged(s: Editable?) {
                                handle.editableRef = s
                                handle.buffer.syncFromEditable(s)
                            }
                        })
                        setOnEditorActionListener { _, actionId, event ->
                            if (actionId == EditorInfo.IME_ACTION_DONE ||
                                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                            ) {
                                onDone?.invoke()
                                true
                            } else {
                                false
                            }
                        }
                    }
                },
                update = { editText ->
                    editText.isEnabled = enabled
                    editText.setTextColor(textColorArgb)
                    if (editText.editableText.isEmpty() && handle.length > 0) {
                        handle.buffer.syncFromEditable(editText.editableText)
                    }
                }
            )
        }
    }
}
