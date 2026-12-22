package com.naos.pikminbee.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Local UI roles and geometry; canonical Naos palette and map rendering stay unchanged. */
internal object BeeUiTokens {
    val touchTarget = 48.dp
    val groupRadius = 16.dp
    val groupPadding = 12.dp
    val rowSpacing = 10.dp
    val secondarySize = 12.sp

    /** No duplicate count until an actual filter is active. */
    fun filteredCountLabel(total: Int, visible: Int, filtered: Boolean): String? =
        if (filtered) "搜尋結果：$visible / $total 筆" else null
}

@Composable
internal fun BeeUiCard(
    palette: NaosPalette,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(BeeUiTokens.groupRadius),
        color = palette.surface,
        content = content,
    )
}

/** The row is one semantic action. The trailing chevron indicates navigation, not a switch. */
@Composable
internal fun BeeNavigationRow(
    title: String,
    glyph: NaosActionGlyph,
    value: String,
    palette: NaosPalette,
    secondary: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = BeeUiTokens.touchTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(BeeUiTokens.rowSpacing),
    ) {
        NaosActionIcon(glyph, palette.ink)
        Text(title, color = palette.ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (value.isNotBlank()) {
            Text(value, color = secondary, fontSize = BeeUiTokens.secondarySize,
                modifier = Modifier.widthIn(max = 120.dp))
        }
        Text("›", color = secondary, fontSize = 23.sp)
    }
}

/** One accessible switch target, preserving the owner's callback and checked state. */
@Composable
internal fun BeeToggleRow(
    title: String,
    checked: Boolean,
    palette: NaosPalette,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = BeeUiTokens.touchTarget)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), color = palette.ink)
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A consistently named 48dp icon target; Material retains its focus, ripple and disabled semantics. */
@Composable
internal fun BeeIconButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    state: String? = null,
    outlined: Boolean = false,
    content: @Composable () -> Unit,
) {
    val target = modifier.size(BeeUiTokens.touchTarget).semantics {
        contentDescription = label
        state?.let { stateDescription = it }
    }
    if (outlined) {
        OutlinedIconButton(onClick = onClick, modifier = target, enabled = enabled, content = content)
    } else {
        IconButton(onClick = onClick, modifier = target, enabled = enabled, content = content)
    }
}

/** Explicit text remains available for confirmation, cancellation and destructive actions. */
@Composable
internal fun BeeTextAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = BeeUiTokens.touchTarget),
        colors = if (destructive) ButtonDefaults.textButtonColors(
            contentColor = MaterialTheme.colorScheme.error,
        ) else ButtonDefaults.textButtonColors(),
    ) {
        Text(label)
    }
}

@Composable
internal fun BeeSectionLabel(title: String, secondary: androidx.compose.ui.graphics.Color) {
    Text(title, fontSize = BeeUiTokens.secondarySize, fontWeight = FontWeight.SemiBold,
        color = secondary, modifier = Modifier.padding(horizontal = 4.dp))
}
