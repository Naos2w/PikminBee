package com.naos.pikminbee.ui

import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationCompat
import com.naos.pikminbee.domain.Coordinate
import com.naos.pikminbee.domain.WalkingGeometry
import com.naos.pikminbee.location.GpsTestReport
import com.naos.pikminbee.location.GpsTestReports
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GpsTestReportPanel(muted: Color) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "收起定位回報" else "檢視定位回報")
    }
    if (!expanded) return

    val status by GpsTestReports.status.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var systemResult by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    when (val report = status) {
        GpsTestReport.Idle -> Text("目前尚無測試定位回報", color = muted, fontSize = 12.sp)
        GpsTestReport.WriteFailed -> Text("Android 拒絕寫入測試定位", color = muted, fontSize = 12.sp)
        is GpsTestReport.Accepted -> {
            val time = remember(report.atMillis) { DateFormat.getTimeInstance().format(Date(report.atMillis)) }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Android 已接受寫入 · $time", color = muted, fontSize = 12.sp)
                    Text("計畫位置  ${diagnosticCoordinate(report.planned)}", color = muted, fontSize = 12.sp)
                    Text("提交位置  ${diagnosticCoordinate(report.submitted)}", color = muted, fontSize = 12.sp)
                    Text("偏移 ${diagnosticMetres(report.offsetMetres)} 公尺 · 最大 ${diagnosticMetres(report.largestOffsetMetres)} 公尺",
                        color = muted, fontSize = 12.sp)
                }
            }
            TextButton(enabled = !reading, onClick = {
                reading = true
                scope.launch {
                    systemResult = withContext(Dispatchers.IO) {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
                            PackageManager.PERMISSION_GRANTED) return@withContext "請在系統允許精確定位後再查詢"
                        runCatching {
                            val manager = context.getSystemService(LocationManager::class.java)
                            val fix = manager?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                                ?: return@runCatching "Android 目前沒有可讀取的 GPS 回報"
                            if (!LocationCompat.isMock(fix)) return@runCatching "Android 最近的 GPS 回報未標記為測試資料"
                            val reported = Coordinate(fix.latitude, fix.longitude)
                            val delta = WalkingGeometry.distanceMeters(report.submitted, reported)
                            val observed = DateFormat.getTimeInstance().format(Date(fix.time))
                            "查詢時 Android 最近的測試回報 · $observed\n與查詢當刻的提交位置差 ${diagnosticMetres(delta)} 公尺"
                        }.getOrElse { "暫時無法讀取 Android 的 GPS 回報" }
                    }
                    reading = false
                }
            }) { Text("查詢 Android 最近回報") }
            if (systemResult.isNotBlank()) Text(systemResult, color = muted, fontSize = 12.sp)
        }
    }
}

private fun diagnosticCoordinate(point: Coordinate): String =
    "%.7f, %.7f".format(Locale.ROOT, point.latitude, point.longitude)

private fun diagnosticMetres(distance: Double): String = "%.2f".format(Locale.ROOT, distance)
