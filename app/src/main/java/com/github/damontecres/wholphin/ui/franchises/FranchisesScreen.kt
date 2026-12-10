package com.github.damontecres.wholphin.ui.franchises

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.services.FranchiseChapter
import com.github.damontecres.wholphin.services.FranchiseDebut
import com.github.damontecres.wholphin.services.FranchiseFinale
import com.github.damontecres.wholphin.services.FranchiseNode
import com.github.damontecres.wholphin.services.FranchisePackSummary
import com.github.damontecres.wholphin.services.FranchiseRouteState
import com.github.damontecres.wholphin.services.FranchiseRouteSummary
import com.github.damontecres.wholphin.services.computeCountdown
import com.github.damontecres.wholphin.services.needsLightForeground
import com.github.damontecres.wholphin.services.parseAccentArgb
import com.github.damontecres.wholphin.services.roadLabelOnLeft
import com.github.damontecres.wholphin.services.roadPosterTilt
import com.github.damontecres.wholphin.services.roadWaveOffset
import com.github.damontecres.wholphin.ui.components.LoadingPage
import com.github.damontecres.wholphin.ui.tryRequestFocus
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// Palette faithful to Doomsday's editorial dark theme
private val Ink = Color(0xFF0A0A0B)
private val Ink2 = Color(0xFF111113)
private val Ink3 = Color(0xFF19191C)
private val RoadAsphalt = Color(0xFF1D1D20)
private val SheetBgTop = Color(0xFF15232A)
private val SheetBgBottom = Color(0xFF0C1417)
private val Fg = Color(0xFFF5F5F4)
private val Muted = Color(0xFFA3A3A0)
private val Dim = Color(0xFF64645F)
private val Line = Color.White.copy(alpha = 0.10f)
private val LineStrong = Color.White.copy(alpha = 0.22f)
private val DoomGreen = Color(0xFF5CE39A)
private val DoomBg = Color(0xFF07130D)
private val Amber = Color(0xFFF4B13E)

private val DisplayFont =
    FontFamily(
        Font(R.font.big_shoulders_display_bold, FontWeight.Bold),
        Font(R.font.big_shoulders_display_extrabold, FontWeight.ExtraBold),
    )

private val GrayscaleFilter: ColorFilter by lazy {
    ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
}

/**
 * Fork-only (GooseFlix #1779): Native Android TV Franchises watch-guide screen faithfully
 * capturing `tjklint/jellyfin-doomsday`'s full visual layout — edge-to-edge Hero, segmented Saga
 * bar, franchise/route switcher, top Countdown strip, halftone Chapter headers with grayscale→color
 * Character Debuts, continuous winding S-curve road with glowing watched stripe and tilted posters,
 * dramatic bottom Finale card, and card-grid Franchise Picker.
 */
