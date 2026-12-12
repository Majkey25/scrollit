package cz.teply.scrollit

import android.content.ComponentName
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TouchScrollLifecycleTest {
    private val accessibility = Robolectric.setupService(ScrollAccessibilityService::class.java)
    private val overlay = Robolectric.setupService(OverlayService::class.java)
    private val gestures = shadowOf(accessibility)
    private val main = shadowOf(Looper.getMainLooper())
    private lateinit var button: Button
    private lateinit var status: TextView

    @Before
    fun startScrolling() {
        ShadowSettings.setCanDrawOverlays(true)
        Settings.Secure.putString(
            accessibility.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ComponentName(accessibility, ScrollAccessibilityService::class.java).flattenToString(),
        )
        ScrollSettingsStore.acceptAccessibilityConsent(accessibility)
        ReflectionHelpers.callInstanceMethod<Unit>(accessibility, "onServiceConnected")
        overlay.onStartCommand(Intent(OverlayService.ACTION_SHOW_OVERLAY), 0, 1)
        val controls = WindowInspector.getGlobalWindowViews().single()
        button = controls.findViewById(R.id.startStopButton)
        status = controls.findViewById(R.id.actionStatusText)
        button.performClick()
        main.idleFor(Duration.ofMillis(ScrollConfig.controlAnimationDurationMs))
        assertEquals(overlay.getString(R.string.stop_button), button.text)
        assertEquals(1, gestures.gesturesDispatched.size)
    }

    @After
    fun closeServices() {
        overlay.onDestroy()
        accessibility.onDestroy()
        main.runUntilEmpty()
        assertTrue("Overlay survived service destruction", WindowInspector.getGlobalWindowViews().isEmpty())
    }

    @Test
    fun repeatedOpenControls_preservesScrollingUntilExit() {
        val controls = button.rootView
        controls.findViewById<Button>(R.id.hideButton).performClick()
        ScrollSettingsStore.save(overlay, ScrollSettings.defaults.copy(speedLevel = 19))
        OverlayService.refreshIfRunning()
        main.runUntilEmpty()
        assertEquals(R.id.bubbleLabel, WindowInspector.getGlobalWindowViews().single().id)

        overlay.onStartCommand(Intent(OverlayService.ACTION_SHOW_OVERLAY), 0, 2)
        overlay.onStartCommand(Intent(OverlayService.ACTION_SHOW_OVERLAY), 0, 3)
        main.runUntilEmpty()
        assertSame(controls, WindowInspector.getGlobalWindowViews().single())
        assertTrue(button.isShown)
        assertEquals(1f, controls.alpha, 0f)
        assertEquals(overlay.getString(R.string.stop_button), button.text)
        assertEquals("19", controls.findViewById<TextView>(R.id.speedValueText).text)
        assertEquals(1, gestures.gesturesDispatched.size)

        controls.findViewById<Button>(R.id.exitButton).performClick()
        assertFalse(accessibility.isAutoScrollRunning())
        assertTrue(shadowOf(overlay).isStoppedBySelf)
        assertFalse(shadowOf(overlay).isLastForegroundNotificationAttached)
    }

    @Test
    fun exitWhileBubbleIsOpening_stopsScrollingAndClosesOverlay() {
        button.rootView.findViewById<Button>(R.id.hideButton).performClick()
        overlay.onStartCommand(Intent(OverlayService.ACTION_EXIT), 0, 2)
        assertFalse(accessibility.isAutoScrollRunning())
        assertTrue(shadowOf(overlay).isStoppedBySelf)
    }

    @Test
    fun openControlsBeforeBubbleIsDrawn_leavesOnlyThePanelVisible() {
        val controls = button.rootView
        controls.findViewById<Button>(R.id.hideButton).performClick()
        overlay.onStartCommand(Intent(OverlayService.ACTION_SHOW_OVERLAY), 0, 2)
        main.runUntilEmpty()
        assertSame(controls, WindowInspector.getGlobalWindowViews().single())
        assertTrue(button.isShown)
    }

    @Test
    fun bubbleTapAfterGestureCancellation_showsStoppedControls() {
        button.rootView.findViewById<Button>(R.id.hideButton).performClick()
        main.runUntilEmpty()
        val gesture = gestures.gesturesDispatched.single()
        gesture.callback().onCancelled(gesture.description())

        WindowInspector.getGlobalWindowViews().single().performClick()
        main.runUntilEmpty()
        assertTrue(button.isShown)
        assertEquals(overlay.getString(R.string.start_button), button.text)
        assertEquals(overlay.getString(R.string.overlay_stopped), status.text)
    }

    @Test
    fun cancelledGesture_resetsControlsAndAllowsRestart() {
        val gesture = gestures.gesturesDispatched.single()
        gesture.callback().onCancelled(gesture.description())

        assertFalse(accessibility.isAutoScrollRunning())
        assertEquals(overlay.getString(R.string.start_button), button.text)
        assertEquals(overlay.getString(R.string.overlay_stopped), status.text)
        button.performClick()
        assertEquals(2, gestures.gesturesDispatched.size)
    }

    @Test
    fun cancellationDuringStopTap_doesNotRestartScrollingOnRelease() {
        val now = SystemClock.uptimeMillis()
        fun touch(action: Int) {
            val event = MotionEvent.obtain(now, now, action, 1f, 1f, 0)
            button.dispatchTouchEvent(event)
            event.recycle()
        }

        touch(MotionEvent.ACTION_DOWN)
        val gesture = gestures.gesturesDispatched.single()
        gesture.callback().onCancelled(gesture.description())
        touch(MotionEvent.ACTION_UP)
        main.idle()

        assertEquals(1, gestures.gesturesDispatched.size)
        assertFalse(accessibility.isAutoScrollRunning())
    }

    @Test
    fun rejectedRepeat_showsFailureAndClearsStopButton() {
        val gesture = gestures.gesturesDispatched.single()
        gestures.setCanDispatchGestures(false)
        gesture.callback().onCompleted(gesture.description())
        main.idle()

        assertFalse(accessibility.isAutoScrollRunning())
        assertEquals(overlay.getString(R.string.overlay_gesture_failed), status.text)
        assertEquals(overlay.getString(R.string.start_button), button.text)
    }

    @Test
    fun interruptWhileRepeatIsQueued_stopsScrollingAndResetsControls() {
        val gesture = gestures.gesturesDispatched.single()
        gesture.callback().onCompleted(gesture.description())
        accessibility.onInterrupt()
        main.idle()

        assertEquals(1, gestures.gesturesDispatched.size)
        assertEquals(overlay.getString(R.string.start_button), button.text)
        assertEquals(overlay.getString(R.string.overlay_stopped), status.text)
    }

    @Test
    fun cancellationAfterRestart_doesNotStopNewRun() {
        val old = gestures.gesturesDispatched.single()
        button.performClick()
        button.performClick()
        old.callback().onCancelled(old.description())

        assertTrue(accessibility.isAutoScrollRunning())
        button.performClick()
        assertEquals(2, gestures.gesturesDispatched.size)
    }

    @Test
    fun completionAfterRestart_doesNotScheduleExtraSwipe() {
        val old = gestures.gesturesDispatched.single()
        button.performClick()
        button.performClick()
        old.callback().onCompleted(old.description())
        main.idle()
        assertEquals(2, gestures.gesturesDispatched.size)

        val current = gestures.gesturesDispatched.last()
        current.callback().onCompleted(current.description())
        main.idle()
        assertEquals(3, gestures.gesturesDispatched.size)
    }
}
