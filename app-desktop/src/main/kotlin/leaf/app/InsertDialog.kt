package leaf.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import leaf.ui.components.*
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafSpace

/** F047 (and F038 when [AppState.InsertAsk.replacing] is set: which pages take the place of the chosen ones): after choosing the PDF to take pages from, which of its pages to add and where: after the chosen pages, after a page, or after every few pages. */
@Composable
fun InsertDialog(state: AppState, ask: AppState.InsertAsk) {
    val c = Leaf.colors
    val choice = state.insertChoice()
    val problem = choice.exceptionOrNull()?.message
    val n = state.active?.doc?.view?.pageCount ?: 0
    Box(Modifier.fillMaxSize().background(c.scrim), contentAlignment = Alignment.Center) {
        LeafSurfaceCard(Modifier.width(520.dp).onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { state.cancelInsert(); true } else false
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s4.dp)) {
                val out = ask.replacing
                Txt(if (out != null) "Replace pages with pages from ${ask.file.name}" else "Add pages from ${ask.file.name}", Leaf.type.title)
                Column(verticalArrangement = Arrangement.spacedBy(LeafSpace.s2.dp)) {
                    Txt("Which pages? It has ${ask.pages} page${if (ask.pages == 1) "" else "s"}. Leave this empty for all of them, or write pages like 1-3, 5.", Leaf.type.body, c.textMuted)
                    LeafTextInput(state.insertRange, { state.insertRange = it }, Modifier.width(240.dp), placeholder = "All pages")
                }
                if (out != null) {
                    val (pages, _) = choice.getOrNull() ?: (emptyList<Int>() to emptyList())
                    Txt(
                        problem ?: "${leaf.pdf.pageListText(out).replaceFirstChar { it.uppercase() }} of this file come${if (out.size == 1) "s" else ""} out, and ${pages.size} page${if (pages.size == 1) "" else "s"} from ${ask.file.name} go${if (pages.size == 1) "es" else ""} in where page ${out.first() + 1} was. This file becomes ${n - out.size + pages.size} pages. Undo with Ctrl+Z.",
                        Leaf.type.body, if (problem == null) c.text else c.textMuted,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        LeafButton("Replace the pages", { state.confirmInsert() }, kind = ButtonKind.Primary, enabled = problem == null && state.busy == null)
                        LeafButton("Cancel", { state.cancelInsert() }, kind = ButtonKind.Secondary)
                    }
                } else {
                    Txt("Where should they go?", Leaf.type.label)
                    OptionCard("After the chosen pages", if (state.active?.selection.isNullOrEmpty()) "Nothing is chosen, so they go at the end." else "Just after the last page you chose.", state.insertWhere == 0, null) { state.insertWhere = 0 }
                    OptionCard("After a page I name", "Type 0 to put them before the first page.", state.insertWhere == 1, null) { state.insertWhere = 1 }
                    if (state.insertWhere == 1) LeafTextInput(state.insertAfterPage, { state.insertAfterPage = it.filter(Char::isDigit).take(5) }, Modifier.width(120.dp), placeholder = "Page")
                    OptionCard("After every few pages", "A copy goes after page N, 2N, 3N... For example a separator sheet after every chapter of equal length.", state.insertWhere == 2, null) { state.insertWhere = 2 }
                    if (state.insertWhere == 2) LeafTextInput(state.insertEvery, { state.insertEvery = it.filter(Char::isDigit).take(4) }, Modifier.width(120.dp), placeholder = "Every")
                    val (pages, places) = choice.getOrNull() ?: (emptyList<Int>() to emptyList())
                    Txt(
                        problem ?: if (places.size == 1) "${pages.size} page${if (pages.size == 1) "" else "s"} will be added after page ${places[0]} of $n. Undo with Ctrl+Z."
                                   else "${pages.size} page${if (pages.size == 1) "" else "s"} will be added ${places.size} times. This file becomes ${n + pages.size * places.size} pages. Undo with Ctrl+Z.",
                        Leaf.type.body, if (problem == null) c.text else c.textMuted,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LeafSpace.s3.dp)) {
                        LeafButton("Add the pages", { state.confirmInsert() }, kind = ButtonKind.Primary, enabled = problem == null && state.busy == null)
                        LeafButton("Cancel", { state.cancelInsert() }, kind = ButtonKind.Secondary)
                    }
                }
            }
        }
    }
}
