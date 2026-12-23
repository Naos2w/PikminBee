package com.naos.pikminbee.ui

import android.content.res.Configuration
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberStandardBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collect

internal object VisualSheetPolicy {
    fun canExperiment(debug: Boolean, nativeRequired: Boolean, uat: Boolean = false) =
        debug && !nativeRequired && !uat

    fun useSameWindow(preferred: Boolean, canExperiment: Boolean) =
        preferred && canExperiment
}

/** The original modal is required when assistive services or a hardware keyboard are active. */
@Composable
internal fun rememberNativeVisualSheetRequired(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var accessibility by remember(manager) { mutableStateOf(manager?.isEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.AccessibilityStateChangeListener { accessibility = it }
        manager?.addAccessibilityStateChangeListener(listener)
        accessibility = manager?.isEnabled == true
        onDispose { manager?.removeAccessibilityStateChangeListener(listener) }
    }
    val hardwareKeyboard = LocalConfiguration.current.keyboard != Configuration.KEYBOARD_NOKEYS
    return accessibility || hardwareKeyboard
}

/**
 * Visual-only, reversible experiment. Native remains the default.
 * Both paths receive the same content and callbacks. Switching closes the
 * current session; the next opening uses the selected renderer.
 * Same-window mode is not a production modal-equivalence claim.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExperimentalVisualSheet(
    sameWindow: Boolean,
    allowSwitch: Boolean,
    onSwitch: () -> Unit,
    onDismissRequest: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    val dragHandle: @Composable () -> Unit = {
        if (allowSwitch) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BottomSheetDefaults.DragHandle()
                TextButton(onClick = onSwitch) {
                    Text(if (sameWindow) "關閉並切回原生面板" else "關閉並試用同視窗面板")
                }
            }
        } else {
            BottomSheetDefaults.DragHandle()
        }
    }
    if (!sameWindow) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = containerColor,
            contentColor = contentColor,
            shape = shape,
            dragHandle = dragHandle,
            content = content,
        )
        return
    }

    val sheet = rememberStandardBottomSheetState(
        initialValue = SheetValue.Expanded,
        skipHiddenState = false,
    )
    val scaffold = rememberBottomSheetScaffoldState(bottomSheetState = sheet)
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    LaunchedEffect(sheet) {
        snapshotFlow { sheet.currentValue }.collect { value ->
            if (value != SheetValue.Expanded) latestDismiss()
        }
    }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BackHandler(enabled = !imeVisible, onBack = onDismissRequest)
    val scrim = Color.Black.copy(alpha = 0.32f)
    Box(Modifier.fillMaxSize().background(scrim).clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onDismissRequest,
    ))
    BottomSheetScaffold(
        modifier = Modifier.fillMaxSize().navigationBarsPadding().imePadding(),
        scaffoldState = scaffold,
        sheetContent = content,
        sheetPeekHeight = 0.dp,
        sheetContainerColor = containerColor,
        sheetContentColor = contentColor,
        sheetShape = shape,
        sheetTonalElevation = 0.dp,
        sheetDragHandle = dragHandle,
        containerColor = Color.Transparent,
    ) {
        // Transparent hit target prevents interactions with the background.
        Box(Modifier.fillMaxSize().clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onDismissRequest,
        ))
    }
}
