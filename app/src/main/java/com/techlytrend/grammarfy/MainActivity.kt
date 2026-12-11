package com.techlytrend.grammarfy

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("grammarfy_prefs", Context.MODE_PRIVATE)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val gap = (10 * resources.displayMetrics.density).toInt()

        val root = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0F172A")) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(this).apply {
            text = "✨ Grammarfy by TechlyTrend.com"
            textSize = 20f
            setTextColor(Color.parseColor("#4ADE80"))
            setPadding(0, 0, 0, gap)
        }
        col.addView(title)

        val btnOverlay = Button(this).apply {
            text = "1. Enable Floating Icon Permission"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        val btnAccess = Button(this).apply {
            text = "2. Enable Grammarfy Accessibility Service"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        col.addView(btnOverlay)
        col.addView(btnAccess)

        val lblProvider = TextView(this).apply {
            text = "Primary AI Provider:"
            setTextColor(Color.LTGRAY)
            setPadding(0, gap, 0, 4)
        }
        col.addView(lblProvider)

        val providers = arrayOf("groq", "gemini", "openai", "claude")
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, providers)
            setSelection(providers.indexOf(prefs.getString("primary", "groq")).coerceAtLeast(0))
        }
        col.addView(spinner)

        fun addKeyInput(hintText: String, prefKey: String): EditText {
            return EditText(this).apply {
                hint = hintText
                setText(prefs.getString(prefKey, ""))
                setTextColor(Color.WHITE)
                setHintTextColor(Color.GRAY)
            }.also { col.addView(it) }
        }

        val etGroq = addKeyInput("Groq API Key (gsk_...)", "groqKey")
        val etGemini = addKeyInput("Google Gemini API Key (AIzaSy... / AQ...)", "geminiKey")
        val etOpenai = addKeyInput("OpenAI API Key (sk-...)", "openaiKey")
        val etClaude = addKeyInput("Claude API Key (sk-ant-...)", "claudeKey")

        val btnSave = Button(this).apply {
            text = "Save API Keys"
            setBackgroundColor(Color.parseColor("#22C55E"))
            setTextColor(Color.parseColor("#052E16"))
            setOnClickListener {
                prefs.edit()
                    .putString("primary", spinner.selectedItem.toString())
                    .putString("groqKey", etGroq.text.toString().trim())
                    .putString("geminiKey", etGemini.text.toString().trim())
                    .putString("openaiKey", etOpenai.text.toString().trim())
                    .putString("claudeKey", etClaude.text.toString().trim())
                    .apply()
                Toast.makeText(this@MainActivity, "Settings Saved ✓", Toast.LENGTH_SHORT).show()
            }
        }
        col.addView(btnSave)

        root.addView(col)
        setContentView(root)
    }
}
