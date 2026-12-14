package com.runway.app.ui

import kotlinx.coroutines.delay
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The side margin of every screen. */
val Margin = 20.dp

/** A hairline: the only thing that separates one part of a screen from another. */
@Composable
fun Rule(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

/** A rule between rows, starting where their text starts. */
@Composable
fun InsetDivider(start: Dp = 0.dp) {
    Rule(Modifier.padding(start = start))
}

/** Things that belong together sit on one surface. */
@Composable
fun Modifier.group(color: Color = MaterialTheme.colorScheme.surfaceContainerLow): Modifier {
    val shape = MaterialTheme.shapes.extraLarge
    return clip(shape).background(color).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
}

/** An icon on a small tile of its own colour, so rows can be told apart at a glance. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(
        Modifier.size(36.dp).clip(MaterialTheme.shapes.medium).background(tint.copy(alpha = if (pocket.dark) 0.18f else 0.11f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(20.dp), tint = tint) }
}

/**
 * The one number a screen is about, on a solid block so it is read first.
 * Everything inside picks up colours that suit the block.
 */
@Composable
fun Headline(modifier: Modifier = Modifier, warning: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val fill = when {
        warning -> if (pocket.dark) Color(0xFF55221B) else Color(0xFF8F3326)
        else -> if (pocket.dark) Color(0xFF173B2B) else Color(0xFF17573B)
    }
    val soft = Color.White.copy(alpha = 0.76f)
    val colors = MaterialTheme.colorScheme.copy(
        primary = Color(0xFFC4EBD2),
        onSurface = Color.White,
        onSurfaceVariant = soft,
        surfaceVariant = Color.White.copy(alpha = 0.2f),
        outlineVariant = Color.White.copy(alpha = 0.18f),
    )
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).background(fill).padding(20.dp), content = content)
        }
    }
}

/** What the number below is. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A short fact under a headline. */
@Composable
fun Fact(text: String, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = ink)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = ink)
    }
}

/** A thin square-ended progress line that fills smoothly. */
@Composable
fun Bar(
    value: Long,
    total: Long,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    height: Dp = 3.dp,
) {
    val fraction = if (total > 0) (value.toFloat() / total).coerceIn(0f, 1f) else 0f
    val shown by animateFloatAsState(fraction, tween(500), label = "bar")
    Box(modifier.fillMaxWidth().height(height).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (shown > 0f) Box(Modifier.fillMaxWidth(shown).height(height).background(color))
    }
}

@Composable
fun ToolButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(onClick, modifier.size(44.dp)) { Icon(icon, label, Modifier.size(22.dp)) }
}

/** The top of a tab: a title, one line under it and its buttons. */
@Composable
fun TabHeader(title: String, subtitle: String, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineLarge)
            Muted(subtitle)
        }
        actions()
    }
}

/** A titled group: the heading sits on the page, its rows on one surface. */
@Composable
fun Section(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            if (action != null) Text(
                action,
                Modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onAction).padding(vertical = 8.dp, horizontal = 4.dp),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Column(Modifier.fillMaxWidth().group().padding(horizontal = 14.dp, vertical = 6.dp), content = content)
    }
}

/** A shortcut: an icon over its name, with no box around it. */
@Composable
fun ActionTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun Modifier.choice(selected: Boolean): Modifier {
    val shape = MaterialTheme.shapes.medium
    return clip(shape)
        .background(if (selected) pocket.selected else MaterialTheme.colorScheme.surfaceContainerLow)
        .border(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
}

/** One of a grid of choices. */
@Composable
fun ChoiceTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val ink = tint
    Column(
        modifier.choice(selected)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .height(64.dp).padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = ink)
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Equal choices side by side. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val on = option == selected
            Box(
                Modifier.weight(1f).choice(on)
                    .selectable(on, role = Role.RadioButton) { onSelect(option) }
                    .height(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

data class NavItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** The tab bar: flat, with the current tab picked out by colour. */
@Composable
fun TabBar(
    items: List<NavItem>,
    selected: Int,
    center: NavItem? = null,
    onCenter: () -> Unit = {},
    onSelect: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Rule()
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(60.dp)) {
            items.forEachIndexed { index, item ->
                if (center != null && index == items.size / 2) CenterAction(center, Modifier.weight(1f), onCenter)
                val on = index == selected
                val ink = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.weight(1f).height(60.dp).selectable(on, role = Role.Tab) { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                ) {
                    val pop = remember { Animatable(1f) }
                    LaunchedEffect(on) {
                        if (on) {
                            pop.snapTo(0.7f)
                            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 500f))
                        }
                    }
                    Box(
                        Modifier.clip(CircleShape).background(if (on) pocket.selected else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 3.dp),
                    ) {
                        Icon(
                            if (on) item.selectedIcon else item.icon, null,
                            Modifier.size(22.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }, tint = ink,
                        )
                    }
                    Text(item.label, style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1)
                }
            }
        }
    }
}

/** The raised button in the middle of the tab bar, for the one thing worth reaching from anywhere. */
@Composable
private fun CenterAction(item: NavItem, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(modifier.height(60.dp), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier.offset(y = (-20).dp)
                .size(58.dp)
                .shadow(6.dp, shape)
                .clip(shape)
                .background(pocket.brand)
                .border(3.dp, MaterialTheme.colorScheme.surfaceContainerLow, shape)
                .clickable(onClickLabel = item.label, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { ScanGlyph(pocket.onBrand, Modifier.size(30.dp)) }
        Text(
            item.label,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** Four viewfinder corners, a small code inside, and a line that passes over it now and then. */
@Composable
private fun ScanGlyph(color: Color, modifier: Modifier) {
    val pass = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3500)
            pass.snapTo(0f)
            pass.animateTo(1f, tween(900))
            pass.snapTo(0f)
        }
    }
    Canvas(modifier) {
        val w = size.width
        val line = 2.4.dp.toPx()
        val arm = w * 0.28f
        listOf(0f to 0f, w to 0f, 0f to w, w to w).forEach { (x, y) ->
            val dx = if (x == 0f) arm else -arm
            val dy = if (y == 0f) arm else -arm
            drawLine(color, Offset(x, y), Offset(x + dx, y), line, StrokeCap.Round)
            drawLine(color, Offset(x, y), Offset(x, y + dy), line, StrokeCap.Round)
        }
        val dot = w * 0.16f
        listOf(0.3f to 0.3f, 0.54f to 0.3f, 0.3f to 0.54f, 0.56f to 0.56f).forEach { (x, y) ->
            drawRect(color, Offset(w * x, w * y), Size(dot, dot))
        }
        val at = pass.value
        if (at > 0f) drawLine(color, Offset(w * 0.08f, w * at), Offset(w * 0.92f, w * at), line, StrokeCap.Round)
    }
}

/** A person's initial. */
@Composable
fun Avatar(name: String) {
    Box(
        Modifier.size(36.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleSmall) }
}
