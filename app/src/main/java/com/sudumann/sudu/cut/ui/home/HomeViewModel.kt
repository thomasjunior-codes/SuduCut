package com.sudumann.sudu.cut.ui.home

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.SuduCutApp
import com.sudumann.sudu.cut.domain.model.DraftSummary
import com.sudumann.sudu.cut.domain.usecase.CreateCollageDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.CreatePhotoDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.CreateVideoDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.DeleteDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.DuplicateDraftUseCase
import com.sudumann.sudu.cut.domain.usecase.ObserveDraftsUseCase
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val drafts: List<DraftSummary> = emptyList(),
    val isLoading: Boolean = true,
    /** True while picked videos are being inspected and the draft is being created. */
    val isImporting: Boolean = false,
)

/** One-off effects the screen must handle exactly once (navigation, snackbars). */
sealed interface HomeEvent {
    data class OpenVideoEditor(val projectId: String) : HomeEvent
    data class OpenPhotoEditor(val projectId: String) : HomeEvent
    data class OpenCollageEditor(val projectId: String) : HomeEvent
    data class ShowMessage(@StringRes val messageRes: Int) : HomeEvent
}

class HomeViewModel(
    observeDrafts: ObserveDraftsUseCase,
    private val createVideoDraft: CreateVideoDraftUseCase,
    private val createPhotoDraft: CreatePhotoDraftUseCase,
    private val createCollageDraft: CreateCollageDraftUseCase,
    private val duplicateDraft: DuplicateDraftUseCase,
    private val deleteDraft: DeleteDraftUseCase,
) : ViewModel() {

    private val isImporting = MutableStateFlow(false)

    private val eventChannel = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = eventChannel.receiveAsFlow()

    val uiState: StateFlow<HomeUiState> = combine(observeDrafts(), isImporting) { drafts, importing ->
        HomeUiState(drafts = drafts, isLoading = false, isImporting = importing)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = HomeUiState(),
    )

    fun onVideosPicked(uris: List<String>) {
        if (uris.isEmpty()) return
        importDraft(
            create = { createVideoDraft(uris) },
            open = HomeEvent::OpenVideoEditor,
            failureMessage = R.string.error_import_videos,
        )
    }

    fun onPhotoPicked(uri: String?) {
        if (uri == null) return
        importDraft(
            create = { createPhotoDraft(uri) },
            open = HomeEvent::OpenPhotoEditor,
            failureMessage = R.string.error_import_photo,
        )
    }

    fun onCollagePicked(uris: List<String>) {
        if (uris.isEmpty()) return
        if (uris.size < MIN_COLLAGE_PHOTOS) {
            viewModelScope.launch { eventChannel.send(HomeEvent.ShowMessage(R.string.error_collage_min_photos)) }
            return
        }
        importDraft(
            create = { createCollageDraft(uris) },
            open = HomeEvent::OpenCollageEditor,
            failureMessage = R.string.error_import_collage,
        )
    }

    /** Creates a draft while the importing overlay shows, then opens it (or explains why not). */
    private fun importDraft(
        create: suspend () -> Result<String>,
        open: (String) -> HomeEvent,
        @StringRes failureMessage: Int,
    ) {
        if (isImporting.value) return
        viewModelScope.launch {
            isImporting.value = true
            val result: Result<String> = try {
                create()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            } finally {
                isImporting.value = false
            }
            result
                .onSuccess { projectId -> eventChannel.send(open(projectId)) }
                .onFailure { eventChannel.send(HomeEvent.ShowMessage(failureMessage)) }
        }
    }

    fun onDuplicateDraft(id: String) {
        viewModelScope.launch {
            if (duplicateDraft(id) == null) {
                eventChannel.send(HomeEvent.ShowMessage(R.string.error_duplicate_draft))
            }
        }
    }

    fun onDeleteDraft(id: String) {
        viewModelScope.launch { deleteDraft(id) }
    }

    companion object {
        const val MIN_COLLAGE_PHOTOS = 2
        private const val STOP_TIMEOUT_MS = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as SuduCutApp).container
                HomeViewModel(
                    observeDrafts = container.observeDrafts,
                    createVideoDraft = container.createVideoDraft,
                    createPhotoDraft = container.createPhotoDraft,
                    createCollageDraft = container.createCollageDraft,
                    duplicateDraft = container.duplicateDraft,
                    deleteDraft = container.deleteDraft,
                )
            }
        }
    }
}
