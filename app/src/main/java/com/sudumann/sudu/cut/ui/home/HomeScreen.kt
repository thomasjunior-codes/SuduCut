package com.sudumann.sudu.cut.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sudumann.sudu.cut.R
import com.sudumann.sudu.cut.domain.model.DraftSummary
import com.sudumann.sudu.cut.domain.model.ProjectType
import com.sudumann.sudu.cut.ui.common.SudumannByline
import com.sudumann.sudu.cut.ui.common.SudumannFooter
import com.sudumann.sudu.cut.ui.theme.AccentTeal
import com.sudumann.sudu.cut.ui.theme.AccentViolet
import com.sudumann.sudu.cut.ui.theme.Coral
import com.sudumann.sudu.cut.ui.theme.SuduCutTheme
import kotlinx.coroutines.launch

/** Upper bounds handed to the Photo Picker. */
private const val MAX_VIDEOS_PER_PICK = 20
private const val MAX_COLLAGE_PHOTOS = 9

/**
 * Stateful Home route: owns the ViewModel, the three Photo Picker launchers and one-off
 * events. All drawing happens in the stateless [HomeContent].
 */
@Composable
fun HomeScreen(
    onOpenVideoEditor: (projectId: String) -> Unit,
    onOpenPhotoEditor: (projectId: String) -> Unit,
    onOpenCollageEditor: (projectId: String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    // Photo Picker: no storage permission is needed; the system grants access per selection.
    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_VIDEOS_PER_PICK),
    ) { uris -> viewModel.onVideosPicked(uris.map { it.toString() }) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> viewModel.onPhotoPicked(uri?.toString()) }

    val collagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_COLLAGE_PHOTOS),
    ) { uris -> viewModel.onCollagePicked(uris.map { it.toString() }) }

    val latestOpenVideoEditor by rememberUpdatedState(onOpenVideoEditor)
    val latestOpenPhotoEditor by rememberUpdatedState(onOpenPhotoEditor)
    val latestOpenCollageEditor by rememberUpdatedState(onOpenCollageEditor)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.OpenVideoEditor -> latestOpenVideoEditor(event.projectId)
                is HomeEvent.OpenPhotoEditor -> latestOpenPhotoEditor(event.projectId)
                is HomeEvent.OpenCollageEditor -> latestOpenCollageEditor(event.projectId)
                is HomeEvent.ShowMessage -> {
                    // showSnackbar suspends until dismissed; don't block later events on it.
                    launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(context.getString(event.messageRes))
                    }
                }
            }
        }
    }

    HomeContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onVideoClick = {
            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        },
        onPhotoClick = {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onCollageClick = {
            collagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onSettingsClick = onOpenSettings,
        onDraftClick = { draft ->
            when (draft.type) {
                ProjectType.VIDEO -> onOpenVideoEditor(draft.id)
                ProjectType.PHOTO -> onOpenPhotoEditor(draft.id)
                ProjectType.COLLAGE -> onOpenCollageEditor(draft.id)
            }
        },
        onDuplicateDraft = viewModel::onDuplicateDraft,
        onDeleteDraft = viewModel::onDeleteDraft,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeContent(
    state: HomeUiState,
    snackbarHostState: SnackbarHostState,
    onVideoClick: () -> Unit,
    onPhotoClick: () -> Unit,
    onCollageClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onDraftClick: (DraftSummary) -> Unit,
    onDuplicateDraft: (String) -> Unit,
    onDeleteDraft: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Remember only the id so the pending-delete state survives rotation.
    var pendingDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingDelete = state.drafts.firstOrNull { it.id == pendingDeleteId }
    val layoutDirection = LocalLayoutDirection.current

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            SudumannByline()
                        }
                    },
                    actions = {
                        IconButton(onClick = onSettingsClick) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = stringResource(R.string.settings),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { innerPadding ->
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection) + 16.dp,
                    end = innerPadding.calculateEndPadding(layoutDirection) + 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                    HeroSection(
                        onVideoClick = onVideoClick,
                        onPhotoClick = onPhotoClick,
                        onCollageClick = onCollageClick,
                    )
                }

                item(key = "drafts_header", span = { GridItemSpan(maxLineSpan) }) {
                    DraftsHeader(count = state.drafts.size)
                }

                if (state.drafts.isEmpty()) {
                    if (!state.isLoading) {
                        item(key = "drafts_empty", span = { GridItemSpan(maxLineSpan) }) {
                            EmptyDrafts()
                        }
                    }
                } else {
                    items(items = state.drafts, key = { it.id }) { draft ->
                        DraftCard(
                            draft = draft,
                            onClick = { onDraftClick(draft) },
                            onDuplicate = { onDuplicateDraft(draft.id) },
                            onDelete = { pendingDeleteId = draft.id },
                        )
                    }
                }

                item(key = "brand_footer", span = { GridItemSpan(maxLineSpan) }) {
                    SudumannFooter()
                }
            }
        }

        if (state.isImporting) {
            ImportingOverlay()
        }
    }

    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(stringResource(R.string.draft_delete_title)) },
            text = { Text(stringResource(R.string.draft_delete_body, pendingDelete.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDraft(pendingDelete.id)
                        pendingDeleteId = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.draft_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun HeroSection(
    onVideoClick: () -> Unit,
    onPhotoClick: () -> Unit,
    onCollageClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ModeCard(
            label = stringResource(R.string.home_mode_video),
            icon = Icons.Rounded.Videocam,
            accent = Coral,
            onClick = onVideoClick,
            modifier = Modifier
                .weight(1f)
                .aspectRatio(0.82f),
        )
        ModeCard(
            label = stringResource(R.string.home_mode_photo),
            icon = Icons.Rounded.Image,
            accent = AccentViolet,
            onClick = onPhotoClick,
            modifier = Modifier
                .weight(1f)
                .aspectRatio(0.82f),
        )
        ModeCard(
            label = stringResource(R.string.home_mode_collage),
            icon = Icons.Rounded.GridView,
            accent = AccentTeal,
            onClick = onCollageClick,
            modifier = Modifier
                .weight(1f)
                .aspectRatio(0.82f),
        )
    }
}

@Composable
private fun DraftsHeader(count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.home_drafts_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        if (count > 0) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ImportingOverlay() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            // Swallow touches so the screen underneath cannot be used mid-import.
            .pointerInput(Unit) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            CircularProgressIndicator()
            Text(
                text = stringResource(R.string.home_importing),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212, widthDp = 412, heightDp = 900)
@Composable
private fun HomeContentPreview() {
    SuduCutTheme {
        HomeContent(
            state = HomeUiState(
                isLoading = false,
                drafts = listOf(
                    DraftSummary(
                        id = "1",
                        type = ProjectType.VIDEO,
                        title = "Video 12 Dec, 15:52",
                        thumbnailPath = null,
                        durationMs = 15_000L,
                        width = 1920,
                        height = 1080,
                        updatedAt = System.currentTimeMillis() - 3_600_000L,
                    ),
                    DraftSummary(
                        id = "2",
                        type = ProjectType.VIDEO,
                        title = "Beach trip (copy)",
                        thumbnailPath = null,
                        durationMs = 94_000L,
                        width = 1080,
                        height = 1920,
                        updatedAt = System.currentTimeMillis() - 86_400_000L,
                    ),
                ),
            ),
            snackbarHostState = remember { SnackbarHostState() },
            onVideoClick = {},
            onPhotoClick = {},
            onCollageClick = {},
            onSettingsClick = {},
            onDraftClick = {},
            onDuplicateDraft = {},
            onDeleteDraft = {},
        )
    }
}
