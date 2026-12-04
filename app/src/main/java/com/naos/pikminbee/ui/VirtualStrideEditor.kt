package com.naos.pikminbee.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
    var cmText by remember(strideMetres) {
        mutableStateOf(String.format(Locale.US, "%.1f", strideMetres * 100.0)
            .removeSuffix(".0"))
    }
    var edited by remember(strideMetres) { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val metres = cmText.toDoubleOrNull()?.div(100.0) ?: Double.NaN
    val invalid = !VirtualStridePolicy.valid(metres)
    Text("虛擬估計步幅（公分）", fontSize = 14.sp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = cmText, onValueChange = { cmText = it; edited = true; submitted = false },
            isError = edited && invalid,
            supportingText = if ((edited && invalid) || submitted) ({
                Text(
                    if (invalid) "步幅須介於 40–120 公分" else "已設定，下一次行走生效",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }) else null,
            singleLine = true,
            label = { Text("40–120 cm") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.weight(1f),
        )
        Button(enabled = !invalid && kotlin.math.abs(metres - strideMetres) > 0.000001, onClick = {
            submitted = true
            if (!invalid) onApply(metres)
        }) { Text("儲存") }
    }
    Text("只影響下一次虛擬行走的估計步數；已記錄的歷史步數不會重算，也不是感測器實測。",
        color = muted, fontSize = 11.sp)
}
