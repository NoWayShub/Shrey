package com.shrey.downloader.core.diagnostics

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.shrey.downloader.core.design.ENABLE_EXPERIMENTAL_GLASS_DOCK
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Strictly debug-only performance isolation toggles for real-device A/B comparisons.
 *
 * - In release builds (`!BuildConfig.DEBUG`), all flags resolve directly to production defaults
 *   with zero Compose state reads, zero broadcast receivers, and zero UI exposure.
 * - In debug builds (`BuildConfig.DEBUG`), flags can be toggled live via ADB without rebuilding:
 *   `adb shell am broadcast -a com.shrey.downloader.DEBUG_PERF_CONFIG --ez glass_dock false`
 *   Supported extras: `glass_dock`, `frosted_headers`, `refractive_filter`, `ambient_effects`,
 *   and `reset_metrics`.
 */
object ShreyPerfDebugConfig {

    const val ACTION_DEBUG_PERF_CONFIG = "com.shrey.downloader.DEBUG_PERF_CONFIG"

    // Compile-time defaults (aligned with master rollback toggle ENABLE_EXPERIMENTAL_GLASS_DOCK)
    private const val DEFAULT_FROSTED_HEADERS = true
    private const val DEFAULT_AMBIENT_EFFECTS = true

    private var _glassDockEnabled by mutableStateOf(ENABLE_EXPERIMENTAL_GLASS_DOCK)
    private var _frostedHeadersEnabled by mutableStateOf(DEFAULT_FROSTED_HEADERS)
    private var _refractiveFilterEnabled by mutableStateOf(ENABLE_EXPERIMENTAL_GLASS_DOCK)
    private var _ambientEffectsEnabled by mutableStateOf(DEFAULT_AMBIENT_EFFECTS)

    val glassDockEnabled: Boolean
        get() = if (BuildConfig.DEBUG) _glassDockEnabled else ENABLE_EXPERIMENTAL_GLASS_DOCK

    val frostedHeadersEnabled: Boolean
        get() = if (BuildConfig.DEBUG) _frostedHeadersEnabled else DEFAULT_FROSTED_HEADERS

    val refractiveFilterEnabled: Boolean
        get() = if (BuildConfig.DEBUG) _refractiveFilterEnabled else ENABLE_EXPERIMENTAL_GLASS_DOCK

    val ambientEffectsEnabled: Boolean
        get() = if (BuildConfig.DEBUG) _ambientEffectsEnabled else DEFAULT_AMBIENT_EFFECTS

    internal fun applyDebugIntent(intent: Intent) {
        if (!BuildConfig.DEBUG) return
        if (intent.hasExtra("glass_dock")) {
            _glassDockEnabled = intent.getBooleanExtra("glass_dock", ENABLE_EXPERIMENTAL_GLASS_DOCK)
        }
        if (intent.hasExtra("frosted_headers")) {
            _frostedHeadersEnabled = intent.getBooleanExtra("frosted_headers", DEFAULT_FROSTED_HEADERS)
        }
        if (intent.hasExtra("refractive_filter")) {
            _refractiveFilterEnabled = intent.getBooleanExtra("refractive_filter", ENABLE_EXPERIMENTAL_GLASS_DOCK)
        }
        if (intent.hasExtra("ambient_effects")) {
            _ambientEffectsEnabled = intent.getBooleanExtra("ambient_effects", DEFAULT_AMBIENT_EFFECTS)
        }
    }

    fun summaryTag(): String {
        val dock = if (glassDockEnabled) "G" else "O"
        val hdr = if (frostedHeadersEnabled) "F" else "S"
        val flt = if (refractiveFilterEnabled) "G" else "L"
        val amb = if (ambientEffectsEnabled) "F" else "L"
        return "dock=$dock hdr=$hdr flt=$flt amb=$amb"
    }
}

/**
 * Lightweight, strictly debug-only performance monitor for local Samsung/device profiling.
 * Completely no-op in release builds and never surfaces any UI to users.
 *
 * Watch live metrics via: `adb logcat -s ShreyPerf`
 */
object ShreyPerfMonitor {

    private const val TAG = "ShreyPerf"
    private const val SLOW_120HZ_NS = 8_333_333L   // > 120Hz frame budget
    private const val SLOW_60HZ_NS = 16_666_667L   // > 60Hz frame budget
    private const val FROZEN_FRAME_NS = 33_333_333L // > 2 frames dropped @ 60Hz
    private const val WINDOW_SIZE = 120

    private var appStartElapsedMs: Long = 0L

    @Volatile
    private var activeSectionTag: String = "home"

    fun markAppStart() {
        if (!BuildConfig.DEBUG) return
        appStartElapsedMs = SystemClock.elapsedRealtime()
    }

    fun markThemeReady(themeName: String) {
        if (!BuildConfig.DEBUG) return
        val delta = if (appStartElapsedMs > 0L) {
            SystemClock.elapsedRealtime() - appStartElapsedMs
        } else {
            -1L
        }
        Log.d(TAG, "Startup theme ready ($themeName) in ${delta}ms [${ShreyPerfDebugConfig.summaryTag()}]")
    }

    fun markActiveSection(section: String) {
        if (!BuildConfig.DEBUG) return
        activeSectionTag = section
    }

