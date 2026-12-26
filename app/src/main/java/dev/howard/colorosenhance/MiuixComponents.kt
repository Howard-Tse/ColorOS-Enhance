package dev.howard.colorosenhance

import android.animation.ValueAnimator
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import com.kyant.backdrop.shadow.InnerShadow
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
internal fun SectionHeading(title: String) {
    Text(title, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 8.dp).semantics { heading() },
        color = SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
}

@Composable
internal fun GlassNavigation(selected: Int, labels: Int, backdrop: Backdrop, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val dark = SettingsColors.surface.luminance() < .5f
    val shape = remember { RoundedCornerShape(percent = 50) }
    val accent = SettingsColors.primary
    val foregroundColor = SettingsColors.onSurface
    val surfaceTint = SettingsColors.surfaceContainer.copy(alpha = .40f)
    val accentTabs = rememberLayerBackdrop()
    val lensBackdrop = rememberCombinedBackdrop(backdrop, accentTabs)
    val interactions = remember { List(rootTabs.size) { MutableInteractionSource() } }
    val pressedTab = interactions.map { it.collectIsPressedAsState().value }.indexOfFirst { it }
        .takeIf { it >= 0 }?.toFloat()
    var dragging by remember { mutableStateOf<Float?>(null) }
    var touching by remember { mutableStateOf(false) }
    var touchPreview by remember { mutableStateOf<Float?>(null) }
    var contact by remember { mutableStateOf(Offset.Unspecified) }
    var pressSerial by remember { mutableIntStateOf(0) }
    var completedPress by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    var dragDistance by remember { mutableFloatStateOf(0f) }
    val currentSelection by rememberUpdatedState(selected)
    val selectTab by rememberUpdatedState(onSelect)
    val held = touching || dragging != null || pressedTab != null
    val target = dragging ?: touchPreview ?: pressedTab ?: selected.toFloat()
    val position = animateFloatAsState(target, spring(1f, 1000f, .001f), label = "glassSelection")
    val pressure = animateFloatAsState(if (expanded) 1f else 0f, spring(1f, 1000f), label = "glassPressure")
    val lensScale = if (expanded) 84f / 56f else 1f
    val lensScaleX = animateFloatAsState(lensScale, spring(.6f, 250f), label = "glassWidth")
    val lensScaleY = animateFloatAsState(lensScale, spring(.7f, 250f), label = "glassHeight")
    LaunchedEffect(held, pressSerial) {
        if (held) expanded = true
        else if (expanded || pressSerial != completedPress) {
            completedPress = pressSerial
            if (ValueAnimator.areAnimatorsEnabled()) {
                expanded = true
                withFrameNanos { }
                // Brief taps still lift the lens. On a drag, let it reach the selected tab before settling.
                if (lensScaleX.value < 1.18f) delay(64)
                snapshotFlow { abs(position.value - currentSelection) }.first { it < .06f }
            }
            expanded = false
        }
    }

    BoxWithConstraints(modifier.widthIn(max = 420.dp).fillMaxWidth().height(64.dp)) {
        val tabWidth = (maxWidth - 8.dp).coerceAtLeast(0.dp) / rootTabs.size
        val density = LocalDensity.current
        val tabWidthPx = with(density) { tabWidth.toPx().coerceAtLeast(1f) }
        val widthPx = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
        val insetPx = with(density) { 4.dp.toPx() }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val dragFraction = (dragDistance / widthPx).coerceIn(-1f, 1f)
        val panelOffset = animateFloatAsState(insetPx * dragFraction.sign * EaseOut.transform(abs(dragFraction)),
            spring(1f, if (dragging != null) 1000f else 300f), label = "glassPanelOffset")
        val shiftPanel = Modifier.absoluteOffset { IntOffset(panelOffset.value.roundToInt(), 0) }
        val surface = Modifier.drawBackdrop(
            backdrop = backdrop, shape = { shape },
            effects = {
                padding = maxOf(padding, 40.dp.toPx())
                vibrancy()
                blur(4.dp.toPx())
                lens(24.dp.toPx(), 24.dp.toPx())
            },
            highlight = { Highlight(width = 1.dp, blurRadius = 2.dp, alpha = .75f,
                style = HighlightStyle.Default(color = Color.White.copy(alpha = .78f), angle = 35f)) },
            shadow = { Shadow(radius = 10.dp, color = Color.Black.copy(alpha = if (dark) .20f else .10f)) },
            layerBlock = {
                val scale = 1f + 16.dp.toPx() / size.width.coerceAtLeast(1f) * pressure.value.coerceIn(0f, 1f)
                scaleX = scale
                scaleY = scale
            },
            onDrawSurface = {
                drawRect(surfaceTint)
                val p = pressure.value.coerceIn(0f, 1f)
                if (p > 0f && contact.isSpecified) {
                    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = .07f * p), Color.Transparent),
                        center = contact - Offset(panelOffset.value, 0f), radius = size.height * 1.4f))
                }
            }
        )
        // Each rendered layer moves together while the gesture coordinates stay in the original bar.
        Box(Modifier.matchParentSize().then(shiftPanel).then(surface))
        val contactGesture = Modifier.pointerInput(tabWidthPx, rtl) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touching = true; contact = down.position; pressSerial++
                val physical = ((down.position.x - insetPx) / tabWidthPx).toInt().coerceIn(0, rootTabs.lastIndex)
                touchPreview = (if (rtl) rootTabs.lastIndex - physical else physical).toFloat()
                try {
                    do {
                        val point = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        if (point != null) contact = point.position
                    } while (point != null && point.pressed)
                } finally { touching = false; touchPreview = null }
            }
        }
        val dragGesture = Modifier.pointerInput(tabWidthPx, rtl) {
            detectHorizontalDragGestures(
                onDragStart = { point ->
                    val physical = ((point.x - insetPx) / tabWidthPx - .5f).coerceIn(0f, rootTabs.lastIndex.toFloat())
                    dragging = if (rtl) rootTabs.lastIndex - physical else physical
                },
                onDragEnd = {
                    val destination = dragging?.roundToInt()
                    dragDistance = 0f
                    dragging = null
                    if (destination != null) selectTab(destination)
                },
                onDragCancel = { dragging = null; dragDistance = 0f },
                onHorizontalDrag = { change, distance ->
                    change.consume()
                    dragDistance += distance
                    dragging = ((dragging ?: currentSelection.toFloat()) + distance / tabWidthPx * if (rtl) -1f else 1f).coerceIn(0f, rootTabs.lastIndex.toFloat())
                }
            )
        }
        val selectedSurface = Modifier.drawBackdrop(
            backdrop = lensBackdrop, shape = { shape },
            effects = {
                val progress = pressure.value.coerceIn(0f, 1f)
                if (progress > .001f) lens(10.dp.toPx() * progress, 14.dp.toPx() * progress,
                    depthEffect = true, chromaticAberration = true)
            },
            highlight = { Highlight(width = 1.dp, blurRadius = 2.dp, alpha = pressure.value.coerceIn(0f, 1f),
                style = HighlightStyle.Default(color = Color.White.copy(alpha = .50f), angle = 45f)) },
            shadow = null,
            innerShadow = {
                val p = pressure.value.coerceIn(0f, 1f)
                InnerShadow(radius = 8.dp * p, color = Color.Black.copy(alpha = .12f), alpha = p)
            },
            layerBlock = {
                val stretch = (.75f * abs(target - position.value)).coerceAtMost(.20f) *
                    pressure.value.coerceIn(0f, 1f)
                scaleX = lensScaleX.value / (1f - stretch)
                scaleY = lensScaleY.value * (1f - stretch / 3f)
            },
            onDrawSurface = {
                val p = pressure.value.coerceIn(0f, 1f)
                val physical = if (rtl) rootTabs.lastIndex - position.value else position.value
                val contactX = if (contact.isSpecified) (contact.x - insetPx - physical * tabWidthPx - panelOffset.value)
                    .coerceIn(size.width * .08f, size.width * .92f) else size.width * .32f
                val contactY = if (contact.isSpecified) (contact.y - insetPx).coerceIn(0f, size.height) else 0f
                drawRect((if (dark) Color.White else Color.Black).copy(alpha = .10f * (1f - p)))
                drawRect(Color.Black.copy(alpha = .03f * p))
                if (p > 0f) drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = .12f * p), Color.Transparent),
                    center = Offset(contactX, contactY), radius = size.width * .75f))
            }
        )
        Box(Modifier.matchParentSize().then(contactGesture).then(dragGesture)) {
            Row(Modifier.fillMaxSize().then(shiftPanel).padding(4.dp).selectableGroup()) {
                rootTabs.forEachIndexed { index, (labelRes, key) ->
                    val label = androidx.compose.ui.res.stringResource(labelRes)
                    val active = selected == index
                    val showLabel = showNavigationLabel(labels, active)
                    Column(Modifier.weight(1f).fillMaxHeight().clip(shape)
                        .then(if (showLabel) Modifier else Modifier.semantics { contentDescription = label })
                        .selectable(active, interactionSource = interactions[index], indication = null, role = Role.Tab,
                            onClick = { pressSerial++; selectTab(index) }),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        GlassTabContent(key, label, showLabel, active, foregroundColor)
                    }
                }
            }
        }
        // Record the colored copy for the lens. Its visible source is the page plus the tabs beneath it.
        Row(Modifier.matchParentSize().clearAndSetSemantics {}.alpha(0f).layerBackdrop(accentTabs).then(shiftPanel)
            .drawBackdrop(backdrop, shape = { shape },
                effects = { vibrancy(); blur(4.dp.toPx()); lens(24.dp.toPx(), 24.dp.toPx()) },
                highlight = null, shadow = null, onDrawSurface = { drawRect(surfaceTint) })
            .padding(4.dp)) {
            rootTabs.forEachIndexed { index, (labelRes, key) ->
                val label = androidx.compose.ui.res.stringResource(labelRes)
                val active = selected == index
                Column(Modifier.weight(1f).fillMaxHeight().graphicsLayer {
                    val scale = 1f + .20f * pressure.value.coerceIn(0f, 1f)
                    scaleX = scale
                    scaleY = scale
                }, horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    GlassTabContent(key, label, showNavigationLabel(labels, active), active, accent)
                }
            }
        }
        Box(Modifier.padding(4.dp).then(shiftPanel).offset {
            val logical = position.value.coerceIn(-.035f, rootTabs.lastIndex + .035f)
            IntOffset((logical * tabWidthPx).roundToInt(), 0)
        }.width(tabWidth).height(56.dp).then(selectedSurface))
    }
}

