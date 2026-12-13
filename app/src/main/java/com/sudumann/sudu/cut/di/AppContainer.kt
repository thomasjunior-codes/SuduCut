package com.sudumann.sudu.cut.di

import android.content.Context
import com.sudumann.sudu.cut.data.local.AppDatabase
import com.sudumann.sudu.cut.data.media.AndroidMediaImporter
import com.sudumann.sudu.cut.data.repository.DraftRepositoryImpl
import com.sudumann.sudu.cut.domain.repository.DraftRepository
import com.sudumann.sudu.cut.domain.repository.MediaImporter
import com.sudumann.sudu.cut.domain.usecase.CreateCollageDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.CreatePhotoDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.CreateVideoDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.DeleteDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.DuplicateDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.ObserveDraftsUseCase
import com.sudumann.sudu.cut.data.media.WaveformExtractor
import com.sudumann.sudu.cut.data.media.export.ImageExporter
import com.sudumann.sudu.cut.data.media.export.MediaStoreSaver
import com.sudumann.sudu.cut.data.media.export.VideoExporter
import com.sudumann.sudu.cut.data.media.overlay.PipBitmapLoader
import com.sudumann.sudu.cut.data.media.photo.PhotoBitmapLoader
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Hand-written dependency container, created once by [com.sudumann.sudu.cut.SuduCutApp].
 *
 * Everything is lazy so cold start only pays for what the first screen uses. If the app
 * grows enough to want Hilt, this is the only file that has to be replaced.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    /** Outlives screens; used to finish a draft save after the editor has been closed. */
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database: AppDatabase by lazy { AppDatabase.create(appContext) }

    private val thumbnailDir: File by lazy { File(appContext.filesDir, "thumbnails") }

    val mediaImporter: MediaImporter by lazy { AndroidMediaImporter(appContext, thumbnailDir) }

    val draftRepository: DraftRepository by lazy { DraftRepositoryImpl(database.draftDao()) }

    val waveformExtractor: WaveformExtractor by lazy { WaveformExtractor(appContext) }
    val pipBitmapLoader: PipBitmapLoader by lazy { PipBitmapLoader(appContext) }
    val mediaStoreSaver: MediaStoreSaver by lazy { MediaStoreSaver(appContext) }
    val videoExporter: VideoExporter by lazy { VideoExporter(appContext, mediaStoreSaver) }
    val imageExporter: ImageExporter by lazy { ImageExporter(appContext, mediaStoreSaver) }
    val photoBitmapLoader: PhotoBitmapLoader by lazy { PhotoBitmapLoader(appContext) }

    val observeDrafts: ObserveDraftsUseCase by lazy { ObserveDraftsUseCase(draftRepository) }
    val createVideoDraft: CreateVideoDraftUseCase by lazy { CreateVideoDraftUseCase(draftRepository, mediaImporter) }
    val createPhotoDraft: CreatePhotoDraftUseCase by lazy { CreatePhotoDraftUseCase(draftRepository, mediaImporter) }
    val createCollageDraft: CreateCollageDraftUseCase by lazy { CreateCollageDraftUseCase(draftRepository, mediaImporter) }
    val duplicateDraft: DuplicateDraftUseCase by lazy { DuplicateDraftUseCase(draftRepository) }
    val deleteDraft: DeleteDraftUseCase by lazy { DeleteDraftUseCase(draftRepository) }
}
