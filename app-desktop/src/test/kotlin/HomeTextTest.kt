import leaf.app.agoText
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeTextTest {
    private val z = ZoneId.of("UTC")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = ZonedDateTime.of(y, mo, d, h, mi, 0, 0, z).toInstant().toEpochMilli()
    private val now = at(2026, 10, 20, 15, 0)

    @Test fun recentTimesUseMinutesThenHours() {
        assertEquals("Just now", agoText(now - 20_000, now, z))
        assertEquals("10 min ago", agoText(at(2026, 10, 20, 14, 50), now, z))
        assertEquals("3 h ago", agoText(at(2026, 10, 20, 12, 0), now, z))
    }
    @Test fun earlierDaysUseDayWords() {
        assertEquals("Yesterday", agoText(at(2026, 10, 19, 9, 0), now, z))
        assertEquals("Yesterday", agoText(at(2026, 10, 19, 23, 59), now, z))
        assertEquals("3 days ago", agoText(at(2026, 10, 17, 9, 0), now, z))
    }
    @Test fun aTimeInTheFutureOrJustAfterMidnightStillReadsSensibly() {
        assertEquals("Just now", agoText(now + 5 * 60_000, now, z)) // clock changed: never a negative number
        assertEquals("1 h ago", agoText(at(2026, 10, 20, 0, 5), at(2026, 10, 20, 1, 10), z))
    }
}
