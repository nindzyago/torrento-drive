package io.github.nindzyago.torrentodrive.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import androidx.tv.material3.Typography

/** Palette: dark graphite, a single "nitro" accent, green/yellow only for torrent health. */
internal object Palette {
    val Bg = Color(0xFF0B0C10)
    val Surface = Color(0xE6181A20)
    val SurfaceHi = Color(0xFF20232C)
    val Line = Color(0x56FFFFFF) // 34 % white: 3.02:1 against Bg for resting borders (design review R16)
    val Glass = Color(0x12FFFFFF)
    val Text = Color(0xFFF2F3F5)
    val Muted = Color(0xFFA3A8B2)
    val Accent = Color(0xFFFF6A3D)
    /** Text and icons on [Accent], that is on whatever has the focus. */
    val OnAccent = Text
    val AccentSoft = Color(0xFFFF8A66)
    val AccentDim = Color(0x66FF6A3D)
    val Good = Color(0xFF3DDC97)
    val Warn = Color(0xFFFFB547)
}

/** Type scale (design review R14): six sizes, nothing below 14sp on a 10-foot screen. */
internal object Type {
    val Caption = 14.sp
    val Body = 17.sp
    val Title = 20.sp
    val Headline = 26.sp
    val Display = 34.sp
    val Hero = 42.sp
    val CaptionLine = 20.sp
}

/** The app's typefaces: [Body] for everything, [Heading] for the titles drawn by [Heading]. */
internal object Fonts {
    val Body: FontFamily = FontFamily.Default
    val Heading: FontFamily = FontFamily.Default
    val HeadingWeight = FontWeight.Bold
    val HeadingSpacing = (-0.01).em
    /** Evens out typefaces that look larger or smaller than others at the same size. */
    const val HeadingScale = 1f
}

/** Every [Text] without a style of its own takes `bodyLarge`. */
internal val AppTypography = Typography().let { it.copy(bodyLarge = it.bodyLarge.copy(fontFamily = Fonts.Body)) }

/** A title, from [Type.Title] up; its lines are as far apart as its size asks for. */
@Composable
internal fun Heading(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Palette.Text, maxLines: Int = 1) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontFamily = Fonts.Heading,
        fontWeight = Fonts.HeadingWeight,
        fontSize = size * Fonts.HeadingScale,
        letterSpacing = Fonts.HeadingSpacing,
        lineHeight = 1.2.em,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Corner radii (design review R15): small, medium, large; pills use RoundedCornerShape(50). */
internal object Radius {
    val S = RoundedCornerShape(8.dp)
    val M = RoundedCornerShape(12.dp)
    val L = RoundedCornerShape(16.dp)
}

/** Space between buttons in a row: room for the focused button's scale-up and its rounded ends. */
internal val ButtonGap = 12.dp

/** How much a focused button grows; the TV default (1.1) sticks out of rows and gets its rounded ends cut off. */
private const val ButtonFocusScale = 1.05f

/** Left and right inset of the screens' content from the screen edge (rows that scroll sideways bleed past it on the right). */
internal val ScreenGutter = 44.dp

/** Top and bottom inset of the screens' content. */
internal val ScreenInset = 28.dp

internal val Accent = Palette.Accent
internal val Muted = Palette.Muted

private val CardShape = Radius.M

/** Remote-friendly card: when focused, slightly lighter, with an accent border and a slight scale-up. */
@Composable
internal fun TvCard(onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = CardDefaults.shape(CardShape),
        colors = CardDefaults.colors(containerColor = Palette.Surface, focusedContainerColor = Palette.SurfaceHi),
        border = CardDefaults.border(
            border = Border(BorderStroke(0.dp, Color.Transparent), shape = CardShape),
            focusedBorder = Border(BorderStroke(2.dp, Palette.Accent), shape = CardShape),
        ),
        scale = CardDefaults.scale(focusedScale = 1.02f),
        content = content,
    )
}

/**
 * Button: muted at rest, bright accent when focused; [primary] keeps a dim accent at rest so it still stands out.
 * [sizedFor] lists every text the button can show (Play / Pause): it is as wide as the longest, so it keeps its size.
 */