@Composable
fun FranchisesScreen(
    modifier: Modifier = Modifier,
    viewModel: FranchisesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    var activeNode by remember { mutableStateOf<FranchiseNode?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    val primaryFocusRequester = remember { FocusRequester() }

    val modalNode =
        activeNode?.let { open ->
            state.routeState?.allNodes?.firstOrNull { it.key == open.key } ?: open
        }

    LaunchedEffect(state.routeState?.pack?.id, state.routeState?.route?.id) {
        if (state.routeState != null) {
            primaryFocusRequester.tryRequestFocus()
        }
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(Ink),
    ) {
        when {
            state.loading -> {
                LoadingPage(modifier = Modifier.fillMaxSize())
            }

            state.error != null && state.routeState == null -> {
                FranchisesErrorState(
                    message = state.error ?: "Franchises are unavailable.",
                    onRetry = { viewModel.loadInitial(forceRefresh = true) },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            state.routeState != null -> {
                val routeState = state.routeState!!
                val accentArgb = parseAccentArgb(routeState.pack.theme.accent)
                val accent = Color(accentArgb)
                val onAccent = if (needsLightForeground(accentArgb)) Color.White else Ink

                // Precompute global road offsets per chapter so the S-curve continues across phases
                val chapterEntries =
                    remember(routeState) {
                        var offset = 0
                        routeState.chapters.map { ch ->
                            val startOffset = offset
                            offset += ch.nodes.size
                            startOffset to ch
                        }
                    }

                LazyColumn(
                    contentPadding = PaddingValues(bottom = 56.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // 1. Edge-to-edge Hero at the very top (Hero.svelte)
                    item(key = "hero_${routeState.pack.id}_${routeState.route.id}") {
                        FranchiseHero(
                            routeState = routeState,
                            accent = accent,
                            onAccent = onAccent,
                            backdropUrlFor = viewModel::backdropUrlFor,
                            logoUrlFor = viewModel::logoUrlFor,
                            primaryFocusRequester = primaryFocusRequester,
                            onPlayOrResume = viewModel::playOrResume,
                            onOpenDetails = { node -> activeNode = node },
                        )
                    }

                    // 2. Franchise pills + Underlined route tabs right below the Hero (starwars.jpg)
                    item(key = "switcher_${routeState.pack.id}_${routeState.route.id}") {
                        FranchiseAndRouteBar(
                            packs = state.visiblePacks,
                            selectedPackId = state.selectedPackId,
                            routes = routeState.pack.routes,
                            selectedRouteId = routeState.route.id,
                            accent = accent,
                            onSelectPack = viewModel::selectPack,
                            onSelectRoute = viewModel::selectRoute,
                            onManageFranchises = { showPicker = true },
                        )
                    }

                    // 3. Top Countdown strip (demo.gif frame 0)
                    routeState.finale?.let { finale ->
                        item(key = "countdown_${routeState.pack.id}") {
                            FinaleCountdownBanner(
                                finale = finale,
                                modifier = Modifier.padding(start = 36.dp, end = 36.dp, top = 16.dp, bottom = 12.dp),
                            )
                        }
                    }

                    // 4. Chapters + continuous winding S-curve road stops (PathMap.svelte)
                    chapterEntries.forEachIndexed { chapterPos, (startOffset, chapter) ->
                        val isLastChapter = chapterPos == chapterEntries.lastIndex
                        val roadContinuesAfterChapter = !isLastChapter || routeState.finale != null
                        val lastWatchedInChapter = chapter.nodes.indexOfLast { it.isWatched }

                        item(key = "chapter_hdr_${routeState.pack.id}_${routeState.route.id}_${chapter.index}_${chapter.title}") {
                            ChapterHeaderCard(
                                chapter = chapter,
                                accent = accent,
                                backdropUrlFor = viewModel::backdropUrlFor,
                                onClickDebut = { debut ->
                                    val node = routeState.allNodes.firstOrNull { it.key == debut.nodeKey }
                                    if (node != null) activeNode = node
                                },
                                modifier =
                                    Modifier.padding(
                                        start = 36.dp,
                                        end = 36.dp,
                                        top = if (chapterPos == 0) 20.dp else 0.dp,
                                    ),
                            )
                        }

                        items(
                            count = chapter.nodes.size,
                            key = { k -> "stop_${routeState.pack.id}_${routeState.route.id}_${chapter.index}_${chapter.nodes[k].key}" },
                        ) { k ->
                            val node = chapter.nodes[k]
                            RoadStopItem(
                                node = node,
                                globalIndex = startOffset + k,
                                indexInChapter = k,
                                chapterSize = chapter.nodes.size,
                                lastWatchedInChapter = lastWatchedInChapter,
                                continuesAfterChapter = roadContinuesAfterChapter,
                                posterUrl = viewModel.posterUrlFor(node),
                                isNextUp = node.key == routeState.nextUpKey,
                                accent = accent,
                                onAccent = onAccent,
                                onClick = { activeNode = node },
                            )
                        }
                    }

                    // 5. Dramatic Bottom Finale card where the road ends (Finale.svelte / finale.jpg)
                    routeState.finale?.let { finale ->
                        item(key = "finale_end_${routeState.pack.id}") {
                            FinaleEndCard(
                                finale = finale,
                                modifier = Modifier.padding(horizontal = 36.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (modalNode != null) {
        val routeState = state.routeState
        val accentArgb = parseAccentArgb(routeState?.pack?.theme?.accent)
        val accent = Color(accentArgb)
        val onAccent = if (needsLightForeground(accentArgb)) Color.White else Ink
        NodeActionDialog(
            node = modalNode,
            posterUrl = viewModel.posterUrlFor(modalNode),
            accent = accent,
            onAccent = onAccent,
            busy = state.busyNodeKey == modalNode.key,
            onPlay = {
                activeNode = null
                viewModel.playOrResume(modalNode)
            },
            onOpenDetails = {
                activeNode = null
                viewModel.openDetails(modalNode)
            },
            onRequest = { viewModel.requestMissing(modalNode) },
            onToggleWatched = { viewModel.toggleWatchedElsewhere(modalNode) },
            onDismiss = { activeNode = null },
        )
    }

    if (showPicker) {
        val accentArgb = parseAccentArgb(state.routeState?.pack?.theme?.accent)
        FranchisePickerDialog(
            allPacks = state.allPacks,
            initialChosen = state.chosenIds,
            accent = Color(accentArgb),
            onAccent = if (needsLightForeground(accentArgb)) Color.White else Ink,
            saving = state.savingChoices,
            onSave = { selected ->
                viewModel.saveChoices(selected)
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun FranchiseAndRouteBar(
    packs: List<FranchisePackSummary>,
    selectedPackId: String?,
    routes: List<FranchiseRouteSummary>,
    selectedRouteId: String,
    accent: Color,
    onSelectPack: (String) -> Unit,
    onSelectRoute: (String) -> Unit,
    onManageFranchises: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 18.dp, bottom = 6.dp),
    ) {
        // Franchise pills on left + Edit button on right (matching starwars.jpg)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp),
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                items(packs, key = { it.id }) { pack ->
                    val selected = pack.id == selectedPackId
                    val packAccent = Color(parseAccentArgb(pack.theme.accent))
                    Surface(
                        onClick = { onSelectPack(pack.id) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
                        colors =
                            ClickableSurfaceDefaults.colors(
                                containerColor = if (selected) packAccent.copy(alpha = 0.22f) else Ink2,
                                focusedContainerColor = packAccent.copy(alpha = 0.35f),
                                contentColor = if (selected) Fg else Muted,
                                focusedContentColor = Fg,
                            ),
                        border =
                            ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.5.dp, if (selected) packAccent else Line)),
                                focusedBorder = Border(BorderStroke(2.dp, Fg)),
                            ),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(packAccent),
                            )
                            Text(
                                text = pack.displayShortName.uppercase(),
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                letterSpacing = 1.6.sp,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Surface(
                onClick = onManageFranchises,
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                colors =
                    ClickableSurfaceDefaults.colors(
                        containerColor = Color.Transparent,
                        focusedContainerColor = Color.White.copy(alpha = 0.14f),
                        contentColor = Muted,
                        focusedContentColor = Fg,
                    ),
                border =
                    ClickableSurfaceDefaults.border(
                        border = Border(BorderStroke(1.dp, Line)),
                        focusedBorder = Border(BorderStroke(2.dp, Fg)),
                    ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "EDIT",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        letterSpacing = 1.6.sp,
                    )
                }
            }
        }

        // Underlined Route Tabs: "RELEASE ORDER 55   CHRONOLOGICAL 55   ROAD TO DOOMSDAY 20"
        if (routes.size > 1) {
            Column(modifier = Modifier.padding(horizontal = 36.dp)) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    items(routes, key = { it.id }) { route ->
                        val selected = route.id == selectedRouteId
                        var focused by remember { mutableStateOf(false) }
                        Surface(
                            onClick = { onSelectRoute(route.id) },
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                            colors =
                                ClickableSurfaceDefaults.colors(
                                    containerColor = Color.Transparent,
                                    focusedContainerColor = Color.White.copy(alpha = 0.08f),
                                    contentColor = if (selected) Fg else Muted,
                                    focusedContentColor = Fg,
                                ),
                            border =
                                ClickableSurfaceDefaults.border(
                                    border = Border.None,
                                    focusedBorder = Border(BorderStroke(1.5.dp, Fg)),
                                ),
                            modifier = Modifier.onFocusChanged { focused = it.isFocused },
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = route.name.uppercase(),
                                        fontFamily = DisplayFont,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 20.sp,
                                        letterSpacing = 1.6.sp,
                                        color = if (selected || focused) Fg else Dim,
                                    )
                                    if (route.nodeCount > 0) {
                                        Text(
                                            text = route.nodeCount.toString(),
                                            fontFamily = DisplayFont,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = if (selected) Muted else Dim,
                                            modifier = Modifier.padding(bottom = 2.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Box(
                                    modifier =
                                        Modifier
                                            .height(2.5.dp)
                                            .width(if (selected) 72.dp else 0.dp)
                                            .background(accent),
                                )
                            }
                        }
                    }
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Line),
                )
            }
        }
    }
}

@Composable
private fun FranchiseHero(
    routeState: FranchiseRouteState,
    accent: Color,
    onAccent: Color,
    backdropUrlFor: (FranchiseNode) -> String?,
    logoUrlFor: (FranchiseNode) -> String?,
    primaryFocusRequester: FocusRequester,
    onPlayOrResume: (FranchiseNode) -> Unit,
    onOpenDetails: (FranchiseNode) -> Unit,
) {
    val nextUp = routeState.nextUpNode
    val featured = routeState.featuredNode
    val backdropUrl = featured?.let(backdropUrlFor)
    val logoUrl = featured?.let(logoUrlFor)
    var logoFailed by remember(featured?.key) { mutableStateOf(false) }

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(378.dp)
                .background(Ink2),
    ) {
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            HalftoneDotOverlay(
                color = Color.White.copy(alpha = 0.08f),
                stepDp = 8f,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Dual cinematic gradient scrim matching Hero.svelte
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Ink.copy(alpha = 0.96f),
                            0.40f to Ink.copy(alpha = 0.72f),
                            0.78f to Ink.copy(alpha = 0.14f),
                            1.0f to Color.Transparent,
                        ),
                    ),
        )
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            0.55f to Ink.copy(alpha = 0.45f),
                            1.0f to Ink,
                        ),
                    ),
        )

        Column(
            verticalArrangement = Arrangement.SpaceBetween,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(start = 36.dp, end = 36.dp, top = 26.dp, bottom = 18.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.widthIn(max = 560.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = routeState.pack.name.uppercase(),
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        letterSpacing = 2.2.sp,
                        color = Muted,
                    )
                    Text(
                        text = "/",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        color = accent,
                    )
                    Text(
                        text = routeState.route.name.uppercase(),
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp,
                        letterSpacing = 2.2.sp,
                        color = Muted,
                    )
                }

                val tagText =
                    when {
                        nextUp != null && nextUp.isInProgress -> "CONTINUE WATCHING"
                        nextUp != null -> "UP NEXT"
                        featured != null && featured.isOwned -> "YOU'RE CAUGHT UP"
                        else -> null
                    }
                if (tagText != null) {
                    val caughtUp = nextUp == null
                    Box(
                        modifier =
                            Modifier
                                .background(if (caughtUp) Fg else accent)
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = tagText,
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            letterSpacing = 2.0.sp,
                            color = if (caughtUp) Ink else onAccent,
                        )
                    }
                }

                if (featured != null && (nextUp != null || featured.isOwned)) {
                    if (!logoUrl.isNullOrBlank() && !logoFailed) {
                        AsyncImage(
                            model = logoUrl,
                            contentDescription = featured.title,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.BottomStart,
                            onError = { logoFailed = true },
                            modifier =
                                Modifier
                                    .widthIn(max = 360.dp)
                                    .height(92.dp),
                        )
                    } else {
                        Text(
                            text = featured.title.uppercase(),
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 58.sp,
                            lineHeight = 52.sp,
                            color = Fg,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (featured.metaLine.isNotBlank()) {
                        Text(
                            text = featured.metaLine.uppercase(),
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            letterSpacing = 1.6.sp,
                            color = Muted,
                        )
                    }

                    val eps = nextUp?.episodes
                    if (eps != null && eps.owned > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .width(160.dp)
                                        .height(4.dp)
                                        .background(Color.White.copy(alpha = 0.22f)),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(eps.fraction)
                                            .background(accent),
                                )
                            }
                            Text(
                                text = "${eps.watched} of ${eps.owned} episodes",
                                fontSize = 13.sp,
                                color = Muted,
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (nextUp != null && nextUp.isOwned) {
                            HeroActionButton(
                                label = if (nextUp.isInProgress) "RESUME" else "WATCH",
                                icon = Icons.Default.PlayArrow,
                                primary = true,
                                accent = accent,
                                onAccent = onAccent,
                                onClick = { onPlayOrResume(nextUp) },
                                modifier = Modifier.focusRequester(primaryFocusRequester),
                            )
                        }
                        HeroActionButton(
                            label = "DETAILS",
                            icon = Icons.Default.Info,
                            primary = nextUp == null || !nextUp.isOwned,
                            accent = accent,
                            onAccent = onAccent,
                            onClick = { onOpenDetails(featured) },
                            modifier =
                                if (nextUp == null || !nextUp.isOwned) {
                                    Modifier.focusRequester(primaryFocusRequester)
                                } else {
                                    Modifier
                                },
                        )
                    }
                } else {
                    Text(
                        text = routeState.route.name.uppercase(),
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 62.sp,
                        lineHeight = 56.sp,
                        color = Fg,
                    )
                    Text(
                        text = "NOTHING FROM THIS ROUTE IS IN YOUR LIBRARY YET.",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        letterSpacing = 1.4.sp,
                        color = Muted,
                    )
                    if (featured != null) {
                        Spacer(Modifier.height(4.dp))
                        HeroActionButton(
                            label = "REQUEST FIRST TITLE",
                            icon = Icons.Default.Add,
                            primary = true,
                            accent = accent,
                            onAccent = onAccent,
                            onClick = { onOpenDetails(featured) },
                            modifier = Modifier.focusRequester(primaryFocusRequester),
                        )
                    }
                }
            }

            SagaProgressSection(
                routeState = routeState,
                accent = accent,
            )
        }
    }
}

@Composable
private fun HeroActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    primary: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = if (primary) accent else Color.White.copy(alpha = 0.08f),
                focusedContainerColor = if (primary) accent else Color.White.copy(alpha = 0.22f),
                contentColor = if (primary) onAccent else Fg,
                focusedContentColor = if (primary) onAccent else Fg,
            ),
        border =
            ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, if (primary) accent else LineStrong)),
                focusedBorder = Border(BorderStroke(2.dp, Fg)),
            ),
        glow =
            ClickableSurfaceDefaults.glow(
                focusedGlow =
                    Glow(
                        elevationColor = if (primary) accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.25f),
                        elevation = 10.dp,
                    ),
            ),
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                fontFamily = DisplayFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp,
                letterSpacing = 1.6.sp,
            )
        }
    }
}

