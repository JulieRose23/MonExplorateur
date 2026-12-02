package com.monexplorateur.app.ui.components

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monexplorateur.app.data.AppPreferences
import com.monexplorateur.app.data.LangueApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class StockageStats(
    val totalOctets: Long,
    val libreOctets: Long,
    val imagesOctets: Long,
    val videosOctets: Long,
    val autresOctets: Long
) {
    val utiliseOctets: Long get() = (totalOctets - libreOctets).coerceAtLeast(0L)
}

suspend fun calculerStockageStats(context: Context): StockageStats = withContext(Dispatchers.IO) {
    val statFs = StatFs(Environment.getDataDirectory().absolutePath)
    val total = statFs.totalBytes.coerceAtLeast(1L)
    val libre = statFs.availableBytes.coerceAtLeast(0L).coerceAtMost(total)
    val utilise = (total - libre).coerceAtLeast(0L)

    val images = sommerTailleMedia(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
    val videos = sommerTailleMedia(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
    val autres = (utilise - images - videos).coerceAtLeast(0L)

    StockageStats(
        totalOctets = total,
        libreOctets = libre,
        imagesOctets = images,
        videosOctets = videos,
        autresOctets = autres
    )
}

private fun sommerTailleMedia(context: Context, uri: Uri): Long {
    var totalTaille = 0L
    val projection = arrayOf(MediaStore.MediaColumns.SIZE)
    try {
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            if (sizeIdx >= 0) {
                while (cursor.moveToNext()) {
                    totalTaille += cursor.getLong(sizeIdx).coerceAtLeast(0L)
                }
            }
        }
    } catch (_: Exception) {
    }
    return totalTaille
}

@Composable
fun StockageResumeCard(
    stats: StockageStats,
    formatTaille: (Long) -> String,
    modifier: Modifier = Modifier,
    isEnglish: Boolean? = null,
    onCategorieClick: ((String) -> Unit)? = null
) {
    var reduit by remember { mutableStateOf(true) }
    val langueCourante by AppPreferences.langue.collectAsState()
    val useEnglish = isEnglish ?: (langueCourante == LangueApp.EN)
    val isFr = !useEnglish

    val total = stats.totalOctets.coerceAtLeast(1L).toFloat()
    val pourcentUtilise = ((stats.utiliseOctets.toFloat() / total) * 100f).toInt().coerceIn(0, 100)

    val segments = listOf(
        Pair(stats.imagesOctets.toFloat() / total, MaterialTheme.colorScheme.primary),
        Pair(stats.videosOctets.toFloat() / total, MaterialTheme.colorScheme.tertiary),
        Pair(stats.autresOctets.toFloat() / total, MaterialTheme.colorScheme.secondary)
    ).filter { it.first > 0.005f }

    val titreCarte = if (isFr) {
        if (reduit) "Stockage · $pourcentUtilise % utilisé" else "Stockage interne"
    } else {
        if (reduit) "Storage · $pourcentUtilise% used" else "Internal storage"
    }

    val texteEspace = if (isFr) {
        "${formatTaille(stats.libreOctets)} libres / ${formatTaille(stats.totalOctets)}"
    } else {
        "${formatTaille(stats.libreOctets)} free / ${formatTaille(stats.totalOctets)}"
    }

    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
            ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { reduit = !reduit },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = titreCarte,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = texteEspace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (reduit) "▾" else "▴",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!reduit) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                    ) {
                        drawRoundRect(
                            color = Color.LightGray.copy(alpha = 0.25f),
                            size = size,
                            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                        )
                        var startX = 0f
                        val gap = 3.dp.toPx()
                        segments.forEach { (fraction, color) ->
                            val segWidth = (size.width * fraction - gap).coerceAtLeast(0f)
                            if (segWidth > 0f) {
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(startX, 0f),
                                    size = Size(segWidth, size.height),
                                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                                )
                                startX += segWidth + gap
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        LegendeCategorie(
                            label = "Photos",
                            valeur = formatTaille(stats.imagesOctets),
                            couleur = MaterialTheme.colorScheme.primary,
                            onClick = onCategorieClick?.let { cb -> { cb("images") } }
                        )
                        LegendeCategorie(
                            label = if (isFr) "Vidéos" else "Videos",
                            valeur = formatTaille(stats.videosOctets),
                            couleur = MaterialTheme.colorScheme.tertiary,
                            onClick = onCategorieClick?.let { cb -> { cb("videos") } }
                        )
                        LegendeCategorie(
                            label = if (isFr) "Apps / Autres" else "Apps / Other",
                            valeur = formatTaille(stats.autresOctets),
                            couleur = MaterialTheme.colorScheme.secondary,
                            onClick = onCategorieClick?.let { cb -> { cb("autres") } }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendeCategorie(
    label: String,
    valeur: String,
    couleur: Color,
    onClick: (() -> Unit)?
) {
    Column(
        modifier = if (onClick != null) {
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 2.dp, horizontal = 4.dp)
        } else {
            Modifier.padding(vertical = 2.dp, horizontal = 4.dp)
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Surface(
                modifier = Modifier.size(8.dp),
                shape = RoundedCornerShape(2.dp),
                color = couleur
            ) {}
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = valeur,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium
        )
    }
}
