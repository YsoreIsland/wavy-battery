package com.example.wavybattery

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(BatteryOverlayService.PREFS_NAME, MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111318"))
            setPadding(56, 120, 56, 56)
        }

        val title = TextView(this).apply {
            text = "MD3 波浪圆环电池"
            textSize = 22f
            setTextColor(Color.WHITE)
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "参数：7 波峰 / 0.85dp 振幅 / 2.3dp 线宽 / 1100ms 周期"
            textSize = 13f
            setTextColor(Color.parseColor("#9AA3B2"))
            setPadding(0, 12, 0, 48)
        }
        root.addView(subtitle)

        val btnStart = Button(this).apply {
            text = "启动状态栏波浪电池"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "请先授予悬浮窗权限", Toast.LENGTH_SHORT).show()
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } else {
                    startForegroundService(Intent(this@MainActivity, BatteryOverlayService::class.java))
                    Toast.makeText(this@MainActivity, "已启动，可在下方实时微调位置", Toast.LENGTH_SHORT).show()
                }
            }
        }
        root.addView(btnStart)

        val btnStop = Button(this).apply {
            text = "停止服务"
            setOnClickListener {
                stopService(Intent(this@MainActivity, BatteryOverlayService::class.java))
                Toast.makeText(this@MainActivity, "已停止", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(btnStop)

        fun addSlider(label: String, key: String, defaultVal: Float, maxVal: Int) {
            val current = prefs.getFloat(key, defaultVal)
            val tv = TextView(this).apply {
                text = "$label：${current.toInt()} dp"
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(0, 36, 0, 8)
            }
            val bar = SeekBar(this).apply {
                max = maxVal
                progress = current.toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        tv.text = "$label：$p dp"
                        prefs.edit().putFloat(key, p.toFloat()).apply()
                        sendBroadcast(Intent(BatteryOverlayService.ACTION_UPDATE_LAYOUT).setPackage(packageName))
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }
            root.addView(tv)
            root.addView(bar)
        }

        addSlider("图标尺寸", BatteryOverlayService.KEY_SIZE_DP, 20f, 36)
        addSlider("距右边缘（对齐百分比左侧）", BatteryOverlayService.KEY_RIGHT_DP, 46f, 120)
        addSlider("距屏幕顶部（对齐状态栏高度）", BatteryOverlayService.KEY_TOP_DP, 12f, 60)

        setContentView(root)
    }
}
