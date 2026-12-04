package com.naos.pikminbee.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.naos.pikminbee.data.AppPreferences
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naos.pikminbee.domain.WalkSpeedMode
import com.naos.pikminbee.domain.WalkSpeedProfile

/** Compact extension of the existing map-sheet speed chips; no separate GPS controller. */
@Composable
fun WalkSpeedAdvancedControls(
    profile: WalkSpeedProfile,
    onSelected: (WalkSpeedProfile) -> Unit,
    foreground: Color,
    muted: Color,
) {
    val context = LocalContext.current
    val savedOptions = remember(context) { AppPreferences(context) }
    var editingMode by remember { mutableStateOf<WalkSpeedMode?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = profile.mode == WalkSpeedMode.FIXED,
                onClick = { editingMode = WalkSpeedMode.FIXED },
                label = { Text("自訂速度", fontSize = 12.sp) },
            )
            FilterChip(
                selected = profile.mode == WalkSpeedMode.RANGE,
                onClick = { editingMode = WalkSpeedMode.RANGE },
                label = { Text("速度區間", fontSize = 12.sp) },
            )
        }
        if (profile.mode != WalkSpeedMode.PRESET) {
            Text("目前選擇：" + profile.display, color = foreground, fontSize = 12.sp)
        }
    }
    val selectedMode = editingMode ?: return
    var fixedText by remember(profile) {
        mutableStateOf(WalkSpeedProfile.number(
            if (profile.mode == WalkSpeedMode.FIXED) profile.fixedKmh
            else savedOptions.lastCustomSpeedKmh()))
    }
    var minText by remember(profile) {
        mutableStateOf(WalkSpeedProfile.number(
            if (profile.mode == WalkSpeedMode.RANGE) profile.minKmh
            else savedOptions.lastRangeMinKmh()))
    }
    var maxText by remember(profile) {
        mutableStateOf(WalkSpeedProfile.number(
            if (profile.mode == WalkSpeedMode.RANGE) profile.maxKmh
            else savedOptions.lastRangeMaxKmh()))
    }
    var inputError by remember(profile, selectedMode, fixedText, minText, maxText) {
        mutableStateOf<String?>(null)
    }
    fun applySpeed(next: WalkSpeedProfile) {
        onSelected(next)
        editingMode = null
    }
    AlertDialog(
        onDismissRequest = { editingMode = null },
        title = { Text(if (selectedMode == WalkSpeedMode.FIXED) "自訂速度" else "速度區間") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selectedMode == WalkSpeedMode.FIXED) {
                    OutlinedTextField(
                        value = fixedText,
                        onValueChange = { fixedText = it },
                        label = { Text("速度（km/h）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = minText, onValueChange = { minText = it },
                            label = { Text("最低 km/h") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = maxText, onValueChange = { maxText = it },
                            label = { Text("最高 km/h") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(if (selectedMode == WalkSpeedMode.FIXED) "0.8–20 km/h，可在行走中調整。"
                    else "0.8–20 km/h，每到下一個路段會在區間內選取速度。",
                    color = muted, fontSize = 11.sp)
                inputError?.let { error ->
                    Text(error, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        },
        dismissButton = { TextButton(onClick = { editingMode = null }) { Text("取消") } },
        confirmButton = {
            TextButton(onClick = {
                val bounds = WalkSpeedProfile.MIN_KMH..WalkSpeedProfile.MAX_KMH
                if (selectedMode == WalkSpeedMode.FIXED) {
                    val speed = fixedText.toDoubleOrNull()
                    if (speed == null || speed !in bounds) inputError = "請輸入 0.8–20 km/h 的速度"
                    else applySpeed(WalkSpeedProfile.fixed(speed, profile.preset))
                } else {
                    val low = minText.toDoubleOrNull()
                    val high = maxText.toDoubleOrNull()
                    when {
                        low == null || low !in bounds -> inputError = "最低速度須介於 0.8–20 km/h"
                        high == null || high !in bounds -> inputError = "最高速度須介於 0.8–20 km/h"
                        low >= high -> inputError = "最低速度必須小於最高速度"
                        else -> applySpeed(WalkSpeedProfile.range(low, high, profile.preset))
                    }
                }
            }) { Text("套用速度") }
        },
    )
}
