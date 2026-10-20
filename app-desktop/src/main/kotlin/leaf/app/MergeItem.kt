package leaf.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import leaf.pdf.RangeResult
import leaf.pdf.parsePageRange
import java.io.File

/** One file in the Merge list: which pages to take is typed as a range ("" means all pages). */
class MergeItem(val id: Int, val file: File, val pageCount: Int) {
    var range by mutableStateOf("")
    val result: RangeResult get() = parsePageRange(range, pageCount)
    /** How many pages this file adds, or null while the range is not valid. */
    val pages: Int? get() = (result as? RangeResult.Pages)?.pages?.size
    val problem: String? get() = (result as? RangeResult.Problem)?.message
}
