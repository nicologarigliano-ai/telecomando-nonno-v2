package com.nonno.telecomando

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val REQUEST_MEDIA_PROJECTION = 1001
    private lateinit var urlInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("telecomando_prefs", Context.MODE_PRIVATE)
        val savedUrl = prefs.getString("firebase_url", "") ?: ""

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val title = TextView(this).apply {
            text = "Telecomando Remoto TV Nonno"
            textSize = 22f
            setPadding(0, 0, 0, 24)
        }

        val label = TextView(this).apply {
            text = "URL Firebase Realtime Database (es. https://tuo-progetto-default-rtdb.firebaseio.com):"
            setPadding(0, 0, 0, 8)
        }

        urlInput = EditText(this).apply {
            setText(savedUrl)
            hint = "https://...firebaseio.com"
        }

        val btnSave = Button(this).apply {
            text = "1. Salva URL Firebase"
            setOnClickListener {
                val cleanUrl = urlInput.text.toString().trim().trimEnd('/')
                prefs.edit().putString("firebase_url", cleanUrl).apply()
                Toast.makeText(this@MainActivity, "URL salvato!", Toast.LENGTH_SHORT).show()
            }
        }

        val btnAccessibility = Button(this).apply {
            text = "2. Apri Impostazioni Accessibilita (Attiva Telecomando)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnStartStream = Button(this).apply {
            text = "3. Avvia Condivisione Schermo Live"
            setOnClickListener {
                val cleanUrl = urlInput.text.toString().trim().trimEnd('/')
                if (cleanUrl.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Inserisci prima l'URL Firebase!", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                prefs.edit().putString("firebase_url", cleanUrl).apply()
                val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(projectionManager.createScreenCaptureIntent(), REQUEST_MEDIA_PROJECTION)
            }
        }

        layout.addView(title)
        layout.addView(label)
        layout.addView(urlInput)
        layout.addView(btnSave)
        layout.addView(btnAccessibility)
        layout.addView(btnStartStream)
        setContentView(layout)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_MEDIA_PROJECTION && resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ScreenStreamService::class.java).apply {
                putExtra("RESULT_CODE", resultCode)
                putExtra("DATA", data)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            Toast.makeText(this, "Trasmissione schermo avviata!", Toast.LENGTH_SHORT).show()
        }
    }
}
