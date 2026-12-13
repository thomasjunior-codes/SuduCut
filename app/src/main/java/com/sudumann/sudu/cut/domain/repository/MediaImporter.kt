package com.sudumann.sudu.cut.domain.repository

import com.sudumann.sudu.cut.domain.model.AudioInfo
import com.sudumann.sudu.cut.domain.model.MediaInfo

/** Reads facts about picked media and produces thumbnail files. Implemented on Android. */
interface MediaImporter {

    /**
     * Keeps read access to [uri] after the app restarts (best effort) and reads its
     * type, duration and size. Returns null if the file is unreadable or not media.
     */
    suspend fun probe(uri: String): MediaInfo?

    /** Writes a JPEG thumbnail named [fileName] and returns its absolute path, or null. */
    suspend fun createThumbnail(uri: String, isVideo: Boolean, fileName: String): String?

    /** Same as [probe] for an audio file picked for the music track. Null if unreadable. */
    suspend fun probeAudio(uri: String): AudioInfo?
}