@Composable
internal fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    selected: Boolean = false,
    large: Boolean = false,
    icon: Icon? = null,
    sizedFor: List<String> = emptyList(),
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        onLongClick = onLongClick,
        enabled = enabled,
        modifier = if (enabled) modifier else modifier.alpha(0.45f),
        contentPadding = if (large) PaddingValues(horizontal = 22.dp, vertical = 12.dp) else PaddingValues(horizontal = 14.dp, vertical = 7.dp),
        colors = ButtonDefaults.colors(
            containerColor = when {
                primary -> Palette.AccentDim
                selected -> Palette.Text
                else -> Palette.Glass
            },
            contentColor = if (selected && !primary) Palette.Bg else Palette.Text,
            focusedContainerColor = Palette.Accent,
            focusedContentColor = Palette.OnAccent,
            disabledContainerColor = if (primary) Palette.AccentDim else Palette.Glass,
            disabledContentColor = Palette.Text,
        ),
        border = ButtonDefaults.border(border = Border(BorderStroke(1.dp, if (primary || selected) Color.Transparent else Palette.Line))),
        scale = ButtonDefaults.scale(focusedScale = ButtonFocusScale),
    ) {
        if (icon != null) {
            TvIcon(icon, LocalContentColor.current, if (large) 17.dp else 14.dp)
            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = if (large) 9.dp else 6.dp))
        }
        val size = if (large) Type.Body else Type.Caption
        val weight = if (large) FontWeight.SemiBold else FontWeight.Medium
        // the other texts take up room invisibly, so the button is as wide as the longest of them
        Box(contentAlignment = Alignment.Center) {
            sizedFor.forEach { Text(it, fontSize = size, fontWeight = weight, maxLines = 1, softWrap = false, modifier = Modifier.alpha(0f)) }
            Text(text, fontSize = size, fontWeight = weight, maxLines = 1, softWrap = false)
        }
    }
}

/** Round button with just an icon, the size of a [TvButton]; [description] is read out by accessibility services. */
@Composable
internal fun TvIconButton(icon: Icon, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier.size(34.dp).semantics { contentDescription = description },
        shape = ButtonDefaults.shape(CircleShape),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.colors(
            containerColor = Palette.Glass,
            contentColor = Palette.Text,
            focusedContainerColor = Palette.Accent,
            focusedContentColor = Palette.OnAccent,
        ),
        border = ButtonDefaults.border(border = Border(BorderStroke(1.dp, Palette.Line), shape = CircleShape)),
        scale = ButtonDefaults.scale(focusedScale = ButtonFocusScale),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { TvIcon(icon, LocalContentColor.current, 18.dp) }
    }
}

/** Small badge: category, quality, tracker. */
@Composable
internal fun Tag(text: String, color: Color = Palette.Muted) {
    Text(
        text,
        fontSize = Type.Caption,
        fontWeight = FontWeight.Medium,
        color = color,
        modifier = Modifier
            .background(color.copy(alpha = 0.15f), Radius.S)
            .padding(horizontal = 8.dp, vertical = 1.dp),
    )
}

/** Torrent "health" color based on the seeder count. */
internal fun seedColor(seeds: Int): Color = when {
    seeds >= 5 -> Palette.Good
    seeds >= 1 -> Palette.Warn
    else -> Palette.Accent
}

@Composable
internal fun SectionTitle(text: String, color: Color = Palette.Text) {
    Text(text, fontSize = Type.Caption, fontWeight = FontWeight.SemiBold, color = color)
}

/**
 * Torrento Drive lockup (ring mark + wordmark), rendered from art/brand/torrento-drive-lockup.svg; [height] is the whole lockup.
 * Shifted left so the letter itself (not its speed trails) lines up with the content below.
 */
@Composable
internal fun Logo(height: androidx.compose.ui.unit.Dp = 36.dp) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(io.github.nindzyago.torrentodrive.R.drawable.logo_lockup),
        contentDescription = androidx.compose.ui.res.stringResource(io.github.nindzyago.torrentodrive.R.string.app_name),
        modifier = Modifier.height(height),
    )
}
