package com.github.damontecres.wholphin.ui.franchises

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
private val SheetBgTop = Color(0xFF15232A)
private val SheetBgBottom = Color(0xFF0C1417)
private val Fg = Color(0xFFF5F5F4)
private val Muted = Color(0xFFA3A3A0)
private val Dim = Color(0xFF64645F)
private val Line = Color.White.copy(alpha = 0.10f)
private val LineStrong = Color.White.copy(alpha = 0.22f)
private val DoomGreen = Color(0xFF5CE39A)
private val DoomDeep = Color(0xFF0F3D27)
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
 * Fork-only (GooseFlix #1779): Native Android TV Franchises watch-guide screen styled after
 * `tjklint/jellyfin-doomsday`, powered by Scuffed's `/api/gooseflix/franchises` and Media Adder.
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

    // Keep open modal synced with live route refreshes (e.g. after requesting or marking watched)
    val modalNode =
        activeNode?.let { open ->
            state.routeState?.allNodes?.firstOrNull { it.key == open.key } ?: open
        }

    LaunchedEffect(Unit) {
        viewModel.refreshCurrent()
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

                LazyColumn(
                    contentPadding = PaddingValues(bottom = 56.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "switcher") {
                        FranchiseSwitcherBar(
                            packs = state.visiblePacks,
                            selectedPackId = state.selectedPackId,
                            routes = routeState.pack.routes,
                            selectedRouteId = routeState.route.id,
                            accent = accent,
                            onAccent = onAccent,
                            onSelectPack = viewModel::selectPack,
                            onSelectRoute = viewModel::selectRoute,
                            onManageFranchises = { showPicker = true },
                        )
                    }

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

                    routeState.finale?.let { finale ->
                        item(key = "finale_${routeState.pack.id}") {
                            FinaleCountdownBanner(
                                finale = finale,
                                modifier = Modifier.padding(horizontal = 36.dp),
                            )
                        }
                    }

                    items(
                        items = routeState.chapters,
                        key = { "chapter_${routeState.pack.id}_${routeState.route.id}_${it.index}_${it.title}" },
                    ) { chapter ->
                        ChapterSection(
                            chapter = chapter,
                            nextUpKey = routeState.nextUpKey,
                            accent = accent,
                            onAccent = onAccent,
                            posterUrlFor = viewModel::posterUrlFor,
                            backdropUrlFor = viewModel::backdropUrlFor,
                            onClickNode = { node -> activeNode = node },
                            onClickDebut = { debut ->
                                val node = routeState.allNodes.firstOrNull { it.key == debut.nodeKey }
                                if (node != null) activeNode = node
                            },
                        )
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
private fun FranchiseSwitcherBar(
    packs: List<FranchisePackSummary>,
    selectedPackId: String?,
    routes: List<FranchiseRouteSummary>,
    selectedRouteId: String,
    accent: Color,
    onAccent: Color,
    onSelectPack: (String) -> Unit,
    onSelectRoute: (String) -> Unit,
    onManageFranchises: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 18.dp),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(packs, key = { it.id }) { pack ->
                val selected = pack.id == selectedPackId
                val packAccentArgb = parseAccentArgb(pack.theme.accent)
                val packAccent = Color(packAccentArgb)
                val packOnAccent = if (needsLightForeground(packAccentArgb)) Color.White else Ink
                DoomsdayPillButton(
                    label = pack.displayShortName.uppercase(),
                    selected = selected,
                    accent = packAccent,
                    onAccent = packOnAccent,
                    onClick = { onSelectPack(pack.id) },
                )
            }
            item(key = "manage_franchises") {
                Surface(
                    onClick = onManageFranchises,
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "FRANCHISES",
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            letterSpacing = 1.6.sp,
                        )
                    }
                }
            }
        }

        if (routes.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(routes, key = { it.id }) { route ->
                    val selected = route.id == selectedRouteId
                    Surface(
                        onClick = { onSelectRoute(route.id) },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
                        colors =
                            ClickableSurfaceDefaults.colors(
                                containerColor = if (selected) accent.copy(alpha = 0.20f) else Color.Transparent,
                                focusedContainerColor = if (selected) accent else Color.White.copy(alpha = 0.14f),
                                contentColor = if (selected) Fg else Muted,
                                focusedContentColor = if (selected) onAccent else Fg,
                            ),
                        border =
                            ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, if (selected) accent.copy(alpha = 0.7f) else Line)),
                                focusedBorder = Border(BorderStroke(2.dp, Fg)),
                            ),
                    ) {
                        Text(
                            text = route.name.uppercase(),
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            letterSpacing = 1.5.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DoomsdayPillButton(
    label: String,
    selected: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(4.dp)),
        colors =
            ClickableSurfaceDefaults.colors(
                containerColor = if (selected) accent else Ink3,
                focusedContainerColor = if (selected) accent else Color.White.copy(alpha = 0.16f),
                contentColor = if (selected) onAccent else Muted,
                focusedContentColor = if (selected) onAccent else Fg,
            ),
        border =
            ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(1.dp, if (selected) accent else Line)),
                focusedBorder = Border(BorderStroke(2.dp, Fg)),
            ),
    ) {
        Text(
            text = label,
            fontFamily = DisplayFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 16.sp,
            letterSpacing = 1.8.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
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
                .height(370.dp)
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
                    .padding(horizontal = 36.dp, vertical = 20.dp),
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

                // Tag badge ("CONTINUE WATCHING" / "UP NEXT" / "YOU'RE CAUGHT UP")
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

                if (featured != null) {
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
                                    .height(88.dp),
                        )
                    } else {
                        Text(
                            text = featured.title.uppercase(),
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 54.sp,
                            lineHeight = 50.sp,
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
                            label = if (featured.isOwned) "DETAILS" else "REQUEST / INFO",
                            icon = if (featured.isOwned) Icons.Default.Info else Icons.Default.Add,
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
                        fontSize = 52.sp,
                        color = Fg,
                    )
                    Text(
                        text = "Nothing from this route is in your library yet.",
                        fontSize = 15.sp,
                        color = Muted,
                    )
                }
            }

            // Bottom Saga Progress Rail + Characters Met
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
                focusedGlow = Glow(elevationColor = if (primary) accent.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.25f), elevation = 10.dp),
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

        // Segmented saga bar — one segment per node across the whole route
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
    val prettyDate =
        remember(finale.releaseDate) {
            runCatching {
                LocalDate.parse(finale.releaseDate).format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US))
            }.getOrDefault(finale.releaseDate)
        }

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
        // Subtle green halftone dot matrix like Doomsday's finale banner
        Canvas(modifier = Modifier.matchParentSize()) {
            val step = 10.dp.toPx()
            val radius = 1.dp.toPx()
            val dotColor = DoomGreen.copy(alpha = 0.14f)
            var y = step / 2f
            while (y < size.height) {
                var x = step / 2f
                while (x < size.width) {
                    drawCircle(color = dotColor, radius = radius, center = Offset(x, y))
                    x += step
                }
                y += step
            }
        }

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
private fun ChapterSection(
    chapter: FranchiseChapter,
    nextUpKey: String?,
    accent: Color,
    onAccent: Color,
    posterUrlFor: (FranchiseNode) -> String?,
    backdropUrlFor: (FranchiseNode) -> String?,
    onClickNode: (FranchiseNode) -> Unit,
    onClickDebut: (FranchiseDebut) -> Unit,
) {
    val chapterBackdrop =
        chapter.backdropUrl
            ?: chapter.nodes.lastOrNull { it.isOwned && it.hasBackdrop }?.let(backdropUrlFor)
            ?: chapter.nodes.lastOrNull()?.backdropUrl

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Chapter Header Card (Chapter.svelte)
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Ink3)
                    .border(1.dp, Line, RoundedCornerShape(6.dp)),
        ) {
            if (!chapterBackdrop.isNullOrBlank()) {
                AsyncImage(
                    model = chapterBackdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Ink.copy(alpha = 0.94f),
                                    0.5f to Ink.copy(alpha = 0.72f),
                                    1.0f to Ink.copy(alpha = 0.42f),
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
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "CHAPTER ${(chapter.index + 1).toString().padStart(2, '0')}",
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        letterSpacing = 2.6.sp,
                        color = accent,
                    )
                    Text(
                        text = chapter.title.uppercase(),
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 46.sp,
                        lineHeight = 42.sp,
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
                            letterSpacing = 2.2.sp,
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

        // Chapter Poster Road (horizontal LazyRow for natural TV D-pad flow)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(
                items = chapter.nodes,
                key = { it.key },
            ) { node ->
                FranchisePosterCard(
                    node = node,
                    posterUrl = posterUrlFor(node),
                    isNextUp = node.key == nextUpKey,
                    accent = accent,
                    onAccent = onAccent,
                    onClick = { onClickNode(node) },
                )
            }
        }
    }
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
            var photoLoaded by remember(debut.photoUrl) { mutableStateOf(false) }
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
                if (!photoLoaded) {
                    Text(
                        text = debut.initials,
                        fontFamily = DisplayFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 22.sp,
                        color = Dim,
                    )
                }
                if (!debut.photoUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = debut.photoUrl,
                        contentDescription = debut.name,
                        contentScale = ContentScale.Crop,
                        colorFilter = if (debut.met) null else GrayscaleFilter,
                        onSuccess = { photoLoaded = true },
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
private fun FranchisePosterCard(
    node: FranchiseNode,
    posterUrl: String?,
    isNextUp: Boolean,
    accent: Color,
    onAccent: Color,
    onClick: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(124.dp),
    ) {
        Card(
            onClick = onClick,
            shape = CardDefaults.shape(RoundedCornerShape(6.dp)),
            border =
                CardDefaults.border(
                    border =
                        Border(
                            BorderStroke(
                                width = if (isNextUp) 2.dp else 1.dp,
                                color =
                                    when {
                                        isNextUp -> accent
                                        node.isWatched -> DoomGreen.copy(alpha = 0.55f)
                                        else -> Line
                                    },
                            ),
                        ),
                    focusedBorder = Border(BorderStroke(2.5.dp, Fg)),
                ),
            colors = CardDefaults.colors(containerColor = Ink3),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (!posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = posterUrl,
                        contentDescription = node.title,
                        contentScale = ContentScale.Crop,
                        colorFilter = if (node.isMissing && !node.markedWatched) GrayscaleFilter else null,
                        alpha = if (node.isMissing && !node.markedWatched) 0.52f else 1f,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                    ) {
                        Text(
                            text = node.title.uppercase(),
                            fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = Muted,
                            textAlign = TextAlign.Center,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Lock overlay for unowned titles (unless manually marked watched)
                if (node.isMissing && !node.markedWatched) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier =
                            Modifier
                                .align(Alignment.Center)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.65f)),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Fg.copy(alpha = 0.85f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Top-left status badge
                when {
                    isNextUp -> {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .background(accent, RoundedCornerShape(3.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (node.isInProgress) "CONTINUE" else "UP NEXT",
                                fontFamily = DisplayFont,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 11.sp,
                                letterSpacing = 1.2.sp,
                                color = onAccent,
                            )
                        }
                    }

                    node.isWatched -> {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(DoomGreen),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Watched",
                                tint = Ink,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }

                    node.requestStatus?.isActiveRequest == true -> {
                        Box(
                            modifier =
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.82f))
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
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
                }

                // In-progress episode bar along bottom
                val eps = node.episodes
                if (node.isInProgress && eps != null && eps.owned > 0) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(Color.Black.copy(alpha = 0.6f)),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(eps.fraction)
                                    .background(accent),
                        )
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = node.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (node.isMissing && !node.markedWatched) Muted else Fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val sub =
                listOfNotNull(
                    node.year?.toString(),
                    node.seasonLabel,
                ).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    fontSize = 11.sp,
                    color = Dim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
    val shape = RoundedCornerShape(14.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier =
                Modifier
                    .width(560.dp)
                    .height(500.dp)
                    .clip(shape)
                    .background(Ink2)
                    .border(1.5.dp, LineStrong, shape)
                    .padding(22.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "YOUR FRANCHISES",
                    fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 30.sp,
                    letterSpacing = 1.4.sp,
                    color = Fg,
                )
                Text(
                    text = "Pick the watch guides you want in your top switcher bar.",
                    fontSize = 13.sp,
                    color = Muted,
                )
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(allPacks, key = { it.id }) { pack ->
                    val checked = pack.id in selected
                    val packAccent = Color(parseAccentArgb(pack.theme.accent))
                    Surface(
                        onClick = {
                            if (checked) {
                                if (selected.size > 1) selected.remove(pack.id)
                            } else {
                                selected.add(pack.id)
                            }
                        },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        colors =
                            ClickableSurfaceDefaults.colors(
                                containerColor = if (checked) packAccent.copy(alpha = 0.14f) else Ink3,
                                focusedContainerColor = Color.White.copy(alpha = 0.14f),
                            ),
                        border =
                            ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, if (checked) packAccent.copy(alpha = 0.7f) else Line)),
                                focusedBorder = Border(BorderStroke(2.dp, Fg)),
                            ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier =
                                        Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(packAccent),
                                )
                                Column {
                                    Text(
                                        text = pack.name,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Fg,
                                    )
                                    Text(
                                        text = "${pack.ownedCount} of ${pack.totalNodes} in library  ·  ${pack.watchedCount} watched",
                                        fontSize = 12.sp,
                                        color = Muted,
                                    )
                                }
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier =
                                    Modifier
                                        .size(24.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (checked) packAccent else Color.Transparent)
                                        .border(1.5.dp, if (checked) packAccent else Dim, RoundedCornerShape(4.dp)),
                            ) {
                                if (checked) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (needsLightForeground(parseAccentArgb(pack.theme.accent))) Color.White else Ink,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth(),
            ) {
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
                Spacer(Modifier.width(10.dp))
                HeroActionButton(
                    label = if (saving) "SAVING..." else "SAVE",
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
