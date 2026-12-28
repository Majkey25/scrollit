package cz.teply.scrollit

import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.MotionEvent
import android.view.MotionEvent.ACTION_CANCEL
import android.view.MotionEvent.ACTION_DOWN
import android.view.MotionEvent.ACTION_MOVE
import android.view.MotionEvent.ACTION_UP
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSettings
import org.robolectric.util.ReflectionHelpers
import rikka.shizuku.Shizuku

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], shadows = [ReadyShizuku::class], instrumentedPackages = ["rikka.shizuku"])
class ShizukuScrollLifecycleTest {
    private val accessibility = Robolectric.setupService(ScrollAccessibilityService::class.java)
    private val overlay = Robolectric.setupService(OverlayService::class.java)
    private val activity = Robolectric.buildActivity(MainActivity::class.java)
    private val main = shadowOf(Looper.getMainLooper())
    private val worker = shadowOf(
        ReflectionHelpers.getStaticField<Handler>(ShizukuAutoScrollEngine::class.java, "workerHandler").looper,
    )
    private val actions = mutableListOf<Int>()
    private var accept: (MotionEvent) -> Boolean = { true }
    private lateinit var button: Button
    private lateinit var status: TextView

    @Before
    fun startScrolling() {
        worker.pause()
        ReadyShizuku.inject = { event ->
            actions += event.action
            accept(event)
        }
        ShadowSettings.setCanDrawOverlays(true)
        Settings.Secure.putString(
            overlay.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ComponentName(overlay, ScrollAccessibilityService::class.java).flattenToString(),
        )
        ScrollSettingsStore.acceptAccessibilityConsent(overlay)
        ReflectionHelpers.callInstanceMethod<Unit>(accessibility, "onServiceConnected")
        overlay.onStartCommand(Intent(OverlayService.ACTION_SHOW_OVERLAY), 0, 1)
        val controls = WindowInspector.getGlobalWindowViews().single()
        button = controls.findViewById(R.id.startStopButton)
        status = controls.findViewById(R.id.actionStatusText)
        activity.setup().get().findViewById<Button>(R.id.modeAutoScrollButton).performClick()
        main.runUntilEmpty()
        button.performClick()
        main.idle()
        assertTrue(ShizukuAutoScrollEngine.isRunning())
        assertEquals(overlay.getString(R.string.stop_button), button.text)
        assertEquals(overlay.getString(R.string.overlay_running, ScrollSpeed.DEFAULT_LEVEL), status.text)
    }

    @After
    fun closeServices() {
        ReadyShizuku.inject = { true }
        overlay.onDestroy()
        worker.unPause()
        accessibility.onDestroy()
        activity.close()
        main.runUntilEmpty()
    }

    @Test
    fun reusedPointerData_resetsPressureAndPositionAcrossTouches() {
        val samples = mutableListOf<List<Float>>()
        val stream = TouchStream {
            assertEquals(0, it.getPointerId(0))
            assertEquals(MotionEvent.TOOL_TYPE_FINGER, it.getToolType(0))
            samples += listOf(it.x, it.y, it.pressure, it.size)
            true
        }

        assertTrue(stream.startTouch(1f, 10f))
        assertTrue(stream.moveTouch(1f, 8f))
        assertTrue(stream.finishTouch())
        assertTrue(stream.startTouch(2f, 12f))
        assertTrue(stream.cancelTouch())

        assertEquals(
            listOf(
                listOf(1f, 10f, 1f, 1f),
                listOf(1f, 8f, 1f, 1f),
                listOf(1f, 8f, 0f, 1f),
                listOf(2f, 12f, 1f, 1f),
                listOf(2f, 12f, 0f, 1f),
            ),
            samples,
        )
    }

    @Test
    fun switchingToTouch_stopsAutoScrollAndClearsRunningStatus() {
        activity.get().findViewById<Button>(R.id.modeTouchButton).performClick()
        main.runUntilEmpty()

        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertFalse(accessibility.isAutoScrollRunning())
        assertEquals(overlay.getString(R.string.start_button), button.text)
        assertTrue(status.isShown)
        assertEquals(overlay.getString(R.string.overlay_stopped), status.text)
    }

