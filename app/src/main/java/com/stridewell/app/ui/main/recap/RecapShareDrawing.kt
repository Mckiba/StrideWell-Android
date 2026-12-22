package com.stridewell.app.ui.main.recap

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.stridewell.app.ui.theme.SofiaSansFamily
import com.stridewell.app.util.UnitSystem

// The 4:5 share image. Laid out at 360 x 450 dp and drawn at 3x, whatever the phone's density,
// font size or theme.

private val CARD_WIDTH = 360.dp
private val CARD_HEIGHT = 450.dp
private const val IMAGE_DENSITY = 3f

private val Accent = Color(0xFF289FFF)
private val DarkBackground = Color(0xFF0E1013)
private val BlueInk = Color(0xFF04121F)
private const val SECONDARY_ALPHA = 0.72f
private const val TAPER_ALPHA = 0.45f

/** The 1080 x 1350 image. */
internal fun renderShareCard(context: Context, content: ShareCardContent): Bitmap {
    val density = Density(IMAGE_DENSITY, fontScale = 1f)
    val size = with(density) { Size(CARD_WIDTH.toPx(), CARD_HEIGHT.toPx()) }
    val image = ImageBitmap(size.width.toInt(), size.height.toInt())
    val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(image), size) { drawShareCard(content, measurer) }
    return image.asAndroidBitmap()
}

internal fun DrawScope.drawShareCard(content: ShareCardContent, measurer: TextMeasurer) {
    val isRace = content.style == ShareCardContent.Style.Race
    val ink = if (isRace) Color.White else BlueInk
    val secondaryInk = ink.copy(alpha = SECONDARY_ALPHA)
    drawRect(if (isRace) DarkBackground else Accent)

    val padding = 28.dp.toPx()
    val left = padding
    val right = size.width - padding
    val width = (right - left).toInt()

    fun measure(text: String, weight: FontWeight, fontSize: TextUnit, maxLines: Int = 1, letterSpacing: TextUnit = TextUnit.Unspecified) =
        measurer.measure(
            text = text,
            style = TextStyle(
                fontFamily = SofiaSansFamily,
                fontWeight = weight,
                fontSize = fontSize,
                lineHeight = 1.2.em,
                letterSpacing = letterSpacing
            ),
            overflow = TextOverflow.Ellipsis,
            maxLines = maxLines,
            constraints = Constraints(maxWidth = width)
        )

    // Top row
    val wordmark = measure("StrideWell", FontWeight.Bold, 17.sp)
    val status = measure(content.status, FontWeight.Normal, 14.sp)
    val topRowHeight = maxOf(wordmark.size.height, status.size.height)
    drawText(wordmark, ink, Offset(left, padding + (topRowHeight - wordmark.size.height) / 2f))
    drawText(status, secondaryInk, Offset(right - status.size.width, padding + (topRowHeight - status.size.height) / 2f))

    // From the bottom up: stats, weekly bars, date and name
    var bottom = size.height - padding
    bottom -= drawStats(content.stats, left, right, bottom, ink, secondaryInk) { text, weight, fontSize ->
        measure(text, weight, fontSize)
    }
    if (content.bars.isNotEmpty()) {
        bottom -= 14.dp.toPx()
        drawBars(content.bars, left, right, bottom, isRace)
        bottom -= 84.dp.toPx()
    }
    bottom -= 18.dp.toPx()
    content.date?.let {
        val date = measure(it, FontWeight.Normal, 15.sp)
        bottom -= date.size.height
        drawText(date, secondaryInk, Offset(left, bottom))
        bottom -= 3.dp.toPx()
    }
    val name = measure(content.name, FontWeight.SemiBold, 20.sp, maxLines = 2)
    bottom -= name.size.height
    drawText(name, ink, Offset(left, bottom))

    // The headline, centred in what is left
    val hero = fittingHero(content.hero, width) { fontSize ->
        measurer.measure(
            text = content.hero,
            style = TextStyle(
                fontFamily = SofiaSansFamily,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize,
                letterSpacing = (-0.02).em
            ),
            softWrap = false,
            maxLines = 1
        )
    }
    val subline = content.subline?.let { measure(it, FontWeight.SemiBold, 17.sp) }
    val gap = if (subline != null) 8.dp.toPx() else 0f
    // A single line always measures at the font's full height, too tall at this size.
    val heroHeight = hero.layoutInput.style.fontSize.toPx() * HERO_LINE_HEIGHT
    val blockHeight = heroHeight + gap + (subline?.size?.height ?: 0)
    val top = padding + topRowHeight
    var y = top + (bottom - top - blockHeight) / 2f
    // Large digits carry side bearing; this lines their edge up with the text below.
    drawText(hero, ink, Offset(left - 3.dp.toPx(), y - (hero.size.height - heroHeight) / 2f))
    y += heroHeight + gap
    subline?.let { drawText(it, ink, Offset(left, y)) }
}

