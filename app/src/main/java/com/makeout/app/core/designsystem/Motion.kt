package com.makeout.app.core.designsystem

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Motion accessibility + device-capability contract.
 *
 * Every decorative animation in MakeOut reads [LocalMotion]:
 *  - honours the system "remove animations" accessibility setting,
 *  - collapses to near-instant transitions on low-RAM devices,
 *  - keeps functional feedback (press states) available either way.
 */
class MotionSpec(val enabled: Boolean) {
    /** Multiplier applied to animation durations. 0.001 keeps Compose finite. */
    val scale: Float = if (enabled) 1f else 0.001f

    fun durationMillis(base: Int): Int = (base * scale).toInt().coerceAtLeast(1)

    fun <T> springFor(stiffness: Float = Spring.StiffnessMediumLow) = spring<T>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = if (enabled) stiffness else Spring.StiffnessHigh,
    )

    /** Shared axis / crossfade durations. */
    val quick: Int get() = durationMillis(180)
    val standard: Int get() = durationMillis(320)
    val slow: Int get() = durationMillis(520)

    companion object {
        val Full = MotionSpec(true)
        val Reduced = MotionSpec(false)
    }
}

val LocalMotion = staticCompositionLocalOf { MotionSpec.Full }

@Composable
fun rememberMotion(): MotionSpec = LocalMotion.current

/** True when the platform requests reduced motion or the device is memory-constrained. */
fun isReducedMotionPreferred(context: Context): Boolean {
    val durationScale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    val lowRam = runCatching {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)
            ?.isLowRamDevice == true
    }.getOrDefault(false)
    val tightMemory = Runtime.getRuntime().maxMemory() < 192L * 1024 * 1024
    return durationScale == 0f || lowRam || tightMemory
}

@Composable
fun rememberReducedMotionPreference(context: Context): MotionSpec {
    return if (isReducedMotionPreferred(context)) MotionSpec.Reduced else MotionSpec.Full
}

/** Cards lift subtly on press; disabled entirely when motion is reduced. */
fun pressScale(enabled: Boolean, pressed: Boolean): Float =
    if (!enabled) 1f else if (pressed) 0.975f else 1f

/** Blur is only worth its GPU cost on API 31+ and capable devices. */
fun supportsBackgroundBlur(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

val MotionEdgePadding: Dp = 22.dp

/** Small helper for staggered entrance animations. */
fun staggerDelay(index: Int, step: Int = 55): Int = (index.coerceAtMost(8)) * step
