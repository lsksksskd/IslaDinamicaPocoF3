package com.poco.isladinamica

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)

        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "Permiso activo", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnNotificationAccess).setOnClickListener {
            Toast.makeText(this, "Activa 'Isla Dinámica F3' en la lista", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            Toast.makeText(this, "Activa 'Isla Dinámica F3' en Apps descargadas", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnBluetooth).setOnClickListener {
            val perms = mutableListOf(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
        }

        val switchHide = findViewById<Switch>(R.id.switchHideSystem)
        switchHide.isChecked = prefs.getBoolean("hide_system_notifs", true)
        switchHide.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("hide_system_notifs", isChecked).apply()
        }

        val switchGlass = findViewById<Switch>(R.id.switchLiquidGlass)
        switchGlass.isChecked = prefs.getBoolean("liquid_glass", true)
        switchGlass.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("liquid_glass", isChecked).apply()
            DynamicIslandService.instance?.applyThemeStyle()
        }

        val switchDuo = findViewById<Switch>(R.id.switchDuoRight)
        switchDuo.isChecked = prefs.getBoolean("duo_right", false)
        switchDuo.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("duo_right", isChecked).apply()
            DynamicIslandService.instance?.applyLayoutPosition()
        }

        val tvPosY = findViewById<TextView>(R.id.tvPosY)
        val seekPosY = findViewById<SeekBar>(R.id.seekPosY)
        val savedY = prefs.getInt("pos_y", 22)
        seekPosY.progress = savedY
        tvPosY.text = "Posición Vertical (Y): $savedY px"

        seekPosY.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvPosY.text = "Posición Vertical (Y): $progress px"
                prefs.edit().putInt("pos_y", progress).apply()
                DynamicIslandService.instance?.applyLayoutPosition()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }
}
