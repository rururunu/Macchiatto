package app.macchiatto

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// Keep TLS, paths and non-default transports distinguishable in the list.
internal fun connectionAddress(endpoint: String): String = endpoint.removePrefix("tcp://")

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConnectionCard(
    name: String,
    endpoint: String,
    selected: Boolean,
    state: String,
    onSelect: () -> Unit,
    onEdit: () -> Unit
) {
    val colors = ink
    val strings = tr
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    var editFocused by remember { mutableStateOf(false) }
    val reveal = hovered || editFocused || focused
    val editAlpha by animateFloatAsState(if (reveal) 1f else 0f, motion())
    val address = remember(endpoint) { connectionAddress(endpoint) }
    val status = when (state) {
        "online" -> colors.ok
        "connecting", "retry" -> colors.warn
        "failed" -> colors.fail
        else -> colors.muted.copy(.62f)
    }
    val statusLabel = strings(state)
    val edge by animateColorAsState(when {
        focused -> colors.accent.copy(.5f)
        else -> Color.Transparent
    }, motion())
    val fill by animateColorAsState(when {
        selected -> colors.selection
        hovered -> colors.text.copy(.045f)
        else -> Color.Transparent
    }, motion())
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).height(56.dp)
            .surface(fill, edge, 8)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics {
                this.selected = selected
                stateDescription = statusLabel
            }
            .clickable(interaction, null, role = Role.Button, onClick = onSelect)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width(3.dp))
        ColorDot(status, 8)
        Spacer(Modifier.width(10.dp))
        TooltipArea(
            tooltip = {
                Column(Modifier.widthIn(max = 370.dp).surface(ink.card, ink.line, 8, 3).padding(10.dp, 7.dp)) {
                    Txt(name + " · " + statusLabel, 12, max = 3)
                    Txt(endpoint, 11, ink.muted, code = true, max = 6)
                }
            },
            modifier = Modifier.weight(1f), delayMillis = 750
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Txt(name, 13, colors.text, if (selected) FontWeight.SemiBold else FontWeight.Medium)
                Txt(address, 11, colors.muted, code = true)
            }
        }
        if (selected) {
            // Reserve the space so the address never reflows when the pointer enters.
            Box(Modifier.size(28.dp).alpha(editAlpha).onFocusChanged { editFocused = it.hasFocus }) {
                Tool("edit", strings("edit"), sz = 28, action = onEdit)
            }
        }
    }
}