@Composable
private fun SagaProgressSection(
    routeState: FranchiseRouteState,
    accent: Color,
) {
    val allNodes = routeState.allNodes
    val progress = routeState.progress
    val chars = routeState.characters

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${progress.percent}",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 36.sp,
                        lineHeight = 34.sp,
                        color = Fg,
                    )
                    Text(
                        text = "%",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = Muted,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
                Text(
                    text = "${progress.watched} of ${progress.total} watched  ·  ${progress.owned} in your library",
                    fontSize = 13.sp,
                    color = Muted,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            if (chars.total > 0) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = "${chars.met}",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 26.sp,
                        lineHeight = 24.sp,
                        color = Fg,
                    )
                    Text(
                        text = "OF ${chars.total} CHARACTERS MET",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        letterSpacing = 1.4.sp,
                        color = Muted,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
        }

        if (allNodes.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(10.dp),
            ) {
                allNodes.forEach { node ->
                    val isNext = node.key == routeState.nextUpKey
                    val segModifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .then(
                                if (isNext) {
                                    Modifier.border(1.5.dp, accent, RoundedCornerShape(2.dp))
                                } else {
                                    Modifier
                                },
                            )
                    when {
                        node.isWatched -> {
                            Box(segModifier.background(Fg))
                        }

                        node.isInProgress -> {
                            Row(segModifier) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(accent),
                                )
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(Color.White.copy(alpha = 0.30f)),
                                )
                            }
                        }

                        node.isOwned -> {
                            Box(segModifier.background(Color.White.copy(alpha = 0.32f)))
                        }

                        else -> {
                            Box(segModifier.background(Color.White.copy(alpha = 0.09f)))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FinaleCountdownBanner(
    finale: FranchiseFinale,
    modifier: Modifier = Modifier,
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(finale.releaseDate) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    val countdown = computeCountdown(finale.releaseDate, nowMs)
    val prettyDate = formatReleaseDate(finale.releaseDate)

    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color(0xFF0A1F14),
                        0.5f to Color(0xFF0D2B1B),
                        1.0f to Color(0xFF08140E),
                    ),
                ).border(1.dp, DoomGreen.copy(alpha = 0.30f), shape),
    ) {
        HalftoneDotOverlay(
            color = DoomGreen.copy(alpha = 0.14f),
            stepDp = 9f,
            modifier = Modifier.matchParentSize(),
        )

        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = "THE FINAL STOP",
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    letterSpacing = 2.4.sp,
                    color = DoomGreen,
                )
                Text(
                    text = finale.title.uppercase(),
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 36.sp,
                    lineHeight = 34.sp,
                    color = Fg,
                )
                Text(
                    text = if (finale.streaming) "Streaming $prettyDate" else "In theaters $prettyDate",
                    fontSize = 13.sp,
                    color = Muted,
                )
            }

            if (countdown != null) {
                if (countdown.released) {
                    Text(
                        text = "OUT NOW",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 40.sp,
                        letterSpacing = 2.sp,
                        color = DoomGreen,
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CountdownTile(value = countdown.days.toString(), label = "DAYS", lead = true)
                        CountdownColon()
                        CountdownTile(value = countdown.hours.toString().padStart(2, '0'), label = "HOURS", lead = false)
                        CountdownColon()
                        CountdownTile(value = countdown.minutes.toString().padStart(2, '0'), label = "MINUTES", lead = false)
                        CountdownColon()
                        CountdownTile(value = countdown.seconds.toString().padStart(2, '0'), label = "SECONDS", lead = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun CountdownTile(
    value: String,
    label: String,
    lead: Boolean,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .width(64.dp)
                    .height(54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.48f))
                    .border(
                        1.dp,
                        if (lead) DoomGreen.copy(alpha = 0.55f) else DoomGreen.copy(alpha = 0.22f),
                        RoundedCornerShape(8.dp),
                    ),
        ) {
            Text(
                text = value,
                fontFamily = DisplayFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 34.sp,
                color = if (lead) DoomGreen else Fg,
            )
        }
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            color = Muted,
        )
    }
}

