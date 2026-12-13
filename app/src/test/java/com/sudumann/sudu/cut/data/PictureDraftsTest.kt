package com.sudumann.sudu.cut.data

import com.sudumann.sudu.cut.data.local.ProjectJson
import com.sudumann.sudu.cut.domain.collage.CollageLayouts
import com.sudumann.sudu.cut.domain.model.AudioInfo
import com.sudumann.sudu.cut.domain.model.CollagePhoto
import com.sudumann.sudu.cut.domain.model.CollageProject
import com.sudumann.sudu.cut.domain.model.CollageRatio
import com.sudumann.sudu.cut.domain.model.CropRatio
import com.sudumann.sudu.cut.domain.model.CropState
import com.sudumann.sudu.cut.domain.model.DraftMeta
import com.sudumann.sudu.cut.domain.model.DraftSummary
import com.sudumann.sudu.cut.domain.model.FrameStyle
import com.sudumann.sudu.cut.domain.model.ImageExportSettings
import com.sudumann.sudu.cut.domain.model.ImageFormat
import com.sudumann.sudu.cut.domain.model.MediaInfo
import com.sudumann.sudu.cut.domain.model.OverlayItem
import com.sudumann.sudu.cut.domain.model.OverlayType
import com.sudumann.sudu.cut.domain.model.PhotoAdjust
import com.sudumann.sudu.cut.domain.model.PhotoEffect
import com.sudumann.sudu.cut.domain.model.PhotoFrame
import com.sudumann.sudu.cut.domain.model.PhotoProject
import com.sudumann.sudu.cut.domain.model.VideoProject
import com.sudumann.sudu.cut.domain.repository.DraftRepository
import com.sudumann.sudu.cut.domain.repository.MediaImporter
import com.sudumann.sudu.cut.domain.usecase.CreateCollageDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.CreatePhotoDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.NoUsableImageException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureDraftsTest {

    private val json = ProjectJson.instance

    // ------------------------------------------------------------------ JSON

    @Test
    fun photoProjectSurvivesAJsonRoundTrip() {
        val project = PhotoProject(
            id = "p1",
            title = "Photo",
            sourceUri = "content://media/picker/0/7",
            crop = CropState(CropRatio.RATIO_4_5, rotation = 90, flipH = true, zoom = 2.5f, centerX = 0.3f, centerY = 0.7f),
            filterId = "warm",
            adjust = PhotoAdjust(brightness = 0.2f, contrast = -0.1f, warmth = 0.4f, saturation = 0.3f, vignette = 0.5f),
            effect = PhotoEffect.GRAIN,
            effectStrength = 0.8f,
            frame = PhotoFrame(FrameStyle.POLAROID, 0xFF112233L, 0.06f),
            overlays = listOf(
                OverlayItem("o1", OverlayType.TEXT, "Hi", 0L, 1L, 40f, 60f, 1.5f, 15f, 0xFFFF4081L),
            ),
            updatedAt = 123L,
            export = ImageExportSettings(ImageFormat.WEBP, 80, 2048, 700),
        )
        val text = json.encodeToString(PhotoProject.serializer(), project)
        assertEquals(project, json.decodeFromString(PhotoProject.serializer(), text))
    }

    @Test
    fun collageProjectSurvivesAJsonRoundTrip() {
        val project = CollageProject(
            id = "c1",
            title = "Collage",
            photos = listOf(
                CollagePhoto("a", "content://a", zoom = 2f, panX = 0.5f, panY = -0.25f),
                CollagePhoto("b", "content://b"),
                CollagePhoto("c", "content://c"),
            ),
            layoutId = CollageLayouts.forCount(3).last().id,
            ratio = CollageRatio.RATIO_9_16,
            border = 0.05f,
            spacing = 0.03f,
            cornerRadius = 0.1f,
            backgroundArgb = 0xFF000000L,
            updatedAt = 55L,
            export = ImageExportSettings(ImageFormat.PNG, 90, 4096, 0),
        )
        val text = json.encodeToString(CollageProject.serializer(), project)
        assertEquals(project, json.decodeFromString(CollageProject.serializer(), text))
    }

    @Test
    fun anOlderPhotoDraftWithMissingFieldsStillLoads() {
        val old = """{"id":"p","title":"t","sourceUri":"content://x","updatedAt":1}"""
        val project = json.decodeFromString(PhotoProject.serializer(), old)
        assertEquals(CropState(), project.crop)
        assertEquals(ImageExportSettings(), project.export)
        assertTrue(project.overlays.isEmpty())
    }

    @Test
    fun aDraftFromANewerVersionWithUnknownFieldsStillLoads() {
        val newer = """{"id":"c","title":"t","photos":[],"updatedAt":1,"somethingNew":{"a":1}}"""
        val project = json.decodeFromString(CollageProject.serializer(), newer)
        assertEquals("c", project.id)
        assertEquals(0.02f, project.border, 0f)
    }

    // ------------------------------------------------------------------ use cases

    @Test
    fun aPhotoDraftIsCreatedFromOnePicture() = runTest {
        val repository = FakeRepository()
        val importer = FakeImporter(images = mapOf("content://p" to Pair(4000, 3000)))
        val useCase = CreatePhotoDraftUseCase(repository, importer, clock = { 1000L }, idGenerator = { "id-1" })

        val result = useCase("content://p")

        assertEquals("id-1", result.getOrThrow())
        val saved = repository.photos.getValue("id-1")
        assertEquals("content://p", saved.sourceUri)
        assertEquals(DraftMeta("thumb/id-1.jpg", 4000, 3000), repository.metas["id-1"])
    }

    @Test
    fun aVideoIsNotAcceptedAsAPhoto() = runTest {
        val repository = FakeRepository()
        val importer = FakeImporter(videos = setOf("content://v"))
        val result = CreatePhotoDraftUseCase(repository, importer)("content://v")
        assertTrue(result.exceptionOrNull() is NoUsableImageException)
        assertTrue(repository.photos.isEmpty())
    }

    @Test
    fun anUnreadablePhotoFails() = runTest {
        val result = CreatePhotoDraftUseCase(FakeRepository(), FakeImporter())("content://missing")
        assertTrue(result.exceptionOrNull() is NoUsableImageException)
    }

    @Test
    fun aCollageDraftKeepsThePickOrderAndUsesTheFirstLayoutForThatCount() = runTest {
        val repository = FakeRepository()
        val importer = FakeImporter(images = mapOf("a" to Pair(100, 100), "b" to Pair(200, 100), "c" to Pair(100, 200)))
        var next = 0
        val useCase = CreateCollageDraftUseCase(repository, importer, idGenerator = { "id-${next++}" })

        val id = useCase(listOf("a", "b", "c")).getOrThrow()

        val saved = repository.collages.getValue(id)
        assertEquals(listOf("a", "b", "c"), saved.photos.map { it.uri })
        assertEquals(3, saved.photos.map { it.id }.toSet().size)
        assertEquals(CollageLayouts.forCount(3).first().id, saved.layoutId)
        assertEquals(DraftMeta("thumb/$id.jpg", 100, 100), repository.metas[id])
    }

    @Test
    fun aCollageNeedsAtLeastTwoReadablePictures() = runTest {
        val repository = FakeRepository()
        val importer = FakeImporter(images = mapOf("a" to Pair(100, 100)), videos = setOf("v"))
        val result = CreateCollageDraftUseCase(repository, importer)(listOf("a", "v", "missing"))
        assertTrue(result.exceptionOrNull() is NoUsableImageException)
        assertTrue(repository.collages.isEmpty())
    }

    @Test
    fun aCollageIsCappedAtNinePictures() = runTest {
        val repository = FakeRepository()
        val uris = (1..12).map { "u$it" }
        val importer = FakeImporter(images = uris.associateWith { Pair(10, 10) })
        var next = 0
        val id = CreateCollageDraftUseCase(repository, importer, idGenerator = { "id-${next++}" })(uris).getOrThrow()
        assertEquals(9, repository.collages.getValue(id).photos.size)
        assertNotNull(CollageLayouts.forCount(9).firstOrNull())
    }

    // ------------------------------------------------------------------ fakes

    private class FakeImporter(
        private val images: Map<String, Pair<Int, Int>> = emptyMap(),
        private val videos: Set<String> = emptySet(),
    ) : MediaImporter {
        override suspend fun probe(uri: String): MediaInfo? = when {
            uri in images -> MediaInfo(uri, isVideo = false, durationMs = 0L, width = images.getValue(uri).first, height = images.getValue(uri).second)
            uri in videos -> MediaInfo(uri, isVideo = true, durationMs = 5000L, width = 1920, height = 1080)
            else -> null
        }

        override suspend fun createThumbnail(uri: String, isVideo: Boolean, fileName: String): String = "thumb/$fileName.jpg"

        override suspend fun probeAudio(uri: String): AudioInfo? = null
    }

    private class FakeRepository : DraftRepository {
        val photos = LinkedHashMap<String, PhotoProject>()
        val collages = LinkedHashMap<String, CollageProject>()
        val metas = HashMap<String, DraftMeta?>()

        override fun observeDrafts(): Flow<List<DraftSummary>> = emptyFlow()
        override suspend fun getVideoProject(id: String): VideoProject? = null
        override suspend fun saveVideoProject(project: VideoProject, meta: DraftMeta?) = Unit
        override suspend fun getPhotoProject(id: String): PhotoProject? = photos[id]
        override suspend fun savePhotoProject(project: PhotoProject, meta: DraftMeta?) {
            photos[project.id] = project
            metas[project.id] = meta
        }
        override suspend fun getCollageProject(id: String): CollageProject? = collages[id]
        override suspend fun saveCollageProject(project: CollageProject, meta: DraftMeta?) {
            collages[project.id] = project
            metas[project.id] = meta
        }
        override suspend fun duplicateDraft(id: String): String? = null
        override suspend fun deleteDraft(id: String) = Unit
    }
}
