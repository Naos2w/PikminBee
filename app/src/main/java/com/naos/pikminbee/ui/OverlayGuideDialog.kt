package com.naos.pikminbee.ui

import android.widget.ImageView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** First-use, replayable three-step explanation; no automatic GPS action. */
@Composable
fun OverlayGuideDialog(onFinished: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val configuration = LocalConfiguration.current
    val bodyHeight = minOf(300f * configuration.fontScale, configuration.screenHeightDp * 0.47f).dp
    val title = listOf("行走控制", "定位與速度", "其他快捷功能")
    val description = listOf(
        "開始、暫停及繼續共用一個按鈕。停止只停止路線，保留目前模擬位置。",
        "亮起的圖示代表目前模式；真實定位是否就緒請看地圖。",
        "Wi-Fi 可查看電腦遙控狀態；地圖會開啟主 App，關閉浮窗不會停止路線。",
    )
    val icons = listOf(
        listOf(OverlayGlyph.PLAY to "開始／暫停", OverlayGlyph.STOP to "停止"),
        listOf(OverlayGlyph.REAL to "真實 GPS：停止模擬與行走",
            OverlayGlyph.VIRTUAL to "虛擬 GPS：恢復上次位置，不會自動行走；沒有紀錄時先選點",
            OverlayGlyph.SPEED to "展開速度設定"),
        listOf(OverlayGlyph.WIFI to "Wi-Fi 控制", OverlayGlyph.MAP to "主 App",
            OverlayGlyph.CLOSE to "關閉浮窗"),
    )
    val p = LocalNaosVisualState.current.palette
    AlertDialog(
        onDismissRequest = onFinished,
        title = { Text("懸浮控制教學") },
        text = {
            Box(Modifier.fillMaxWidth().height(bodyHeight).clipToBounds()) {
                AnimatedContent(
                    targetState = page,
                    modifier = Modifier.matchParentSize(),
                    transitionSpec = {
                        val direction = if (targetState > initialState) 1 else -1
                        (slideInHorizontally(tween(NaosDesignSystem.FAST_MS)) { direction * it } togetherWith
                            slideOutHorizontally(tween(NaosDesignSystem.FAST_MS)) { -direction * it })
                            .using(null)
                    },
                    label = "guidePage",
                ) { shownPage ->
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(13.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(title[shownPage], modifier = Modifier.weight(1f))
                            Text("${shownPage + 1}/${title.size}", fontSize = 12.sp, color = p.readableSecondary)
                        }
                        Text(description[shownPage], fontSize = 13.sp)
                        icons[shownPage].forEach { (glyph, label) ->
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()) {
                                AndroidView(
                                    factory = { context ->
                                        ImageView(context).apply {
                                            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                        }
                                    },
                                    update = { view -> view.setImageDrawable(NaosOverlayActionIcon(glyph,
                                        p.ink.toArgb(), (24 * view.resources.displayMetrics.density).toInt())) },
                                    modifier = Modifier.size(30.dp),
                                )
                                Text(label, fontSize = 14.sp)
                            }
                        }
                        if (shownPage == 0) Text("拖曳小蜜蜂可移動位置，長按圖示可查看名稱。",
                            fontSize = 12.sp, color = p.readableSecondary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (page == 2) onFinished() else page++ }) {
                Text(if (page == 2) "完成" else "下一步")
            }
        },
        dismissButton = {
            TextButton(onClick = { if (page == 0) onFinished() else page-- }) {
                Text(if (page == 0) "略過" else "上一步")
            }
        },
    )
}
