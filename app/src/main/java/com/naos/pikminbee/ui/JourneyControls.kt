package com.naos.pikminbee.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.RouteEstimate
import com.naos.pikminbee.domain.WalkMode
import com.naos.pikminbee.domain.WalkPhase
import com.naos.pikminbee.domain.WalkSpeedPreset
import com.naos.pikminbee.domain.WalkSpeedProfile
import com.naos.pikminbee.domain.WalkSpeedMode
import com.naos.pikminbee.domain.WalkingGeometry

/**
 * Main-app editor for both types of walk.
 *
 * The map quick bar and this sheet call the same preview/confirm/playback
 * handler. Opening the sheet can never silently start a new GPS route.
 */
@Composable
fun JourneyControls(
    mode: WalkMode,
    stops: List<Coordinate>,
    draftRevision: Long,
    origin: Coordinate?,
    activeMode: WalkMode?,
    phase: WalkPhase,
    walkEstimatedSteps: Long,
    speedPreset: WalkSpeedPreset,
    speedProfile: WalkSpeedProfile,
    appliedSpeedKmh: Double = 0.0,
    onSpeedSelected: (WalkSpeedProfile) -> Unit,
    foreground: Color,
    muted: Color,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    preparedRoad: List<Coordinate>,
    previewCanStart: Boolean = preparedRoad.size >= 2,
    previewStale: Boolean = false,
    planningMessage: String = "",
    routePlanning: Boolean,
    snapMetres: Double,
    loop: Boolean,
    onLoopChange: (Boolean) -> Unit,
    onRoutePrimary: () -> Unit,
    onRouteStop: () -> Unit,
    onUseCurrentOrigin: () -> Unit = {},
    onPromoteFirstStop: (Long) -> Unit = {},
    onLocateStop: (Coordinate) -> Unit = {},
    onMoveStop: (Long, Int, Int) -> Unit = { _, _, _ -> },
    onDeleteStop: (Long, Int) -> Unit = { _, _ -> },
) {
    var confirmClear by remember(draftRevision) { mutableStateOf(false) }
    val activeWalk = phase == WalkPhase.MOVING || phase == WalkPhase.PAUSED
    val controlling = activeWalk && activeMode == mode
    val otherWalking = activeWalk && activeMode != mode
    val flower = mode == WalkMode.FLOWERS
    val hasPreview = preparedRoad.size >= 2
    val canPlan = origin != null && stops.isNotEmpty()
    val canEdit = !activeWalk && !routePlanning
    val primaryLabel = when {
        controlling && phase == WalkPhase.PAUSED -> "繼續"
        controlling -> "暫停"
        otherWalking -> "其他行走進行中"
        routePlanning -> "取消規劃"
        previewCanStart -> "開始"
        previewStale -> "重新規劃"
        else -> "規劃路線"
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        var optionsOpen by remember { mutableStateOf(false) }
        // The waypoint list and options have different content heights. Start
        // each page at its own top instead of inheriting the outgoing scroll.
        val panelScroll = key(optionsOpen) { rememberScrollState() }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(panelScroll),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (optionsOpen) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onUndo, enabled = canEdit && stops.isNotEmpty(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics { contentDescription = "撤銷最後加入的路點" },
                        colors = ButtonDefaults.textButtonColors(contentColor = foreground, disabledContentColor = muted)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NaosActionIcon(NaosActionGlyph.UNDO, LocalContentColor.current)
                            Text("撤銷")
                        }
                    }
                    TextButton(onClick = { confirmClear = true }, enabled = canEdit && stops.isNotEmpty(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            .semantics { contentDescription = "清除全部路點" },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error, disabledContentColor = muted)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NaosActionIcon(NaosActionGlyph.DELETE, LocalContentColor.current)
                            Text("清除全部")
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onUseCurrentOrigin, enabled = canEdit,
                        modifier = Modifier.weight(1f)) {
                        Text("改用目前位置為起點", fontSize = 12.sp)
                    }
                    if (!flower) TextButton(onClick = { onPromoteFirstStop(draftRevision) },
                        enabled = canEdit && stops.isNotEmpty(), modifier = Modifier.weight(1f)) {
                        Text("第一點設為起點", fontSize = 12.sp)
                    }
                }
                if (flower || mode == WalkMode.ROUTE) {
                    FilterChip(
                        selected = loop,
                        onClick = { onLoopChange(!loop) },
                        enabled = canEdit,
                        label = { Text(if (flower) "循環路線" else "循環預覽（僅查看）") },
                    )
                }
                Text(if (controlling)
                    "速度 · " + com.naos.pikminbee.domain.RouteSurfaceStatusPolicy.appliedRouteSpeedLabel(phase, appliedSpeedKmh)
                    else "速度 · " + speedProfile.display,
                    color = muted, fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WalkSpeedPreset.selectable.forEach { option ->
                        FilterChip(
                            selected = speedProfile.mode == WalkSpeedMode.PRESET &&
                                speedPreset == option,
                            onClick = { onSpeedSelected(WalkSpeedProfile.preset(option)) },
                            modifier = Modifier.weight(1f),
                            label = {
                                Text("${option.label}\n${option.kilometresPerHour} km/h",
                                    fontSize = 11.sp, lineHeight = 15.sp)
                            },
                        )
                    }
                }
                WalkSpeedAdvancedControls(
                    profile = speedProfile,
                    onSelected = onSpeedSelected,
                    foreground = foreground,
                    muted = muted,
                )

            } else {
                RouteWaypointList(
                    stops = stops,
                    origin = origin,
                    revision = draftRevision,
                    editable = canEdit,
                    foreground = foreground,
                    muted = muted,
                    onLocate = onLocateStop,
                    onMove = onMoveStop,
                    onDelete = onDeleteStop,
                )
            }
            when {
                controlling -> Text(if (phase == WalkPhase.PAUSED) "已暫停" else "行走中",
                    color = foreground, fontSize = 13.sp)
                otherWalking -> Text("先停止目前行走，才能規劃其他模式",
                    color = muted, fontSize = 12.sp)
                routePlanning -> Text("正在查詢可步行道路…",
                    color = muted, fontSize = 12.sp)
                hasPreview -> {
                    if (previewStale) Text(if (loop) "循環路線僅供預覽。" else "預覽已保留；起點不符，需重新規劃。",
                        color = Color(0xFFD59C36), fontSize = 12.sp)
                    val estimate = RouteEstimate.fromDistanceAtMps(
                        WalkingGeometry.lengthMeters(preparedRoad), speedProfile.nominalMps)
                    Text("預覽完成 · ${estimate.distanceLabel} · 約 ${estimate.durationLabel}" +
                        if (speedProfile.mode == WalkSpeedMode.RANGE) "（區間均速估計）" else "",
                        color = foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (snapMetres > 40.0) {
                        Text("注意：路點最多偏離可步行道路約 ${snapMetres.toInt()} 公尺，開始前須確認",
                            color = Color(0xFFD59C36), fontSize = 12.sp)
                    }
                }
                else -> Text("先選路點並預覽，不會自動移動定位。",
                    color = muted, fontSize = 12.sp)
            }
            if (!activeWalk && planningMessage.contains("失敗"))
                Text(planningMessage, color = Color(BeeActionColors.STOP_RED), fontSize = 12.sp)
            if (controlling || (phase == WalkPhase.PARKED &&
                    activeMode == mode && walkEstimatedSteps > 0L)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NaosActionIcon(NaosActionGlyph.STEPS, foreground)
                    Text("本次估算 ${walkEstimatedSteps} 步",
                        color = foreground, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { optionsOpen = !optionsOpen }, modifier = Modifier.weight(1f)) {
                Text(if (optionsOpen) "返回路點" else (if (controlling) com.naos.pikminbee.domain.RouteSurfaceStatusPolicy.appliedRouteSpeedLabel(phase, appliedSpeedKmh) ?: "速度待確認" else speedProfile.display) + " ⌄", maxLines = 2, fontSize = 12.sp)
            }
            Button(
                onClick = onRoutePrimary,
                enabled = controlling || (!otherWalking && (routePlanning || canPlan)),
                modifier = Modifier.weight(1.5f).height(50.dp).semantics {
                    if (controlling) contentDescription = primaryLabel
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (controlling && phase == WalkPhase.MOVING)
                        Color(BeeActionColors.PAUSE_AMBER)
                    else if (previewCanStart || controlling) Color(BeeActionColors.START_GREEN)
                    else Color(0xFF567A86),
                    contentColor = Color.White,
                    disabledContainerColor = muted.copy(alpha = .14f),
                    disabledContentColor = muted,
                ),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    NaosActionIcon(when {
                        controlling && phase == WalkPhase.MOVING -> NaosActionGlyph.PAUSE
                        controlling || previewCanStart -> NaosActionGlyph.PLAY
                        else -> NaosActionGlyph.PLAN
                    }, Color.White)
                    if (!controlling) Text(primaryLabel, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (controlling) Button(
                onClick = onRouteStop,
                modifier = Modifier.size(50.dp).semantics { contentDescription = "停止" },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(BeeActionColors.STOP_RED)),
            ) {
                NaosActionIcon(NaosActionGlyph.STOP, Color(BeeActionColors.ON_DANGER))
            }
        }

    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("清除全部路點？") },
        text = { Text("不會移動目前位置。") },
        confirmButton = { TextButton(enabled = canEdit, onClick = {
            confirmClear = false; onClear()
        }) { Text("清除") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } },
    )
}
