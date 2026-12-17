package io.qbase.freetube.core.model

/** SponsorBlock categories the app handles (DESIGN.md §14), with their API names. */
enum class SegmentCategory(val apiName: String) {
    SPONSOR("sponsor"),
    SELFPROMO("selfpromo"),
    INTERACTION("interaction"),
    INTRO("intro"),
    OUTRO("outro"),
    PREVIEW("preview"),
    MUSIC_OFFTOPIC("music_offtopic"),
    FILLER("filler"),
    ;

    companion object {
        fun fromApi(name: String): SegmentCategory? = entries.firstOrNull { it.apiName == name }
    }
}

/** What to do when playback reaches a segment of a category. */
enum class SegmentAction { AUTO_SKIP, SHOW_BUTTON, OFF }

/** A part of a video to skip, in milliseconds from its start. */
data class SkipSegment(val startMs: Long, val endMs: Long, val category: SegmentCategory)

/** A segment with the action the user chose for its category. */
data class PlannedSegment(val segment: SkipSegment, val action: SegmentAction)

object SponsorBlockDefaults {
    const val SERVER = "https://sponsor.ajay.app"

    val ACTIONS: Map<SegmentCategory, SegmentAction> = SegmentCategory.entries.associateWith {
        when (it) {
            SegmentCategory.SPONSOR -> SegmentAction.AUTO_SKIP
            SegmentCategory.SELFPROMO, SegmentCategory.INTERACTION, SegmentCategory.INTRO, SegmentCategory.OUTRO ->
                SegmentAction.SHOW_BUTTON
            else -> SegmentAction.OFF
        }
    }
}
