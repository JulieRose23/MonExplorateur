package com.monexplorateur.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.VideoView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class TypeMediaApercu { IMAGE, VIDEO, PDF }

fun detecterTypeMedia(nomFichier: String): TypeMediaApercu? {
    val ext = nomFichier.substringAfterLast('.', "").lowercase(Locale.getDefault())
    return when (ext) {
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif" -> TypeMediaApercu.IMAGE
        "mp4", "webm", "mkv", "3gp", "mov", "m4v" -> TypeMediaApercu.VIDEO
        "pdf" -> TypeMediaApercu.PDF
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VisionneuseMediaDialog(
    fichier: File,
    type: TypeMediaApercu,
    en: Boolean,
    onFermer: () -> Unit,
    onOuvrirExterne: () -> Unit
) {
    Dialog(
        onDismissRequest = onFermer,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = true
        )
    ) {
        Scaffold(
            containerColor = Color.Black,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = fichier.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onFermer) {
                            Icon(Icons.Default.Close, contentDescription = if (en) "Close" else "Fermer", tint = Color.White)
                        }
                    },
                    actions = {
                        IconButton(onClick = onOuvrirExterne) {
                            Icon(Icons.Default.Share, contentDescription = if (en) "Open with" else "Ouvrir avec", tint = Color.White)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xCC000000))
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                when (type) {
                    TypeMediaApercu.IMAGE -> ApercuImageNatif(fichier = fichier, en = en)
                    TypeMediaApercu.VIDEO -> ApercuVideoNatif(fichier = fichier, en = en)
                    TypeMediaApercu.PDF -> ApercuPdfNatif(fichier = fichier, en = en)
                }
            }
        }
    }
}

@Composable
private fun ApercuImageNatif(fichier: File, en: Boolean) {
    var bitmap by remember(fichier.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var erreur by remember(fichier.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(fichier.absolutePath) {
        val bmp = withContext(Dispatchers.IO) { decoderBitmapOptimise(fichier, 2048) }
        if (bmp != null) bitmap = bmp else erreur = true
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    when {
        erreur -> Text(
            text = if (en) "Unable to display image" else "Impossible d'afficher l'image",
            color = Color.White
        )
        bitmap == null -> CircularProgressIndicator(color = Color.White)
        else -> {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = fichier.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1f) offset + pan else Offset.Zero
                        }
                    }
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )
        }
    }
}

