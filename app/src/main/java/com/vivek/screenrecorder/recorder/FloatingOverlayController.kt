package com.vivek.screenrecorder.recorder

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.vivek.screenrecorder.R
import com.vivek.screenrecorder.model.RecordingStatus
import kotlin.math.abs

class FloatingOverlayController(
    private val context: Context,
    private val onPauseResumeClick: () -> Unit,
    private val onStopClick: () -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootView: LinearLayout? = null
    private var pillBackground: GradientDrawable? = null
    private var statusDot: View? = null
    private var dotLayoutParams: LinearLayout.LayoutParams? = null
    private var timerText: TextView? = null
    private var pauseResumeButton: ImageButton? = null
    private var stopButton: ImageButton? = null
    private var collapseButton: ImageButton? = null
    private var controlsContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var isMinimized = false
    private var dockedOnRight = true
    private var cornerRadiusPx = 0f
    private var density = 1f
    private var lastRenderedStatus: RecordingStatus? = null
    private var lastFormattedTime: String? = null

    private val autoMinimizeRunnable = Runnable {
        if (!isMinimized && canAutoMinimize(lastRenderedStatus)) {
            setMinimized(minimized = true)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (rootView != null || !Settings.canDrawOverlays(context)) return

        density = context.resources.displayMetrics.density
        cornerRadiusPx = dp(28).toFloat()

        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx
            setColor(COLOR_PILL_BG)
            setStroke(dp(1), COLOR_PILL_STROKE)
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            setPadding(dp(12), dp(8), dp(10), dp(8))
            elevation = dp(8).toFloat()
        }

        val dotLp = LinearLayout.LayoutParams(dp(10), dp(10)).apply {
            marginEnd = dp(8)
        }
        val dot = View(context).apply {
            layoutParams = dotLp
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_RECORDING)
            }
        }

        val label = TextView(context).apply {
            text = DEFAULT_TIMER_TEXT
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(6)
            }
        }

        val actionGroup = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val pauseBtn = ImageButton(context).apply {
            setImageResource(R.drawable.ic_overlay_pause)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Pause or Resume"
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener {
                onPauseResumeClick()
                scheduleAutoMinimize()
            }
        }

        val stopBtn = ImageButton(context).apply {
            setImageResource(R.drawable.ic_overlay_stop)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Stop Recording"
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener { onStopClick() }
        }

        val collapseBtn = ImageButton(context).apply {
            setImageResource(R.drawable.ic_overlay_collapse)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Minimize Controls"
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(34))
            setOnClickListener { setMinimized(minimized = true) }
        }

        actionGroup.addView(pauseBtn)
        actionGroup.addView(stopBtn)

        container.addView(dot)
        container.addView(label)
        container.addView(actionGroup)
        container.addView(collapseBtn)

        val (screenWidth, _) = getScreenBounds()
        container.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val initialX = (screenWidth - container.measuredWidth - dp(12)).coerceAtLeast(0)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = dp(140)
        }

        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        var startX = 0
        var startY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var dragging = false

        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelAutoMinimize()
                    startX = params.x
                    startY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        dragging = true
                    }
                    if (dragging) {
                        val (w, h) = getScreenBounds()
                        val viewW = container.width.takeIf { it > 0 } ?: container.measuredWidth
                        val viewH = container.height.takeIf { it > 0 } ?: container.measuredHeight
                        params.x = (startX + dx).coerceIn(0, (w - viewW).coerceAtLeast(0))
                        params.y = (startY + dy).coerceIn(0, (h - viewH).coerceAtLeast(0))
                        runCatching { windowManager.updateViewLayout(container, params) }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        updateDockedSideFromPosition()
                        if (isMinimized) {
                            snapToEdge()
                        } else {
                            scheduleAutoMinimize()
                        }
                    } else if (isMinimized) {
                        setMinimized(minimized = false)
                        scheduleAutoMinimize()
                    } else {
                        scheduleAutoMinimize()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (!isMinimized) {
                        scheduleAutoMinimize()
                    }
                    true
                }

                else -> false
            }
        }

        runCatching {
            windowManager.addView(container, params)
            rootView = container
            pillBackground = pillBg
            statusDot = dot
            dotLayoutParams = dotLp
            timerText = label
            pauseResumeButton = pauseBtn
            stopButton = stopBtn
            collapseButton = collapseBtn
            controlsContainer = actionGroup
            layoutParams = params
            dockedOnRight = true
        }
    }

    fun updateState(status: RecordingStatus, elapsedMillis: Long) {
        val statusChanged = lastRenderedStatus != status
        if (statusChanged) {
            lastRenderedStatus = status
            val dotBg = statusDot?.background as? GradientDrawable
            when (status) {
                is RecordingStatus.Countdown -> {
                    dotBg?.setColor(COLOR_COUNTDOWN)
                    pauseResumeButton?.visibility = View.GONE
                    stopButton?.visibility = View.VISIBLE
                    cancelAutoMinimize()
                    if (isMinimized) {
                        setMinimized(minimized = false)
                    }
                }

                RecordingStatus.Recording -> {
                    dotBg?.setColor(COLOR_RECORDING)
                    pauseResumeButton?.visibility = View.VISIBLE
                    pauseResumeButton?.setImageResource(R.drawable.ic_overlay_pause)
                    stopButton?.visibility = View.VISIBLE
                    if (!isMinimized) {
                        scheduleAutoMinimize()
                    }
                }

                RecordingStatus.Paused -> {
                    dotBg?.setColor(COLOR_PAUSED)
                    pauseResumeButton?.visibility = View.VISIBLE
                    pauseResumeButton?.setImageResource(R.drawable.ic_overlay_play)
                    stopButton?.visibility = View.VISIBLE
                    if (!isMinimized) {
                        scheduleAutoMinimize()
                    }
                }

                RecordingStatus.Saving -> {
                    dotBg?.setColor(COLOR_SAVING)
                    pauseResumeButton?.visibility = View.GONE
                    stopButton?.visibility = View.GONE
                    cancelAutoMinimize()
                    if (isMinimized) {
                        setMinimized(minimized = false)
                    }
                }

                else -> Unit
            }
        }

        val nextLabel = when (status) {
            is RecordingStatus.Countdown -> "${status.remainingSeconds}s"
            RecordingStatus.Recording, RecordingStatus.Paused -> formatDuration(elapsedMillis)
            RecordingStatus.Saving -> SAVING_TEXT
            else -> return
        }

        if (nextLabel != lastFormattedTime) {
            lastFormattedTime = nextLabel
            if (!isMinimized) {
                timerText?.text = nextLabel
            }
        }
    }

    fun hide() {
        cancelAutoMinimize()
        val view = rootView ?: return
        runCatching { windowManager.removeView(view) }
        rootView = null
        pillBackground = null
        statusDot = null
        dotLayoutParams = null
        timerText = null
        pauseResumeButton = null
        stopButton = null
        collapseButton = null
        controlsContainer = null
        layoutParams = null
        isMinimized = false
        lastRenderedStatus = null
        lastFormattedTime = null
    }

    private fun setMinimized(minimized: Boolean) {
        val view = rootView ?: return
        val params = layoutParams ?: return
        if (isMinimized == minimized) return

        if (minimized) {
            updateDockedSideFromPosition()
            cancelAutoMinimize()
        }

        isMinimized = minimized

        if (minimized) {
            timerText?.visibility = View.GONE
            controlsContainer?.visibility = View.GONE
            collapseButton?.visibility = View.GONE
            dotLayoutParams?.marginEnd = 0
            statusDot?.layoutParams = dotLayoutParams
            view.setPadding(dp(10), dp(14), dp(10), dp(14))
            view.alpha = MINIMIZED_ALPHA
            val r = cornerRadiusPx
            pillBackground?.cornerRadii = if (dockedOnRight) {
                floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
            } else {
                floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
            }
        } else {
            timerText?.visibility = View.VISIBLE
            controlsContainer?.visibility = View.VISIBLE
            collapseButton?.visibility = View.VISIBLE
            dotLayoutParams?.marginEnd = dp(8)
            statusDot?.layoutParams = dotLayoutParams
            lastFormattedTime?.let { timerText?.text = it }
            view.setPadding(dp(12), dp(8), dp(10), dp(8))
            view.alpha = 1f
            pillBackground?.cornerRadius = cornerRadiusPx
        }

        view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val (screenWidth, screenHeight) = getScreenBounds()
        val targetWidth = view.measuredWidth
        val targetHeight = view.measuredHeight

        params.x = if (minimized) {
            if (dockedOnRight) (screenWidth - targetWidth).coerceAtLeast(0) else 0
        } else {
            if (dockedOnRight) {
                (screenWidth - targetWidth - dp(12)).coerceAtLeast(0)
            } else {
                dp(12)
            }
        }
        params.y = params.y.coerceIn(0, (screenHeight - targetHeight).coerceAtLeast(0))

        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun updateDockedSideFromPosition() {
        val view = rootView ?: return
        val params = layoutParams ?: return
        val (screenWidth, _) = getScreenBounds()
        val width = view.width.takeIf { it > 0 } ?: view.measuredWidth
        dockedOnRight = (params.x + width / 2) >= (screenWidth / 2)
    }

    private fun snapToEdge() {
        val view = rootView ?: return
        val params = layoutParams ?: return
        val (screenWidth, screenHeight) = getScreenBounds()
        val width = view.width.takeIf { it > 0 } ?: view.measuredWidth
        val height = view.height.takeIf { it > 0 } ?: view.measuredHeight
        val r = cornerRadiusPx
        pillBackground?.cornerRadii = if (dockedOnRight) {
            floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        } else {
            floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
        }
        params.x = if (dockedOnRight) (screenWidth - width).coerceAtLeast(0) else 0
        params.y = params.y.coerceIn(0, (screenHeight - height).coerceAtLeast(0))
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun scheduleAutoMinimize() {
        cancelAutoMinimize()
        if (canAutoMinimize(lastRenderedStatus)) {
            mainHandler.postDelayed(autoMinimizeRunnable, AUTO_MINIMIZE_DELAY_MS)
        }
    }

    private fun cancelAutoMinimize() {
        mainHandler.removeCallbacks(autoMinimizeRunnable)
    }

    private fun canAutoMinimize(status: RecordingStatus?): Boolean {
        return status == RecordingStatus.Recording || status == RecordingStatus.Paused
    }

    private fun getScreenBounds(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
    }

    companion object {
        private const val AUTO_MINIMIZE_DELAY_MS = 3000L
        private const val MINIMIZED_ALPHA = 0.45f
        private const val DEFAULT_TIMER_TEXT = "00:00"
        private const val SAVING_TEXT = "Saving"

        private const val COLOR_PILL_BG = 0xE61A1D24.toInt()
        private const val COLOR_PILL_STROKE = 0x44FFFFFF
        private const val COLOR_COUNTDOWN = 0xFF42A5F5.toInt()
        private const val COLOR_RECORDING = 0xFFFF4444.toInt()
        private const val COLOR_PAUSED = 0xFFFFB300.toInt()
        private const val COLOR_SAVING = 0xFF66BB6A.toInt()
    }
}