@Composable
private fun CountdownColon() {
    Text(
        text = ":",
        fontFamily = DisplayFont,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 30.sp,
        color = Dim,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun ChapterHeaderCard(
    chapter: FranchiseChapter,
    accent: Color,
    backdropUrlFor: (FranchiseNode) -> String?,
    onClickDebut: (FranchiseDebut) -> Unit,
    modifier: Modifier = Modifier,
) {
    val chapterBackdrop =
        chapter.backdropUrl
            ?: chapter.nodes.lastOrNull { it.isOwned && it.hasBackdrop }?.let(backdropUrlFor)
            ?: chapter.nodes.lastOrNull()?.backdropUrl
    var backdropFailed by remember(chapterBackdrop) { mutableStateOf(false) }
    val showBackdrop = !chapterBackdrop.isNullOrBlank() && !backdropFailed

    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.linearGradient(listOf(Ink3, Ink)))
                .border(1.dp, Line, shape),
    ) {
        if (showBackdrop) {
            AsyncImage(
                model = chapterBackdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { backdropFailed = true },
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier =
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to Ink.copy(alpha = 0.94f),
                                0.45f to Ink.copy(alpha = 0.70f),
                                1.0f to Ink.copy(alpha = 0.35f),
                            ),
                        ),
            )
            Box(
                modifier =
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                1.0f to Ink.copy(alpha = 0.92f),
                            ),
                        ),
            )
        } else {
            // Crisp halftone dot pattern when a chapter has no backdrop (like Phase Six in demo.gif)
            HalftoneDotOverlay(
                color = Color.White.copy(alpha = 0.14f),
                stepDp = 7f,
                modifier = Modifier.matchParentSize(),
            )
        }

        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "CHAPTER ${(chapter.index + 1).toString().padStart(2, '0')}",
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    letterSpacing = 2.8.sp,
                    color = accent,
                )
                Text(
                    text = chapter.title.uppercase(),
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 54.sp,
                    lineHeight = 48.sp,
                    color = Fg,
                )
                ChapterFactsRow(
                    years = chapter.years,
                    total = chapter.totalCount.takeIf { it > 0 } ?: chapter.nodes.size,
                    owned = chapter.ownedCount,
                    watched = chapter.watchedCount,
                    accent = accent,
                )
            }

            if (chapter.debuts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "INTRODUCING",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        letterSpacing = 2.4.sp,
                        color = Muted,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(end = 12.dp),
                    ) {
                        items(
                            items = chapter.debuts,
                            key = { "${it.nodeKey}_${it.name}" },
                        ) { debut ->
                            CharacterDebutChip(
                                debut = debut,
                                accent = accent,
                                onClick = { onClickDebut(debut) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One stop along Doomsday's continuous winding S-curve road (`PathMap.svelte`).
 *
 * Each row renders its own seamlessly-joined Catmull-Rom slice of the asphalt road, dashed center
 * stripe, and lit accent progress line, with a gently tilted 2:3 poster centered on the curve and
 * its bold condensed caption beside it. Being one `LazyColumn` item per stop keeps TV scrolling at
 * 60fps and makes D-pad Up/Down walk stop-by-stop down the road.
 */
@Composable
private fun RoadStopItem(
    node: FranchiseNode,
    globalIndex: Int,
    indexInChapter: Int,
    chapterSize: Int,
    lastWatchedInChapter: Int,
    continuesAfterChapter: Boolean,
    posterUrl: String?,
    isNextUp: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit,
) {
    val rowHeight = 204.dp
    val posterWidth = 112.dp
    val posterHeight = 168.dp
    val tilt = roadPosterTilt(globalIndex)
    val labelLeft = roadLabelOnLeft(globalIndex)
    var focused by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(rowHeight)
                .clipToBounds(),
    ) {
        val totalWidthDp = maxWidth
        val ampDp = (totalWidthDp * 0.24f).coerceAtMost(240.dp)
        val centerXDp = totalWidthDp / 2f + ampDp * roadWaveOffset(globalIndex)

        // Draw seamless Catmull-Rom road slice behind the poster
        Canvas(modifier = Modifier.fillMaxSize()) {
            val h = size.height
            val cx = size.width / 2f
            val ampPx = ampDp.toPx()
            val xAt = { idx: Int -> cx + ampPx * roadWaveOffset(idx) }

            val cur = Offset(xAt(globalIndex), h * 0.5f)
            val prev = Offset(xAt(globalIndex - 1), -h * 0.5f)
            val prev2 = Offset(xAt(globalIndex - 2), -h * 1.5f)
            val next = Offset(xAt(globalIndex + 1), h * 1.5f)
            val next2 = Offset(xAt(globalIndex + 2), h * 2.5f)

            val incomingPath = Path()
            if (indexInChapter == 0) {
                // Lead straight down out of the Chapter header card
                incomingPath.moveTo(cur.x, 0f)
                incomingPath.lineTo(cur.x, cur.y)
            } else {
                val p0 = if (indexInChapter == 1) Offset(prev.x, -h) else prev2
                val p3 = if (indexInChapter == chapterSize - 1 && !continuesAfterChapter) cur else next
                appendCatmullRomSegment(incomingPath, p0, prev, cur, p3, moveToStart = true)
            }

            val hasOutgoing = indexInChapter < chapterSize - 1 || continuesAfterChapter
            val outgoingPath = Path()
            if (hasOutgoing) {
                if (indexInChapter == chapterSize - 1) {
                    // Curve cleanly down into the next Chapter card or Finale
                    val p0 = if (indexInChapter == 0) Offset(cur.x, 0f) else prev
                    val endPt = Offset(xAt(globalIndex + 1), h + 40f)
                    appendCatmullRomSegment(outgoingPath, p0, cur, endPt, endPt, moveToStart = true)
                } else {
                    val p0 = if (indexInChapter == 0) Offset(cur.x, 0f) else prev
                    val p3 = if (indexInChapter == chapterSize - 2 && !continuesAfterChapter) next else next2
                    appendCatmullRomSegment(outgoingPath, p0, cur, next, p3, moveToStart = true)
                }
            }

            val fullPath =
                Path().apply {
                    addPath(incomingPath)
                    if (hasOutgoing) addPath(outgoingPath)
                }

            val edgeStroke = Stroke(width = 34.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val roadStroke = Stroke(width = 26.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val dashStroke =
                Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 14.dp.toPx()), 0f),
                )
            val litStroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

            drawPath(fullPath, color = Color.Black, style = edgeStroke)
            drawPath(fullPath, color = RoadAsphalt, style = roadStroke)
            drawPath(fullPath, color = Color.White.copy(alpha = 0.35f), style = dashStroke)

            val chapterFullyWatched = lastWatchedInChapter == chapterSize - 1 && chapterSize > 0
            val incomingLit = lastWatchedInChapter >= 0 && indexInChapter <= lastWatchedInChapter
            val outgoingLit = hasOutgoing && lastWatchedInChapter >= 0 && (indexInChapter < lastWatchedInChapter || chapterFullyWatched)

            if (incomingLit) {
                drawPath(incomingPath, color = accent, style = litStroke)
            }
            if (outgoingLit) {
                drawPath(outgoingPath, color = accent, style = litStroke)
            }
        }

        // Caption sitting cleanly beside the poster (left or right depending on curve side)
        val captionWidth = 280.dp
        val captionX =
            if (labelLeft) {
                (centerXDp - posterWidth / 2f - 22.dp - captionWidth).coerceAtLeast(24.dp)
            } else {
                (centerXDp + posterWidth / 2f + 22.dp).coerceAtMost(totalWidthDp - captionWidth - 24.dp)
            }

        Column(
            horizontalAlignment = if (labelLeft) Alignment.End else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = captionX)
                    .width(captionWidth),
        ) {
            Text(
                text = node.title.uppercase(),
                fontFamily = DisplayFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 25.sp,
                lineHeight = 24.sp,
                letterSpacing = 0.8.sp,
                color =
                    when {
                        focused -> Fg
                        node.isMissing && !node.markedWatched -> Muted
                        else -> Fg
                    },
                textAlign = if (labelLeft) TextAlign.End else TextAlign.Start,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val shortStatus =
                when {
                    node.isWatched -> "WATCHED"
                    node.isInProgress -> "IN PROGRESS"
                    node.isOwned -> "READY"
                    node.requestStatus?.isActiveRequest == true -> node.requestStatus.displayBadge.uppercase()
                    else -> "NOT IN LIBRARY"
                }
            val metaParts =
                listOfNotNull(
                    node.year?.toString(),
                    if (node.isTv) (node.seasonLabel?.uppercase() ?: "SERIES") else null,
                    shortStatus,
                ).joinToString("  ·  ")

            Text(
                text = metaParts,
                fontFamily = DisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 1.4.sp,
                color =
                    when {
                        node.requestStatus?.isActiveRequest == true && node.isMissing -> Amber
                        isNextUp -> accent
                        node.isWatched -> Muted
                        else -> Dim
                    },
                textAlign = if (labelLeft) TextAlign.End else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Tilted poster tile centered directly on the road curve
        val scale =
            when {
                focused -> 1.10f
                isNextUp -> 1.06f
                else -> 1.0f
            }
        Box(
            modifier =
                Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = centerXDp - posterWidth / 2f)
                    .width(posterWidth)
                    .height(posterHeight)
                    .graphicsLayer {
                        rotationZ = if (focused) 0f else tilt
                        scaleX = scale
                        scaleY = scale
                    },
        ) {
            Card(
                onClick = onClick,
                shape = CardDefaults.shape(RoundedCornerShape(6.dp)),
                border =
                    CardDefaults.border(
                        border =
                            Border(
                                BorderStroke(
                                    width =
                                        when {
                                            isNextUp -> 2.5.dp
                                            node.isWatched -> 2.dp
                                            else -> 1.dp
                                        },
                                    color =
                                        when {
                                            isNextUp -> accent
                                            node.isWatched -> Fg
                                            node.isOwned -> Color.White.copy(alpha = 0.28f)
                                            else -> Color.White.copy(alpha = 0.14f)
                                        },
                                ),
                            ),
                        focusedBorder = Border(BorderStroke(3.dp, Fg)),
                    ),
                glow =
                    CardDefaults.glow(
                        glow = if (isNextUp) Glow(elevationColor = accent.copy(alpha = 0.45f), elevation = 12.dp) else Glow.None,
                        focusedGlow = Glow(elevationColor = accent.copy(alpha = 0.65f), elevation = 16.dp),
                    ),
                colors = CardDefaults.colors(containerColor = Ink3),
                modifier =
                    Modifier
                        .fillMaxSize()
                        .onFocusChanged { focused = it.isFocused },
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (!posterUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = posterUrl,
                            contentDescription = node.title,
                            contentScale = ContentScale.Crop,
                            colorFilter = if (node.isMissing && !node.markedWatched) GrayscaleFilter else null,
                            alpha = if (node.isMissing && !node.markedWatched) 0.56f else 1f,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .padding(8.dp),
                        ) {
                            Text(
                                text = node.title.uppercase(),
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = Muted,
                                textAlign = TextAlign.Center,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Subtle bottom gradient on poster
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0.55f to Color.Transparent,
                                        1.0f to Color.Black.copy(alpha = 0.58f),
                                    ),
                                ),
                    )

                    // Missing poster gets halftone dot overlay + circular padlock (PathMap.svelte)
                    if (node.isMissing && !node.markedWatched) {
                        HalftoneDotOverlay(
                            color = Color.Black.copy(alpha = 0.40f),
                            stepDp = 6f,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .align(Alignment.Center)
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = Fg,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    // Top accent ribbon on Up Next / Continue
                    if (isNextUp) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .background(accent)
                                    .padding(vertical = 3.dp),
                        ) {
                            Text(
                                text = if (node.isInProgress) "CONTINUE" else "UP NEXT",
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp,
                                letterSpacing = 1.6.sp,
                                color = onAccent,
                            )
                        }
                    }

                    // Active Media Adder download/request badge on missing poster
                    if (node.isMissing && node.requestStatus?.isActiveRequest == true) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.84f))
                                    .padding(horizontal = 4.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = node.requestStatus.displayBadge.uppercase(),
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                letterSpacing = 1.sp,
                                color = Amber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // In-progress episode bar at bottom of poster
                    val eps = node.episodes
                    if (node.isInProgress && eps != null && eps.owned > 0) {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .background(Color.Black.copy(alpha = 0.65f)),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(eps.fraction.coerceAtLeast(0.08f))
                                        .background(accent),
                            )
                        }
                    }
                }
            }

            // White circular checkmark seal on top-right of watched posters (chapter.jpg)
            if (node.isWatched) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 7.dp, y = (-7).dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Fg)
                            .border(2.dp, Ink, CircleShape),
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Watched",
                        tint = Ink,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

