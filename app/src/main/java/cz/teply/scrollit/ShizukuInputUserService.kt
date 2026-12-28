package cz.teply.scrollit

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.InputEvent
import android.view.InputDevice
import android.view.MotionEvent
import androidx.annotation.Keep
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlin.system.exitProcess

class ShizukuInputUserService : IShizukuInputService.Stub {
    constructor()

    @Keep
    constructor(@Suppress("UNUSED_PARAMETER") context: Context)

    private val injector by lazy { TouchStream(InputEventInjector()::inject) }

    override fun startTouch(x: Float, y: Float): Boolean =
        runCatching { injector.startTouch(x, y) }.getOrDefault(false)

    override fun moveTouch(x: Float, y: Float): Boolean =
        runCatching { injector.moveTouch(x, y) }.getOrDefault(false)

    override fun finishTouch(): Boolean =
        runCatching { injector.finishTouch() }.getOrDefault(false)

    override fun destroy() {
        runCatching { injector.cancelTouch() }
        exitProcess(0)
    }
}

private class InputEventInjector {
    private val inputManager: Any
    private val injectInputEvent: java.lang.reflect.Method

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/hardware/input/")
        }
        val className = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            "android.hardware.input.InputManagerGlobal"
        } else {
            "android.hardware.input.InputManager"
        }
        val inputManagerClass = Class.forName(className)
        inputManager = requireNotNull(
            inputManagerClass.getDeclaredMethod("getInstance").invoke(null),
        )
        injectInputEvent = inputManagerClass.getDeclaredMethod(
            "injectInputEvent",
            InputEvent::class.java,
            Int::class.javaPrimitiveType,
        )
    }

    fun inject(event: MotionEvent): Boolean =
        injectInputEvent.invoke(inputManager, event, INJECT_INPUT_EVENT_MODE_WAIT_FOR_RESULT) as Boolean

    private companion object {
        const val INJECT_INPUT_EVENT_MODE_WAIT_FOR_RESULT = 1
    }
}

internal class TouchStream(private val inject: (MotionEvent) -> Boolean) {
    private var releaseAction: Int? = null
    private var touchDownTime = 0L
    private var touchX = 0f
    private var touchY = 0f
    // Stream methods are synchronized. MotionEvent.obtain copies these values into each event.
    private val properties = arrayOf(MotionEvent.PointerProperties().apply {
        id = 0
        toolType = MotionEvent.TOOL_TYPE_FINGER
    })
    private val coordinates = arrayOf(MotionEvent.PointerCoords().apply { size = 1f })

    @Synchronized
    fun startTouch(x: Float, y: Float): Boolean {
        if (!cancelTouch()) {
            return false
        }
        touchDownTime = SystemClock.uptimeMillis()
        val injected = injectTouch(MotionEvent.ACTION_DOWN, x, y)
        if (injected) {
            releaseAction = MotionEvent.ACTION_UP
            touchX = x
            touchY = y
        }
        return injected
    }

    @Synchronized
    fun moveTouch(x: Float, y: Float): Boolean {
        if (releaseAction != MotionEvent.ACTION_UP) {
            return false
        }
        // A failed first move must not turn a stationary touch into a tap.
        releaseAction = MotionEvent.ACTION_CANCEL
        val injected = injectTouch(MotionEvent.ACTION_MOVE, x, y)
        if (injected) {
            releaseAction = MotionEvent.ACTION_UP
            touchX = x
            touchY = y
        }
        return injected
    }

    @Synchronized
    fun cancelTouch(): Boolean {
        if (releaseAction == null) return true
        releaseAction = MotionEvent.ACTION_CANCEL
        return finishTouch()
    }

    @Synchronized
    fun finishTouch(): Boolean {
        val action = releaseAction ?: return true
        // After a rejected or throwing UP, only cancel this same pointer.
        releaseAction = MotionEvent.ACTION_CANCEL
        if (!injectTouch(action, touchX, touchY)) return false
        releaseAction = null
        return true
    }

    private fun injectTouch(action: Int, x: Float, y: Float): Boolean {
        coordinates[0].apply {
            this.x = x
            this.y = y
            pressure = if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) 0f else 1f
        }
        val event = MotionEvent.obtain(
            touchDownTime,
            SystemClock.uptimeMillis(),
            action,
            1,
            properties,
            coordinates,
            0,
            0,
            1f,
            1f,
            -1,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )

        return try {
            inject(event)
        } finally {
            event.recycle()
        }
    }
}
