package leaf.app

import leaf.ui.components.focusVisible
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import leaf.ui.components.Txt
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/** Invisible hit areas over one page: a hand cursor, a tooltip saying where the link goes, and a click that follows it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PageLinkLayer(state: AppState, index: Int) {
    val doc = state.doc ?: return
    val key = "${state.revision}:$index"
    val links by produceState(state.linkCache[key] ?: emptyList(), key) {
        if (state.linkCache[key] == null) {
            value = withContext(Dispatchers.IO) { try { doc.view.links(index) } catch (e: Exception) { emptyList() } }
                .also { state.linkCache[key] = it }
        }
    }
    if (links.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        links.forEach { l ->
            val label = l.destPage?.let { "Go to page ${it + 1}" } ?: (l.uri ?: "")
            TooltipArea(
                tooltip = {
                    Box(Modifier.shadow(2.dp, RoundedCornerShape(LeafRadius.sm.dp)).background(Leaf.colors.surface, RoundedCornerShape(LeafRadius.sm.dp))
                        .border(1.dp, Leaf.colors.border, RoundedCornerShape(LeafRadius.sm.dp)).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp)) {
                        Txt(label, Leaf.type.caption)
                    }
                },
                delayMillis = 400,
                modifier = Modifier.offset(maxWidth * l.left, maxHeight * l.top),
            ) {
                Box(
                    Modifier.width(maxWidth * (l.right - l.left)).height(maxHeight * (l.bottom - l.top))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .focusVisible().clickable(role = Role.Button) { state.followLink(l) },
                )
            }
        }
    }
}
