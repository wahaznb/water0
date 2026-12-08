package com.water0.hydration.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

// One background bubble's dice roll: spawn x, size, own lifespan, and its
// own motion signature — rise curve, sway rhythm, peak brightness. No two
// bubbles share timing or shape, so the field can't read as a loop.
// Everything re-rolls unseeded on every respawn.
private data class BgBubble(
    val xFrac: Float,
    val sizeDp: Float,
    val lifeMs: Long,
    val swayDp: Float,
    val phase: Float,
    val risePow: Float,
    val swayCycles: Float,
    val alphaPeak: Float,
    val birthUptimeMs: Long
)

// One glow orb's dice roll: spawn point, drift heading + distance, size,
// and birth time. Lifespan is fixed (10s); everything else re-rolls from
// unseeded randomness on every respawn, so the field never repeats.
private const val OrbLifeMs = 10_000L

private data class GlowOrb(
    val xFrac: Float,
    val yFrac: Float,
    val angleRad: Float,
    val travelFrac: Float,
    val radiusDp: Float,
    val birthUptimeMs: Long
)

// One jellyfish life: random spawn, random heading and
// size, fixed lifespan. Respawned by the reaper — never the same
// swim twice.
private data class JellySpawn(
    val xFrac: Float,
    val yFrac: Float,
    val angleRad: Float,
    val travelFrac: Float,
    val sizeDp: Float,
    val birthUptimeMs: Long
)

/** A traveling wave grows away from the bell; phase differs per tentacle. */
internal fun jellyTailOffset(timeSeconds: Float, along: Float, phase: Float): Float {
    val t = along.coerceIn(0f, 1f)
    return kotlin.math.sin(timeSeconds * 0.8f - t * 4f + phase) * t * t
}

