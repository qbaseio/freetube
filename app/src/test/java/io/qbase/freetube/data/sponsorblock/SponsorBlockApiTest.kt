package io.qbase.freetube.data.sponsorblock

import io.qbase.freetube.core.model.PlannedSegment
import io.qbase.freetube.core.model.SegmentAction
import io.qbase.freetube.core.model.SegmentCategory
import io.qbase.freetube.core.model.SkipSegment
import io.qbase.freetube.core.model.SponsorBlockDefaults
import io.qbase.freetube.data.prefs.decodeSegmentActions
import io.qbase.freetube.data.prefs.encodeSegmentActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockApiTest {
    @Test
    fun `hash prefix is the first 4 hex chars of sha256`() {
        // printf '%s' dQw4w9WgXcQ | sha256sum
        assertEquals("5f6b", SponsorBlockApi.hashPrefix("dQw4w9WgXcQ"))
    }

    @Test
    fun `url sends only the prefix, never the video id`() {
        val url = SponsorBlockApi.url("https://sb.example/", "dQw4w9WgXcQ", listOf(SegmentCategory.SPONSOR, SegmentCategory.INTRO))
        assertEquals("https://sb.example/api/skipSegments/5f6b?categories=%5B%22sponsor%22%2C%22intro%22%5D", url)
        assertFalse("dQw4w9WgXcQ" in url)
    }

    @Test
    fun `parse keeps the matching video's skip segments`() {
        val body = """
            [{"videoID":"other","segments":[{"category":"sponsor","actionType":"skip","segment":[1,2]}]},
             {"videoID":"vid","segments":[
               {"category":"intro","actionType":"skip","segment":[0,6.532],"UUID":"x","votes":3},
               {"category":"sponsor","actionType":"mute","segment":[10,20]},
               {"category":"sponsor","actionType":"full","segment":[0,0]},
               {"category":"poi_highlight","actionType":"poi","segment":[30,30]},
               {"category":"sponsor","actionType":"skip","segment":[40.5,70.25]}]}]
        """.trimIndent()
        assertEquals(
            listOf(SkipSegment(0, 6532, SegmentCategory.INTRO), SkipSegment(40500, 70250, SegmentCategory.SPONSOR)),
            SponsorBlockApi.parse(body, "vid"),
        )
        assertEquals(emptyList<SkipSegment>(), SponsorBlockApi.parse(body, "missing"))
    }

    private val actions = SponsorBlockDefaults.ACTIONS

    @Test
    fun `plan drops off categories, tiny segments and ones at the very end`() {
        val plan = planSegments(
            listOf(
                SkipSegment(0, 5_000, SegmentCategory.INTRO), // show button
                SkipSegment(10_000, 10_500, SegmentCategory.SPONSOR), // too short
                SkipSegment(20_000, 30_000, SegmentCategory.FILLER), // off by default
                SkipSegment(40_000, 50_000, SegmentCategory.SPONSOR), // auto-skip
                SkipSegment(90_000, 99_800, SegmentCategory.SPONSOR), // ends at the video's end
            ),
            actions,
            durationMs = 100_000,
        )
        assertEquals(
            listOf(
                PlannedSegment(SkipSegment(0, 5_000, SegmentCategory.INTRO), SegmentAction.SHOW_BUTTON),
                PlannedSegment(SkipSegment(40_000, 50_000, SegmentCategory.SPONSOR), SegmentAction.AUTO_SKIP),
            ),
            plan,
        )
    }

    @Test
    fun `overlapping segments with the same action merge`() {
        val plan = planSegments(
            listOf(SkipSegment(40_000, 50_000, SegmentCategory.SPONSOR), SkipSegment(45_000, 60_000, SegmentCategory.SPONSOR)),
            actions,
            durationMs = null,
        )
        assertEquals(listOf(PlannedSegment(SkipSegment(40_000, 60_000, SegmentCategory.SPONSOR), SegmentAction.AUTO_SKIP)), plan)
    }

    @Test
    fun `category actions survive storage and fill gaps with defaults`() {
        val custom = actions + (SegmentCategory.FILLER to SegmentAction.AUTO_SKIP)
        assertEquals(custom, decodeSegmentActions(encodeSegmentActions(custom)))
        assertEquals(actions, decodeSegmentActions(null))
        val partial = decodeSegmentActions("intro=OFF,bogus=AUTO_SKIP,sponsor=NOPE")
        assertEquals(SegmentAction.OFF, partial[SegmentCategory.INTRO])
        assertEquals(SegmentAction.AUTO_SKIP, partial[SegmentCategory.SPONSOR])
        assertTrue(partial.keys.containsAll(SegmentCategory.entries))
    }
}
