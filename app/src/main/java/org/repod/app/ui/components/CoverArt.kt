package org.repod.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.repod.app.library.AudioCollection
import org.repod.app.library.Category
import org.repod.app.library.Covers

@Composable
fun CollectionCover(collection: AudioCollection, modifier: Modifier = Modifier, showBrand: Boolean = true) =
    CoverImage(collection.displayedArtwork, collection.coverIndex, modifier, showBrand)

@Composable
fun CategoryCover(category: Category, modifier: Modifier = Modifier, showBrand: Boolean = false) =
    CoverImage(category.displayedArtwork, category.coverIndex, modifier, showBrand)

/** An own image file when there is one, otherwise one of the built-in covers. */
@Composable
fun CoverImage(path: String?, coverIndex: Int, modifier: Modifier = Modifier, showBrand: Boolean = true) {
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { path?.let { BitmapFactory.decodeFile(it)?.asImageBitmap() } }
    }
    if (image != null) Image(checkNotNull(image), contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
    else CoverArt(coverIndex, modifier, showBrand)
}

private class Palette(val top: Color, val bottom: Color, val shape: Color, val deep: Color, val light: Color)

private val palettes = listOf(
    Palette(Color(0xFFB2C7A7), Color(0xFF6D937A), Color(0xFF3F6B5C), Color(0xFF264D43), Color(0xFFFFEDCC)),
    Palette(Color(0xFF8F8BAC), Color(0xFF5C607E), Color(0xFF46507A), Color(0xFF303951), Color(0xFFFFE9D6)),
    Palette(Color(0xFF9FC9C8), Color(0xFF659A9C), Color(0xFF245F68), Color(0xFF1B4850), Color(0xFFFFEDCC)),
    Palette(Color(0xFF4A4670), Color(0xFF2E2C4A), Color(0xFF6C64A0), Color(0xFF1C1B30), Color(0xFFF6E7B8)),
    Palette(Color(0xFFE8CB8B), Color(0xFFCD9161), Color(0xFF946147), Color(0xFF6E4232), Color(0xFFFFF3D6)),
    Palette(Color(0xFFC9CFBD), Color(0xFF8DA397), Color(0xFF4A706B), Color(0xFF33524F), Color(0xFFFFFFFF)),
    Palette(Color(0xFFF2B8A0), Color(0xFFE0806A), Color(0xFF9C4A45), Color(0xFF6B2E33), Color(0xFFFFF0E3)),
    Palette(Color(0xFFCDEBD8), Color(0xFF8FCDB0), Color(0xFF3F8C74), Color(0xFF22594A), Color(0xFFFFFFFF)),
    Palette(Color(0xFF2B2F3A), Color(0xFF1A1D24), Color(0xFFC8553D), Color(0xFFE8A33D), Color(0xFFF4EDE4)),
    Palette(Color(0xFFEFE2C6), Color(0xFFD5C29A), Color(0xFF3D5A80), Color(0xFF293D59), Color(0xFFFFFFFF)),
)

/**
 * One of [Covers.COUNT] original covers, drawn procedurally: offline, resolution independent and free
 * of third-party artwork. Ten motifs each appear in five different palettes.
 */
@Composable
fun CoverArt(index: Int, modifier: Modifier = Modifier, showBrand: Boolean = true) {
    Box(modifier.clipToBounds().clearAndSetSemantics { }.background(paletteFor(index).top)) {
        Canvas(Modifier.fillMaxSize()) { drawBuiltInCover(index) }
        if (showBrand) {
            RePodWordmark(Modifier.align(Alignment.TopStart).padding(12.dp), color = Color.White.copy(alpha = 0.80f), size = 15.sp)
        }
    }
}

private fun paletteFor(index: Int): Palette {
    val safe = Math.floorMod(index, Covers.COUNT)
    return palettes[(safe % 10 + 3 * (safe / 10)) % palettes.size]
}

private fun DrawScope.drawBuiltInCover(index: Int) {
    val palette = paletteFor(index)
    drawRect(Brush.verticalGradient(listOf(palette.top, palette.bottom)))
    when (Math.floorMod(index, Covers.COUNT) % 10) {
        0 -> sunAndHills(palette)
        1 -> record(palette)
        2 -> stripes(palette)
        3 -> waves(palette)
        4 -> dots(palette)
        5 -> mountains(palette)
        6 -> equalizer(palette)
        7 -> circles(palette)
        8 -> arches(palette)
        else -> planet(palette)
    }
}

/** A built-in cover as a plain bitmap, for the cover picker on the transfer page. */
fun builtInCoverBitmap(index: Int, pixels: Int): android.graphics.Bitmap {
    val image = ImageBitmap(pixels, pixels)
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image),
        Size(pixels.toFloat(), pixels.toFloat())) { drawBuiltInCover(index) }
    return image.asAndroidBitmap()
}

private fun DrawScope.sunAndHills(p: Palette) {
    val w = size.width; val h = size.height
    drawCircle(p.light, w * 0.17f, Offset(w * 0.66f, h * 0.33f))
    hill(p.shape, 0.62f, 0.09f)
    hill(p.deep, 0.82f, 0.12f)
}

