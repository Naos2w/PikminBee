package com.naos.uigraphicsprobe

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

class ProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { ProbeScreen() } }
    }
}

private enum class Presentation { MODAL, INLINE }

private val PanelShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
private val RowShape = RoundedCornerShape(14.dp)
private val Scrim = Color.Black.copy(alpha = 0.32f)
private val SyntheticRows = List(100) { "Sample item %03d".format(java.util.Locale.ROOT, it + 1) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProbeScreen() {
    var presentation by remember { mutableStateOf<Presentation?>(null) }
    val close = { presentation = null }
    BackHandler(enabled = presentation == Presentation.INLINE, onBack = close)
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Both candidates use the identical measured content height, row data,
        // styling and scrim. Keep the underlying synthetic scene composed.
        val panelHeight = maxHeight * 0.68f
        val surface = MaterialTheme.colorScheme.surface
        Canvas(Modifier.fillMaxSize()) {
            for (row in 0..11) {
                for (column in 0..5) {
                    val w = size.width / 6
                    val h = size.height / 12
                    drawRect(
                        color = if ((row + column) % 2 == 0) Color(0xFFE3EBE7) else Color(0xFFD4E0DD),
                        topLeft = Offset(column * w, row * h),
                        size = Size(w + 1, h + 1),
                    )
                }
            }
        }
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("UI Graphics Probe", style = MaterialTheme.typography.headlineSmall)
            Text("Synthetic dataset · 100 items")
            Button(
                onClick = { presentation = Presentation.MODAL },
                enabled = presentation == null,
                modifier = Modifier.testTag("open_modal"),
            ) { Text("A · Separate modal window") }
            Button(
                onClick = { presentation = Presentation.INLINE },
                enabled = presentation == null,
                modifier = Modifier.testTag("open_inline"),
            ) { Text("B · Same-window panel") }
        }
        when (presentation) {
            Presentation.MODAL -> ModalBottomSheet(
                onDismissRequest = close,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                sheetMaxWidth = Dp.Unspecified,
                containerColor = surface,
                shape = PanelShape,
                scrimColor = Scrim,
                contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
                dragHandle = { BottomSheetDefaults.DragHandle() },
            ) {
                ProbePanel(panelHeight, close)
            }
            Presentation.INLINE -> {
                Box(Modifier.fillMaxSize().background(Scrim).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = close,
                ))
                // The prototype intentionally evaluates only idle rendering.
                // This is not a drop-in replacement for a production modal:
                // focus trapping, predictive back and drag dismissal differ.
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    shape = PanelShape,
                    color = surface,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BottomSheetDefaults.DragHandle()
                        ProbePanel(panelHeight, close)
                    }
                }
            }
            null -> Unit
        }
    }
}

@Composable
private fun ProbePanel(height: Dp, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().height(height).padding(horizontal = 17.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Sample collection", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose, modifier = Modifier.testTag("close_panel")) { Text("Close") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SyntheticRows, key = { it }) { label ->
                Column(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RowShape)
                        .padding(horizontal = 11.dp, vertical = 10.dp),
                ) {
                    Text(label, style = MaterialTheme.typography.titleMedium)
                    Text("Synthetic detail", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
