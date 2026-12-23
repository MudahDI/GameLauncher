package com.mdh.gamelauncher

import android.os.Build

import android.graphics.BitmapFactory
import android.graphics.Bitmap
import java.io.FileInputStream
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.remember
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Cache bitmap bersama agar artwork tidak didekode ulang setiap kali tab dibuat kembali.
internal object ArtworkBitmapCache {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    @Synchronized
    fun get(key: String): Bitmap? = cache.get(key)

    @Synchronized
    fun put(key: String, bitmap: Bitmap) {
        cache.put(key, bitmap)
    }

    fun load(context: android.content.Context, uri: android.net.Uri, maxDimension: Int = 960): androidx.compose.ui.graphics.ImageBitmap? {
        val key = "${uri}|$maxDimension"
        get(key)?.let { return it.asImageBitmap() }
        return runCatching {
            fun openArtworkStream() = if (uri.scheme == "file") uri.path?.let { FileInputStream(it) } else context.contentResolver.openInputStream(uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openArtworkStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) sample *= 2
            } else {
                sample = 2
            }
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = openArtworkStream()?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null
            put(key, bitmap)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
}

// Artwork lokal; jika belum tersedia atau gagal dibaca, gunakan ikon aplikasi.
@Composable
fun ArtworkImage(
    app: AppItem,
    store: Store,
    kind: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    cardShape: RoundedCornerShape? = null
) {
    val context = LocalContext.current
    val uri = store.artworkUri(app.pkg, kind)
    val decodeSize = if (kind == "cover") 640 else 960
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = uri?.let { ArtworkBitmapCache.get("${it}|$decodeSize")?.asImageBitmap() },
        key1 = uri
    ) {
        value = if (uri == null) null else withContext(Dispatchers.IO) {
            ArtworkBitmapCache.load(context, uri, decodeSize)
        }
    }
    val source = bitmap ?: app.icon
    if (cardShape == null) {
        Image(
            source,
            contentDescription = app.name,
            modifier = modifier,
            contentScale = contentScale
        )
    } else {
        val imageRatio = source.width.toFloat() / source.height.toFloat()
        Box(modifier.clip(cardShape)) {
            if (imageRatio <= 0.90f) {
                // Portrait artwork: fill the card edge-to-edge without internal padding.
                Image(
                    source,
                    contentDescription = app.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                // Wide/square artwork: blurred crop fills the frame; clean artwork stays centered.
                Image(
                    source,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().blur(16.dp).alpha(0.82f),
                    contentScale = ContentScale.Crop
                )
                Image(
                    source,
                    contentDescription = app.name,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }
    }
}

// Gamepad A/Enter attiva i controlli; il focus DPAD è gestito dal sistema Compose.
private fun Modifier.gamepadClickable(onClick: () -> Unit): Modifier = composed {
    var hasGamepadFocus by remember { mutableStateOf(false) }
    this
        // Explicit focus target is required for hardware DPAD traversal.
        .focusable()
        .onFocusChanged { hasGamepadFocus = it.isFocused }
        .then(
            if (hasGamepadFocus) Modifier.border(
                2.dp, Deck.Accent, RoundedCornerShape(10.dp)
            ) else Modifier
        )
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown &&
                (event.key == Key.ButtonA || event.key == Key.Enter ||
                    event.key == Key.NumPadEnter || event.key == Key.DirectionCenter)
            ) {
                onClick()
                true
            } else false
        }
        .clickable(onClick = onClick)
}

// ---------- Komponen ----------

// Branding overlay dihilangkan agar artwork dan ikon game tetap bersih.

/** Kartu game potret ala Steam Deck. Kartu yang sedang fokus membesar dan diberi garis putih. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GameCard(
    app: AppItem,
    store: Store,
    width: Dp,
    isFav: Boolean,
    focused: Boolean,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = null,
    onLongClick: () -> Unit,
    onFocus: () -> Unit = {},
    blurIconBackground: Boolean = false,
    showMdiBranding: Boolean = false,
    showTitle: Boolean = true,
    landscapeArtwork: Boolean = false,
    plainIcon: Boolean = false
) {
    // Visual focus follows LauncherApp's single selected package, never Compose's
    // remembered per-card focus. This keeps exactly one active card highlighted.
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.035f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "gameCardFocusScale"
    )
    val shape = remember(store.cardCornerDp) { RoundedCornerShape(store.cardCornerDp.dp) }
    // Kartu koleksi selalu memakai cover portrait. Banner hanya untuk hero/detail.
    val cardArtworkKind = "cover"
    val cardArtworkUri = remember(app.pkg, store.artworks) { store.artworkUri(app.pkg, "cover") }
    val displayIcon = app.icon
    Box(
        Modifier
            .then(
                if (plainIcon) Modifier.width(width).height(82.dp)
                else Modifier.size(width, width * 4f / 3f).clip(shape)
                    .background(Deck.Panel)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), shape)
            )
            .scale(scale)
            // Home gamepad navigation is centralized in LauncherApp.
            // Keep cards touch-clickable without creating competing Compose focus targets.
            .combinedClickable(onClick = onClick, onDoubleClick = onDoubleClick, onLongClick = onLongClick)
            // Draw after the complete card content. This avoids artwork, gradients,
            // or title overlays covering the selected-card indicator.
            .drawWithContent {
                drawContent()
                if (focused && !plainIcon) {
                    val inset = 2.dp.toPx()
                    val radius = store.cardCornerDp.dp.toPx()
                    drawRoundRect(
                        color = Deck.Accent,
                        topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                        size = androidx.compose.ui.geometry.Size(size.width - inset * 2, size.height - inset * 2),
                        cornerRadius = CornerRadius(radius, radius),
                        style = Stroke(width = 4.5.dp.toPx())
                    )
                }
            }
    ) {
        if (plainIcon) {
            Image(
                displayIcon,
                app.name,
                Modifier.align(Alignment.TopCenter)
                    .size(54.dp)
                    .clip(RoundedCornerShape(13.dp))
            )
        } else if (cardArtworkUri != null) {
            ArtworkImage(
                app,
                store,
                cardArtworkKind,
                Modifier.fillMaxSize(),
                ContentScale.Crop,
                cardShape = shape
            )
        } else {
            Box(Modifier.fillMaxSize().background(Deck.PanelLight))
            Image(
                displayIcon,
                app.name,
                Modifier.align(Alignment.Center).size(width * 0.55f)
                    .clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Fit
            )
        }
        if (showTitle || (cardArtworkUri == null && !plainIcon)) {
            Box(
                Modifier
                    .align(if (plainIcon) Alignment.BottomCenter else Alignment.BottomStart)
                    .fillMaxWidth()
                    .then(if (plainIcon) Modifier else Modifier.background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))
                    ))
                    .padding(horizontal = if (plainIcon) 1.dp else 8.dp, vertical = if (plainIcon) 2.dp else 8.dp)
            ) {
                Text(
                    app.name,
                    color = if (plainIcon) Deck.Text else Color.White,
                    fontSize = if (plainIcon) 10.sp else 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, compact: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(
            start = 16.dp, end = 16.dp,
            top = if (compact) 12.dp else 19.dp,
            bottom = if (compact) 0.dp else 2.dp
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(if (compact) 6.dp else 7.dp)
                .clip(RoundedCornerShape(50))
                .background(Deck.Accent)
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text,
            color = Deck.Text,
            fontSize = if (compact) 12.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.05.sp
        )
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(Deck.PanelLight.copy(alpha = 0.75f))
        )
    }
}

@Composable
fun HintText(text: String) {
    Text(
        text,
        color = Deck.TextDim,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CardRow(
    title: String,
    list: List<AppItem>,
    focusedPkg: String?,
    rowActive: Boolean,
    rowIndex: Int,
    store: Store,
    cardWidth: Dp,
    compact: Boolean,
    onTap: (AppItem, Int) -> Unit,
    onPlay: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit,
    onFocus: (AppItem, Int) -> Unit,
    landscapeCards: Boolean = false
) {
    val listState = rememberLazyListState()
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val focusedIndex = if (rowActive) list.indexOfFirst { it.pkg == focusedPkg } else -1

    // Keep the selected card visible horizontally, including when focus changes
    // through the gamepad or by tapping a card.
    LaunchedEffect(rowActive, focusedIndex) {
        if (rowActive && focusedIndex >= 0) {
            listState.animateScrollToItem(focusedIndex)
            bringIntoViewRequester.bringIntoView()
        }
    }

    Column(Modifier.bringIntoViewRequester(bringIntoViewRequester)) {
        SectionTitle(title, compact)
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(store.gridSpacingDp.dp)
        ) {
            itemsIndexed(list, key = { _, app -> app.pkg }, contentType = { _, _ -> "game-card" }) { index, app ->
                // Fokus visual berasal dari satu indeks aktif, bukan riwayat fokus tiap kartu.
                GameCard(
                    app,
                    store,
                    cardWidth,
                    app.pkg in store.favorites,
                    rowActive && app.pkg == focusedPkg,
                    { onTap(app, rowIndex) },
                    null,
                    { onOptions(app) },
                    { onFocus(app, rowIndex) },
                    showMdiBranding = true,
                    showTitle = false,
                    landscapeArtwork = landscapeCards
                )
            }
        }
    }
}

@Composable
fun GameGrid(
    list: List<AppItem>,
    store: Store,
    onPlay: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit,
    tile: Dp = 110.dp,
    focusedPkg: String? = null,
    onFocus: (AppItem) -> Unit = {},
    emptyLabel: String = "Tidak ada item.",
    spacing: Dp = 16.dp,
    showMdiBranding: Boolean = false
) {
    if (list.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(emptyLabel, color = Deck.TextDim)
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(tile + 12.dp),
            contentPadding = PaddingValues(horizontal = spacing + 8.dp, vertical = spacing + 8.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalArrangement = Arrangement.spacedBy(spacing),
            modifier = Modifier.fillMaxSize()
        ) {
            items(list, key = { it.pkg }, contentType = { "game-card" }) { app ->
                GameCard(
                    app,
                    store,
                    tile,
                    app.pkg in store.favorites,
                    app.pkg == focusedPkg,
                    { onPlay(app) },
                    { onPlay(app) },
                    { onOptions(app) },
                    { onFocus(app) },
                    blurIconBackground = true,
                    showMdiBranding = showMdiBranding
                )
            }
        }
    }
}

// ---------- Layar ----------

@Composable
fun HeroPanel(
    focused: AppItem?,
    store: Store,
    compact: Boolean,
    onPlay: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit,
    landscape: Boolean = false,
    onDetails: (AppItem) -> Unit = {},
    focusedActionIndex: Int = -1
) {
    if (focused == null) {
        Box(
            Modifier.fillMaxWidth()
                .height(if (landscape) 184.dp else if (compact) 158.dp else 218.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Deck.PanelLight, Deck.Panel, Deck.Bg)
                    )
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("MDI LAUNCHER", color = Deck.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    tx("SELAMAT DATANG", "WELCOME"),
                    color = Deck.Text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    tx("Pilih game untuk mulai bermain.", "Choose a game to get started."),
                    color = Deck.TextDim,
                    fontSize = 12.sp
                )
            }
        }
        return
    }
    val isFav = focused.pkg in store.favorites
    val heroShape = RoundedCornerShape(20.dp)

    if (landscape) {
        Box(
            Modifier.fillMaxWidth()
                .height(if (compact) 142.dp else 170.dp)
                .clip(heroShape)
                .background(Deck.Panel)
        ) {
            // Hero memakai artwork/banner landscape; cover portrait dipakai pada kartu game.
            ArtworkImage(
                focused, store, "banner",
                Modifier.fillMaxSize(),
                ContentScale.Crop
            )
            Box(Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.92f),
                    0.52f to Color.Black.copy(alpha = 0.66f),
                    0.82f to Color.Black.copy(alpha = 0.20f),
                    1f to Color.Transparent
                )
            ))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                listOf(Color.Transparent, Color.Black.copy(alpha = 0.24f))
            )))
            Column(
                Modifier.align(Alignment.CenterStart).fillMaxWidth(0.58f)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(tx("GAME UNGGULAN", "FEATURED GAME"), color = Deck.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Spacer(Modifier.height(5.dp))
                Text(focused.name, color = Color.White, fontSize = if (compact) 19.sp else 25.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (focused.pkg in store.recent) tx("Terakhir dimainkan", "Recently played") else tx("Siap dimainkan", "Ready to play"), color = Color.White.copy(alpha = 0.76f), fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                val heroDescription = store.description(focused.pkg)
                Text(
                    heroDescription.ifBlank {
                        tx("Waktu bermain: ", "Playtime: ") + formatPlaytime(store.playtimeMs[focused.pkg] ?: 0L) +
                            " • " + if (focused.pkg in store.recent) tx("Terakhir dimainkan", "Recently played") else tx("Belum dimainkan", "Not played yet")
                    },
                    color = Color.White.copy(alpha = 0.88f), fontSize = 11.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayButton(tx("▶  MAINKAN", "▶  PLAY"), compact = true, focused = focusedActionIndex == 0) { onPlay(focused) }
                    DeckButton(if (isFav) "♥" else "♡", compact = true, focused = focusedActionIndex == 1) { store.toggleFav(focused.pkg) }
                    DeckButton("ⓘ", compact = true, focused = focusedActionIndex == 2) { onDetails(focused) }
                    DeckButton("⋯", compact = true, focused = focusedActionIndex == 3) { onOptions(focused) }
                }
            }
        }
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .height(if (compact) 150.dp else 194.dp)
                .clip(heroShape)
                .background(Deck.Panel)
        ) {
            ArtworkImage(
                focused, store, "banner",
                Modifier.fillMaxSize().clip(heroShape),
                contentScale = ContentScale.Crop
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.24f)))
            Box(Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = 0.84f),
                    0.58f to Color.Black.copy(alpha = 0.48f),
                    1f to Color.Transparent
                )
            ))
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.08f),
                        0.38f to Color.Black.copy(alpha = 0.16f),
                        1.0f to Color.Black.copy(alpha = 0.92f)
                    )
                )
            )
            Column(
                Modifier.align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 15.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(Deck.Accent))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        tx("GAME TERPILIH", "FEATURED GAME"),
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp
                    )
                    Spacer(Modifier.weight(1f))
                    if (isFav) Text(tx("♥ FAVORIT", "♥ FAVORITE"), color = Color(0xFFFF6B8A), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    focused.name,
                    color = Color.White,
                    fontSize = if (compact) 19.sp else 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (focused.pkg in store.recent) tx("Terakhir dimainkan", "Recently played") else tx("Siap dimainkan", "Ready to play"),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(4.dp))
                val heroDescription = store.description(focused.pkg)
                Text(
                    heroDescription.ifBlank {
                        tx("Waktu bermain: ", "Playtime: ") + formatPlaytime(store.playtimeMs[focused.pkg] ?: 0L) +
                            " • " + if (focused.pkg in store.recent) tx("Terakhir dimainkan", "Recently played") else tx("Belum dimainkan", "Not played yet")
                    },
                    color = Color.White.copy(alpha = 0.90f), fontSize = 11.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(9.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PlayButton(tx("▶  MAINKAN", "▶  PLAY"), compact = true) { onPlay(focused) }
                    DeckButton(if (isFav) "♥" else "♡", compact = true) { store.toggleFav(focused.pkg) }
                    DeckButton("ⓘ", compact = true) { onDetails(focused) }
                    DeckButton("⋯", compact = true) { onOptions(focused) }
                }
            }
        }
    }
}



@Composable
private fun AppStrip(apps: List<AppItem>, onPlay: (AppItem) -> Unit) {
    Column {
        SectionTitle(tx(tx("APLIKASI", "APPS"), "APPS"), false)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(apps, key = { it.pkg }) { app ->
                Column(
                    Modifier.size(76.dp).clip(RoundedCornerShape(12.dp))
                        .background(Deck.Panel)
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .clickable { onPlay(app) }
                        .padding(horizontal = 5.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Image(app.icon, contentDescription = app.name, modifier = Modifier.size(36.dp), contentScale = ContentScale.Fit)
                    Spacer(Modifier.height(4.dp))
                    Text(app.name, color = Deck.Text, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun HomeScreen(
    visible: List<AppItem>,
    store: Store,
    focused: AppItem?,
    activeRow: Int,
    onFocus: (AppItem, Int) -> Unit,
    onPlay: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit,
    onDetails: (AppItem) -> Unit = {},
    installedApps: List<AppItem> = emptyList(),
    focusedActionIndex: Int = -1
) {
    val favs = remember(visible, store.favorites) {
        visible.filter { it.pkg in store.favorites }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 420.dp
        val landscape = maxWidth > maxHeight
        val cardWidth = if (landscape) 132.dp else store.cardSizeDp.dp.coerceAtMost(124.dp)
        val tap: (AppItem, Int) -> Unit = { app, rowIndex -> onFocus(app, rowIndex) }

        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (landscape) 22.dp else 16.dp, vertical = if (landscape) 14.dp else 10.dp)
        ) {
            HeroPanel(focused, store, compact, onPlay, onOptions, landscape = landscape, onDetails = onDetails, focusedActionIndex = focusedActionIndex)
            if (favs.isNotEmpty()) {
                CardRow(
                    tx("GAME FAVORIT", "FAVORITES"), favs, focused?.pkg, activeRow == 0, 0, store,
                    cardWidth, compact, tap, onPlay, onOptions, onFocus,
                    landscapeCards = landscape
                )
            }
            val otherGames = remember(visible, store.favorites) {
                visible.filterNot { it.pkg in store.favorites }
            }
            if (otherGames.isNotEmpty()) {
                CardRow(
                    if (favs.isNotEmpty()) tx("GAME LAINNYA", "MORE GAMES") else tx("SEMUA GAME", "ALL GAMES"),
                    otherGames, focused?.pkg, activeRow == if (favs.isNotEmpty()) 1 else 0,
                    if (favs.isNotEmpty()) 1 else 0, store,
                    cardWidth, compact, tap, onPlay, onOptions, onFocus,
                    landscapeCards = landscape
                )
            }
            if (installedApps.isNotEmpty()) {
                Spacer(Modifier.height(if (landscape) 4.dp else 8.dp))
                AppStrip(installedApps, onPlay)
            }
        }
    }
}

@Composable
fun GameDetailScreen(
    app: AppItem,
    store: Store,
    onBack: () -> Unit,
    onPlay: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit
) {
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val description = store.description(app.pkg).ifBlank {
        tx("Belum ada deskripsi untuk game ini. Kamu bisa menambahkannya melalui pengelolaan metadata.", "There is no description for this game yet. Add one through metadata management.")
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroHeight = if (landscape) maxHeight * 0.78f else (maxHeight * 0.42f).coerceIn(220.dp, 340.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(heroHeight).clip(RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp))) {
                ArtworkImage(app, store, "banner", Modifier.fillMaxSize(), ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.08f), Color.Black.copy(alpha = 0.28f), Color.Black.copy(alpha = 0.94f)))))
                Row(Modifier.align(Alignment.TopStart).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.45f)).clickable(onClick = onBack).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Text(tx("‹  KEMBALI", "‹  BACK"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp)) {
                    Text(tx("DETAIL GAME", "GAME DETAILS"), color = Color.White.copy(alpha = 0.78f), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(app.name, color = Color.White, fontSize = if (landscape) 28.sp else 25.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Aplikasi Android  •  " + if (app.pkg in store.recent) tx("Pernah dimainkan", "Previously played") else tx("Siap dimainkan", "Ready to play"), color = Color.White.copy(alpha = 0.76f), fontSize = 12.sp)
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlayButton(tx("▶  MAINKAN", "▶  PLAY")) { onPlay(app) }
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Deck.Panel).clickable { store.toggleFav(app.pkg) }, contentAlignment = Alignment.Center) {
                        Text(if (app.pkg in store.favorites) "♥" else "♡", color = if (app.pkg in store.favorites) Color(0xFFFF6B8A) else Deck.Text, fontSize = 21.sp)
                    }
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Deck.Panel).clickable { onOptions(app) }, contentAlignment = Alignment.Center) {
                        Text("⋯", color = Deck.Text, fontSize = 22.sp)
                    }
                }
                Text(tx("TENTANG GAME", "ABOUT THIS GAME"), color = Deck.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Text(description, color = Deck.Text, fontSize = 14.sp, lineHeight = 21.sp)
                Text(tx("INFORMASI APLIKASI", "APP INFORMATION"), color = Deck.Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Deck.Panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(tx("Nama paket", "Package name"), color = Deck.TextDim, fontSize = 11.sp)
                    Text(app.pkg, color = Deck.Text, fontSize = 13.sp)
                    Text(tx("Status favorit", "Favorite status"), color = Deck.TextDim, fontSize = 11.sp)
                    Text(if (app.pkg in store.favorites) tx("Favorit", "Favorite") else tx("Belum ditandai", "Not favorited"), color = Deck.Text, fontSize = 13.sp)
                    Text(tx("Total waktu bermain", "Total play time"), color = Deck.TextDim, fontSize = 11.sp)
                    Text(formatPlaytime(store.playtimeMs[app.pkg] ?: 0L), color = Deck.Text, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    visible: List<AppItem>,
    store: Store,
    onPlay: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit
) {
    var q by rememberSaveable { mutableStateOf("") }
    var focusedPkg by rememberSaveable { mutableStateOf<String?>(null) }
    val results = remember(visible, q) {
        if (q.isBlank()) visible
        else visible.filter { it.name.contains(q, ignoreCase = true) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val landscape = maxWidth > maxHeight
    val tile = if (landscape) 68.dp else 76.dp
    val spacing = 10.dp

    // Search field is a full-width item in the same lazy grid as the results,
    // so it scrolls away naturally instead of occupying a fixed header row.
    LazyVerticalGrid(
        columns = GridCells.Adaptive(tile + 12.dp),
        contentPadding = PaddingValues(
            horizontal = 12.dp,
            vertical = 6.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = Modifier.fillMaxSize().focusGroup()
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                singleLine = true,
                label = { Text(tx("Cari game atau aplikasi", "Search games or apps")) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        if (results.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    Modifier.fillMaxWidth().height(150.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(tx("Tidak ada hasil.", "No results found."), color = Deck.TextDim)
                }
            }
        } else {
            items(results, key = { it.pkg }, contentType = { "game-card" }) { app ->
                GameCard(
                    app,
                    store,
                    tile,
                    app.pkg in store.favorites,
                    app.pkg == focusedPkg,
                    { onPlay(app) },
                    { onPlay(app) },
                    { onOptions(app) },
                    { focusedPkg = app.pkg },
                    plainIcon = true
                )
            }
        }
    }
    }
}

@Composable
fun LibraryScreen(
    games: List<AppItem>,
    apps: List<AppItem>,
    store: Store,
    onPlay: (AppItem) -> Unit,
    onOptions: (AppItem) -> Unit,
    onAdd: () -> Unit
) {
    var showGames by rememberSaveable { mutableStateOf(true) }
    var onlyFav by rememberSaveable { mutableStateOf(false) }
    var focusedPkg by rememberSaveable { mutableStateOf<String?>(null) }
    val source = if (showGames) games else apps
    val list = remember(source, onlyFav, store.favorites) {
        if (onlyFav) source.filter { it.pkg in store.favorites } else source
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val landscape = maxWidth > maxHeight
    val tile = if (landscape) 68.dp else 76.dp
    val spacing = store.gridSpacingDp.dp.coerceAtMost(if (landscape) 12.dp else 16.dp)

    // Header, category selector, and app cards share one lazy grid so every
    // library control scrolls away together, including in landscape.
    LazyVerticalGrid(
        columns = GridCells.Adaptive(tile + if (landscape) 10.dp else 12.dp),
        contentPadding = PaddingValues(
            horizontal = if (landscape) 18.dp else spacing + 8.dp,
            vertical = if (landscape) 6.dp else 10.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = Modifier.fillMaxSize().focusGroup()
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, top = 5.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        tx("PERPUSTAKAAN", "LIBRARY"),
                        color = Deck.Text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                    Text(
                        "${list.size} item ditampilkan",
                        color = Deck.TextDim,
                        fontSize = 11.sp
                    )
                }
                TextButton(onClick = onAdd) {
                    Text(tx("+ PULIHKAN", "+ RESTORE"), color = Deck.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    Triple(true, tx("GAME", "GAMES"), games.size),
                    Triple(false, tx(tx("APLIKASI", "APPS"), "APPS"), apps.size)
                ).forEach { (isGames, label, count) ->
                    val active = showGames == isGames
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .background(if (active) Deck.Accent.copy(alpha = 0.16f) else Color.Transparent)
                            .gamepadClickable { showGames = isGames; onlyFav = false }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            label,
                            color = if (active) Deck.Accent else Deck.TextDim,
                            fontSize = 10.sp,
                            letterSpacing = 0.65.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        )
                        Text(
                            count.toString(),
                            color = if (active) Deck.Text else Deck.TextDim,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .gamepadClickable { onlyFav = !onlyFav }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (onlyFav) "♥" else "♡",
                        color = if (onlyFav) Color(0xFFFF5B78) else Deck.TextDim,
                        fontSize = 19.sp
                    )
                }
            }
        }
        if (list.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    Modifier.fillMaxWidth().height(150.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (onlyFav) tx("Belum ada favorit di kategori ini.", "No favorites in this category yet.")
                        else if (showGames) tx("Belum ada game.", "No games yet.")
                        else tx("Belum ada aplikasi.", "No apps yet."),
                        color = Deck.TextDim
                    )
                }
            }
        } else {
            items(list, key = { it.pkg }, contentType = { "game-card" }) { app ->
                GameCard(
                    app,
                    store,
                    tile,
                    app.pkg in store.favorites,
                    app.pkg == focusedPkg,
                    { onPlay(app) },
                    { onPlay(app) },
                    { onOptions(app) },
                    { focusedPkg = app.pkg },
                    plainIcon = true,
                    showMdiBranding = false
                )
            }
        }
    }
    }
}

@Composable
fun SettingRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(Deck.Panel)
            .gamepadClickable(onClick)
            .padding(16.dp)
    ) {
        Text(title, color = Deck.Text, fontSize = 17.sp)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, color = Deck.TextDim, fontSize = 13.sp)
    }
}

@Composable
private fun SettingSlider(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Deck.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text(valueLabel, color = Deck.Accent, fontSize = 12.sp)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange, steps = steps)
    }
}

@Composable
fun SettingsScreen(
    onAdd: () -> Unit,
    onReset: () -> Unit,
    onPortraitWallpaper: () -> Unit,
    onLandscapeWallpaper: () -> Unit,
    onClearPortraitWallpaper: () -> Unit,
    onClearLandscapeWallpaper: () -> Unit,
    onAccent: (String) -> Unit,
    currentAccent: String,
    onMaterialYou: (Boolean) -> Unit,
    isLightTheme: Boolean,
    onThemeChange: (Boolean) -> Unit,
    hasPortraitWallpaper: Boolean,
    hasLandscapeWallpaper: Boolean,
    store: Store,
    onManageMetadataSources: () -> Unit,
    onRestart: () -> Unit,
    currentLanguage: String,
    onLanguageChange: (String) -> Unit
) {
    Column(
        Modifier.fillMaxSize().focusGroup().verticalScroll(rememberScrollState()).padding(24.dp)
    ) {
        Text(tx("BAHASA", "LANGUAGE"), color = Deck.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        Text(tx("Bahasa aplikasi", "App language"), color = Deck.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(tx("Pilih bahasa yang digunakan di seluruh launcher.", "Choose the language used throughout the launcher."), color = Deck.TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Deck.Panel).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("id" to "🇮🇩  Indonesia", "en" to "🇬🇧  English").forEach { (code, label) ->
                val selected = currentLanguage == code
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(9.dp))
                        .background(if (selected) Deck.Accent.copy(alpha = 0.20f) else Color.Transparent)
                        .then(if (selected) Modifier.border(1.dp, Deck.Accent, RoundedCornerShape(9.dp)) else Modifier)
                        .clickable { onLanguageChange(code) }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, color = if (selected) Deck.Accent else Deck.TextDim, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(tx("TEKS VERTIKAL", "VERTICAL TEXT"), color = Deck.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        Text(tx("Teks di area punch-hole", "Text in punch-hole area"), color = Deck.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(tx("Tampil vertikal di ruang samping navigasi saat Landscape. Kosongkan untuk menyembunyikannya.", "Shown vertically in the gutter beside navigation in landscape. Leave blank to hide it."), color = Deck.TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = store.verticalRailText,
            onValueChange = { store.updateVerticalRailText(it) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(tx("Teks vertikal", "Vertical text")) },
            placeholder = { Text("MDI LAUNCHER") }
        )
        Text(tx("Maksimal 24 karakter. Contoh: MDI LAUNCHER, YOUR NAME, atau slogan singkat.", "Up to 24 characters. Example: MDI LAUNCHER, YOUR NAME, or a short slogan."), color = Deck.TextDim, fontSize = 11.sp)
        Spacer(Modifier.height(24.dp))
        Text(tx("TAMPILAN", "APPEARANCE"), color = Deck.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        Text(tx("Tema aplikasi", "App theme"), color = Deck.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(tx("Pilih tampilan gelap atau terang untuk seluruh launcher.", "Choose dark or light appearance for the launcher."), color = Deck.TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(false to tx("Gelap", "Dark"), true to tx("Terang", "Light")).forEach { (light, label) ->
                val selected = isLightTheme == light
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Deck.Accent.copy(alpha = 0.18f) else Deck.Panel)
                        .then(if (selected) Modifier.border(1.dp, Deck.Accent, RoundedCornerShape(10.dp)) else Modifier)
                        .clickable { onThemeChange(light) }
                        .padding(vertical = 13.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(if (light) "☀" else "☾", color = if (selected) Deck.Accent else Deck.Text, fontSize = 20.sp)
                    Text(label, color = if (selected) Deck.Accent else Deck.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(tx("Warna elemen", "Accent color"), color = Deck.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(tx("Atur warna tombol, indikator fokus, ikon aktif, dan elemen interaktif.", "Customize buttons, focus indicators, active icons, and interactive elements."), color = Deck.TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Deck.Panel)
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Material You", color = Deck.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                        tx("Gunakan warna dinamis dari wallpaper perangkat", "Use dynamic colors from your device wallpaper")
                    else
                        tx("Memerlukan Android 12 atau lebih baru", "Requires Android 12 or later"),
                    color = Deck.TextDim,
                    fontSize = 11.sp
                )
            }
            Switch(
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.ButtonA && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { onMaterialYou(!store.useMaterialYou); true } else false
                },
                checked = store.useMaterialYou,
                onCheckedChange = onMaterialYou,
                enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            )
        }
        Spacer(Modifier.height(12.dp))
        if (!store.useMaterialYou) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(
                "#1A9FFF" to "Biru",
                "#8B5CF6" to "Ungu",
                "#20C997" to "Mint",
                "#F59E0B" to "Amber",
                "#EF5DA8" to "Pink",
                "#E5E7EB" to "Putih"
            ).forEach { (hex, label) ->
                val selected = currentAccent.equals(hex, ignoreCase = true)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(50))
                            .background(Color(android.graphics.Color.parseColor(hex)))
                            .then(if (selected) Modifier.border(2.dp, Deck.Accent, RoundedCornerShape(50)) else Modifier)
                            .gamepadClickable { onAccent(hex) }
                    )
                    Text(label, color = Deck.TextDim, fontSize = 10.sp)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        SettingRow(
            "Wallpaper Portrait",
            if (hasPortraitWallpaper) tx("Ganti gambar latar khusus orientasi Portrait", "Change portrait wallpaper") else tx("Pilih gambar latar untuk orientasi Portrait", "Choose portrait wallpaper"),
            onPortraitWallpaper
        )
        Spacer(Modifier.height(8.dp))
        SettingRow(
            "Wallpaper Landscape",
            if (hasLandscapeWallpaper) tx("Ganti gambar latar khusus orientasi Landscape", "Change landscape wallpaper") else tx("Pilih gambar latar untuk orientasi Landscape", "Choose landscape wallpaper"),
            onLandscapeWallpaper
        )
        if (hasPortraitWallpaper) {
            Spacer(Modifier.height(8.dp))
            SettingRow(tx(tx("Hapus wallpaper Portrait", "Remove portrait wallpaper"), "Remove portrait wallpaper"), tx("Gunakan latar charcoal bawaan saat Portrait", "Use the default charcoal background in portrait"), onClearPortraitWallpaper)
        }
        if (hasLandscapeWallpaper) {
            Spacer(Modifier.height(8.dp))
            SettingRow(tx(tx("Hapus wallpaper Landscape", "Remove landscape wallpaper"), "Remove landscape wallpaper"), tx("Gunakan latar charcoal bawaan saat Landscape", "Use the default charcoal background in landscape"), onClearLandscapeWallpaper)
        }
        Spacer(Modifier.height(24.dp))
        Text(tx("TATA LETAK", "LAYOUT"), color = Deck.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        SettingSlider(tx("Ukuran kartu", "Card size"), "${store.cardSizeDp} dp", store.cardSizeDp.toFloat(), 88f..148f, 14) { store.setCardSize(it.toInt()) }
        SettingSlider(tx("Jarak antar-kartu", "Card spacing"), "${store.gridSpacingDp} dp", store.gridSpacingDp.toFloat(), 6f..24f, 17) { store.setGridSpacing(it.toInt()) }
        SettingSlider(tx("Sudut kartu", "Card corners"), "${store.cardCornerDp} dp", store.cardCornerDp.toFloat(), 4f..20f, 15) { store.setCardCorner(it.toInt()) }
        Spacer(Modifier.height(24.dp))
        Text(tx("WALLPAPER", "WALLPAPER"), color = Deck.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        SettingSlider(tx("Intensitas wallpaper", "Wallpaper intensity"), "${(store.wallpaperOpacity * 100).toInt()}%", store.wallpaperOpacity, 0.05f..1.00f, 94) { store.updateWallpaperOpacity(it) }
        SettingSlider(tx("Kegelapan overlay", "Overlay darkness"), "${(store.wallpaperOverlay * 100).toInt()}%", store.wallpaperOverlay, 0.15f..0.95f, 79) { store.updateWallpaperOverlay(it) }
        Spacer(Modifier.height(10.dp))
        SettingRow(tx("Pulihkan tampilan default", "Restore default appearance"), tx(tx("Kembalikan ukuran kartu, jarak, sudut, warna elemen, dan efek wallpaper", "Restore card size, spacing, corners, accent color, and wallpaper effects"), "Restore card size, spacing, corners, accent color, and wallpaper effects"), { store.resetAppearance() })
        Spacer(Modifier.height(24.dp))
        Text(tx("DATABASE GAME", "GAME DATABASE"), color = Deck.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        SettingRow(tx("Sumber metadata game", "Game metadata sources"), tx(tx("Kelola provider bawaan dan endpoint database kustom", "Manage built-in providers and custom database endpoints"), "Manage built-in providers and custom database endpoints"), onManageMetadataSources)
        Spacer(Modifier.height(24.dp))
        Text(tx(tx("APLIKASI", "APPS"), "APPS"), color = Deck.TextDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        SettingRow(
            tx("Pulihkan aplikasi tersembunyi", "Restore hidden apps"),
            tx("Tampilkan kembali aplikasi yang sebelumnya disembunyikan", "Show previously hidden apps"),
            onAdd
        )
        Spacer(Modifier.height(10.dp))
        SettingRow(
            tx("Reset kategori dan daftar", "Reset categories and list"),
            tx("Kembalikan kategori otomatis dan tampilkan aplikasi tersembunyi (favorit tetap)", "Restore automatic categories and show hidden apps (favorites are kept)"),
            onReset
        )
        Spacer(Modifier.height(10.dp))
        SettingRow(
            tx("Restart MDI Launcher", "Restart MDI Launcher"),
            tx("Mulai ulang launcher untuk menerapkan perubahan atau menyegarkan tampilan", "Restart the launcher to apply changes or refresh the interface"),
            onRestart
        )
    }
}

@Composable
fun AddAppDialog(
    candidates: List<AppItem>,
    onAdd: (AppItem) -> Unit,
    onClose: () -> Unit
) {
    val listMaxHeight = (LocalConfiguration.current.screenHeightDp * 0.5f).dp
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tx("Pulihkan aplikasi", "Restore apps")) },
        text = {
            if (candidates.isEmpty()) {
                Text(tx("Tidak ada aplikasi tersembunyi.", "There are no hidden apps."))
            } else {
                LazyColumn(Modifier.heightIn(max = listMaxHeight)) {
                    items(candidates, key = { it.pkg }) { app ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .gamepadClickable { onAdd(app) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Image(app.icon, app.name, Modifier.size(40.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(app.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(tx("Selesai", "Done")) } }
    )
}


@Composable
fun HistoryScreen(visible: List<AppItem>, store: Store, onPlay: (AppItem) -> Unit, onOptions: (AppItem) -> Unit) {
    val byPackage = remember(visible) { visible.associateBy { it.pkg } }
    val history = remember(store.recent, byPackage) { store.recent.mapNotNull(byPackage::get) }
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    Column(Modifier.fillMaxSize().focusGroup().padding(horizontal = if (landscape) 22.dp else 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tx("RIWAYAT BERMAIN", "PLAY HISTORY"), color = Deck.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(tx("${history.size} game pernah dibuka", "${history.size} games played"), color = Deck.TextDim, fontSize = 11.sp)
            }
            TextButton(onClick = { store.clearHistory() }) { Text(tx("BERSIHKAN", "CLEAR"), color = Deck.Accent, fontSize = 10.sp) }
        }
        if (history.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("◷", color = Deck.TextDim, fontSize = 36.sp)
                    Text(tx("Belum ada riwayat bermain", "No play history yet"), color = Deck.Text, fontSize = 14.sp)
                    Text(tx("Game yang kamu buka akan muncul di sini.", "Games you launch will appear here."), color = Deck.TextDim, fontSize = 11.sp)
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(history, key = { it.pkg }) { app ->
                    val playedAt = store.lastPlayedAt[app.pkg] ?: 0L
                    val duration = store.playtimeMs[app.pkg] ?: 0L
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Deck.Panel).gamepadClickable { onPlay(app) }.padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Image(app.icon, app.name, Modifier.size(if (landscape) 48.dp else 54.dp).clip(RoundedCornerShape(9.dp)))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.name, color = Deck.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(tx("Terakhir: ", "Last played: ") + if (playedAt > 0L) android.text.format.DateUtils.getRelativeTimeSpanString(playedAt, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS) else "—", color = Deck.TextDim, fontSize = 10.sp)
                            Text(tx("Total bermain: ", "Total played: ") + formatPlaytime(duration), color = Deck.Accent, fontSize = 10.sp)
                        }
                        TextButton(onClick = { onOptions(app) }) { Text("•••", color = Deck.TextDim) }
                    }
                }
            }
        }
    }
}
private fun formatPlaytime(milliseconds: Long): String {
    val minutes = (milliseconds / 60000L).coerceAtLeast(0L)
    val hours = minutes / 60L
    return if (hours > 0L) "${hours}j ${minutes % 60L}m" else "${minutes}m"
}
