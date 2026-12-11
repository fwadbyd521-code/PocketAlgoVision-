package com.pocketalgo.vision

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OverlayScannerService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var layoutParams: WindowManager.LayoutParams

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val handler = Handler(Looper.getMainLooper())
    private var isMinimized = false
    private var scanWidth = 540
    private var scanHeight = 960
    private var lastSavedSignal = "WAIT"
    private var signalLockUntil = 0L
    private var tts: TextToSpeech? = null

    private val scanRunnable = object : Runnable {
        override fun run() {
            captureAndAnalyze(false) // false = ليس مسحاً يدوياً
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        setupOverlay()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.setLanguage(Locale("ar"))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("RESULT_DATA", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("RESULT_DATA")
        }

        if (resultCode == Activity.RESULT_OK && resultData != null && mediaProjection == null) {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mpm.getMediaProjection(resultCode, resultData)
            mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    super.onStop()
                    handler.removeCallbacks(scanRunnable)
                    stopSelf()
                }
            }, handler)
            setupVirtualDisplay()
            handler.post(scanRunnable)
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "pocket_vision_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "Pocket Algo Vision", NotificationManager.IMPORTANCE_LOW)
            nm.createNotificationChannel(ch)
        }
        val notif: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Pocket Algo Vision")
            .setContentText("الماسح يعمل...")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1001, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1001, notif)
        }
    }

    private fun setupOverlay() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_hud, null)

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 50
            y = 250
        }

        windowManager.addView(overlayView, layoutParams)

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        overlayView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    layoutParams.x = initialX + (event.rawX - initialTouchX).toInt()
                    layoutParams.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(overlayView, layoutParams)
                    true
                }
                else -> false
            }
        }

        val body = overlayView.findViewById<View>(R.id.hudBody)
        val regime = overlayView.findViewById<TextView>(R.id.tvRegime)
        val mtf = overlayView.findViewById<TextView>(R.id.tvMtf)
        val scanResult = overlayView.findViewById<TextView>(R.id.tvScanResult)
        
        overlayView.findViewById<TextView>(R.id.btnMin).setOnClickListener {
            isMinimized = !isMinimized
            body.visibility = if (isMinimized) View.GONE else View.VISIBLE
            regime.visibility = if (isMinimized) View.GONE else View.VISIBLE
            mtf.visibility = if (isMinimized) View.GONE else View.VISIBLE
            if (isMinimized) scanResult.visibility = View.GONE
        }
        
        overlayView.findViewById<TextView>(R.id.btnClose).setOnClickListener {
            stopSelf()
        }

        // 🛑 زر المسح اليدوي (يعرض نتيجة البكسلات فوراً)
        overlayView.findViewById<TextView>(R.id.btnScanNow).setOnClickListener {
            handler.removeCallbacks(scanRunnable) 
            captureAndAnalyze(true) // true = مسح يدوي
            handler.postDelayed(scanRunnable, 3000) 
        }
    }

    private fun setupVirtualDisplay() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        scanWidth = (metrics.widthPixels / 2).coerceAtLeast(360)
        scanHeight = (metrics.heightPixels / 2).coerceAtLeast(640)

        imageReader = ImageReader.newInstance(scanWidth, scanHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "PocketVisionCapture",
            scanWidth,
            scanHeight,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    private fun captureAndAnalyze(isManualScan: Boolean) {
        val image = imageReader?.acquireLatestImage() ?: return
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * scanWidth
            val bmp = Bitmap.createBitmap(scanWidth + rowPadding / pixelStride, scanHeight, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(bmp, 0, 0, scanWidth, scanHeight)
            bmp.recycle()

            // إذا كان مسحاً يدوياً، نقوم بعد البكسلات وعرضها للمستخدم
            if (isManualScan) {
                val scanRes = performPixelCount(cropped)
                val tvScanResult = overlayView.findViewById<TextView>(R.id.tvScanResult)
                tvScanResult.text = scanRes
                tvScanResult.visibility = View.VISIBLE
                Toast.makeText(this, "تم المسح: $scanRes", Toast.LENGTH_SHORT).show()
            }

            val res = ChartOpticalAnalyzer.analyzeBitmap(cropped)
            cropped.recycle()

            val tvScore = overlayView.findViewById<TextView>(R.id.tvScore)
            val progressScore = overlayView.findViewById<ProgressBar>(R.id.progressScore)
            val tvRegime = overlayView.findViewById<TextView>(R.id.tvRegime)
            val tvMtf = overlayView.findViewById<TextView>(R.id.tvMtf)
            val pill = overlayView.findViewById<TextView>(R.id.tvSignalPill)

            tvScore.text = res.score.toString()
            overlayView.findViewById<TextView>(R.id.tvCandlesInfo).text = "M1 • ${res.candleCount} شمعة"
            overlayView.findViewById<TextView>(R.id.tvBreakdown).text = res.breakdown
            progressScore.progress = res.score

            // تحديث نظام السوق و MTF
            tvRegime.text = "نظام السوق: ${res.marketRegime}"
            if (res.marketRegime.contains("صاعد")) tvRegime.setTextColor(Color.parseColor("#10B981"))
            else if (res.marketRegime.contains("هابط")) tvRegime.setTextColor(Color.parseColor("#EF4444"))
            else tvRegime.setTextColor(Color.parseColor("#FBBF24"))

            tvMtf.text = "MTF: ${res.mtfStatus}"
            if (res.mtfStatus.contains("توافق")) tvMtf.setTextColor(Color.parseColor("#10B981"))
            else tvMtf.setTextColor(Color.parseColor("#FBBF24"))

            val warning = overlayView.findViewById<TextView>(R.id.tvConflictWarning)
            if (res.isConflict) {
                warning.text = "⚠️ تضارب! تم رفض الإشارة"
                warning.visibility = View.VISIBLE
            } else {
                warning.visibility = View.GONE
            }

            when (res.direction) {
                "CALL" -> { pill.text = "▲ CALL"; pill.setBackgroundResource(R.drawable.bg_pill_call) }
                "PUT" -> { pill.text = "▼ PUT"; pill.setBackgroundResource(R.drawable.bg_pill_put) }
                else -> { pill.text = "⏳ WAIT"; pill.setBackgroundResource(R.drawable.bg_pill_wait) }
            }

            val currentTime = System.currentTimeMillis()
            if (res.direction != "WAIT" && currentTime > signalLockUntil) {
                if (res.direction != lastSavedSignal) {
                    lastSavedSignal = res.direction
                    signalLockUntil = currentTime + 15000
                    saveSignalToLog(res.direction, res.score, res.breakdown)
                    val textToSpeak = if (res.direction == "CALL") "شراء، توافق صاعد" else "بيع، توافق هابط"
                    tts?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, null, "SignalTTS")
                }
            } else if (res.direction == "WAIT") {
                lastSavedSignal = "WAIT"
            }

        } catch (_: Exception) {
        } finally {
            image.close()
        }
    }

    // دالة عد البكسلات الخاصة بالمسح اليدوي
    private fun performPixelCount(bmp: Bitmap): String {
        var green = 0; var red = 0
        val w = bmp.width; val h = bmp.height
        for (x in 0 until w step 10) {
            for (y in 0 until h step 10) {
                val px = bmp.getPixel(x, y)
                val r = Color.red(px); val g = Color.green(px); val b = Color.blue(px)
                if (g > r + 15 && g > b + 10 && g > 50) green++
                else if (r > g + 15 && r > b + 10 && r > 50) red++
            }
        }
        val total = green + red
        if (total == 0) return "لا توجد شموع واضحة"
        val gPct = (green.toFloat() / total * 100).toInt()
        val rPct = (red.toFloat() / total * 100).toInt()
        return "🟢 أخضر: $gPct% | 🔴 أحمر: $rPct%"
    }

    private fun saveSignalToLog(direction: String, score: Int, breakdown: String) {
        val prefs = getSharedPreferences("TradeLog", Context.MODE_PRIVATE)
        val currentLog = prefs.getString("logs", "") ?: ""
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val newEntry = "$time | $direction | Score: $score%\n$breakdown\n---\n"
        val lines = currentLog.split("---\n").filter { it.isNotBlank() }
        val updatedLog = (lines + newEntry).takeLast(5).joinToString("---\n")
        prefs.edit().putString("logs", updatedLog).apply()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(scanRunnable)
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        if (::overlayView.isInitialized) {
            try { windowManager.removeView(overlayView) } catch (_: Exception) {}
        }
        tts?.stop()
        tts?.shutdown()
    }
}
