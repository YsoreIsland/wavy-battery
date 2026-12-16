package com.example.wavybattery

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

class WavyBatteryView(context: Context) : View(context) {

    private var batteryLevel: Int = 79
    private var isCharging: Boolean = false
    private var isScreenOn: Boolean = true

    private var wavePhase: Float = 0f
    private var waveMorph: Float = 0f

    // 你调试好的专属参数
    private val waveCount = 7
    private val maxAmplitudeDp = 0.85f
    private val strokeWidthDp = 2.3f

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(85, 255, 255, 255)
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Color.WHITE
    }

    private val wavePath = Path()

    private val phaseAnimator = ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply {
        duration = 1100L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            wavePhase = it.animatedValue as Float
            invalidate()
        }
    }

    private var morphAnimator: ValueAnimator? = null

    init {
        val strokePx = dpToPx(strokeWidthDp)
        trackPaint.strokeWidth = strokePx
        progressPaint.strokeWidth = strokePx
    }

    fun updateBattery(level: Int, charging: Boolean) {
        val chargingChanged = (this.isCharging != charging)
        this.batteryLevel = level.coerceIn(0, 100)
        this.isCharging = charging

        progressPaint.color = if (charging) resolveMd3ChargingColor() else Color.WHITE

        if (chargingChanged) {
            animateWaveMorph(target = if (charging) 1f else 0f)
        }
        syncPhaseAnimation()
        invalidate()
    }

    fun setScreenOn(screenOn: Boolean) {
        this.isScreenOn = screenOn
        syncPhaseAnimation()
    }

    private fun animateWaveMorph(target: Float) {
        morphAnimator?.cancel()
        morphAnimator = ValueAnimator.ofFloat(waveMorph, target).apply {
            duration = 380L
            addUpdateListener {
                waveMorph = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun syncPhaseAnimation() {
        val shouldRun = isCharging && isScreenOn
        if (shouldRun && !phaseAnimator.isRunning) {
            phaseAnimator.start()
        } else if (!shouldRun && phaseAnimator.isRunning) {
            phaseAnimator.cancel()
        }
    }

    private fun resolveMd3ChargingColor(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getColor(android.R.color.system_accent1_200)
        } else {
            Color.parseColor("#A8DAB5")
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val strokePx = progressPaint.strokeWidth
        val maxAmpPx = dpToPx(maxAmplitudeDp)
        val baseRadius = (min(width, height) / 2f) - strokePx - maxAmpPx
        if (baseRadius <= 0f) return

        canvas.drawCircle(cx, cy, baseRadius, trackPaint)
        if (batteryLevel <= 0) return

        val sweepRad = (2.0 * PI * (batteryLevel / 100.0)).toFloat()
        val startRad = (-PI / 2.0).toFloat()
        val currentAmp = maxAmpPx * waveMorph
        val steps = 96

        wavePath.reset()
        for (i in 0..steps) {
            val fraction = i.toFloat() / steps
            val theta = startRad + sweepRad * fraction
            val r = baseRadius + currentAmp * sin(waveCount * theta - wavePhase)
            val x = cx + r * cos(theta)
            val y = cy + r * sin(theta)
            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
        }
        canvas.drawPath(wavePath, progressPaint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        phaseAnimator.cancel()
        morphAnimator?.cancel()
    }

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)
}

class BatteryOverlayService : Service() {

    companion object {
        const val ACTION_UPDATE_LAYOUT = "com.example.wavybattery.UPDATE_LAYOUT"
        const val PREFS_NAME = "wavy_battery_prefs"
        const val KEY_SIZE_DP = "size_dp"
        const val KEY_RIGHT_DP = "right_dp"
        const val KEY_TOP_DP = "top_dp"
    }

    private lateinit var windowManager: WindowManager
    private lateinit var batteryView: WavyBatteryView
    private lateinit var layoutParams: WindowManager.LayoutParams

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val pct = if (level >= 0 && scale > 0) (level * 100) / scale else 0
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                    batteryView.updateBattery(pct, charging)
                }
                Intent.ACTION_SCREEN_ON -> batteryView.setScreenOn(true)
                Intent.ACTION_SCREEN_OFF -> batteryView.setScreenOn(false)
                ACTION_UPDATE_LAYOUT -> applySavedLayout()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startSilentForeground()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        batteryView = WavyBatteryView(this)

        layoutParams = WindowManager.LayoutParams(
            dpToPx(20f).toInt(),
            dpToPx(20f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }

        loadLayoutIntoParams()
        windowManager.addView(batteryView, layoutParams)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(ACTION_UPDATE_LAYOUT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(systemReceiver, filter)
        }
    }

    private fun loadLayoutIntoParams() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val sizePx = dpToPx(prefs.getFloat(KEY_SIZE_DP, 20f)).toInt()
        layoutParams.width = sizePx
        layoutParams.height = sizePx
        layoutParams.x = dpToPx(prefs.getFloat(KEY_RIGHT_DP, 46f)).toInt()
        layoutParams.y = dpToPx(prefs.getFloat(KEY_TOP_DP, 12f)).toInt()
    }

    private fun applySavedLayout() {
        loadLayoutIntoParams()
        windowManager.updateViewLayout(batteryView, layoutParams)
    }

    private fun startSilentForeground() {
        val channelId = "wavy_battery_overlay"
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            channelId,
            "MD3 波浪电池状态栏",
            NotificationManager.IMPORTANCE_MIN
        ).apply { setShowBadge(false) }
        nm.createNotificationChannel(channel)

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("波浪电池运行中")
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1001, notification)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(systemReceiver)
        windowManager.removeView(batteryView)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)
}
