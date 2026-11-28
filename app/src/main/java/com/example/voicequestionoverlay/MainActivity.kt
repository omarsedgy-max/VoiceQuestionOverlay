package com.example.voicequestionoverlay

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val requestAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                checkOverlayAndStart()
            } else {
                Toast.makeText(this, "يجب السماح بصلاحية المايكروفون", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Voice Question Overlay"
            textSize = 22f
        }

        val btnStart = Button(this).apply {
            text = "تشغيل الشريط العائم"
            setOnClickListener {
                ensurePermissionsAndStart()
            }
        }

        val btnStop = Button(this).apply {
            text = "إيقاف الشريط العائم"
            setOnClickListener {
                stopService(Intent(this@MainActivity, OverlayService::class.java))
            }
        }

        root.addView(title)
        root.addView(btnStart)
        root.addView(btnStop)
        setContentView(root)
    }

    private fun ensurePermissionsAndStart() {
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasMic) {
            requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }

        checkOverlayAndStart()
    }

    private fun checkOverlayAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            Toast.makeText(this, "فعّل الظهور فوق التطبيقات ثم اضغط تشغيل", Toast.LENGTH_LONG).show()
            return
        }

        startService(Intent(this, OverlayService::class.java))
        finish()
    }
}