@Composable
private fun GlassTabContent(key: String, label: String, showLabel: Boolean, active: Boolean, color: Color) {
    Image(SettingsIcons.icon(key), null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(color))
    if (showLabel) {
        Spacer(Modifier.height(1.dp))
        Text(label, color = color, fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
    }
}

internal object SettingsIcons {
    private const val viewport = 24f
    private const val strokeWidth = 1.75f
    private const val backStart = 8f
    private const val overflowCenter = 12f
    private const val overflowRadius = .7f
    val backStartInset = (backStart - strokeWidth / 2) / viewport
    val overflowEndInset = (viewport - overflowCenter - overflowRadius - strokeWidth / 2) / viewport

    private val cache = mutableMapOf<String, ImageVector>()
    fun icon(name: String): ImageVector = cache.getOrPut(name) {
        ImageVector.Builder("enhance_$name", 24.dp, 24.dp, viewport, viewport, autoMirror = name == "back").apply {
            path(fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                when (name) {
                    "status" -> { moveTo(2f, 12f); lineTo(6f, 12f); lineTo(9f, 5f); lineTo(14f, 19f); lineTo(17f, 12f); lineTo(22f, 12f) }
                    "info" -> { ring(12f, 12f, 9f); moveTo(12f, 11f); lineTo(12f, 16f); moveTo(12f, 8f); lineTo(12.02f, 8f) }
                    "drag_handle" -> { moveTo(5f, 9f); lineTo(19f, 9f); moveTo(5f, 15f); lineTo(19f, 15f) }
                    "expand" -> { moveTo(7f, 10f); lineTo(12f, 15f); lineTo(17f, 10f) }
                    "home" -> { moveTo(3f, 10f); lineTo(12f, 3f); lineTo(21f, 10f); moveTo(5f, 9f); lineTo(5f, 21f); lineTo(10f, 21f); lineTo(10f, 14f); lineTo(14f, 14f); lineTo(14f, 21f); lineTo(19f, 21f); lineTo(19f, 9f) }
                    "cloud" -> { moveTo(7f, 6f); lineTo(17f, 6f); curveTo(24f, 6f, 24f, 18f, 17f, 18f); lineTo(7f, 18f); curveTo(0f, 18f, 0f, 6f, 7f, 6f); moveTo(14f, 10f); lineTo(14f, 14f); moveTo(17f, 9f); lineTo(17f, 15f); moveTo(7f, 11f); lineTo(8f, 11f) }
                    "battery" -> { moveTo(4f, 7f); lineTo(18f, 7f); lineTo(18f, 17f); lineTo(4f, 17f); close(); moveTo(21f, 10f); lineTo(21f, 14f); moveTo(8f, 10f); lineTo(8f, 14f); moveTo(12f, 10f); lineTo(12f, 14f) }
                    "icons" -> { moveTo(4f, 19f); lineTo(4f, 13f); moveTo(9f, 19f); lineTo(9f, 9f); moveTo(14f, 19f); lineTo(14f, 5f); moveTo(20f, 19f); lineTo(20f, rootTabs.lastIndex.toFloat()) }
                    "aod" -> { ring(12f, 12f, 9f); moveTo(12f, 6f); lineTo(12f, 12f); lineTo(16f, 14f) }
                    "sim" -> { moveTo(8f, 3f); lineTo(19f, 3f); lineTo(19f, 21f); lineTo(5f, 21f); lineTo(5f, 6f); close(); moveTo(9f, 10f); lineTo(15f, 10f); lineTo(15f, 17f); lineTo(9f, 17f); close(); moveTo(12f, 10f); lineTo(12f, 17f) }
                    "installer" -> { moveTo(12f, 3f); lineTo(12f, 14f); moveTo(8f, 10f); lineTo(12f, 14f); lineTo(16f, 10f); moveTo(4f, 15f); lineTo(4f, 21f); lineTo(20f, 21f); lineTo(20f, 15f) }
                    "back" -> { moveTo(viewport - backStart, 4f); lineTo(backStart, 12f); lineTo(viewport - backStart, 20f) }
                    "overflow" -> {
                        ring(overflowCenter, 5f, overflowRadius)
                        ring(overflowCenter, 12f, overflowRadius)
                        ring(overflowCenter, 19f, overflowRadius)
                    }
                    "close" -> { moveTo(6f, 6f); lineTo(18f, 18f); moveTo(18f, 6f); lineTo(6f, 18f) }
                    "search" -> { ring(10f, 10f, 5.7f); moveTo(14.5f, 14.5f); lineTo(20f, 20f) }
                    "version" -> { moveTo(4f, 14f); lineTo(4f, 20f); lineTo(20f, 20f); lineTo(20f, 14f); moveTo(12f, 16f); lineTo(12f, 4f); moveTo(7f, 9f); lineTo(12f, 4f); lineTo(17f, 9f) }
                    "manage" -> { ring(12f, 12f, 3f); ring(12f, 12f, 8f); moveTo(12f, 1f); lineTo(12f, 4f); moveTo(12f, 20f); lineTo(12f, 23f); moveTo(1f, 12f); lineTo(4f, 12f); moveTo(20f, 12f); lineTo(23f, 12f) }
                    else -> { moveTo(3f, 3f); lineTo(9f, 3f); lineTo(9f, 9f); lineTo(3f, 9f); close(); moveTo(15f, 3f); lineTo(21f, 3f); lineTo(21f, 9f); lineTo(15f, 9f); close(); moveTo(3f, 15f); lineTo(9f, 15f); lineTo(9f, 21f); lineTo(3f, 21f); close(); moveTo(15f, 15f); lineTo(21f, 15f); lineTo(21f, 21f); lineTo(15f, 21f); close() }
                }
            }
        }.build()
    }
    private fun PathBuilder.ring(x: Float, y: Float, r: Float) {
        val k = r * .5523f
        moveTo(x + r, y); curveTo(x + r, y + k, x + k, y + r, x, y + r)
        curveTo(x - k, y + r, x - r, y + k, x - r, y)
        curveTo(x - r, y - k, x - k, y - r, x, y - r)
        curveTo(x + k, y - r, x + r, y - k, x + r, y); close()
    }
}
