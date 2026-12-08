package com.naos.pikminbee.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naos.pikminbee.health.VirtualStridePolicy
import java.util.Locale

@Composable
fun VirtualStrideEditor(
    strideMetres: Double,
    onApply: (Double) -> Unit,
    muted: Color,
) {
    var cmText by rememberSaveable(strideMetres) {
        mutableStateOf(String.format(Locale.US, "%.1f", strideMetres * 100.0)
            .removeSuffix(".0"))
    }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val metres = cmText.trim().replace(',', '.').toDoubleOrNull()?.div(100.0) ?: Double.NaN
    val valid = VirtualStridePolicy.valid(metres)
    val canSave = valid && kotlin.math.abs(metres - strideMetres) > 0.000001
    val min = (VirtualStridePolicy.MIN_METRES * 100).toInt()
    val max = (VirtualStridePolicy.MAX_METRES * 100).toInt()
    val hint = when {
        valid && submitted -> "已儲存，下次行走生效"
        valid || cmText.isBlank() -> "範圍 $min–$max 公分"
        !metres.isFinite() -> "請輸入 $min–$max 之間的數字"
        metres < VirtualStridePolicy.MIN_METRES -> "最短 $min 公分，請調高"
        else -> "最長 $max 公分，請調低"
    }
    fun saveStride() {
        if (!canSave) return
        submitted = true
        onApply(metres)
        focusManager.clearFocus()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = cmText,
            onValueChange = {
                cmText = it
                submitted = false
            },
            isError = !valid && cmText.isNotBlank(),
            supportingText = {
                Text(
                    hint,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            },
            singleLine = true,
            label = { Text("步幅（公分）") },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { saveStride() }),
            modifier = Modifier.weight(1f),
        )
        Button(enabled = canSave, onClick = ::saveStride) { Text("儲存") }
    }
    Text("只影響下一次虛擬行走的估計步數；已記錄的歷史步數不會重算，也不是感測器實測。",
        color = muted, fontSize = 11.sp)
}
