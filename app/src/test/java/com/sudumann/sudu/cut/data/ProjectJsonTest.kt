package com.sudumann.sudu.cut.data

import com.sudumann.sudu.cut.data.local.ProjectJson
import com.sudumann.sudu.cut.domain.model.AspectRatio
import com.sudumann.sudu.cut.domain.model.AudioClip
import com.sudumann.sudu.cut.domain.model.BackgroundStyle
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.Tracks
import com.sudumann.sudu.cut.domain.model.Transition
import com.sudumann.sudu.cut.domain.model.VideoClip
import com.sudumann.sudu.cut.domain.model.VideoProject
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectJsonTest {

    private val json = ProjectJson.instance
    private val serializer = VideoProject.serializer()

    private fun sampleProject() = VideoProject(
        id = "project-1",
        title = "Test project",
        aspectRatio = AspectRatio.RATIO_9_16,
        backgroundStyle = BackgroundStyle.Solid(colorArgb = 0xFF112233L),
        tracks = Tracks(
            video = listOf(
                VideoClip(
                    id = "clip-1",
                    uri = "content://media/picker/0/1",
                    sourceStartMs = 1_000L,
                    sourceEndMs = 11_000L,
                    speed = 2f,
                    volume = 0.5f,
                    rotation = 90,
                    filterId = "warm",
                    transition = Transition.FADE,
                ),
            ),
            audio = listOf(
                AudioClip(
                    id = "audio-1",
                    uri = "content://media/picker/0/2",
                    startTimeOnTimelineMs = 500L,
                    trimStartMs = 0L,
                    trimEndMs = 4_000L,
                    volume = 0.8f,
                    fadeInMs = 250L,
                    fadeOutMs = 500L,
                ),
            ),
        ),
        overlays = listOf(
            OverlayItem(
                id = "overlay-1",
                type = OverlayType.TEXT,
                content = "Hello",
                startTimeMs = 0L,
                endTimeMs = 2_000L,
                xPercent = 30f,
                yPercent = 70f,
                scale = 1.5f,
                rotation = 12f,
            ),
        ),
        updatedAt = 1_234L,
    )

    @Test
    fun roundTrip_preservesEveryField() {
        val project = sampleProject()

        val decoded = json.decodeFromString(serializer, json.encodeToString(serializer, project))

        assertEquals(project, decoded)
    }

    @Test
    fun unknownKeys_areIgnored() {
        val text = """{"id":"p","title":"t","updatedAt":1,"fieldFromTheFuture":{"a":1}}"""

        val decoded = json.decodeFromString(serializer, text)

        assertEquals("p", decoded.id)
    }

    @Test
    fun missingFields_fallBackToDefaults() {
        val decoded = json.decodeFromString(serializer, """{"id":"p","title":"t","updatedAt":1}""")

        assertEquals(AspectRatio.ORIGINAL, decoded.aspectRatio)
        assertEquals(BackgroundStyle.Blur(), decoded.backgroundStyle)
        assertEquals(Tracks(), decoded.tracks)
        assertEquals(emptyList<OverlayItem>(), decoded.overlays)
    }

    @Test
    fun duration_accountsForTrimAndSpeed() {
        val project = sampleProject().copy(
            tracks = Tracks(
                video = listOf(
                    // 10 s of source at 2x -> 5 s on the timeline
                    VideoClip(id = "a", uri = "u1", sourceStartMs = 0L, sourceEndMs = 10_000L, speed = 2f),
                    // 4 s of source at 1x -> 4 s on the timeline
                    VideoClip(id = "b", uri = "u2", sourceStartMs = 1_000L, sourceEndMs = 5_000L),
                ),
            ),
        )

        assertEquals(9_000L, project.durationMs)
    }
}
