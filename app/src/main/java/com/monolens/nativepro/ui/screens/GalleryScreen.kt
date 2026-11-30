package com.monolens.nativepro.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.monolens.nativepro.i18n.AppLang
import com.monolens.nativepro.i18n.AppStrings
import com.monolens.nativepro.model.BurstStatus
import com.monolens.nativepro.model.BwFilters
import com.monolens.nativepro.model.CapturedPhoto
import com.monolens.nativepro.model.FilterSettings
import com.monolens.nativepro.model.MfsrScale
import com.monolens.nativepro.sensors.LocationHelper
import com.monolens.nativepro.ui.components.formatShutterNs
import com.monolens.nativepro.ui.theme.MonoEmerald
import com.monolens.nativepro.ui.theme.MonoRed
import com.monolens.nativepro.ui.theme.MonoYellow
import com.monolens.nativepro.ui.theme.MonoZinc800
import com.monolens.nativepro.ui.theme.MonoZinc900
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun SnapseedLeafIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val leafPath = Path().apply {
            moveTo(w * 0.82f, h * 0.18f)
            cubicTo(w * 0.52f, h * 0.18f, w * 0.28f, h * 0.34f, w * 0.22f, h * 0.62f)
            cubicTo(w * 0.20f, h * 0.69f, w * 0.21f, h * 0.76f, w * 0.23f, h * 0.82f)
            cubicTo(w * 0.29f, h * 0.84f, w * 0.36f, h * 0.84f, w * 0.44f, h * 0.82f)
            cubicTo(w * 0.70f, h * 0.75f, w * 0.83f, h * 0.51f, w * 0.82f, h * 0.18f)
            close()
        }
        drawPath(leafPath, color = MonoEmerald.copy(alpha = 0.22f))
        drawPath(
            leafPath,
            color = MonoEmerald,
            style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawLine(
            color = MonoEmerald,
            start = Offset(w * 0.18f, h * 0.82f),
            end = Offset(w * 0.82f, h * 0.18f),
            strokeWidth = 3.2f,
            cap = StrokeCap.Round
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    photos: List<CapturedPhoto>,
    lang: AppLang,
    strings: AppStrings,
    toastMessage: String?,
    processingBurstId: String?,
    singleBurstProgress: Float,
    burstQueueProgress: Pair<Int, Int>?,
    onToggleLang: () -> Unit,
    onBack: () -> Unit,
    onDeletePhotos: suspend (Set<String>) -> Unit,
    onExportSingle: suspend (CapturedPhoto, Boolean) -> Unit,
    onExportBatch: suspend (List<CapturedPhoto>, String, (Int, Int) -> Unit) -> Boolean,
    onOpenInSnapseed: suspend (CapturedPhoto, String) -> Unit,
    onSaveEditedCopy: suspend (CapturedPhoto, FilterSettings) -> Boolean,
    onProcessSingleBurst: suspend (String, MfsrScale?) -> Boolean,
    onProcessAllPendingBursts: suspend () -> Unit
) {
    val scope = rememberCoroutineScope()

    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showBatchExportChoice by remember { mutableStateOf(false) }
    var isBatchExporting by remember { mutableStateOf(false) }
    var batchProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    var showSingleDeleteConfirm by remember { mutableStateOf(false) }
    var showSnapseedChoice by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var viewOriginal by remember { mutableStateOf(false) }
    var isEditing by remember { mutableStateOf(false) }
    var isSavingCopy by remember { mutableStateOf(false) }
    var isBusySingle by remember { mutableStateOf(false) }

    val selectedPhoto = selectedIndex?.let { idx -> photos.getOrNull(idx) }

    if (selectedPhoto != null && photos.isNotEmpty()) {
        if (isEditing) {
            GalleryEditorSheet(
                photo = selectedPhoto,
                lang = lang,
                strings = strings,
                isSavingCopy = isSavingCopy,
                onCancel = { isEditing = false },
                onSaveCopy = { editedSettings ->
                    scope.launch {
                        isSavingCopy = true
                        val ok = onSaveEditedCopy(selectedPhoto, editedSettings)
                        isSavingCopy = false
                        if (ok) {
                            isEditing = false
                            selectedIndex = 0
                        }
                    }
                }
            )
            return
        }

        // Full-Screen Photo Viewer (swipe left/right via HorizontalPager + pinch-zoom/pan)
        val safeInitialPage = (selectedIndex ?: 0).coerceIn(0, photos.lastIndex)
        val pagerState = rememberPagerState(
            initialPage = safeInitialPage,
            pageCount = { photos.size }
        )
        var isCurrentZoomed by remember { mutableStateOf(false) }

        LaunchedEffect(pagerState) {
            var lastPage = pagerState.currentPage
            snapshotFlow { pagerState.currentPage }.collect { page ->
                if (page != lastPage) {
                    lastPage = page
                    selectedIndex = page
                    viewOriginal = false
                    showInfo = false
                    isCurrentZoomed = false
                }
            }
        }

        LaunchedEffect(safeInitialPage, photos.size) {
            if (pagerState.currentPage != safeInitialPage && !pagerState.isScrollInProgress) {
                pagerState.scrollToPage(safeInitialPage)
                isCurrentZoomed = false
            }
        }

        val dateText = remember(selectedPhoto.timestamp, lang) {
            SimpleDateFormat(
                if (lang == AppLang.EN) "MM/dd/yyyy • HH:mm" else "dd/MM/yyyy • HH:mm",
                Locale.getDefault()
            ).format(Date(selectedPhoto.timestamp))
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isCurrentZoomed,
                key = { page -> photos[page].id },
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val pagePhoto = photos[page]
                val isCurrentPage = (page == pagerState.currentPage)
                val showOrig = isCurrentPage && viewOriginal && pagePhoto.originalPath != null
                val displayPath = if (showOrig) pagePhoto.originalPath!! else pagePhoto.bwPath

                var imgScale by remember(pagePhoto.id, showOrig) { mutableFloatStateOf(1f) }
                var imgOffset by remember(pagePhoto.id, showOrig) { mutableStateOf(Offset.Zero) }

                LaunchedEffect(imgScale, isCurrentPage) {
                    if (isCurrentPage) {
                        isCurrentZoomed = imgScale > 1.02f
                    }
                }

                LaunchedEffect(isCurrentPage) {
                    if (!isCurrentPage && imgScale != 1f) {
                        imgScale = 1f
                        imgOffset = Offset.Zero
                    }
                }

                AsyncImage(
                    model = File(displayPath),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pagePhoto.id, showOrig) {
                            awaitEachGesture {
                                var zoom = 1f
                                var pan = Offset.Zero
                                var pastTouchSlop = false
                                val touchSlop = viewConfiguration.touchSlop
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val canceled = event.changes.any { it.isConsumed }
                                    if (!canceled) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val pointerCount = event.changes.count { it.pressed }

                                        if (!pastTouchSlop) {
                                            zoom *= zoomChange
                                            pan += panChange
                                            val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                            val zoomMotion = abs(1f - zoom) * centroidSize
                                            val panMotion = pan.getDistance()
                                            if (zoomMotion > touchSlop || (imgScale > 1.02f && panMotion > touchSlop) || pointerCount > 1) {
                                                pastTouchSlop = true
                                            }
                                        }

                                        if (pastTouchSlop) {
                                            if (zoomChange != 1f || (imgScale > 1.02f && panChange != Offset.Zero) || pointerCount > 1) {
                                                val nextScale = (imgScale * zoomChange).coerceIn(1f, 5f)
                                                imgScale = nextScale
                                                if (nextScale > 1.02f) {
                                                    val maxX = (size.width * (nextScale - 1f)) / 2f
                                                    val maxY = (size.height * (nextScale - 1f)) / 2f
                                                    val nextOff = imgOffset + panChange
                                                    imgOffset = Offset(
                                                        x = nextOff.x.coerceIn(-maxX, maxX),
                                                        y = nextOff.y.coerceIn(-maxY, maxY)
                                                    )
                                                } else {
                                                    imgOffset = Offset.Zero
                                                }
                                                event.changes.forEach {
                                                    if (it.positionChanged()) it.consume()
                                                }
                                            }
                                        }
                                    }
                                } while (!canceled && event.changes.any { it.pressed })
                            }
                        }
                        .pointerInput(pagePhoto.id, showOrig) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (imgScale > 1.05f) {
                                        imgScale = 1f
                                        imgOffset = Offset.Zero
                                    } else {
                                        imgScale = 2.5f
                                    }
                                }
                            )
                        }
                        .graphicsLayer {
                            scaleX = imgScale
                            scaleY = imgScale
                            translationX = imgOffset.x
                            translationY = imgOffset.y
                        }
                )
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable {
                            selectedIndex = null
                            showInfo = false
                            viewOriginal = false
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(dateText, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    if (selectedPhoto.latitude != null && selectedPhoto.longitude != null) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = strings.gpsLabel,
                            tint = MonoYellow,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (showInfo) Color.White else Color.Black.copy(alpha = 0.45f))
                        .clickable { showInfo = !showInfo },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = if (showInfo) Color.Black else Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // B&W vs Original toggle pill
            if (selectedPhoto.originalPath != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 62.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (!viewOriginal) Color.White else Color.Transparent)
                            .clickable { viewOriginal = false }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(strings.bwPill, color = if (!viewOriginal) Color.Black else Color.LightGray, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (viewOriginal) MonoYellow else Color.Transparent)
                            .clickable { viewOriginal = true }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Text(strings.origDngPill, color = if (viewOriginal) Color.Black else Color.LightGray, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Prev / Next arrows
            val curIdx = pagerState.currentPage
            if (curIdx > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 6.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.28f))
                        .clickable {
                            scope.launch {
                                pagerState.animateScrollToPage((curIdx - 1).coerceAtLeast(0))
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
            if (curIdx < photos.lastIndex) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 6.dp)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.28f))
                        .clickable {
                            scope.launch {
                                pagerState.animateScrollToPage((curIdx + 1).coerceAtMost(photos.lastIndex))
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }

            // Info panel
            if (showInfo) {
                val fDef = BwFilters.getDef(selectedPhoto.settings.colorFilter)
                val fLabel = if (lang == AppLang.EN) fDef.labelEn else fDef.labelPt
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 84.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(MonoZinc900.copy(alpha = 0.94f))
                        .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(strings.imageInfoTitle.uppercase(), color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Icon(Icons.Default.Close, contentDescription = null, tint = Color.Gray, modifier = Modifier.size(16.dp).clickable { showInfo = false })
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        InfoCell(strings.fileLabel, if (selectedPhoto.dngPath != null) "RAW Bayer DNG + JPEG" else "JPEG High Quality", Modifier.weight(1f))
                        InfoCell(strings.resolutionLabel, "${selectedPhoto.width} × ${selectedPhoto.height}", Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        InfoCell(strings.opticalFilterLabel, fLabel, Modifier.weight(1f))
                        val modeDisplay = if (selectedPhoto.captureMode == com.monolens.nativepro.model.CaptureMode.ZSL_RAW &&
                            selectedPhoto.burstStatus == BurstStatus.READY
                        ) {
                            "${strings.modeName(selectedPhoto.captureMode)} · ${selectedPhoto.mfsrScale.id.uppercase()}"
                        } else {
                            strings.modeName(selectedPhoto.captureMode)
                        }
                        InfoCell(strings.modeLabel, modeDisplay, Modifier.weight(1f))
                    }
                    if (selectedPhoto.iso > 0 || selectedPhoto.exposureTimeNs > 0L) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            InfoCell("ISO", "${selectedPhoto.iso}", Modifier.weight(1f))
                            InfoCell(strings.shutterSpeed, formatShutterNs(selectedPhoto.exposureTimeNs), Modifier.weight(1f))
                        }
                    }
                    val lensText = buildString {
                        if (selectedPhoto.focalLength35mm > 0) append("${selectedPhoto.focalLength35mm}mm eq")
                        if (selectedPhoto.aperture > 0f) {
                            if (isNotEmpty()) append(" · ")
                            append(String.format(Locale.US, "f/%.1f", selectedPhoto.aperture))
                        }
                    }
                    val gpsText = if (selectedPhoto.latitude != null && selectedPhoto.longitude != null) {
                        LocationHelper.formatCoordinates(selectedPhoto.latitude, selectedPhoto.longitude)
                    } else {
                        strings.gpsNoFix
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        if (lensText.isNotEmpty()) {
                            InfoCell(strings.lensInfoLabel, lensText, Modifier.weight(1f))
                        }
                        InfoCell(strings.gpsTagLabel, gpsText, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        InfoCell(strings.gammaLabel, String.format(Locale.US, "%.2f", selectedPhoto.settings.midTone), Modifier.weight(1f))
                        InfoCell(strings.contrastLabel, "${((selectedPhoto.settings.contrast - 1f) * 100f).roundToInt()}%", Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth()) {
                        InfoCell(strings.grainLabel, "${(selectedPhoto.settings.grain * 100f).roundToInt()}%", Modifier.weight(1f))
                        InfoCell(strings.vignetteLabel, "${(selectedPhoto.settings.vignette * 100f).roundToInt()}%", Modifier.weight(1f))
                    }
                }
            }

            // Deferred ZSL Burst Status / Action Banner (above Viewer Actions Bar)
            val isBurstActionable = selectedPhoto.burstDirPath != null &&
                (selectedPhoto.burstStatus == BurstStatus.PENDING ||
                    selectedPhoto.burstStatus == BurstStatus.PROCESSING ||
                    selectedPhoto.burstStatus == BurstStatus.FAILED)
            if (isBurstActionable && !showInfo) {
                val isMergingThis = processingBurstId == selectedPhoto.id ||
                    selectedPhoto.burstStatus == BurstStatus.PROCESSING
                var chosenScale by remember(selectedPhoto.id) { mutableStateOf(selectedPhoto.mfsrScale) }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 76.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MonoZinc900.copy(alpha = 0.94f))
                        .border(
                            1.dp,
                            if (selectedPhoto.burstStatus == BurstStatus.FAILED) MonoRed.copy(alpha = 0.6f)
                            else MonoYellow.copy(alpha = 0.5f),
                            RoundedCornerShape(14.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = if (isMergingThis) {
                                    "${strings.zslProcessingBadge} ${(singleBurstProgress * 100f).roundToInt()}%"
                                } else if (selectedPhoto.burstStatus == BurstStatus.FAILED) {
                                    strings.zslProcessedError
                                } else {
                                    strings.zslQueueBadge(selectedPhoto.burstFrameCount)
                                },
                                color = if (selectedPhoto.burstStatus == BurstStatus.FAILED) MonoRed else MonoYellow,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = strings.zslPendingNote,
                                color = Color.LightGray,
                                fontSize = 10.sp,
                                lineHeight = 13.sp
                            )
                        }
                        if (isMergingThis) {
                            CircularProgressIndicator(
                                color = MonoYellow,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MonoYellow)
                                    .clickable(enabled = processingBurstId == null && burstQueueProgress == null) {
                                        scope.launch { onProcessSingleBurst(selectedPhoto.id, chosenScale) }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = if (selectedPhoto.burstStatus == BurstStatus.FAILED) {
                                        strings.zslRetryBtn
                                    } else {
                                        strings.zslProcessSingleBtn(selectedPhoto.burstFrameCount)
                                    },
                                    color = Color.Black,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (!isMergingThis) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(
                                MfsrScale.SCALE_1X to strings.zslScale1xShort,
                                MfsrScale.SCALE_2X to strings.zslScale2xShort
                            ).forEach { (sc, label) ->
                                val active = chosenScale == sc
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) MonoYellow.copy(alpha = 0.18f) else MonoZinc800.copy(alpha = 0.72f))
                                        .border(
                                            1.dp,
                                            if (active) MonoYellow.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.08f),
                                            RoundedCornerShape(8.dp)
                                        )
                                        .clickable { chosenScale = sc }
                                        .padding(vertical = 5.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) MonoYellow else Color.LightGray,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Viewer Actions Bar
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
                    .navigationBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ViewerActionItem(
                    label = strings.exportBw,
                    tint = Color.White,
                    enabled = !isBusySingle,
                    onClick = {
                        scope.launch {
                            isBusySingle = true
                            onExportSingle(selectedPhoto, false)
                            isBusySingle = false
                        }
                    }
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }

                if (selectedPhoto.dngPath != null || selectedPhoto.originalPath != null) {
                    ViewerActionItem(
                        label = strings.exportDng,
                        tint = MonoYellow,
                        enabled = !isBusySingle,
                        onClick = {
                            scope.launch {
                                isBusySingle = true
                                onExportSingle(selectedPhoto, true)
                                isBusySingle = false
                            }
                        }
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, tint = MonoYellow, modifier = Modifier.size(22.dp))
                    }
                }

                ViewerActionItem(
                    label = strings.reedit,
                    tint = Color.White,
                    enabled = !isBusySingle,
                    onClick = {
                        showInfo = false
                        viewOriginal = false
                        isEditing = true
                    }
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                }

                ViewerActionItem(
                    label = strings.snapseedLabel,
                    tint = MonoEmerald,
                    enabled = !isBusySingle,
                    onClick = {
                        val hasDng = selectedPhoto.dngPath != null && File(selectedPhoto.dngPath).exists()
                        if (hasDng) {
                            showSnapseedChoice = true
                        } else {
                            scope.launch {
                                isBusySingle = true
                                onOpenInSnapseed(selectedPhoto, "jpg")
                                isBusySingle = false
                            }
                        }
                    }
                ) {
                    SnapseedLeafIcon()
                }

                ViewerActionItem(
                    label = strings.delete,
                    tint = MonoRed,
                    enabled = !isBusySingle,
                    onClick = { showSingleDeleteConfirm = true }
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MonoRed, modifier = Modifier.size(22.dp))
                }
            }

            // Toast
            if (toastMessage != null) {
                GalleryToast(toastMessage, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 86.dp))
            }

            // Snapseed JPG / DNG Chooser
            if (showSnapseedChoice) {
                ChoiceDialogOverlay(
                    title = strings.snapseedChooseTitle,
                    description = strings.snapseedChooseDesc,
                    onDismiss = { showSnapseedChoice = false }
                ) {
                    DialogButton(strings.snapseedOptionDng, MonoYellow, Color.Black) {
                        showSnapseedChoice = false
                        scope.launch {
                            isBusySingle = true
                            onOpenInSnapseed(selectedPhoto, "dng")
                            isBusySingle = false
                        }
                    }
                    DialogButton(strings.snapseedOptionJpg, Color.White, Color.Black) {
                        showSnapseedChoice = false
                        scope.launch {
                            isBusySingle = true
                            onOpenInSnapseed(selectedPhoto, "jpg")
                            isBusySingle = false
                        }
                    }
                    DialogButton(strings.cancel, MonoZinc800, Color.White) {
                        showSnapseedChoice = false
                    }
                }
            }

            // Single Delete Confirm
            if (showSingleDeleteConfirm) {
                ChoiceDialogOverlay(
                    title = "${strings.deletePhotoTitle}?",
                    description = strings.irreversibleMsg,
                    onDismiss = { showSingleDeleteConfirm = false }
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.weight(1f)) {
                            DialogButton(strings.cancel, MonoZinc800, Color.White) {
                                showSingleDeleteConfirm = false
                            }
                        }
                        Box(modifier = Modifier.weight(1f)) {
                            DialogButton(strings.confirmDelete, MonoRed, Color.White) {
                                showSingleDeleteConfirm = false
                                val id = selectedPhoto.id
                                val nextIdx = when {
                                    photos.size <= 1 -> null
                                    curIdx >= photos.lastIndex -> photos.lastIndex - 1
                                    else -> curIdx
                                }
                                selectedIndex = nextIdx
                                scope.launch { onDeletePhotos(setOf(id)) }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Grid View
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Sticky Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isSelectionMode) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable(enabled = !isBatchExporting) {
                                    isSelectionMode = false
                                    selectedIds = emptySet()
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(strings.cancel, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(
                            strings.selectedCount(selectedIds.size),
                            color = Color.White,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (photos.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable(enabled = !isBatchExporting) {
                                    selectedIds = if (selectedIds.size == photos.size) emptySet() else photos.map { it.id }.toSet()
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                if (selectedIds.size == photos.size) strings.deselectAll else strings.selectAll,
                                color = MonoYellow,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .size(32.dp)
                                .clickable { onBack() }
                        )
                        Column(modifier = Modifier.padding(start = 6.dp)) {
                            Text(strings.galleryTitle, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(strings.galleryCount(photos.size), color = Color.Gray, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    val pendingBurstsCount = photos.count {
                        (it.burstStatus == BurstStatus.PENDING || it.burstStatus == BurstStatus.FAILED) &&
                            it.burstDirPath != null
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (burstQueueProgress != null) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MonoYellow.copy(alpha = 0.18f))
                                    .border(1.dp, MonoYellow.copy(alpha = 0.6f), RoundedCornerShape(50))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                CircularProgressIndicator(color = MonoYellow, modifier = Modifier.size(12.dp), strokeWidth = 2.dp)
                                Text(
                                    text = strings.zslProcessingProgress(burstQueueProgress.first, burstQueueProgress.second),
                                    color = MonoYellow,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else if (pendingBurstsCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(MonoYellow)
                                    .clickable(enabled = processingBurstId == null) {
                                        scope.launch { onProcessAllPendingBursts() }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = strings.zslProcessQueueBtn(pendingBurstsCount),
                                    color = Color.Black,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.White.copy(alpha = 0.10f))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                .clickable { onToggleLang() }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null, tint = Color.LightGray, modifier = Modifier.size(13.dp))
                            Text(strings.langPill, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                        }
                        if (photos.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                                    .clickable {
                                        isSelectionMode = true
                                        selectedIds = emptySet()
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(strings.select, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }

            if (photos.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        Text(strings.galleryEmpty, color = Color.LightGray, fontSize = 14.sp, fontFamily = FontFamily.Monospace)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(strings.galleryEmptySub, color = Color.Gray, fontSize = 12.sp, textAlign = TextAlign.Center)
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 108.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    itemsIndexed(photos, key = { _, item -> item.id }) { idx, item ->
                        val isSel = item.id in selectedIds
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .background(MonoZinc900)
                                .combinedClickable(
                                    onClick = {
                                        if (isBatchExporting) return@combinedClickable
                                        if (isSelectionMode) {
                                            selectedIds = if (isSel) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            selectedIndex = idx
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) {
                                            isSelectionMode = true
                                            selectedIds = setOf(item.id)
                                        }
                                    }
                                )
                        ) {
                            AsyncImage(
                                model = File(item.thumbnailPath),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        if (isSelectionMode && isSel) {
                                            scaleX = 0.90f
                                            scaleY = 0.90f
                                        }
                                    }
                            )

                            if (isSelectionMode && isSel) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .border(2.dp, MonoYellow)
                                )
                            }

                            if (isSelectionMode) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (isSel) MonoYellow else Color.Black.copy(alpha = 0.55f))
                                        .border(1.5.dp, if (isSel) MonoYellow else Color.White.copy(alpha = 0.8f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSel) {
                                        Icon(Icons.Default.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }

                            val isItemMerging = processingBurstId == item.id || item.burstStatus == BurstStatus.PROCESSING
                            if (isItemMerging) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MonoYellow)
                                        .padding(horizontal = 5.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(9.dp), strokeWidth = 1.5.dp)
                                    Text(
                                        text = "${(singleBurstProgress * 100f).roundToInt()}%",
                                        color = Color.Black,
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            } else if (item.burstStatus == BurstStatus.PENDING && item.burstDirPath != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MonoYellow.copy(alpha = 0.92f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = strings.zslQueueBadge(item.burstFrameCount),
                                        color = Color.Black,
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            } else if (item.burstStatus == BurstStatus.FAILED && item.burstDirPath != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MonoRed.copy(alpha = 0.90f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = strings.zslFailedBadge,
                                        color = Color.White,
                                        fontSize = 8.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            } else if (item.dngPath != null || item.originalPath != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (item.dngPath != null) "RAW DNG" else "RAW",
                                        color = MonoYellow,
                                        fontSize = 9.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Multi-Select Bottom Bar (Export + Delete)
        if (isSelectionMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.92f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f))
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedIds.isEmpty()) {
                    Text(
                        strings.tapToSelect,
                        color = Color.Gray,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val canAct = selectedIds.isNotEmpty() && !isBatchExporting
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (canAct) Color.White else Color.White.copy(alpha = 0.35f))
                            .clickable(enabled = canAct) {
                                val selList = photos.filter { it.id in selectedIds }
                                val hasAnyRaw = selList.any { it.dngPath != null || it.originalPath != null }
                                if (hasAnyRaw) {
                                    showBatchExportChoice = true
                                } else {
                                    scope.launch {
                                        isBatchExporting = true
                                        val ok = onExportBatch(selList, "bw") { d, t -> batchProgress = d to t }
                                        isBatchExporting = false
                                        batchProgress = null
                                        if (ok) {
                                            isSelectionMode = false
                                            selectedIds = emptySet()
                                        }
                                    }
                                }
                            }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isBatchExporting) {
                            CircularProgressIndicator(color = Color.Black, modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Download, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = if (isBatchExporting && batchProgress != null) {
                                strings.exportingProgress(batchProgress!!.first, batchProgress!!.second)
                            } else {
                                strings.exportSelected(selectedIds.size)
                            },
                            color = Color.Black,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (canAct) MonoRed else MonoRed.copy(alpha = 0.35f))
                            .clickable(enabled = canAct) { showBatchDeleteConfirm = true }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Text(
                            text = strings.deleteSelected(selectedIds.size),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }
        }

        if (toastMessage != null) {
            GalleryToast(toastMessage, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 86.dp))
        }

        if (showBatchExportChoice) {
            val selList = photos.filter { it.id in selectedIds }
            val rawCount = selList.count { it.dngPath != null || it.originalPath != null }
            ChoiceDialogOverlay(
                title = strings.exportBatchTitle,
                description = strings.exportBatchDesc(selList.size, rawCount),
                onDismiss = { showBatchExportChoice = false }
            ) {
                DialogButton(strings.exportBatchBwOnly(selList.size), Color.White, Color.Black) {
                    showBatchExportChoice = false
                    scope.launch {
                        isBatchExporting = true
                        val ok = onExportBatch(selList, "bw") { d, t -> batchProgress = d to t }
                        isBatchExporting = false
                        batchProgress = null
                        if (ok) {
                            isSelectionMode = false
                            selectedIds = emptySet()
                        }
                    }
                }
                DialogButton(strings.exportBatchDngOnly(rawCount), MonoYellow, Color.Black) {
                    showBatchExportChoice = false
                    scope.launch {
                        isBatchExporting = true
                        val ok = onExportBatch(selList, "dng") { d, t -> batchProgress = d to t }
                        isBatchExporting = false
                        batchProgress = null
                        if (ok) {
                            isSelectionMode = false
                            selectedIds = emptySet()
                        }
                    }
                }
                DialogButton(strings.exportBatchBoth(selList.size, rawCount), MonoZinc800, Color.White) {
                    showBatchExportChoice = false
                    scope.launch {
                        isBatchExporting = true
                        val ok = onExportBatch(selList, "both") { d, t -> batchProgress = d to t }
                        isBatchExporting = false
                        batchProgress = null
                        if (ok) {
                            isSelectionMode = false
                            selectedIds = emptySet()
                        }
                    }
                }
                DialogButton(strings.cancel, Color.Transparent, Color.LightGray) {
                    showBatchExportChoice = false
                }
            }
        }

        if (showBatchDeleteConfirm) {
            ChoiceDialogOverlay(
                title = "${strings.deleteBatchTitle} (${selectedIds.size})",
                description = strings.irreversibleBatchMsg,
                onDismiss = { showBatchDeleteConfirm = false }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.weight(1f)) {
                        DialogButton(strings.cancel, MonoZinc800, Color.White) {
                            showBatchDeleteConfirm = false
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        DialogButton(strings.confirmDelete, MonoRed, Color.White) {
                            val ids = selectedIds
                            showBatchDeleteConfirm = false
                            isSelectionMode = false
                            selectedIds = emptySet()
                            scope.launch { onDeletePhotos(ids) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerActionItem(
    label: String,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        icon()
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label.uppercase(),
            color = tint.copy(alpha = if (enabled) 0.9f else 0.4f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun InfoCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(label, color = Color.Gray, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        Text(value, color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun GalleryToast(msg: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MonoZinc900.copy(alpha = 0.95f))
            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(msg, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChoiceDialogOverlay(
    title: String,
    description: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.8f))
            .clickable { onDismiss() }
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MonoZinc900)
                .border(1.dp, MonoZinc800, RoundedCornerShape(20.dp))
                .clickable(enabled = false) {}
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(description, color = Color.LightGray, fontSize = 13.sp, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun DialogButton(
    text: String,
    bg: Color,
    fg: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
