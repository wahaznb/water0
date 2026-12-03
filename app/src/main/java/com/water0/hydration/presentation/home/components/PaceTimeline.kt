package com.water0.hydration.presentation.home.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.water0.hydration.data.local.entity.HydrationEntry
import com.water0.hydration.domain.engine.RecommendationEngine
import com.water0.hydration.ui.theme.Radii
import com.water0.hydration.ui.theme.Spacing
import com.water0.hydration.ui.theme.glassCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlin.math.roundToInt

/** Days the axis holds: today and the two before it. */
private const val TIMELINE_DAYS = 3

/** One day per screen: swipe right to walk back through the rest. */
private const val VIEW_DAYS = 1

/** Sample points drawn per day for the actual line. */
private const val DAY_SAMPLES = 48

/** Headroom above the goal so the target dashed line is never clipped. */
private const val SCALE_HEADROOM = 1.06f

/** Canvas height, clock band included. */
private val GRAPH_HEIGHT = 120.dp

/** Bottom strip that carries the hour ticks, out of the plot area. */
private val AXIS_BAND = 14.dp

@Composable
fun PaceTimelineCard(
    recentEntries: List<HydrationEntry>,
    dayStartMs: Long,
    goalMl: Int,
    wakeHour: Int,
    sleepHour: Int,
    plan: List<RecommendationEngine.Companion.SipSlot> = emptyList(),
    modifier: Modifier = Modifier
) {
    val onVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    val surfaceSolid = MaterialTheme.colorScheme.surface
    val purple = Color(0xFF7C4DFF)
    val trackColor = Color(0xFF9D4EDD)
    val refLine = onVariant.copy(alpha = 0.65f)
    val span = RecommendationEngine.windowSpanHours(wakeHour, sleepHour).toFloat()

    val nowMs by produceState(System.currentTimeMillis(), dayStartMs) {
        while (true) {
            value = System.currentTimeMillis()
            delay(30_000)
        }
    }
    val chartStartMs = remember(nowMs, wakeHour, sleepHour) {
        RecommendationEngine.dayStartMillis(wakeHour, sleepHour, nowMs)
    }
    val nowElapsed = ((nowMs - chartStartMs) / 3_600_000f)
        .coerceIn(0f, DAY_HOURS)

    val days = remember(chartStartMs) { wakeDays(chartStartMs, TIMELINE_DAYS) }
    val dayDrinks = remember(days, recentEntries) {
        days.map { day ->
            entriesIn(day, recentEntries)
                .sortedBy { it.timestamp }
                .map { e ->
                    val elapsed = ((e.timestamp - day.startMs) / 3_600_000f)
                        .coerceIn(0f, DAY_HOURS)
                    elapsed to e.effectiveHydrationMl
                }
        }
    }
    val dayTotals = remember(dayDrinks) { dayDrinks.map { drinks -> drinks.sumOf { it.second } } }
    val maxMl = maxOf(goalMl, dayTotals.maxOrNull() ?: 0, 1) * SCALE_HEADROOM
    val dayLabels = remember(days) {
        val fmt = java.text.SimpleDateFormat("EEE d", java.util.Locale.getDefault())
        days.map { if (it.isToday) "Today" else fmt.format(java.util.Date(it.startMs)) }
    }

    val todayIndex = days.lastIndex
    val todayDrinks = dayDrinks[todayIndex]

    // Track record: the mean shape of logged days before today.
    val pastDays = remember(dayDrinks) { dayDrinks.dropLast(1) }
    val trackByHour = remember(pastDays, span) {
        trackAverageByHour(pastDays, span, samples = DAY_SAMPLES + 1)
    }
    val hasTrack = remember(pastDays) { pastDays.any { it.isNotEmpty() } }

    // Forward pace: plan when the recent window is empty, the observed
    // rate once it is full. The corridor is drawn in absorbed ml because
    // it grows out of the absorbed line; the readout states the consumed
    // delta, which is the number a drinker can act on.
    val paceRate = remember(plan, todayDrinks, nowElapsed, wakeHour, span) {
        blendPaceMlPerHour(plan, todayDrinks, nowElapsed, wakeHour, span)
    }
    val nextHourAt = (nowElapsed + 1f).coerceAtMost(span)
    val activeDrinks = remember(todayDrinks, nowElapsed) {
        todayDrinks.takeWhile { it.first <= nowElapsed }
    }
    val forecast = remember(paceRate, activeDrinks, nowElapsed, nextHourAt, goalMl) {
        futureDrinks(
            drinks = activeDrinks,
            rateMlPerHour = paceRate,
            nowHour = nowElapsed,
            toHour = nextHourAt,
            capMl = goalMl.toFloat()
        )
    }
    val nextHourMl = forecast.sumOf { it.second }

    val density = LocalDensity.current
    val d = density.density
    val labelSize = with(density) { 10.sp.toPx() }
    val tickPaint = remember(labelSize, onVariant) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = labelSize
            color = onVariant.toArgb()
        }
    }
    val tagPaint = remember(labelSize, surfaceSolid, d) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.RIGHT
            textSize = labelSize
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setShadowLayer(2f * d, 0f, 0f, surfaceSolid.toArgb())
        }
    }
    val dashGoal = remember(d) { PathEffect.dashPathEffect(floatArrayOf(6f * d, 6f * d)) }
    val dashGuide = remember(d) { PathEffect.dashPathEffect(floatArrayOf(4f * d, 6f * d)) }
    val dashSeam = remember(d) { PathEffect.dashPathEffect(floatArrayOf(3f * d, 8f * d)) }

    val scroll = rememberScrollState()
    var zoom by remember { mutableStateOf(PaceZoom.DAY) }

    PacePlate(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.45f), RoundedCornerShape(Radii.md))
                .background(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0f)),
                        center = Offset.Zero, radius = 700f
                    ),
                    RoundedCornerShape(Radii.md)
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Pace",
                    style = MaterialTheme.typography.titleMedium,
                    color = onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    PaceZoom.values().forEach { level ->
                        ZoomChip(
                            label = level.label(),
                            active = level == zoom,
                            primary = primary,
                            onVariant = onVariant,
                            onClick = { zoom = level }
                        )
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val dayW = (maxWidth - Spacing.sm * 2).coerceAtLeast(1.dp) / VIEW_DAYS
                val contentW = dayW * TIMELINE_DAYS
                // Page width in px comes from the scroll range, not from a
                // Dp conversion: maxValue is exactly (days - visible) pages,
                // so this can never drift from the real layout.
                val pagePx = if (scroll.maxValue == Int.MAX_VALUE || TIMELINE_DAYS <= VIEW_DAYS) {
                    0f
                } else {
                    scroll.maxValue.toFloat() / (TIMELINE_DAYS - VIEW_DAYS)
                }

                // The readout follows the day at the right edge, so a
                // scrolled-back graph never claims to describe today.
                val visibleDay by remember(scroll, pagePx, days) {
                    derivedStateOf {
                        val first = if (pagePx > 0f) {
                            (scroll.value / pagePx).roundToInt()
                        } else {
                            days.lastIndex
                        }
                        (first.coerceIn(0, days.lastIndex) + VIEW_DAYS - 1)
                            .coerceAtMost(days.lastIndex)
                    }
                }

                // Zoom belongs to the day you are looking at, not to the
                // swipe: changing day restores the full-day window, and
                // only when the page settles, never mid-drag.
                LaunchedEffect(scroll) {
                    var lastDay = days.lastIndex
                    var openedOnToday = false
                    snapshotFlow { scroll.maxValue to scroll.isScrollInProgress }
                        .filter { (max, moving) -> max in 1 until Int.MAX_VALUE && !moving }
                        .collect { (max, _) ->
                            if (!openedOnToday) {
                                scroll.scrollTo(max)
                                openedOnToday = true
                            } else {
                                val page = max.toFloat() / (TIMELINE_DAYS - VIEW_DAYS)
                                val target = snapToDayOffset(
                                    scroll.value.toFloat(), page, max.toFloat()
                                ).roundToInt()
                                if (target != scroll.value) {
                                    // A new touch can interrupt this animation; keep observing.
                                    supervisorScope {
                                        launch { scroll.animateScrollTo(target) }.join()
                                    }
                                }
                                if (scroll.value != target || scroll.isScrollInProgress) return@collect
                                val settledDay = ((target / page).roundToInt() + VIEW_DAYS - 1)
                                    .coerceAtMost(days.lastIndex)
                                if (settledDay != lastDay) {
                                    zoom = PaceZoom.DAY
                                    lastDay = settledDay
                                }
                            }
                        }
                }

                val visibleIsToday = days[visibleDay].isToday
                val visibleTotal = if (visibleIsToday) activeDrinks.sumOf { it.second } else dayTotals[visibleDay]
                val readout = if (visibleIsToday) {
                    buildString {
                        append("$visibleTotal / $goalMl effective ml")
                        if (nextHourMl > 0) {
                            val period = if (nextHourAt < nowElapsed + 1f) "by sleep" else "next hour"
                            append(" · up to $nextHourMl ml $period")
                        }
                    }
                } else {
                    "$visibleTotal / $goalMl effective ml"
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .padding(Spacing.sm)
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(modifier = Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                            Column(modifier = Modifier.width(contentW)) {
                                Canvas(
                                    modifier = Modifier.fillMaxWidth().height(GRAPH_HEIGHT).semantics {
                                        contentDescription = "${dayLabels[visibleDay]} pace chart. $readout. " +
                                            "You: estimated absorbed water. Guide: target pace. " +
                                            (if (hasTrack) "Track: average of recent logged days. " else "") +
                                            "The dashed top line is the daily goal. Purple shading marks after bedtime."
                                    }
                                ) {
                                    val w = size.width
                                    val h = size.height
                                    val plotH = h - maxOf(AXIS_BAND.toPx(), labelSize + 6f * d)
                                    val dayWpx = w / TIMELINE_DAYS
                                    val visLeft = scroll.value.toFloat()
                                    val visRight = visLeft + dayWpx

                                    fun yOf(ml: Float) = plotH * (1f - (ml / maxMl).coerceIn(0f, 1f))

                                    val native = drawContext.canvas.nativeCanvas

                                    for (dayIdx in days.indices) {
                                        val day = days[dayIdx]
                                        val off = dayIdx * dayWpx
                                        if (off + dayWpx <= visLeft || off >= visRight) continue
                                        val dayIsToday = day.isToday
                                        val drinks = dayDrinks[dayIdx]
                                        val dayNow = if (dayIsToday) nowElapsed else DAY_HOURS
                                        val focusHour = if (dayIsToday) dayNow else maxOf(span, drinks.lastOrNull()?.first ?: 0f)
                                        val win = zoomWindow(zoom, focusHour, span)
                                        val axis = PaceAxis(win, dayWpx, span)
                                        val seam = axis.seamX ?: 0f.takeIf { win.fromHour >= span }

                                        // Night lane: after sleep the day is
                                        // closed, so those hours compress instead
                                        // of spending a third of the width.
                                        if (seam != null) {
                                            drawRect(
                                                color = purple.copy(alpha = 0.06f),
                                                topLeft = Offset(off + seam, 0f),
                                                size = Size(dayWpx - seam, plotH)
                                            )
                                            drawLine(
                                                color = purple.copy(alpha = 0.35f),
                                                start = Offset(off + seam, 0f),
                                                end = Offset(off + seam, plotH),
                                                strokeWidth = 1f * d,
                                                pathEffect = dashSeam
                                            )
                                        }
                                        if (dayIdx > 0) {
                                            drawLine(
                                                color = onVariant.copy(alpha = 0.12f),
                                                start = Offset(off, 0f),
                                                end = Offset(off, plotH),
                                                strokeWidth = 1f * d
                                            )
                                        }

                                        // Goal runs only on the linear segment.
                                        val goalEnd = off + (seam ?: dayWpx)
                                        val goalStart = off + axis.xOf(win.fromHour)
                                        if (goalEnd > goalStart + 1f) {
                                            drawLine(
                                                color = refLine,
                                                start = Offset(goalStart, yOf(goalMl.toFloat())),
                                                end = Offset(goalEnd, yOf(goalMl.toFloat())),
                                                strokeWidth = 1f * d,
                                                pathEffect = dashGoal
                                            )
                                        }

                                        val startH = win.fromHour.coerceAtLeast(0f)
                                        val endH = minOf(win.toHour, dayNow)
                                        val guideEnd = minOf(endH, span)

                                        if (guideEnd > startH) {
                                            val guidePath = Path()
                                            val guideSteps = 32
                                            for (i in 0..guideSteps) {
                                                val hour = startH + (guideEnd - startH) * i / guideSteps
                                                val x = off + axis.xOf(hour)
                                                val y = yOf(guideMlAt(goalMl, span, hour))
                                                if (i == 0) guidePath.moveTo(x, y) else guidePath.lineTo(x, y)
                                            }
                                            drawPath(
                                                path = guidePath,
                                                color = onVariant.copy(alpha = 0.55f),
                                                style = Stroke(width = 1f * d, pathEffect = dashGuide)
                                            )

                                            // Forecast corridor: the line's own
                                            // tip, projected at the blended pace.
                                            // Lower edge is these drinks left
                                            // alone, upper edge is the pace held.
                                            // It stops at sleep — the night lane
                                            // is a record, not a forecast.
                                            if (dayIsToday && forecast.isNotEmpty()) {
                                                val from = maxOf(win.fromHour, nowElapsed)
                                                val to = minOf(win.toHour, nextHourAt)
                                                if (to > from) {
                                                    val steps = 16
                                                    val upper = Path()
                                                    val band = Path()
                                                    for (i in 0..steps) {
                                                        val hour = from + (to - from) * i / steps
                                                        val x = off + axis.xOf(hour)
                                                        val y = yOf(
                                                            absorbedElapsedMl(activeDrinks, hour) +
                                                                absorbedElapsedMl(forecast, hour)
                                                        )
                                                        if (i == 0) {
                                                            upper.moveTo(x, y)
                                                            band.moveTo(x, y)
                                                        } else {
                                                            upper.lineTo(x, y)
                                                            band.lineTo(x, y)
                                                        }
                                                    }
                                                    for (i in steps downTo 0) {
                                                        val hour = from + (to - from) * i / steps
                                                        band.lineTo(
                                                            off + axis.xOf(hour),
                                                            yOf(absorbedElapsedMl(activeDrinks, hour))
                                                        )
                                                    }
                                                    band.close()
                                                    drawPath(band, primary.copy(alpha = 0.10f))
                                                    drawPath(
                                                        path = upper,
                                                        color = primary.copy(alpha = 0.35f),
                                                        style = Stroke(width = 1f * d, pathEffect = dashGuide)
                                                    )
                                                }
                                            }

                                            if (hasTrack) {
                                                val trackPath = Path()
                                                for (i in 0..DAY_SAMPLES) {
                                                    val hour = startH + (guideEnd - startH) * i / DAY_SAMPLES
                                                    val sample = (hour / span * DAY_SAMPLES)
                                                        .roundToInt()
                                                        .coerceIn(0, DAY_SAMPLES)
                                                    val x = off + axis.xOf(hour)
                                                    val y = yOf(trackByHour[sample])
                                                    if (i == 0) trackPath.moveTo(x, y) else trackPath.lineTo(x, y)
                                                }
                                                drawPath(
                                                    path = trackPath,
                                                    color = trackColor.copy(alpha = 0.8f),
                                                    style = Stroke(width = 1.5f * d)
                                                )
                                            }

                                        }
                                        if (endH > startH) {
                                            val samples = maxOf(
                                                16,
                                                (DAY_SAMPLES * (endH - startH) / DAY_HOURS).toInt()
                                            )
                                            val youPath = Path()
                                            for (i in 0..samples) {
                                                val hour = startH + (endH - startH) * i / samples
                                                val x = off + axis.xOf(hour)
                                                val y = yOf(absorbedElapsedMl(drinks, hour))
                                                if (i == 0) youPath.moveTo(x, y) else youPath.lineTo(x, y)
                                            }
                                            drawPath(
                                                path = youPath,
                                                color = primary.copy(alpha = if (dayIsToday) 0.95f else 0.65f),
                                                style = Stroke(width = 2.5f * d, cap = StrokeCap.Round)
                                            )

                                            // Direct labels at the tip of each
                                            // line, nudged apart so they never
                                            // stack on each other.
                                            val tags = buildList {
                                                add(
                                                    Triple(
                                                        "you",
                                                        yOf(absorbedElapsedMl(drinks, endH)),
                                                        primary
                                                    )
                                                )
                                                if (hasTrack && guideEnd > startH) {
                                                    add(
                                                        Triple(
                                                            "track",
                                                            yOf(
                                                                trackByHour[
                                                                    (guideEnd / span * DAY_SAMPLES)
                                                                        .roundToInt()
                                                                        .coerceIn(0, DAY_SAMPLES)
                                                                ]
                                                            ),
                                                            trackColor
                                                        )
                                                    )
                                                }
                                                if (guideEnd > startH) {
                                                    add(Triple("guide", yOf(guideMlAt(goalMl, span, guideEnd)), onVariant))
                                                }
                                            }.sortedBy { it.second }
                                            val gap = labelSize + 2f * d
                                            var prevY = labelSize - gap
                                            for ((index, tag) in tags.withIndex()) {
                                                val (text, rawY, color) = tag
                                                val bottom = plotH - 2f * d - gap * (tags.lastIndex - index)
                                                val y = minOf(maxOf(rawY, prevY + gap), bottom)
                                                val tip = if (text == "you") endH else guideEnd
                                                val tagX = off + axis.xOf(tip) - 3f * d
                                                val x = maxOf(tagX, off + tagPaint.measureText(text) + 2f * d)
                                                prevY = y
                                                tagPaint.color = color.toArgb()
                                                native.drawText(text, x, y, tagPaint)
                                            }
                                        }

                                        // Clock ticks: only on the linear segment, so a label never
                                        // points at a compressed night hour. Marks
                                        // stay dense (30 min at 3h zoom) but
                                        // labels only land on whole hours: at
                                        // 3h zoom the marks are ~60px apart and
                                        // a 9sp glyph is 50px wide, so labelling
                                        // every mark would stack them.
                                        val labelStep = when (zoom) {
                                            PaceZoom.DAY -> 4f
                                            else -> 1f
                                        }
                                        val ticks = tickHours(win, tickStepHours(zoom), if (seam == 0f) DAY_HOURS else span)
                                        var lastLabelRight = visLeft
                                        for (t in ticks) {
                                            val x = off + axis.xOf(t)
                                            if (x < visLeft - 1f || x > visRight + 1f) continue
                                            drawLine(
                                                color = onVariant.copy(alpha = 0.18f),
                                                start = Offset(x, plotH),
                                                end = Offset(x, plotH + 3f * d),
                                                strokeWidth = 1f * d
                                            )
                                            val wholeHour = kotlin.math.abs(
                                                (t / labelStep).roundToInt() * labelStep - t
                                            ) <= 1e-3f
                                            if (!wholeHour) continue
                                            val clock = ((wakeHour + t) % 24 + 24) % 24
                                            val text = clock.toInt().toString().padStart(2, '0')
                                            val half = tickPaint.measureText(text) / 2f
                                            val left = maxOf(off, visLeft) + half + 2f * d
                                            val right = minOf(off + dayWpx, visRight) - half - 2f * d
                                            if (right < left) continue
                                            val labelX = x.coerceIn(left, right)
                                            if (labelX - half < lastLabelRight) continue
                                            native.drawText(text, labelX, h - 3f * d, tickPaint)
                                            lastLabelRight = labelX + half + 4f * d
                                        }
                                    }
                                }

                                Row(modifier = Modifier.fillMaxWidth()) {
                                    days.forEachIndexed { index, _ ->
                                        Box(
                                            modifier = Modifier.width(dayW),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = dayLabels[index],
                                                fontSize = 9.sp,
                                                color = onVariant.copy(alpha = if (index == todayIndex) 1f else 0.7f),
                                                fontWeight = if (index == todayIndex) FontWeight.Bold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }

                    Text(
                        readout,
                        fontSize = 12.sp,
                        color = onVariant,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomChip(
    label: String,
    active: Boolean,
    primary: Color,
    onVariant: Color,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .selectable(selected = active, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = if (active) primary else onVariant,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier
                .background(if (active) primary.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(50))
                .padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

private fun PaceZoom.label(): String = when (this) {
    PaceZoom.HOURS_3 -> "3h"
    PaceZoom.HOURS_6 -> "6h"
    PaceZoom.DAY -> "day"
}

@Composable
private fun PacePlate(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .glassCard()
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f), RoundedCornerShape(Radii.md))
    ) { content() }
}
