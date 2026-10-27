package leaf.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import leaf.ui.components.Txt
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafRadius
import leaf.ui.theme.LeafSpace

/**
 * Words Leaf uses that not everyone knows, each with one plain sentence (F079). A term that has to be shown as a bare word goes
 * through [HintedTerm], which underlines it and shows the sentence on hover (not on keyboard focus yet). Terms already explained next to
 * where they appear (the option help lines) are listed too, so the wording stays in one place and a test can check it.
 */
object Jargon {
    val terms: Map<String, String> = linkedMapOf(
        "Redact" to "Black out private details so nobody can read or copy them, even in another program.",
        "Owner password" to "A password that controls what people may do with a file, such as print or copy. It is not the one that opens it.",
        "Bookmarks" to "A clickable list of headings, shown beside the pages, that jumps to a place in the file.",
        "OCR" to "Software that reads the words in a picture of a page so they can be searched and copied. Leaf calls this Scan to text.",
        "PNG" to "A picture file that keeps every detail exactly. Files are bigger.",
        "JPG" to "A picture file that is smaller, with tiny blurs around sharp text. Good for photos.",
    )

    /** The sentence for [term], or null when Leaf has none. */
    fun explain(term: String): String? = terms[term]
}

/** A jargon [term] (or [text] standing for it) underlined, with its one-line explanation as a tooltip. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HintedTerm(term: String, modifier: Modifier = Modifier, text: String = term, style: TextStyle = Leaf.type.label, color: Color = Leaf.colors.text) {
    val c = Leaf.colors
    val explanation = Jargon.explain(term)
    if (explanation == null) { Txt(text, style, color, modifier); return }
    val shape = RoundedCornerShape(LeafRadius.sm.dp)
    TooltipArea(
        tooltip = {
            Box(Modifier.widthIn(max = 280.dp).shadow(2.dp, shape).background(c.surface, shape).border(1.dp, c.border, shape).padding(horizontal = LeafSpace.s3.dp, vertical = LeafSpace.s2.dp)) {
                Txt(explanation, Leaf.type.caption)
            }
        },
        delayMillis = 300,
    ) { Txt(text, style.copy(textDecoration = TextDecoration.Underline), color, modifier) }
}