private fun DrawScope.record(p: Palette) {
    val w = size.width; val h = size.height
    val center = Offset(w * 0.50f, h * 0.55f)
    drawCircle(p.deep, w * 0.34f, center)
    for (i in 1..4) drawCircle(p.top.copy(alpha = 0.35f), w * (0.12f + i * 0.04f), center, style = Stroke(w * 0.005f))
    drawCircle(p.light, w * 0.09f, center)
    drawCircle(p.deep, w * 0.025f, center)
    drawLine(p.light, Offset(w * 0.85f, h * 0.22f), Offset(w * 0.71f, h * 0.60f), w * 0.025f)
    drawCircle(p.light, w * 0.035f, Offset(w * 0.71f, h * 0.60f))
}

private fun DrawScope.stripes(p: Palette) {
    val w = size.width; val h = size.height
    rotate(-30f) {
        for (i in -4..8) drawRect(if (i % 2 == 0) p.shape else p.deep.copy(alpha = 0.55f), Offset(w * (i * 0.16f), -h * 0.5f), Size(w * 0.08f, h * 2f))
    }
    drawCircle(p.light, w * 0.12f, Offset(w * 0.72f, h * 0.72f))
}

private fun DrawScope.waves(p: Palette) {
    val w = size.width; val h = size.height
    for (row in 0..6) {
        val y = h * (0.30f + row * 0.09f)
        val path = Path().apply {
            moveTo(0f, y)
            for (x in 0..40) lineTo(w * x / 40f, y + h * 0.035f * sin((x / 40f * 2 * PI + row * 0.7).toFloat()))
        }
        drawPath(path, if (row % 2 == 0) p.light.copy(alpha = 0.8f) else p.deep, style = Stroke(w * 0.018f))
    }
}

private fun DrawScope.dots(p: Palette) {
    val w = size.width; val h = size.height
    for (x in 0..5) for (y in 0..5) {
        val highlighted = x == 3 && y == 2
        drawCircle(if (highlighted) p.light else p.deep.copy(alpha = 0.25f + 0.1f * ((x + y) % 4)),
            w * if (highlighted) 0.06f else 0.035f, Offset(w * (0.14f + x * 0.145f), h * (0.20f + y * 0.135f)))
    }
}

private fun DrawScope.mountains(p: Palette) {
    val w = size.width; val h = size.height
    drawCircle(p.light, w * 0.13f, Offset(w * 0.28f, h * 0.28f))
    for (i in 0..2) {
        val peak = 0.32f + i * 0.31f
        drawPath(Path().apply {
            moveTo((peak - 0.43f) * w, h); lineTo(peak * w, h * (0.40f + i * 0.09f)); lineTo((peak + 0.43f) * w, h); close()
        }, if (i == 1) p.shape else p.deep)
    }
}

private fun DrawScope.equalizer(p: Palette) {
    val w = size.width; val h = size.height
    val heights = listOf(0.30f, 0.52f, 0.40f, 0.66f, 0.48f, 0.58f, 0.34f)
    heights.forEachIndexed { i, bar ->
        val x = w * (0.12f + i * 0.11f)
        drawRect(if (i == 3) p.light else p.deep, Offset(x, h * (0.85f - bar)), Size(w * 0.07f, h * bar))
    }
    drawRect(p.shape, Offset(0f, h * 0.85f), Size(w, h * 0.15f))
}

private fun DrawScope.circles(p: Palette) {
    val w = size.width; val h = size.height
    drawCircle(p.shape.copy(alpha = 0.85f), w * 0.27f, Offset(w * 0.38f, h * 0.45f))
    drawCircle(p.deep.copy(alpha = 0.75f), w * 0.27f, Offset(w * 0.62f, h * 0.58f))
    drawCircle(p.light.copy(alpha = 0.85f), w * 0.10f, Offset(w * 0.50f, h * 0.51f))
}

private fun DrawScope.arches(p: Palette) {
    val w = size.width; val h = size.height
    val colors = listOf(p.deep, p.shape, p.light, p.bottom)
    for (i in 0..3) {
        val radius = w * (0.44f - i * 0.10f)
        drawArc(colors[i], 180f, 180f, true, Offset(w * 0.5f - radius, h * 0.92f - radius), Size(radius * 2, radius * 2))
    }
    drawRect(p.deep, Offset(0f, h * 0.92f), Size(w, h * 0.08f))
}

private fun DrawScope.planet(p: Palette) {
    val w = size.width; val h = size.height
    listOf(0.15f to 0.22f, 0.37f to 0.12f, 0.84f to 0.16f, 0.20f to 0.70f, 0.88f to 0.78f, 0.62f to 0.88f, 0.10f to 0.45f).forEachIndexed { i, (x, y) ->
        drawCircle(p.light.copy(alpha = 0.8f), w * if (i % 2 == 0) 0.009f else 0.005f, Offset(w * x, h * y))
    }
    val center = Offset(w * 0.52f, h * 0.50f)
    drawCircle(p.shape, w * 0.22f, center)
    drawCircle(p.deep.copy(alpha = 0.45f), w * 0.22f, Offset(center.x + w * 0.06f, center.y + h * 0.05f))
    rotate(-18f, center) {
        drawOval(p.light, Offset(center.x - w * 0.38f, center.y - h * 0.07f), Size(w * 0.76f, h * 0.14f), style = Stroke(w * 0.014f))
    }
}

private fun DrawScope.hill(color: Color, top: Float, amplitude: Float) {
    val w = size.width
    val h = size.height
    drawPath(Path().apply {
        moveTo(0f, top * h)
        cubicTo(w * 0.25f, (top - amplitude) * h, w * 0.65f, (top + amplitude) * h, w, top * h)
        lineTo(w, h); lineTo(0f, h); close()
    }, color)
}