    @Test
    fun switchingToTouch_releasesTheOriginalPointerAfterRejection() {
        val positions = mutableListOf<Triple<Long, Float, Float>>()
        accept = { event ->
            positions += Triple(event.downTime, event.x, event.y)
            event.action != ACTION_UP
        }
        worker.runOneTask()

        activity.get().findViewById<Button>(R.id.modeTouchButton).performClick()
        main.runUntilEmpty()
        worker.idle()

        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_UP, ACTION_CANCEL), actions)
        assertEquals(1, positions.distinct().size)
        assertTrue(shadowOf(accessibility).gesturesDispatched.isEmpty())
    }

    @Test
    fun switchingWithPendingCancellation_waitsForReleaseBeforeTouchModeCanStart() {
        accept = { false }
        button.performClick()
        activity.get().findViewById<Button>(R.id.modeTouchButton).performClick()
        main.runUntilEmpty()

        button.performClick()
        assertTrue(shadowOf(accessibility).gesturesDispatched.isEmpty())
        assertEquals(overlay.getString(R.string.overlay_injection_failed), status.text)

        accept = { true }
        button.performClick()
        assertEquals(ACTION_CANCEL, actions.last())
        assertEquals(1, shadowOf(accessibility).gesturesDispatched.size)
    }

    @Test
    fun disconnectionDuringScroll_cleansUpTheOriginalServiceEvenIfReleaseThrows() {
        accept = { event ->
            if (event.action == ACTION_UP) throw IllegalStateException("Rejected release")
            true
        }
        ReadyShizuku.connection.onServiceDisconnected(ComponentName("test", "input"))
        main.runUntilEmpty()
        worker.idle()

        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(listOf(ACTION_DOWN, ACTION_UP, ACTION_CANCEL), actions)
        button.performClick()
        assertTrue(ShizukuAutoScrollEngine.isRunning())
        assertEquals(ACTION_DOWN, actions.last())
    }

    @Test
    fun rejectedCancellation_blocksAnotherTouchUntilCleanupSucceeds() {
        accept = { false }
        button.performClick()
        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(listOf(ACTION_DOWN, ACTION_UP, ACTION_CANCEL), actions)

        button.performClick()
        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(listOf(ACTION_DOWN, ACTION_UP, ACTION_CANCEL, ACTION_CANCEL), actions)

        accept = { true }
        button.performClick()
        assertTrue(ShizukuAutoScrollEngine.isRunning())
        assertEquals(listOf(ACTION_CANCEL, ACTION_DOWN), actions.takeLast(2))
    }

    @Test
    fun rejectedFirstMove_cancelsWithoutATapOrAnotherFrame() {
        accept = { it.action == ACTION_CANCEL }
        worker.runOneTask()
        main.runUntilEmpty()
        worker.idle()

        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(listOf(ACTION_DOWN, ACTION_MOVE, ACTION_CANCEL), actions)
        assertEquals(overlay.getString(R.string.overlay_injection_failed), status.text)
    }

    @Test
    fun rejectedReleaseAtEndOfPath_doesNotStartAnotherTouch() {
        ShizukuAutoScrollEngine.stop()
        assertEquals(listOf(ACTION_DOWN, ACTION_UP), actions)
        ShizukuAutoScrollEngine.start(overlay, ScrollSpeed.MAX_LEVEL, 1f, 2f, 1f)
        accept = { it.action != ACTION_UP }
        worker.runOneTask()
        main.idle()

        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(listOf(ACTION_DOWN, ACTION_UP, ACTION_CANCEL), actions.drop(2))
    }

    @Test
    fun switchingWhileCollapsed_stopsBothModesUntilExplicitStart() {
        button.rootView.findViewById<Button>(R.id.hideButton).performClick()
        activity.get().findViewById<Button>(R.id.modeTouchButton).performClick()
        main.runUntilEmpty()
        assertFalse(ShizukuAutoScrollEngine.isRunning())
        WindowInspector.getGlobalWindowViews().single { it.id == R.id.bubbleLabel }.performClick()
        main.runUntilEmpty()
        assertEquals(overlay.getString(R.string.overlay_stopped), status.text)

        button.performClick()
        assertTrue(accessibility.isAutoScrollRunning())
        activity.get().findViewById<Button>(R.id.modeAutoScrollButton).performClick()
        main.runUntilEmpty()
        assertFalse(accessibility.isAutoScrollRunning())
        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(overlay.getString(R.string.overlay_stopped), status.text)
        assertEquals(overlay.getString(R.string.start_button), button.text)
    }

    @Test
    fun switchingAfterInterruption_doesNotShowAnAutoScrollErrorInTouchMode() {
        ShizukuAutoScrollEngine.stop()
        main.idle()
        assertEquals(overlay.getString(R.string.overlay_injection_failed), status.text)
        activity.get().findViewById<Button>(R.id.modeTouchButton).performClick()
        main.idle()
        assertEquals(overlay.getString(R.string.overlay_idle), status.text)
        assertEquals(overlay.getColor(R.color.status_ok), status.currentTextColor)
    }

    @Test
    fun interruptionDuringStopTap_doesNotRestartAutoScrollOnRelease() {
        val now = SystemClock.uptimeMillis()
        fun touch(action: Int) {
            val event = MotionEvent.obtain(now, now, action, 1f, 1f, 0)
            button.dispatchTouchEvent(event)
            event.recycle()
        }

        touch(MotionEvent.ACTION_DOWN)
        ShizukuAutoScrollEngine.stop()
        main.idle()
        touch(MotionEvent.ACTION_UP)
        main.idle()

        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(overlay.getString(R.string.overlay_injection_failed), status.text)
        button.performClick()
        main.idle()
        assertTrue(ShizukuAutoScrollEngine.isRunning())
        assertEquals(overlay.getString(R.string.stop_button), button.text)
    }

    @Test
    fun stopWhileInterruptionIsQueued_doesNotRestartAutoScroll() {
        ShizukuAutoScrollEngine.stop()
        button.performClick()
        main.idle()

        assertFalse(ShizukuAutoScrollEngine.isRunning())
        assertEquals(overlay.getString(R.string.start_button), button.text)
    }
}

@Implements(Shizuku::class, isInAndroidSdk = false)
class ReadyShizuku {
    companion object {
        var inject: (MotionEvent) -> Boolean = { true }
        lateinit var connection: ServiceConnection

        @JvmStatic @Implementation fun pingBinder() = true
        @JvmStatic @Implementation fun isPreV11() = false
        @JvmStatic @Implementation fun getVersion() = 13
        @JvmStatic @Implementation fun checkSelfPermission() = PackageManager.PERMISSION_GRANTED

        @JvmStatic
        @Implementation
        fun bindUserService(args: Shizuku.UserServiceArgs, connection: ServiceConnection) {
            this.connection = connection
            val input = object : IShizukuInputService.Stub() {
                private val stream = TouchStream { inject(it) }
                override fun startTouch(x: Float, y: Float) = stream.startTouch(x, y)
                override fun moveTouch(x: Float, y: Float) = stream.moveTouch(x, y)
                override fun finishTouch() = stream.finishTouch()
                override fun destroy() = Unit
            }
            connection.onServiceConnected(ComponentName("test", "input"), input)
        }
    }
}