    class ActivityHandle internal constructor(
        private val activity: Activity,
        private val window: Window,
        private val listener: Window.OnFrameMetricsAvailableListener,
        private val receiver: BroadcastReceiver?,
        private val thread: HandlerThread
    ) {
        fun detach() {
            runCatching { window.removeOnFrameMetricsAvailableListener(listener) }
            if (receiver != null) {
                runCatching { activity.unregisterReceiver(receiver) }
            }
            runCatching { thread.quitSafely() }
        }
    }

    fun attachFrameMonitorIfDebug(activity: Activity): ActivityHandle? {
        if (!BuildConfig.DEBUG) return null
        val thread = HandlerThread("shrey-frame-metrics").apply { start() }
        val handler = Handler(thread.looper)

        // Pre-allocated rolling window arrays accessed exclusively on shrey-frame-metrics thread
        val totalWindowNs = LongArray(WINDOW_SIZE)
        val uiWindowNs = LongArray(WINDOW_SIZE)
        val gpuWindowNs = LongArray(WINDOW_SIZE)
        val sortScratch = LongArray(WINDOW_SIZE)

        val totalFrames = AtomicInteger(0)
        val slow120Frames = AtomicInteger(0)
        val slow60Frames = AtomicInteger(0)
        val severeFrames = AtomicInteger(0)
        var windowCount = 0

        fun resetCounters(reason: String) {
            handler.post {
                totalFrames.set(0)
                slow120Frames.set(0)
                slow60Frames.set(0)
                severeFrames.set(0)
                windowCount = 0
                Log.d(
                    TAG,
                    "Metrics reset ($reason) section=$activeSectionTag [${ShreyPerfDebugConfig.summaryTag()}]"
                )
            }
        }

        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION).coerceAtLeast(0L)
            val uiNs = (
                metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.ANIMATION_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.DRAW_DURATION).coerceAtLeast(0L)
                )
            val gpuNs = (
                metrics.getMetric(FrameMetrics.SYNC_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION).coerceAtLeast(0L) +
                    metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION).coerceAtLeast(0L)
                )

            val idx = windowCount % WINDOW_SIZE
            totalWindowNs[idx] = totalNs
            uiWindowNs[idx] = uiNs
            gpuWindowNs[idx] = gpuNs
            windowCount++

            val count = totalFrames.incrementAndGet()
            if (totalNs > SLOW_120HZ_NS) slow120Frames.incrementAndGet()
            if (totalNs > SLOW_60HZ_NS) slow60Frames.incrementAndGet()
            if (totalNs > FROZEN_FRAME_NS) severeFrames.incrementAndGet()

            if (count % WINDOW_SIZE == 0) {
                val sampleSize = windowCount.coerceAtMost(WINDOW_SIZE)
                val p50TotalMs = percentileMs(totalWindowNs, sortScratch, sampleSize, 0.50f)
                val p95TotalMs = percentileMs(totalWindowNs, sortScratch, sampleSize, 0.95f)
                val maxTotalMs = percentileMs(totalWindowNs, sortScratch, sampleSize, 1.00f)
                val p95UiMs = percentileMs(uiWindowNs, sortScratch, sampleSize, 0.95f)
                val p95GpuMs = percentileMs(gpuWindowNs, sortScratch, sampleSize, 0.95f)

                Log.d(
                    TAG,
                    String.format(
                        Locale.US,
                        "[%s] sec=%s frames=%d slow120(>8.3ms)=%d slow60(>16.7ms)=%d severe(>33.3ms)=%d | " +
                            "total(p50=%.1f p95=%.1f max=%.1f)ms ui_p95=%.1fms gpu_p95=%.1fms",
                        ShreyPerfDebugConfig.summaryTag(),
                        activeSectionTag,
                        count,
                        slow120Frames.get(),
                        slow60Frames.get(),
                        severeFrames.get(),
                        p50TotalMs,
                        p95TotalMs,
                        maxTotalMs,
                        p95UiMs,
                        p95GpuMs
                    )
                )
            }
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null || intent.action != ShreyPerfDebugConfig.ACTION_DEBUG_PERF_CONFIG) return
                ShreyPerfDebugConfig.applyDebugIntent(intent)
                val reset = intent.getBooleanExtra("reset_metrics", true)
                if (reset) {
                    resetCounters("debug_config_broadcast")
                } else {
                    Log.d(TAG, "Debug config updated [${ShreyPerfDebugConfig.summaryTag()}]")
                }
            }
        }

        return runCatching {
            activity.window.addOnFrameMetricsAvailableListener(listener, handler)
            val registeredReceiver = runCatching {
                val filter = IntentFilter(ShreyPerfDebugConfig.ACTION_DEBUG_PERF_CONFIG)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    ContextCompat.registerReceiver(activity, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
                } else {
                    activity.registerReceiver(receiver, filter)
                }
                receiver
            }.getOrNull()
            Log.d(TAG, "Frame monitor attached [${ShreyPerfDebugConfig.summaryTag()}]")
            ActivityHandle(activity, activity.window, listener, registeredReceiver, thread)
        }.onFailure {
            thread.quitSafely()
        }.getOrNull()
    }

    private fun percentileMs(
        source: LongArray,
        scratch: LongArray,
        count: Int,
        fraction: Float
    ): Float {
        if (count <= 0) return 0f
        System.arraycopy(source, 0, scratch, 0, count)
        Arrays.sort(scratch, 0, count)
        val index = ((count - 1) * fraction).toInt().coerceIn(0, count - 1)
        return scratch[index] / 1_000_000f
    }
}