/** Dramatic Finale card where the road ends (`Finale.svelte` / `finale.jpg`). */
@Composable
private fun FinaleEndCard(
    finale: FranchiseFinale,
    modifier: Modifier = Modifier,
) {
    val countdown = computeCountdown(finale.releaseDate)
    val prettyDate = formatReleaseDate(finale.releaseDate)
    val hasArt = !finale.backdropUrl.isNullOrBlank()
    val shape = RoundedCornerShape(8.dp)

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier =
            modifier
                .fillMaxWidth()
                .height(if (hasArt) 360.dp else 240.dp)
                .clip(shape)
                .background(DoomBg)
                .border(1.dp, DoomGreen.copy(alpha = 0.35f), shape),
    ) {
        if (hasArt) {
            AsyncImage(
                model = finale.backdropUrl,
                contentDescription = finale.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                alpha = 0.78f,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to DoomBg.copy(alpha = 0.12f),
                                0.45f to DoomBg.copy(alpha = 0.42f),
                                1.0f to DoomBg.copy(alpha = 0.94f),
                            ),
                        ),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(DoomGreen.copy(alpha = 0.18f), Color.Transparent),
                            ),
                        ),
            )
        }

        // Green halftone dot matrix over the whole finale card
        HalftoneDotOverlay(
            color = DoomGreen.copy(alpha = 0.16f),
            stepDp = 7f,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 28.dp),
        ) {
            Text(
                text = "THE ROAD ENDS HERE",
                fontFamily = DisplayFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                letterSpacing = 3.2.sp,
                color = DoomGreen,
            )
            Text(
                text = finale.title.uppercase(),
                fontFamily = DisplayFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 64.sp,
                lineHeight = 58.sp,
                color = Fg,
                textAlign = TextAlign.Center,
            )
            val whenText =
                buildAnnotatedString {
                    if (countdown != null && !countdown.released && countdown.days > 0) {
                        withStyle(SpanStyle(color = DoomGreen, fontWeight = FontWeight.ExtraBold)) {
                            append(countdown.days.toString())
                        }
                        append(if (countdown.days == 1L) " DAY  ·  " else " DAYS  ·  ")
                    }
                    append(if (finale.streaming) "STREAMING " else "IN THEATERS ")
                    append(prettyDate.uppercase())
                }
            Text(
                text = whenText,
                fontFamily = DisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = 1.8.sp,
                color = Muted,
            )

            if (finale.introduces.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "INTRODUCING",
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    letterSpacing = 2.6.sp,
                    color = Muted,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    finale.introduces.take(4).forEach { char ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .size(82.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF0B1A12))
                                        .border(2.5.dp, DoomGreen.copy(alpha = 0.65f), CircleShape),
                            ) {
                                Text(
                                    text = char.initials,
                                    fontFamily = DisplayFont,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 26.sp,
                                    color = DoomGreen,
                                )
                                if (!char.photoUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = char.photoUrl,
                                        contentDescription = char.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Text(
                                text = char.name.uppercase(),
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 19.sp,
                                letterSpacing = 1.sp,
                                color = DoomGreen,
                            )
                            if (char.actor.isNotBlank()) {
                                Text(
                                    text = char.actor,
                                    fontSize = 11.sp,
                                    color = Muted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun appendCatmullRomSegment(
    path: Path,
    p0: Offset,
    p1: Offset,
    p2: Offset,
    p3: Offset,
    moveToStart: Boolean,
) {
    val c1x = p1.x + (p2.x - p0.x) / 6f
    val c1y = p1.y + (p2.y - p0.y) / 6f
    val c2x = p2.x - (p3.x - p1.x) / 6f
    val c2y = p2.y - (p3.y - p1.y) / 6f
    if (moveToStart) path.moveTo(p1.x, p1.y)
    path.cubicTo(c1x, c1y, c2x, c2y, p2.x, p2.y)
}

@Composable
private fun HalftoneDotOverlay(
    color: Color,
    stepDp: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val step = stepDp.dp.toPx()
        val radius = 1.dp.toPx()
        var y = step / 2f
        while (y < size.height) {
            var x = step / 2f
            while (x < size.width) {
                drawCircle(color = color, radius = radius, center = Offset(x, y))
                x += step
            }
            y += step
        }
    }
}

@Composable
private fun formatReleaseDate(isoDate: String): String =
    remember(isoDate) {
        runCatching {
            LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
        }.getOrDefault(isoDate)
    }

@Composable
private fun ChapterFactsRow(
    years: String,
    total: Int,
    owned: Int,
    watched: Int,
    accent: Color,
) {
    val items =
        buildList {
            if (years.isNotBlank()) add(years to false)
            add("$total ${if (total == 1) "TITLE" else "TITLES"}" to false)
            add("$owned OWNED" to false)
            add("$watched WATCHED" to (watched >= total && total > 0))
        }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.padding(top = 4.dp),
    ) {
        items.forEachIndexed { idx, (text, done) ->
            if (idx > 0) {
                Box(
                    modifier =
                        Modifier
                            .size(5.dp)
                            .background(accent),
                )
            }
            Text(
                text = text,
                fontFamily = DisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                letterSpacing = 1.4.sp,
                color = if (done) Fg else Muted,
            )
        }
    }
}

@Composable
private fun CharacterDebutChip(
    debut: FranchiseDebut,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = Color.White.copy(alpha = 0.10f),
            ),
        border =
            ClickableSurfaceDefaults.border(
                border = Border.None,
                focusedBorder = Border(BorderStroke(1.5.dp, Fg)),
            ),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier =
                Modifier
                    .width(86.dp)
                    .padding(vertical = 6.dp, horizontal = 4.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(Ink3)
                        .border(
                            width = if (debut.met) 2.5.dp else 1.5.dp,
                            color = if (debut.met) accent else Color.White.copy(alpha = 0.18f),
                            shape = CircleShape,
                        ),
            ) {
                Text(
                    text = debut.initials,
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 22.sp,
                    color = Dim,
                )
                if (!debut.photoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = debut.photoUrl,
                        contentDescription = debut.name,
                        contentScale = ContentScale.Crop,
                        colorFilter = if (debut.met) null else GrayscaleFilter,
                        alpha =
                            when {
                                debut.met -> 1f
                                debut.locked -> 0.50f
                                else -> 0.72f
                            },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = debut.name.uppercase(),
                fontFamily = DisplayFont,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                lineHeight = 14.sp,
                letterSpacing = 0.6.sp,
                color =
                    when {
                        debut.met -> Fg
                        debut.locked -> Dim
                        else -> Muted
                    },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (debut.nodeTitle.isNotBlank()) {
                Text(
                    text = debut.nodeTitle,
                    fontSize = 10.sp,
                    color = Dim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun NodeActionDialog(
    node: FranchiseNode,
    posterUrl: String?,
    accent: Color,
    onAccent: Color,
    busy: Boolean,
    onPlay: () -> Unit,
    onOpenDetails: () -> Unit,
    onRequest: () -> Unit,
    onToggleWatched: () -> Unit,
    onDismiss: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val borderColor =
        when {
            node.isWatched -> DoomGreen.copy(alpha = 0.55f)
            node.isInProgress -> Amber.copy(alpha = 0.55f)
            else -> LineStrong
        }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            modifier =
                Modifier
                    .widthIn(min = 520.dp, max = 660.dp)
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(SheetBgTop, SheetBgBottom)))
                    .border(1.5.dp, borderColor, shape)
                    .padding(22.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .width(128.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ink2),
            ) {
                if (!posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = posterUrl,
                        contentDescription = node.title,
                        contentScale = ContentScale.Crop,
                        colorFilter = if (node.isMissing && !node.markedWatched) GrayscaleFilter else null,
                        alpha = if (node.isMissing && !node.markedWatched) 0.65f else 1f,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (node.isMissing && !node.markedWatched) {
                    HalftoneDotOverlay(
                        color = Color.Black.copy(alpha = 0.35f),
                        stepDp = 6f,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = Fg,
                        modifier =
                            Modifier
                                .align(Alignment.Center)
                                .size(28.dp),
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                val pillBg =
                    when {
                        node.isWatched -> DoomGreen.copy(alpha = 0.16f)
                        node.isInProgress || node.requestStatus?.isActiveRequest == true -> Amber.copy(alpha = 0.16f)
                        else -> Color.White.copy(alpha = 0.08f)
                    }
                val pillFg =
                    when {
                        node.isWatched -> DoomGreen
                        node.isInProgress || node.requestStatus?.isActiveRequest == true -> Amber
                        else -> Muted
                    }
                Box(
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(pillBg)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = node.statusLabel,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = pillFg,
                    )
                }

                Text(
                    text = node.title.uppercase(),
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 34.sp,
                    lineHeight = 32.sp,
                    color = Fg,
                )

                val meta =
                    listOfNotNull(
                        node.year?.toString(),
                        node.group,
                        node.seasonLabel,
                        if (node.isTv) "Series" else "Movie",
                    ).joinToString(" · ")
                Text(
                    text = meta,
                    fontSize = 14.sp,
                    color = Muted,
                )

                val eps = node.episodes
                if (eps != null && eps.owned > 0) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color.White.copy(alpha = 0.10f)),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(eps.fraction)
                                    .background(Amber),
                        )
                    }
                }

                if (node.markedWatched) {
                    Text(
                        text = "Marked watched outside Jellyfin. Counts across every route.",
                        fontSize = 12.sp,
                        color = Muted,
                    )
                } else if (node.isMissing) {
                    Text(
                        text = "Request it through GooseFlix or mark it watched if you saw it elsewhere.",
                        fontSize = 12.sp,
                        color = Muted,
                    )
                }

                Spacer(Modifier.height(4.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (node.isOwned) {
                            HeroActionButton(
                                label =
                                    when {
                                        node.isWatched -> "WATCH AGAIN"
                                        node.isInProgress -> "RESUME"
                                        else -> "WATCH"
                                    },
                                icon = Icons.Default.PlayArrow,
                                primary = true,
                                accent = accent,
                                onAccent = onAccent,
                                onClick = onPlay,
                            )
                            HeroActionButton(
                                label = "DETAILS",
                                icon = Icons.Default.Info,
                                primary = false,
                                accent = accent,
                                onAccent = onAccent,
                                onClick = onOpenDetails,
                            )
                        } else {
                            if (node.requestStatus?.isActiveRequest != true) {
                                HeroActionButton(
                                    label = if (busy) "REQUESTING..." else "REQUEST",
                                    icon = Icons.Default.Add,
                                    primary = true,
                                    accent = accent,
                                    onAccent = onAccent,
                                    onClick = { if (!busy) onRequest() },
                                )
                            }
                            HeroActionButton(
                                label = if (node.markedWatched) "NOT WATCHED" else "MARK WATCHED",
                                icon = Icons.Default.Check,
                                primary = node.requestStatus?.isActiveRequest == true && !node.markedWatched,
                                accent = accent,
                                onAccent = onAccent,
                                onClick = { if (!busy) onToggleWatched() },
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (node.isMissing) {
                            HeroActionButton(
                                label = "MORE INFO",
                                icon = Icons.Default.Info,
                                primary = false,
                                accent = accent,
                                onAccent = onAccent,
                                onClick = onOpenDetails,
                            )
                        }
                        Surface(
                            onClick = onDismiss,
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                            colors =
                                ClickableSurfaceDefaults.colors(
                                    containerColor = Color.White.copy(alpha = 0.06f),
                                    focusedContainerColor = Color.White.copy(alpha = 0.18f),
                                    contentColor = Muted,
                                    focusedContentColor = Fg,
                                ),
                            border =
                                ClickableSurfaceDefaults.border(
                                    border = Border(BorderStroke(1.dp, Line)),
                                    focusedBorder = Border(BorderStroke(2.dp, Fg)),
                                ),
                        ) {
                            Text(
                                text = "CLOSE",
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = 1.6.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Card-grid Franchise Picker styled after `picker.jpg` ("CHOOSE YOUR ROADS / WHAT ARE YOU WATCHING?"). */
@Composable
private fun FranchisePickerDialog(
    allPacks: List<FranchisePackSummary>,
    initialChosen: Set<String>,
    accent: Color,
    onAccent: Color,
    saving: Boolean,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val selected = remember(initialChosen) { mutableStateListOf<String>().apply { addAll(initialChosen) } }
    val rows = remember(allPacks) { allPacks.chunked(3) }
    val shape = RoundedCornerShape(14.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier =
                Modifier
                    .width(760.dp)
                    .height(520.dp)
                    .clip(shape)
                    .background(Ink)
                    .border(1.5.dp, LineStrong, shape)
                    .padding(26.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "CHOOSE YOUR ROADS",
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp,
                    letterSpacing = 2.4.sp,
                    color = Muted,
                )
                Text(
                    text = "WHAT ARE YOU WATCHING?",
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 44.sp,
                    lineHeight = 40.sp,
                    color = Fg,
                )
                Text(
                    text = "Pick the franchises to show. You can change this any time.",
                    fontSize = 13.sp,
                    color = Muted,
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(rows) { rowPacks ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        rowPacks.forEach { pack ->
                            val checked = pack.id in selected
                            val packAccentArgb = parseAccentArgb(pack.theme.accent)
                            val packAccent = Color(packAccentArgb)
                            val packOnAccent = if (needsLightForeground(packAccentArgb)) Color.White else Ink
                            val ownedFraction =
                                if (pack.totalNodes > 0) {
                                    (pack.ownedCount.toFloat() / pack.totalNodes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }

                            Surface(
                                onClick = {
                                    if (checked) {
                                        if (selected.size > 1) selected.remove(pack.id)
                                    } else {
                                        selected.add(pack.id)
                                    }
                                },
                                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                                colors =
                                    ClickableSurfaceDefaults.colors(
                                        containerColor = Ink2,
                                        focusedContainerColor = Ink3,
                                    ),
                                border =
                                    ClickableSurfaceDefaults.border(
                                        border = Border(BorderStroke(if (checked) 2.dp else 1.dp, if (checked) packAccent else Line)),
                                        focusedBorder = Border(BorderStroke(2.5.dp, Fg)),
                                    ),
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .height(132.dp),
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.SpaceBetween,
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .padding(14.dp),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier =
                                                Modifier
                                                    .size(30.dp)
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(packAccent.copy(alpha = 0.20f)),
                                        ) {
                                            Text(
                                                text = pack.displayShortName.take(2).uppercase(),
                                                fontFamily = DisplayFont,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 14.sp,
                                                color = packAccent,
                                            )
                                        }
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier =
                                                Modifier
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(if (checked) packAccent else Color.Transparent)
                                                    .border(1.5.dp, if (checked) packAccent else Dim, CircleShape),
                                        ) {
                                            if (checked) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = packOnAccent,
                                                    modifier = Modifier.size(14.dp),
                                                )
                                            }
                                        }
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = pack.name.uppercase(),
                                            fontFamily = DisplayFont,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 20.sp,
                                            lineHeight = 19.sp,
                                            color = Fg,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text =
                                                if (pack.ownedCount > 0) {
                                                    "You have ${pack.ownedCount} of ${pack.totalNodes}"
                                                } else {
                                                    "None on this server · ${pack.totalNodes} titles"
                                                },
                                            fontSize = 11.sp,
                                            color = Muted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Box(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(Color.White.copy(alpha = 0.10f)),
                                    ) {
                                        if (ownedFraction > 0f) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .fillMaxHeight()
                                                        .fillMaxWidth(ownedFraction)
                                                        .background(packAccent),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        repeat(3 - rowPacks.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Line),
            )

            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${selected.size} ${if (selected.size == 1) "franchise" else "franchises"}",
                    fontSize = 13.sp,
                    color = Muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        onClick = onDismiss,
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                        colors =
                            ClickableSurfaceDefaults.colors(
                                containerColor = Color.White.copy(alpha = 0.06f),
                                focusedContainerColor = Color.White.copy(alpha = 0.18f),
                                contentColor = Muted,
                                focusedContentColor = Fg,
                            ),
                        border =
                            ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, Line)),
                                focusedBorder = Border(BorderStroke(2.dp, Fg)),
                            ),
                    ) {
                        Text(
                            text = "CANCEL",
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                    HeroActionButton(
                        label = if (saving) "SAVING..." else "SHOW MY ROADS",
                        icon = Icons.Default.Check,
                        primary = true,
                        accent = accent,
                        onAccent = onAccent,
                        onClick = { if (!saving && selected.isNotEmpty()) onSave(selected.toList()) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FranchisesErrorState(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier.padding(32.dp),
    ) {
        Text(
            text = "FRANCHISES",
            fontFamily = DisplayFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 42.sp,
            letterSpacing = 2.sp,
            color = Fg,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = Muted,
        )
        Spacer(Modifier.height(18.dp))
        HeroActionButton(
            label = "RETRY",
            icon = Icons.Default.PlayArrow,
            primary = true,
            accent = Color(0xFFE62429),
            onAccent = Color.White,
            onClick = onRetry,
        )
    }
}