@Composable
private fun ApercuVideoNatif(fichier: File, en: Boolean) {
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<android.media.MediaPlayer?>(null) }
    var enLecture by remember { mutableStateOf(true) }
    var dureeMs by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableIntStateOf(0) }
    var ratioVideo by remember { mutableFloatStateOf(16f / 9f) }
    var controlesVisibles by remember { mutableStateOf(true) }
    var enGlissementSlider by remember { mutableStateOf(false) }
    var verrouSyncJusquaMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(videoViewRef, enLecture, enGlissementSlider) {
        while (videoViewRef != null && enLecture && !enGlissementSlider) {
            if (android.os.SystemClock.elapsedRealtime() >= verrouSyncJusquaMs) {
                val posActuelle = videoViewRef?.currentPosition ?: positionMs
                if (posActuelle >= 0) positionMs = posActuelle
            }
            delay(100)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { controlesVisibles = !controlesVisibles },
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoURI(Uri.fromFile(fichier))
                    setOnPreparedListener { mp ->`r`n                        mediaPlayerRef = mp
                        if (mp.videoWidth > 0 && mp.videoHeight > 0) {
                            ratioVideo = mp.videoWidth.toFloat() / mp.videoHeight.toFloat()
                        }
                        dureeMs = mp.duration.coerceAtLeast(1)
                        mp.isLooping = false
                        start()
                        enLecture = true
                    }
                    setOnCompletionListener {
                        enLecture = false
                        positionMs = dureeMs
                        controlesVisibles = true
                    }
                    videoViewRef = this
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(ratioVideo.coerceIn(0.4f, 3.0f))
        )

        AnimatedVisibility(
            visible = controlesVisibles,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 52.dp)
        ) {
            Surface(
                color = Color(0xE6181818),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Slider(
                        value = if (dureeMs > 0) (positionMs.toFloat() / dureeMs.toFloat()).coerceIn(0f, 1f) else 0f,
                        onValueChange = { fraction ->
                            enGlissementSlider = true
                            positionMs = (fraction * dureeMs).toInt()
                        },
                        onValueChangeFinished = {
                            verrouSyncJusquaMs = android.os.SystemClock.elapsedRealtime() + 450L
                            val mp = mediaPlayerRef
                            if (mp != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                try {
                                    mp.seekTo(positionMs.toLong(), android.media.MediaPlayer.SEEK_CLOSEST)
                                } catch (_: Exception) {
                                    videoViewRef?.seekTo(positionMs)
                                }
                            } else {
                                videoViewRef?.seekTo(positionMs)
                            }
                            enGlissementSlider = false
                        },
                        modifier = Modifier.height(28.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        )
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledIconButton(
                                onClick = {
                                    val vv = videoViewRef ?: return@FilledIconButton
                                    if (vv.isPlaying) {
                                        vv.pause()
                                        enLecture = false
                                    } else {
                                        if (positionMs >= dureeMs - 200) {
                                            vv.seekTo(0)
                                        }
                                        vv.start()
                                        enLecture = true
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                                shape = CircleShape
                            ) {
                                if (enLecture) {
                                    Text("❚❚", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Default.PlayArrow, contentDescription = if (en) "Play" else "Lire")
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            IconButton(
                                onClick = {
                                    videoViewRef?.seekTo(0)
                                    positionMs = 0
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = if (en) "Restart" else "Recommencer", tint = Color.White)
                            }
                        }
                        Text(
                            text = "${formaterDureeVideo(positionMs)} / ${formaterDureeVideo(dureeMs)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApercuPdfNatif(fichier: File, en: Boolean) {
    var pageCount by remember(fichier.absolutePath) { mutableIntStateOf(0) }
    var erreur by remember(fichier.absolutePath) { mutableStateOf(false) }
    val mutexPdf = remember(fichier.absolutePath) { Mutex() }
    val cachePages = remember(fichier.absolutePath) { mutableStateMapOf<Int, Bitmap>() }
    val listState = rememberLazyListState()

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(fichier.absolutePath) {
        val total = withContext(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.open(fichier, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { it.pageCount }
                }
            } catch (_: Exception) {
                -1
            }
        }
        if (total > 0) pageCount = total else erreur = true
    }

    val pageCourante by remember {
        derivedStateOf {
            (listState.firstVisibleItemIndex + 1).coerceIn(1, pageCount.coerceAtLeast(1))
        }
    }

    when {
        erreur -> Text(
            text = if (en) "Unable to open PDF" else "Impossible d'ouvrir ce PDF",
            color = Color.White
        )
        pageCount == 0 -> CircularProgressIndicator(color = Color.White)
        else -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF181818))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offsetX = 0f
                                } else {
                                    scale = 2.2f
                                }
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val doigtsActifs = event.changes.count { it.pressed }
                                if (doigtsActifs >= 2) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    if (zoomChange != 1f || panChange != Offset.Zero) {
                                        val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                                        scale = nextScale
                                        if (nextScale > 1.02f) {
                                            val maxOffset = (size.width * (nextScale - 1f)) / 2f
                                            offsetX = (offsetX + panChange.x).coerceIn(-maxOffset, maxOffset)
                                        } else {
                                            offsetX = 0f
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } else if (scale > 1.05f && doigtsActifs == 1) {
                                    val panChange = event.calculatePan()
                                    if (kotlin.math.abs(panChange.x) > kotlin.math.abs(panChange.y)) {
                                        val maxOffset = (size.width * (scale - 1f)) / 2f
                                        offsetX = (offsetX + panChange.x).coerceIn(-maxOffset, maxOffset)
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 12.dp, bottom = 72.dp, start = 10.dp, end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX
                        )
                ) {
                    items(pageCount, key = { it }) { index ->
                        val bmp = cachePages[index]
                        LaunchedEffect(index) {
                            if (cachePages[index] == null) {
                                val rendu = mutexPdf.withLock {
                                    withContext(Dispatchers.IO) {
                                        rendrePagePdf(fichier, index, 1400)
                                    }
                                }
                                if (rendu != null) {
                                    cachePages[index] = rendu
                                }
                            }
                        }

                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(6.dp),
                            shadowElevation = 4.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Page ${index + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(420.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                    }
                }

                Surface(
                    color = Color(0xDD121212),
                    shape = CircleShape,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 16.dp)
                ) {
                    Text(
                        text = if (scale > 1.05f) {
                            "Page $pageCourante / $pageCount  •  ${String.format(Locale.getDefault(), "%.1fx", scale)}"
                        } else {
                            "Page $pageCourante / $pageCount"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

private fun rendrePagePdf(fichier: File, index: Int, largeurCible: Int): Bitmap? {
    return try {
        ParcelFileDescriptor.open(fichier, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                if (index !in 0 until renderer.pageCount) return null
                renderer.openPage(index).use { page ->
                    val ratio = largeurCible.toFloat() / page.width.coerceAtLeast(1)
                    val w = (page.width * ratio).toInt().coerceAtLeast(1)
                    val h = (page.height * ratio).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    } catch (_: Exception) {
        null
    }
}

private fun formaterDureeVideo(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.getDefault(), "%02d:%02d", min, sec)
}

private fun decoderBitmapOptimise(fichier: File, maxDim: Int): Bitmap? {
    return try {
        val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(fichier.absolutePath, optsBounds)
        var inSample = 1
        while (optsBounds.outWidth / inSample > maxDim || optsBounds.outHeight / inSample > maxDim) {
            inSample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = inSample }
        BitmapFactory.decodeFile(fichier.absolutePath, opts)
    } catch (_: Exception) {
        null
    }
}


