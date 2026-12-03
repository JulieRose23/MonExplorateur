package com.monexplorateur.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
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
        properties = DialogProperties(usePlatformDefaultWidth = false)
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
                    TypeMediaApercu.VIDEO -> ApercuVideoNatif(fichier = fichier)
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
private fun ApercuVideoNatif(fichier: File) {
    val context = LocalContext.current
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                val controller = MediaController(ctx)
                controller.setAnchorView(this)
                setMediaController(controller)
                setVideoURI(Uri.fromFile(fichier))
                setOnPreparedListener { mp ->
                    mp.isLooping = false
                    start()
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun ApercuPdfNatif(fichier: File, en: Boolean) {
    var pageIndex by remember(fichier.absolutePath) { mutableIntStateOf(0) }
    var pageCount by remember(fichier.absolutePath) { mutableIntStateOf(0) }
    var pageBitmap by remember(fichier.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var erreur by remember(fichier.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(fichier.absolutePath, pageIndex) {
        val res = withContext(Dispatchers.IO) {
            try {
                ParcelFileDescriptor.open(fichier, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val total = renderer.pageCount
                        if (total <= 0) return@use null
                        val idx = pageIndex.coerceIn(0, total - 1)
                        renderer.openPage(idx).use { page ->
                            val ratio = 1600f / page.width.coerceAtLeast(1)
                            val w = (page.width * ratio).toInt().coerceAtLeast(1)
                            val h = (page.height * ratio).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            Pair(total, bmp)
                        }
                    }
                }
            } catch (_: Exception) {
                null
            }
        }
        if (res != null) {
            pageCount = res.first
            pageBitmap = res.second
        } else {
            erreur = true
        }
    }

    when {
        erreur -> Text(
            text = if (en) "Unable to open PDF" else "Impossible d'ouvrir ce PDF",
            color = Color.White
        )
        pageBitmap == null -> CircularProgressIndicator(color = Color.White)
        else -> {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF1E1E1E)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = pageBitmap!!.asImageBitmap(),
                        contentDescription = "Page ${pageIndex + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp)
                    )
                }
                if (pageCount > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xEE121212))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { if (pageIndex > 0) pageIndex-- },
                            enabled = pageIndex > 0
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = if (en) "Previous" else "Précédent",
                                tint = if (pageIndex > 0) Color.White else Color.Gray
                            )
                        }
                        Text(
                            text = "Page ${pageIndex + 1} / $pageCount",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge
                        )
                        IconButton(
                            onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                            enabled = pageIndex < pageCount - 1
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = if (en) "Next" else "Suivant",
                                tint = if (pageIndex < pageCount - 1) Color.White else Color.Gray
                            )
                        }
                    }
                }
            }
        }
    }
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
