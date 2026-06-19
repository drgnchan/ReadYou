package me.ash.reader.ui.page.home.reading

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.ash.reader.R
import me.ash.reader.infrastructure.android.TextToSpeechManager
import me.ash.reader.infrastructure.preference.LocalPullToSwitchArticle
import me.ash.reader.infrastructure.preference.LocalReadingAutoHideToolbar
import me.ash.reader.infrastructure.preference.LocalReadingBoldCharacters
import me.ash.reader.infrastructure.preference.LocalReadingTextLineHeight
import me.ash.reader.infrastructure.preference.not
import me.ash.reader.ui.ext.collectAsStateValue
import me.ash.reader.ui.ext.showToast
import me.ash.reader.ui.page.home.reading.tts.TtsButton
import kotlin.math.abs

private const val ArticleSwitchSettleMillis = 180L

@OptIn(
    ExperimentalFoundationApi::class, ExperimentalMaterialApi::class
)
@Composable
fun ReadingPage(
    navController: NavHostController,
    readingViewModel: ReadingViewModel,
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val isPullToSwitchArticleEnabled = LocalPullToSwitchArticle.current.value
    val readingUiState = readingViewModel.readingUiState.collectAsStateValue()
    val readerState = readingViewModel.readerStateStateFlow.collectAsStateValue()
    val boldCharacters = LocalReadingBoldCharacters.current
    val coroutineScope = rememberCoroutineScope()

    var isReaderScrollingDown by remember { mutableStateOf(false) }
    var showFullScreenImageViewer by remember { mutableStateOf(false) }
    var articleSwitchLocked by remember { mutableStateOf(false) }
    var articleSwitchGeneration by remember { mutableStateOf(0) }

    var currentImageData by remember { mutableStateOf(ImageData()) }

    val isShowToolBar = if (LocalReadingAutoHideToolbar.current.value) {
        readerState.articleId != null && !isReaderScrollingDown
    } else {
        true
    }

    var showTopDivider by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(readerState.listIndex) {
        readerState.listIndex?.let {
            navController.previousBackStackEntry?.savedStateHandle?.set("articleIndex", it)
        }
    }

    LaunchedEffect(
        articleSwitchLocked,
        readerState.articleId,
        readerState.content,
        articleSwitchGeneration
    ) {
        if (articleSwitchLocked) {
            val generation = articleSwitchGeneration
            delay(ArticleSwitchSettleMillis)
            if (articleSwitchLocked && articleSwitchGeneration == generation) {
                articleSwitchLocked = false
            }
        }
    }

    var bringToTop by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        content = { paddings ->

            Box(modifier = Modifier.fillMaxSize()) {
                if (readerState.articleId != null) {
                    TopBar(
                        navController = navController,
                        isShow = isShowToolBar,
                        isScrolled = showTopDivider,
                        title = readerState.title,
                        link = readerState.link,
                        onClick = { bringToTop = true },
                        onClose = {
                            navController.popBackStack()
                        },
                    )
                }

                val isNextArticleAvailable = readerState.nextArticle != null
                val isPreviousArticleAvailable = readerState.previousArticle != null

                if (readerState.articleId != null) {
                    readerState.run {
                        val articleContentKey = Triple(articleId, content, articleSwitchGeneration)
                        val canLoadNextByPull =
                            isNextArticleAvailable && !articleSwitchLocked
                        val canLoadPreviousByPull =
                            isPreviousArticleAvailable && !articleSwitchLocked
                        val state =
                            rememberPullToLoadState(
                                key = articleContentKey,
                                onLoadNext = if (canLoadNextByPull) {
                                    {
                                        articleSwitchLocked = true
                                        articleSwitchGeneration += 1
                                        if (!readingViewModel.loadNext()) {
                                            articleSwitchLocked = false
                                        }
                                    }
                                } else null,
                                onLoadPrevious = if (canLoadPreviousByPull) {
                                    {
                                        articleSwitchLocked = true
                                        articleSwitchGeneration += 1
                                        if (!readingViewModel.loadPrevious()) {
                                            articleSwitchLocked = false
                                        }
                                    }
                                } else null
                            )

                        val listState = rememberSaveable(
                            inputs = arrayOf(articleContentKey),
                            saver = LazyListState.Saver
                        ) { LazyListState() }

                        val scrollState = rememberScrollState()

                        val scope = rememberCoroutineScope()

                        LaunchedEffect(articleContentKey) {
                            isReaderScrollingDown = false
                            if (scrollState.value != 0) {
                                scrollState.scrollTo(0)
                            }
                            if (listState.firstVisibleItemIndex != 0 ||
                                listState.firstVisibleItemScrollOffset != 0
                            ) {
                                listState.scrollToItem(0)
                            }
                        }

                        LaunchedEffect(bringToTop) {
                            if (bringToTop) {
                                scope.launch {
                                    if (scrollState.value != 0) {
                                        scrollState.animateScrollTo(0)
                                    } else if (listState.firstVisibleItemIndex != 0) {
                                        listState.animateScrollToItem(0)
                                    }
                                }.invokeOnCompletion { bringToTop = false }
                            }
                        }


                        showTopDivider = snapshotFlow {
                            scrollState.value >= 120 || listState.firstVisibleItemIndex != 0
                        }.collectAsStateValue(initial = false)

                        CompositionLocalProvider(
                            LocalTextStyle provides LocalTextStyle.current.run {
                                merge(lineHeight = if (lineHeight.isSpecified) (lineHeight.value * LocalReadingTextLineHeight.current).sp else TextUnit.Unspecified)
                            }
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Content(
                                    modifier = Modifier
                                        .pullToLoad(
                                            state = state,
                                            onScroll = { f ->
                                                if (abs(f) > 2f) {
                                                    isReaderScrollingDown = f < 0f
                                                }
                                            },
                                            enabled = isPullToSwitchArticleEnabled &&
                                                    !articleSwitchLocked
                                        ),
                                    contentPadding = paddings,
                                    content = content.text ?: "",
                                    feedName = feedName,
                                    title = title.toString(),
                                    author = author,
                                    link = link,
                                    publishedDate = publishedDate,
                                    isLoading = content is ReaderState.Loading,
                                    scrollState = scrollState,
                                    listState = listState,
                                    onImageClick = { imgUrl, altText ->
                                        currentImageData = ImageData(imgUrl, altText)
                                        showFullScreenImageViewer = true
                                    }
                                )
                                PullToLoadIndicator(
                                    state = state,
                                    canLoadPrevious = canLoadPreviousByPull,
                                    canLoadNext = canLoadNextByPull
                                )
                            }
                        }
                    }
                }
                // Bottom Bar
                if (readerState.articleId != null) {
                    BottomBar(
                        isShow = isShowToolBar,
                        isUnread = readingUiState.isUnread,
                        isStarred = readingUiState.isStarred,
                        isNextArticleAvailable = isNextArticleAvailable,
                        isFullContent = readerState.content is ReaderState.FullContent || readerState.content is ReaderState.Error,
                        isBoldCharacters = boldCharacters.value,
                        onUnread = {
                            readingViewModel.updateReadStatus(it)
                        },
                        onStarred = {
                            readingViewModel.updateStarredStatus(it)
                        },
                        onNextArticle = {
                            readingViewModel.loadNext()
                        },
                        onFullContent = {
                            if (it) readingViewModel.renderFullContent()
                            else readingViewModel.renderDescriptionContent()
                        },
                        onBoldCharacters = {
                            (!boldCharacters).put(context, coroutineScope)
                        },
                        onReadAloud = {
                            readingViewModel.textToSpeechManager.readHtml(
                                readerState.content.text ?: return@BottomBar
                            )
                        },
                        ttsButton = {
                            TtsButton(
                                onClick = {
                                    when (it) {
                                        TextToSpeechManager.State.Error -> {
                                            context.showToast("TextToSpeech initialization failed")
                                        }

                                        TextToSpeechManager.State.Idle -> {
                                            readingViewModel.textToSpeechManager.readHtml(
                                                readerState.content.text ?: ""
                                            )
                                        }

                                        is TextToSpeechManager.State.Reading -> {
                                            readingViewModel.textToSpeechManager.stop()
                                        }

                                        TextToSpeechManager.State.Preparing -> {/* no-op */
                                        }
                                    }
                                },
                                state = readingViewModel.textToSpeechManager.stateFlow.collectAsStateValue()
                            )
                        }
                    )
                }
            }
        }
    )
    if (showFullScreenImageViewer) {

        ReaderImageViewer(
            imageData = currentImageData,
            onDownloadImage = {
                readingViewModel.downloadImage(
                    it,
                    onSuccess = { context.showToast(context.getString(R.string.image_saved)) },
                    onFailure = {
                        // FIXME: crash the app for error report
                            th ->
                        throw th
                    }
                )
            },
            onDismissRequest = { showFullScreenImageViewer = false }
        )
    }
}
