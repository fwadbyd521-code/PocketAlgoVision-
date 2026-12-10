package com.pocketalgo.vision

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var switchVoice: Switch
    private lateinit var switchStrict: Switch
    private lateinit var tvTradeLog: TextView

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svcIntent = Intent(this, OverlayScannerService::class.java).apply {
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("RESULT_DATA", result.data)
            }
            ContextCompat.startForegroundService(this, svcIntent)
            tvStatus.text = "الماسح يعمل الآن! افتح منصة التداول."
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "يجب السماح بالتقاط الشاشة لبدء التحليل", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        switchVoice = findViewById(R.id.switchVoice)
        switchStrict = findViewById(R.id.switchStrict)
        tvTradeLog = findViewById(R.id.tvTradeLog)

        // تحميل الإعدادات المحفوظة
        val prefs = getSharedPreferences("AppSettings", Context.MODE_PRIVATE)
        switchVoice.isChecked = prefs.getBoolean("voice_enabled", true)
        switchStrict.isChecked = prefs.getBoolean("strict_mode", true)

        // حفظ الإعدادات عند التغيير
        switchVoice.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("voice_enabled", isChecked).apply()
        }

        switchStrict.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("strict_mode", isChecked).apply()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        findViewById<Button>(R.id.btnOverlayPerm).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                startActivity(intent)
            } else {
                Toast.makeText(this, "صلاحية الظهور مفعّلة بالفعل", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnStartScan).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "يرجى منح صلاحية الظهور أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            captureLauncher.launch(mpm.createScreenCaptureIntent())
        }

        findViewById<Button>(R.id.btnStopScan).setOnClickListener {
            stopService(Intent(this, OverlayScannerService::class.java))
            tvStatus.text = "تم إيقاف الماسح."
        }

        // قراءة سجل الإشارات
        val logPrefs = getSharedPreferences("TradeLog", Context.MODE_PRIVATE)
        val logText = logPrefs.getString("logs", "لا توجد إشارات مسجلة بعد...")
        tvTradeLog.text = logText
    }

    override fun onResume() {
        super.onResume()
        // تحديث السجل تلقائياً عند العودة للتطبيق
        val logPrefs = getSharedPreferences("TradeLog", Context.MODE_PRIVATE)
        val logText = logPrefs.getString("logs", "لا توجد إشارات مسجلة بعد...")
        tvTradeLog.text = logText
    }
}