/** The headline at 84 sp, or smaller when it would not fit on one line. */
private fun fittingHero(text: String, maxWidth: Int, measure: (TextUnit) -> TextLayoutResult): TextLayoutResult {
    val full = measure(HERO_SIZE.sp)
    if (text.isEmpty() || full.size.width <= maxWidth) return full
    return measure((HERO_SIZE * maxWidth / full.size.width * 0.98f).sp)
}

private const val HERO_SIZE = 84f
private const val HERO_LINE_HEIGHT = 0.95f

/** Values over labels, spread across the card. Returns the height used. */
private fun DrawScope.drawStats(
    stats: List<ShareCardContent.Stat>,
    left: Float,
    right: Float,
    bottom: Float,
    ink: Color,
    secondaryInk: Color,
    measure: (String, FontWeight, TextUnit) -> TextLayoutResult
): Float {
    if (stats.isEmpty()) return 0f
    val blocks = stats.map { measure(it.value, FontWeight.Bold, 20.sp) to measure(it.label, FontWeight.Normal, 14.sp) }
    val widths = blocks.map { (value, label) -> maxOf(value.size.width, label.size.width) }
    val valueHeight = blocks.maxOf { it.first.size.height }
    val labelHeight = blocks.maxOf { it.second.size.height }
    val gap = if (blocks.size > 1) (right - left - widths.sum()) / (blocks.size - 1) else 0f
    var x = left
    blocks.forEachIndexed { index, (value, label) ->
        drawText(value, ink, Offset(x, bottom - labelHeight - valueHeight))
        drawText(label, secondaryInk, Offset(x, bottom - labelHeight))
        x += widths[index] + gap
    }
    return (valueHeight + labelHeight).toFloat()
}

private fun DrawScope.drawBars(bars: List<ShareCardContent.Bar>, left: Float, right: Float, bottom: Float, isRace: Boolean) {
    val height = 84.dp.toPx()
    // Long plans get narrower gaps, so the bars stay visible.
    val gap = minOf(6.dp.toPx(), (right - left) / (bars.size * 3f))
    val barWidth = (right - left - gap * (bars.size - 1)) / bars.size
    val radius = CornerRadius(minOf(3.dp.toPx(), barWidth / 2f))
    val base = if (isRace) Accent else BlueInk
    bars.forEachIndexed { index, bar ->
        val x = left + index * (barWidth + gap)
        val barHeight = maxOf(height * bar.fraction, 2.dp.toPx())
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(x, bottom - barHeight, x + barWidth, bottom),
                    topLeft = radius,
                    topRight = radius
                )
            )
        }
        drawPath(
            path,
            color = when (bar.kind) {
                ShareCardContent.BarKind.Week -> base
                ShareCardContent.BarKind.Taper -> base.copy(alpha = TAPER_ALPHA)
                ShareCardContent.BarKind.RaceWeek -> Color.White
            }
        )
    }
}

// MARK: - Previews

@Composable
private fun ShareCardPreviewFrame(content: ShareCardContent?) {
    if (content == null) return
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
        val measurer = rememberTextMeasurer()
        Canvas(modifier = Modifier.size(CARD_WIDTH, CARD_HEIGHT)) { drawShareCard(content, measurer) }
    }
}

@Preview(name = "Share, race, goal met")
@Composable
private fun ShareCardRacePreview() =
    ShareCardPreviewFrame(shareCardContent(RecapPreviewData.ready, UnitSystem.IMPERIAL))

@Preview(name = "Share, race, goal missed, metric")
@Composable
private fun ShareCardMissedPreview() {
    val ready = RecapPreviewData.ready
    val missed = ready.stats?.let { it.copy(goal = it.goal.copy(finish_time_s = 6_250, goal_met = false, margin_s = -250)) }
    ShareCardPreviewFrame(shareCardContent(ready.copy(stats = missed), UnitSystem.METRIC))
}

@Preview(name = "Share, fitness block")
@Composable
private fun ShareCardFitnessPreview() =
    ShareCardPreviewFrame(shareCardContent(RecapPreviewData.nonRace, UnitSystem.IMPERIAL))

@Preview(name = "Share, race not run")
@Composable
private fun ShareCardPostponedPreview() =
    ShareCardPreviewFrame(shareCardContent(RecapPreviewData.postponed, UnitSystem.METRIC))

@Preview(name = "Share, long name and time")
@Composable
private fun ShareCardLongPreview() {
    val ready = RecapPreviewData.ready
    val long = ready.stats?.let { it.copy(goal = it.goal.copy(finish_time_s = 39_372, goal_met = false)) }
    ShareCardPreviewFrame(
        shareCardContent(
            ready.copy(goal_label = "Mount Rainier to the Pacific Hundred Kilometer Trail Championship Weekend", stats = long),
            UnitSystem.IMPERIAL
        )
    )
}