// Fixed mesh background with living water: three Canvas radial washes
// that slowly swirl, plus bubble particles rising to the top. `energy`
// (0..1, wired to hydration progress) drives bubble count, opacity, and
// swirl speed — the background reacts to how full the glass is. NO
// Modifier.blur on large areas (banding/GPU cost); motion comes from
// cheap Canvas draws on one infinite clock.
@Composable
fun AuroraBackground(
    modifier: Modifier = Modifier,
    hydrationTint: Color = Color.Transparent,
    energy: Float = 0.4f,
    // Living background opacity: 0 = invisible (theme background shows
    // through), 1 = full aurora field. Wrapped in graphicsLayer so every
    // drawn element scales uniformly without touching individual alphas.
    backgroundOpacity: Float = 1f
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val appearance = glassAppearance()
    val dark = isDarkScheme()
    val drift = rememberInfiniteTransition(label = "aurora")
    // Slow calm swirl (~34s); bubbles loop ~11s; blooms breathe on a 7s
    // clock — one slow breath per light, staggered so never in sync.
    val swirl by drift.animateFloat(
        initialValue = 0f,
        targetValue = (2 * kotlin.math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = (34000 / (0.5f + energy)).toInt(),
                easing = LinearEasing
            )
        ),
        label = "swirl"
    )
    val rise by drift.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 11000, easing = LinearEasing)
        ),
        label = "rise"
    )
    // Bubble dice, rolled once from the per-launch seed minted in
    // Water0Application.onCreate: a fresh random sky every cold start,
    // stable across rotations, never reshuffling mid-session.
    // (Context read outside remember: its calculation block is not
    // composable.)
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val bgSeed = remember {
        try {
            appContext
                .getSharedPreferences("water0_prefs", android.content.Context.MODE_PRIVATE)
                .getInt("bg_seed", 20260914)
        } catch (_: Exception) {
            20260914
        }
    }
    val bubbles = remember(bgSeed) {
        val rng = kotlin.random.Random(bgSeed)
        val now = android.os.SystemClock.uptimeMillis()
        // Independent risers, each with its own 20–45s life, rise curve,
        // sway rhythm, and brightness. Births staggered so the field opens
        // mid-story.
        androidx.compose.runtime.mutableStateListOf<BgBubble>().apply {
            repeat(24) {
                val life = 20_000L + rng.nextLong(25_000L)
                add(
                    BgBubble(
                        xFrac = rng.nextFloat(),
                        sizeDp = 7f + rng.nextFloat() * 11f,
                        lifeMs = life,
                        swayDp = 6f + rng.nextFloat() * 14f,
                        phase = rng.nextFloat(),
                        risePow = 0.7f + rng.nextFloat() * 0.6f,
                        swayCycles = 0.5f + rng.nextFloat() * 1.0f,
                        alphaPeak = 0.5f + rng.nextFloat() * 0.5f,
                        birthUptimeMs = now - rng.nextLong(life)
                    )
                )
            }
        }
    }
    // Lifespan orbs: three lights with staggered births so the field opens
    // mid-story instead of flashing all at once. First lives roll from the
    // per-launch seed; every respawn rolls unseeded randomness.
    val orbs = remember(bgSeed) {
        val rng = kotlin.random.Random(bgSeed)
        val now = android.os.SystemClock.uptimeMillis()
        androidx.compose.runtime.mutableStateListOf<GlowOrb>().apply {
            repeat(3) { i ->
                add(
                    GlowOrb(
                        xFrac = rng.nextFloat(),
                        yFrac = rng.nextFloat(),
                        angleRad = rng.nextFloat() * 6.28f,
                        travelFrac = 0.10f + rng.nextFloat() * 0.10f,
                        radiusDp = 100f + rng.nextFloat() * 160f,
                        birthUptimeMs = now - (i * OrbLifeMs / 3 + rng.nextLong(2000L))
                    )
                )
            }
        }
    }
    // Reaper: once a second, respawn anything past its lifespan — glow
    // orbs at fresh random spots, bubbles at a fresh random x, each
    // jellyfish wherever it pleases, tilted however it likes. Unseeded
    // rolls every time, so no field ever repeats. The state writes
    // recompose; per-frame motion comes from the wall clock in draw, so
    // nothing here costs a frame.
    // One unhurried swim: 75s of drifting with slow 15s materialize
    // and dissolve at each end. No popping in and out.
    val jellyLifeMs = 75_000L
    fun newJelly(rng: kotlin.random.Random, now: Long, stagger: Boolean): JellySpawn {
        // Long slow life: a jelly materializes, lingers, dissolves.
        // Tilt stays near its heading (bells lead, trailers follow).
        return JellySpawn(
            xFrac = rng.nextFloat(),
            yFrac = 0.15f + rng.nextFloat() * 0.5f,
            angleRad = rng.nextFloat() * 6.28f,
            travelFrac = 0.10f + rng.nextFloat() * 0.10f,
            sizeDp = 16f + rng.nextFloat() * 12f,
            birthUptimeMs = if (stagger) now - rng.nextLong(jellyLifeMs) else now
        )
    }
    // Two small silhouettes keep the motion in the background.
    val jellies = remember(bgSeed) {
        val rng = kotlin.random.Random(bgSeed)
        val now = android.os.SystemClock.uptimeMillis()
        androidx.compose.runtime.mutableStateListOf(
            newJelly(rng, now, stagger = true),
            newJelly(rng, now, stagger = true)
        )
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000L)
            val now = android.os.SystemClock.uptimeMillis()
            val rng = kotlin.random.Random.Default
            for (i in jellies.indices) {
                if (now - jellies[i].birthUptimeMs >= jellyLifeMs) {
                    jellies[i] = newJelly(rng, now, stagger = false)
                }
            }
            for (i in orbs.indices) {
                if (now - orbs[i].birthUptimeMs >= OrbLifeMs) {
                    orbs[i] = GlowOrb(
                        xFrac = rng.nextFloat(),
                        yFrac = rng.nextFloat(),
                        angleRad = rng.nextFloat() * 6.28f,
                        travelFrac = 0.10f + rng.nextFloat() * 0.10f,
                        radiusDp = 100f + rng.nextFloat() * 160f,
                        birthUptimeMs = now
                    )
                }
            }
            for (i in bubbles.indices) {
                if (now - bubbles[i].birthUptimeMs >= bubbles[i].lifeMs) {
                    val life = 20_000L + (rng.nextFloat() * 25_000L).toLong()
                    bubbles[i] = BgBubble(
                        xFrac = rng.nextFloat(),
                        sizeDp = 7f + rng.nextFloat() * 11f,
                        lifeMs = life,
                        swayDp = 6f + rng.nextFloat() * 14f,
                        phase = rng.nextFloat(),
                        risePow = 0.7f + rng.nextFloat() * 0.6f,
                        swayCycles = 0.5f + rng.nextFloat() * 1.0f,
                        alphaPeak = 0.5f + rng.nextFloat() * 0.5f,
                        birthUptimeMs = now
                    )
                }
            }
        }
    }
    androidx.compose.foundation.Canvas(
        modifier = modifier.graphicsLayer {
            alpha = backgroundOpacity.coerceIn(0f, 1f) * appearance.auroraStrength
        }
    ) {
        val w = size.width
        val h = size.height
        // Each wash orbits slowly — light field only. Dark has no washes;
        // that's what keeps it pitch black.
        fun orbit(fx: Float, fy: Float, r: Float, phase: Float): androidx.compose.ui.geometry.Offset {
            val ox = kotlin.math.cos(swirl + phase) * w * r
            val oy = kotlin.math.sin(swirl + phase) * h * r
            return androidx.compose.ui.geometry.Offset(w * fx + ox, h * fy + oy)
        }
        if (!dark) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.06f),
                        primary.copy(alpha = 0.035f),
                        primary.copy(alpha = 0.012f),
                        Color.Transparent
                    ),
                    center = orbit(0.12f, 0.06f, 0.05f, 0f),
                    radius = w * 0.75f
                ),
                size = size
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        secondary.copy(alpha = 0.05f),
                        secondary.copy(alpha = 0.03f),
                        secondary.copy(alpha = 0.012f),
                        Color.Transparent
                    ),
                    center = orbit(0.92f, 0.94f, 0.04f, 2.1f),
                    radius = w * 0.70f
                ),
                size = size
            )
        }
        // Rising bubbles: independent lives — each spawned at a random x,
        // rising on its own curve and rhythm, fading on its own brightness.
        // No shared loop, no synchronized births anywhere.
        val bubbleNow = android.os.SystemClock.uptimeMillis()
        val visibleBubbles = (14 + energy * 8).toInt()
        for (b in bubbles.take(visibleBubbles)) {
            val progress = ((bubbleNow - b.birthUptimeMs).toFloat() / b.lifeMs)
                .coerceIn(0f, 1f)
            if (progress >= 1f) continue // surfaced, awaiting respawn
            val fade = kotlin.math.sin(progress * kotlin.math.PI).toFloat()
            val x = b.xFrac * w +
                kotlin.math.sin(progress * 6.28f * b.swayCycles + b.phase * 6.28f).toFloat() *
                b.swayDp.dp.toPx()
            val y = h * 1.05f - Math.pow(progress.toDouble(), b.risePow.toDouble()).toFloat() * h * 1.1f
            drawCircle(
                // Dark: bright blue risers on black. Light: white drops
                // on the blue field.
                color = if (dark) primary.copy(alpha = (0.032f + energy * 0.032f) * fade * b.alphaPeak)
                else Color.White.copy(alpha = (0.22f + energy * 0.15f) * fade * b.alphaPeak),
                b.sizeDp.dp.toPx() * 0.5f,
                androidx.compose.ui.geometry.Offset(x, y)
            )
        }
        // Sparse pinpoint stars — few enough that black stays black.
        // Capped low: each dot is a per-frame draw, 48 was stutter fuel.
        for (i in 0 until 24) {
            val seed = ((i * 71) % 100) / 100f
            val x = (((i * 41) % 100) / 100f) * w
            val y = (((i * 67) % 100) / 100f) * h
            val twinkle = 0.5f + 0.5f * kotlin.math.sin(rise * 6.28f + seed * 6.28f).toFloat()
            drawCircle(
                // Dark: cool white pinpoints. Light: white pinpoints on
                // the blue field.
                color = if (dark) Color.White.copy(alpha = (0.010f + energy * 0.020f) * twinkle)
                else Color.White.copy(alpha = (0.18f + energy * 0.15f) * twinkle),
                (1f + (i % 2)).dp.toPx() * 0.5f,
                androidx.compose.ui.geometry.Offset(x, y)
            )
        }
        // Lifespan glow orbs: each spawns at a random spot, drifts while it
        // burns for exactly 10s (fade in → glow → fade out), dies, and a
        // reaper respawns it somewhere new. Nothing loops, nothing syncs —
        // positions, headings, and sizes re-roll every single life.
        val now = android.os.SystemClock.uptimeMillis()
        for (orb in orbs) {
            val progress = ((now - orb.birthUptimeMs).toFloat() / OrbLifeMs)
                .coerceIn(0f, 1f)
            if (progress >= 1f) continue // dead, awaiting respawn
            val envelope = kotlin.math.sin(progress * kotlin.math.PI).toFloat()
            val core = envelope * envelope
            // Dark halo stays dim on navy; light halo is white glow on
            // the blue field.
            val intensity = core * if (dark) (0.045f + energy * 0.035f)
            else (0.10f + energy * 0.07f)
            val haloColor = if (dark) secondary.copy(alpha = intensity)
            else Color.White.copy(alpha = intensity)
            if (intensity <= 0.004f) continue
            // Drift along the rolled heading plus a small breathing wobble,
            // so it visibly travels while alive.
            val dx = kotlin.math.cos(orb.angleRad) * orb.travelFrac * progress
            val dy = kotlin.math.sin(orb.angleRad) * orb.travelFrac * progress +
                kotlin.math.sin(progress * 6.28f + orb.angleRad).toFloat() * 0.02f
            val gx = ((orb.xFrac + dx) * w).coerceIn(0f, w)
            val gy = ((orb.yFrac + dy) * h).coerceIn(0f, h)
            val radius = orb.radiusDp.dp.toPx()
            val center = androidx.compose.ui.geometry.Offset(gx, gy)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        haloColor,
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
            // Warm starlight in dark, plain white glow in light.
            val starlight = if (dark) Color(0xFFFFF1BE) else Color.White
            // Star core: tight bright glow + hot pinpoint + 4-point
            // sparkle, all breathing on the same envelope as its halo.
            drawCircle(
                color = starlight.copy(alpha = 0.19f * core),
                radius = 4.5.dp.toPx(),
                center = center
            )
            drawCircle(
                color = starlight.copy(alpha = (0.45f + energy * 0.15f) * core),
                radius = 1.6.dp.toPx(),
                center = center
            )
            val sparkLen = 6.dp.toPx() * (0.4f + 0.6f * core)
            val sparkAlpha = 0.28f * core
            drawLine(
                color = starlight.copy(alpha = sparkAlpha),
                start = center - androidx.compose.ui.geometry.Offset(sparkLen, 0f),
                end = center + androidx.compose.ui.geometry.Offset(sparkLen, 0f),
                strokeWidth = 0.75.dp.toPx()
            )
            drawLine(
                color = starlight.copy(alpha = sparkAlpha),
                start = center - androidx.compose.ui.geometry.Offset(0f, sparkLen),
                end = center + androidx.compose.ui.geometry.Offset(0f, sparkLen),
                strokeWidth = 0.75.dp.toPx()
            )
        }
        if (hydrationTint != Color.Transparent) {
            drawRect(color = hydrationTint, size = size)
        }
        val jellyNow = android.os.SystemClock.uptimeMillis()
        for (jelly in jellies) {
            val age = ((jellyNow - jelly.birthUptimeMs).toFloat() / jellyLifeMs)
                .coerceIn(0f, 1f)
            if (age >= 1f) continue
            val fadeIn = (age / 0.18f).coerceIn(0f, 1f)
            val fadeOut = ((1f - age) / 0.18f).coerceIn(0f, 1f)
            val time = jellyNow / 1000f
            val phase = jelly.angleRad + (jelly.birthUptimeMs % 997L) / 997f * 6.28f
            val x = ((jelly.xFrac + kotlin.math.cos(jelly.angleRad) * jelly.travelFrac * age) * w)
                .coerceIn(0f, w)
            val y = ((jelly.yFrac + kotlin.math.sin(jelly.angleRad) * jelly.travelFrac * age) * h +
                kotlin.math.sin(time * 0.5f + phase) * 8.dp.toPx()).coerceIn(0f, h)
            drawJellyfish(
                center = androidx.compose.ui.geometry.Offset(x, y),
                radius = jelly.sizeDp.dp.toPx(),
                time = time,
                phase = phase,
                heading = kotlin.math.cos(jelly.angleRad) * 18f,
                opacity = appearance.jellyStrength * fadeIn * fadeOut,
                body = appearance.jellyInk,
                highlight = appearance.jellyAccent
            )
        }
        // Film grain last: whisper-thin, so it never veils the black.
        // Static-feel speckle, capped at 80 — 300 per-frame circles
        // was pure stutter fuel for zero visible gain.
        for (i in 0 until 80) {
            val gx = (((i * 73) % 100) / 100f) * w
            val gy = (((i * 97) % 100) / 100f) * h
            drawCircle(
                (if (i % 2 == 0) Color.White else Color.Black).copy(
                    alpha = if (i % 2 == 0) (if (dark) 0.010f else 0.012f) else 0.03f
                ),
                1.dp.toPx() * 0.5f,
                androidx.compose.ui.geometry.Offset(gx, gy)
            )
        }
    }
}
