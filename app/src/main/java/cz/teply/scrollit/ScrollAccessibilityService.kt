package cz.teply.scrollit

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class ScrollAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var speedLevel = ScrollSpeed.DEFAULT_LEVEL
    private var settings = ScrollSettings.defaults
    private var currentSession: ScrollSession? = null

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        stopAutoScroll()
    }

    override fun onDestroy() {
        stopAutoScroll()
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun startAutoScroll(
        level: Int,
        newSettings: ScrollSettings,
        onStopped: (AutoScrollResult.Failed?) -> Unit,
    ): AutoScrollResult {
        stopAutoScroll()
        if (!ScrollSettingsStore.hasAccessibilityConsent(this)) {
            return AutoScrollResult.Failed(getString(R.string.accessibility_consent_required))
        }
        speedLevel = ScrollSpeed.clamp(level)
        settings = newSettings
        val session = ScrollSession(onStopped)
        currentSession = session
        return dispatchNextBatch(session)
    }

    fun updateSpeedLevel(level: Int) {
        speedLevel = ScrollSpeed.clamp(level)
    }

    fun updateSettings(newSettings: ScrollSettings) {
        settings = newSettings
    }

    fun stopAutoScroll() {
        val session = currentSession ?: return
        currentSession = null
        handler.removeCallbacks(session)
        session.onStopped(null)
    }

    fun isAutoScrollRunning(): Boolean = currentSession != null

    private inner class ScrollSession(
        val onStopped: (AutoScrollResult.Failed?) -> Unit,
    ) : GestureResultCallback(), Runnable {
        override fun onCompleted(gestureDescription: GestureDescription?) {
            if (currentSession === this) handler.post(this)
        }

        override fun onCancelled(gestureDescription: GestureDescription?) {
            if (currentSession === this) stopAutoScroll()
        }

        override fun run() {
            val result = dispatchNextBatch(this)
            if (result is AutoScrollResult.Failed) onStopped(result)
        }
    }

    private fun dispatchNextBatch(session: ScrollSession): AutoScrollResult {
        val profile = ScrollGestureProfileFactory.create(settings, speedLevel)

        val path = Path()
        val width = resources.displayMetrics.widthPixels.toFloat()
        val height = resources.displayMetrics.heightPixels.toFloat()
        path.moveTo(width * ScrollConfig.gestureXFraction, height * profile.startYFraction)
        path.lineTo(width * ScrollConfig.gestureXFraction, height * profile.endYFraction)

        val gestureBuilder = GestureDescription.Builder()
        GestureBatchTiming.strokeStartTimes(
            profile,
            GestureDescription.getMaxStrokeCount(),
        ).forEach { startTimeMs ->
            gestureBuilder.addStroke(
                GestureDescription.StrokeDescription(
                    path,
                    startTimeMs,
                    profile.gestureDurationMs,
                ),
            )
        }
        val gesture = gestureBuilder.build()

        if (!dispatchGesture(gesture, session, null)) {
            currentSession = null
            return AutoScrollResult.Failed(getString(R.string.overlay_gesture_failed))
        }

        return AutoScrollResult.Started
    }

    companion object {
        @Volatile
        var instance: ScrollAccessibilityService? = null
            private set
    }
}

data class GestureProfile(
    val intervalMs: Long,
    val gestureDurationMs: Long,
    val startYFraction: Float,
    val endYFraction: Float,
)
