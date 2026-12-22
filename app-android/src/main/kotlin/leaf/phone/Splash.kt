package leaf.phone

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import leaf.ui.theme.Leaf
import leaf.ui.theme.LeafMotion
import leaf.ui.theme.LeafPhoneMotion
import leaf.ui.theme.LeafSpace
import leaf.ui.theme.LeafTouch
import leaf.ui.theme.SplashFrame
import leaf.ui.theme.SplashMark
import leaf.ui.theme.splashFrame

/** The part of Android's 288 dp launch picture its icon view measures (the middle circle), in dp: from it, how big Android drew the mark. */
private const val LAUNCH_VIEW = 192f

/** The moment of the shared Windows splash where the page is fully there and its corner is about to fold: where the phone starts. */
private const val PAGE_READY = 350f
/** The moment the fold has become the leaf: where the phone starts when Android's launch screen has played the fold (leaf_launch_moving.xml). */
private const val LEAF_READY = 900f
/** The moment the word has finished rising. */
private const val LOGO_DONE = 1400f
/** The moment the shared splash starts to leave, and how long that takes there. */
private const val LEAVE_AT = 1550f
private const val LEAVE_FOR = 200f

/** The longest step one frame may take: a slow frame makes the splash a little longer, it never makes it skip a part. */
private const val MAX_STEP_MS = 34f
/** Older or unusual phones never say that their launch screen has gone: start anyway. */
private const val HAND_OVER_WAIT_MS = 700L
/** Never wait longer than this for the fold on the launch screen. */
private const val FOLD_WAIT_MS = 1_200L

/** How long the phone's splash takes, in ms. */
fun phoneSplashMs(folded: Boolean): Float = drawMs(folded) + LeafPhoneMotion.splashHold + LeafPhoneMotion.splashLeave

/** The drawing part: the whole of it, or what is left once the launch screen has done the fold. */
private fun drawMs(folded: Boolean): Float = LeafPhoneMotion.splashDraw * if (folded) (LOGO_DONE - LEAF_READY) / (LOGO_DONE - PAGE_READY) else 1f

/**
 * The phone's splash at [t] ms. It starts from the picture on Android's own launch screen, so the two are one: the corner folds into the
 * leaf ([folded]: the launch screen has done that already), the word rises, the finished logo rests, then it fades into the app. The
 * drawing is the Windows one (SplashArt.kt), slower. With animations off, nothing moves: what is missing fades in.
 */
fun phoneSplashFrame(t: Float, reduce: Boolean, folded: Boolean): SplashFrame {
    val rest = drawMs(folded); val leave = rest + LeafPhoneMotion.splashHold
    val gone = ((t - leave) / LeafPhoneMotion.splashLeave).coerceIn(0f, 1f)
    if (reduce) {
        val f = (t / LeafMotion.base).coerceIn(0f, 1f)
        val leaf = if (folded) 1f else f
        return SplashFrame(1f, 1f, 1f, 1f - leaf, leaf, 1f, f, f, 0f, 1f - gone, 1f)
    }
    val at = if (t <= rest) (if (folded) LEAF_READY else PAGE_READY).let { from -> from + (LOGO_DONE - from) * (t / rest).coerceAtLeast(0f) } else if (t <= leave) LOGO_DONE else LEAVE_AT + LEAVE_FOR * gone
    return splashFrame(at, reduce = false)
}

/** The hand-over from Android's launch screen (Android 12+): when it goes, and how big it drew the picture. */
class LaunchScreen(activity: Activity) {
    /** Android's launch screen is about to go (or there is none to wait for). */
    var handing by mutableStateOf(Build.VERSION.SDK_INT < 31); private set
    var gone by mutableStateOf(Build.VERSION.SDK_INT < 31); private set
    /** Width in pixels of Android's own drawing of leaf_launch.xml, or 0 when unknown. */
    var iconPx by mutableStateOf(0); private set
    /** Android played the fold on its launch screen (leaf_launch_moving.xml). */
    var folded by mutableStateOf(false); private set

    init {
        if (Build.VERSION.SDK_INT >= 31) activity.splashScreen.setOnExitAnimationListener { view ->
            iconPx = view.iconView?.width ?: 0
            val start = view.iconAnimationStart; val lasts = view.iconAnimationDuration
            folded = start != null && lasts != null && !lasts.isZero
            // let the fold finish; then Leaf draws the same picture at the same size underneath, and Android's goes
            val left = if (folded) java.time.Duration.between(java.time.Instant.now(), start!!.plus(lasts)).toMillis().coerceIn(0, FOLD_WAIT_MS) else 0L
            handing = true
            view.postDelayed({ gone = true; view.postOnAnimation { view.postOnAnimation { view.remove() } } }, left)
        }
    }
}

/** Hidden from screen readers; a tap goes straight to the app. */
@Composable
fun PhoneSplash(launch: LaunchScreen, reduce: Boolean, onDone: () -> Unit) {
    var t by remember { mutableFloatStateOf(0f) }
    var waited by remember { mutableStateOf(false) }
    // counted in frames, not with a timer, so the screen tests know the splash is still running
    LaunchedEffect(Unit) { val from = withFrameNanos { it }; while (!launch.gone && (launch.handing || withFrameNanos { it } - from < HAND_OVER_WAIT_MS * 1_000_000)) withFrameNanos { }; waited = true }
    val go = launch.gone || (waited && !launch.handing)
    LaunchedEffect(go) {
        if (!go) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (t < phoneSplashMs(launch.folded)) { val now = withFrameNanos { it }; t += ((now - last) / 1_000_000f).coerceAtMost(MAX_STEP_MS); last = now }
        onDone()
    }
    val c = Leaf.colors
    val mark = with(LocalDensity.current) { if (launch.iconPx > 0) (launch.iconPx * LeafTouch.splashMark / LAUNCH_VIEW).toDp() else LeafTouch.splashMark.dp }
    val f = phoneSplashFrame(t, reduce, launch.folded)
    // the mark stays in the exact middle, where Android's launch screen has it; the word hangs below
    Box(
        Modifier.fillMaxSize().clearAndSetSemantics { }.pointerInput(Unit) { detectTapGestures { onDone() } }
            .graphicsLayer { alpha = f.outAlpha; scaleX = f.outScale; scaleY = f.outScale }.background(c.bg),
        contentAlignment = Alignment.Center,
    ) {
        SplashMark(f, c.accent, c.leaf, Modifier.size(mark))
        Txt(
            "leaf", Leaf.type.heading.copy(fontSize = 48.sp, lineHeight = 48.sp, letterSpacing = (-1.44).sp),
            modifier = Modifier.graphicsLayer { alpha = f.wordAlpha; translationY = mark.toPx() / 2 + size.height / 2 + LeafSpace.s3.dp.toPx() + f.wordRise.dp.toPx() },
        )
    }
}
