package com.techlytrend.grammarfy

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GrammarfyAccessibilityService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private var greenDotView: View? = null
    private var menuView: LinearLayout? = null
    private var resultCardView: LinearLayout? = null
    private var activeNode: AccessibilityNodeInfo? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val source = event?.source ?: return
        if (source.packageName == packageName) return

        if (source.isEditable) {
            activeNode = source
            showOrMoveGreenDot(source)
        } else if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            hideDotAndMenu()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showOrMoveGreenDot(node: AccessibilityNodeInfo) {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) {
            hideDotAndMenu()
            return
        }

        val dotSize = dp(24)
        val targetX = (rect.right - dotSize - dp(8)).coerceAtLeast(dp(8))
        val targetY = (rect.top + (rect.height() - dotSize) / 2).coerceAtLeast(dp(24))

        if (greenDotView == null) {
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#10B981"))
                    setStroke(dp(2), Color.WHITE)
                }
                elevation = dp(8).toFloat()
            }

            val params = WindowManager.LayoutParams(
                dotSize, dotSize,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = targetX
                y = targetY
            }

            var initX = 0
            var initY = 0
            var touchX = 0f
            var touchY = 0f
            var moved = false

            dot.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = params.x
                        initY = params.y
                        touchX = ev.rawX
                        touchY = ev.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.rawX - touchX).toInt()
                        val dy = (ev.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) {
                            moved = true
                            params.x = initX + dx
                            params.y = initY + dy
                            windowManager.updateViewLayout(dot, params)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) toggleActionMenu(params.x, params.y)
                        true
                    }
                    else -> false
                }
            }

            greenDotView = dot
            windowManager.addView(dot, params)
        } else {
            val params = greenDotView!!.layoutParams as WindowManager.LayoutParams
            params.x = targetX
            params.y = targetY
            windowManager.updateViewLayout(greenDotView, params)
        }
    }

    private fun toggleActionMenu(dotX: Int, dotY: Int) {
        if (menuView != null) {
            removeViewSafe(menuView)
            menuView = null
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E1E2E"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            elevation = dp(12).toFloat()
        }

        fun addMenuBtn(label: String, mode: String) {
            val btn = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 14f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    removeViewSafe(menuView)
                    menuView = null
                    executeGrammarfy(mode)
                }
            }
            container.addView(btn)
        }

        addMenuBtn("📝 Grammar Check", "fix-grammar")
        addMenuBtn("✨ Improve Writing", "improve-text")
        addMenuBtn("🌐 Translate to English", "translate-english")

        val params = WindowManager.LayoutParams(
            dp(210),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (dotX - dp(180)).coerceAtLeast(dp(12))
            y = (dotY - dp(135)).coerceAtLeast(dp(32))
        }

        menuView = container
        windowManager.addView(container, params)
    }

    private fun executeGrammarfy(mode: String) {
        val node = activeNode
        node?.refresh()
        val currentText = node?.text?.toString()?.trim() ?: ""

        if (currentText.isEmpty()) {
            Toast.makeText(this, "বক্সে আগে কিছু লিখুন।", Toast.LENGTH_SHORT).show()
            return
        }

        showResultOverlay(isLoading = true)

        serviceScope.launch {
            try {
                val (resultText, providerName) = AiClient.processText(this@GrammarfyAccessibilityService, currentText, mode)
                showResultOverlay(
                    isLoading = false,
                    originalText = currentText,
                    resultText = resultText,
                    providerName = providerName,
                    mode = mode
                )
            } catch (e: Exception) {
                showResultOverlay(isLoading = false, errorMsg = e.message ?: "Error occurred")
            }
        }
    }

    private fun buildHighlightedDiff(original: String, corrected: String): CharSequence {
        val origSet = original.trim().split(Regex("\\s+")).map { it.lowercase() }.toSet()
        val words = corrected.trim().split(Regex("\\s+"))
        val ssb = SpannableStringBuilder()

        words.forEachIndexed { idx, w ->
            val start = ssb.length
            ssb.append(w)
            val end = ssb.length
            if (!origSet.contains(w.lowercase())) {
                ssb.setSpan(ForegroundColorSpan(Color.parseColor("#FF4D4F")), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(BackgroundColorSpan(Color.parseColor("#33FF4D4F")), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (idx < words.lastIndex) ssb.append(" ")
        }
        return ssb
    }

    private fun showResultOverlay(
        isLoading: Boolean = false,
        originalText: String = "",
        resultText: String = "",
        providerName: String = "",
        mode: String = "improve-text",
        errorMsg: String? = null
    ) {
        removeViewSafe(resultCardView)
        resultCardView = null

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E1E2E"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#4ADE80"))
            }
            elevation = dp(16).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            when {
                isLoading -> {
                    text = "⏳ Working on it..."
                    setTextColor(Color.parseColor("#FBBF24"))
                }
                errorMsg != null -> {
                    text = "Error — TechlyTrend.com"
                    setTextColor(Color.parseColor("#FF6B6B"))
                }
                else -> {
                    text = "✨ Grammarfy ($providerName)"
                    setTextColor(Color.parseColor("#4ADE80"))
                }
            }
        }
        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.LTGRAY)
            textSize = 16f
            setPadding(dp(8), 0, dp(4), 0)
            setOnClickListener {
                removeViewSafe(resultCardView)
                resultCardView = null
            }
        }
        header.addView(titleTv)
        header.addView(closeBtn)
        card.addView(header)

        if (!isLoading) {
            val scroll = ScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8); bottomMargin = dp(10) }
            }
            val bodyTv = TextView(this).apply {
                setPadding(dp(10), dp(10), dp(10), dp(10))
                setTextColor(Color.WHITE)
                textSize = 14f
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2A2A3C"))
                    cornerRadius = dp(8).toFloat()
                }
                text = when {
                    errorMsg != null -> errorMsg
                    mode == "fix-grammar" -> buildHighlightedDiff(originalText, resultText)
                    else -> resultText
                }
            }
            scroll.addView(bodyTv)
            card.addView(scroll)

            if (errorMsg == null) {
                val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

                val insertBtn = Button(this).apply {
                    text = "Insert"
                    setTextColor(Color.parseColor("#052E16"))
                    setBackgroundColor(Color.parseColor("#22C55E"))
                    setOnClickListener {
                        replaceActiveNodeText(resultText)
                        removeViewSafe(resultCardView)
                        resultCardView = null
                    }
                }

                val copyBtn = Button(this).apply {
                    text = "Copy"
                    setTextColor(Color.WHITE)
                    setBackgroundColor(Color.parseColor("#334155"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(8) }
                    setOnClickListener {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Grammarfy", resultText))
                        Toast.makeText(this@GrammarfyAccessibilityService, "Copied ✓", Toast.LENGTH_SHORT).show()
                    }
                }

                btnRow.addView(insertBtn)
                btnRow.addView(copyBtn)
                card.addView(btnRow)
            }
        }

        val params = WindowManager.LayoutParams(
            dp(330),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(40)
        }

        resultCardView = card
        windowManager.addView(card, params)
    }

    private fun replaceActiveNodeText(newText: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Grammarfy", newText))

        val node = activeNode ?: return
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            Toast.makeText(this, "Copied! ইনপুট বক্সে Paste করুন।", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hideDotAndMenu() {
        removeViewSafe(greenDotView)
        greenDotView = null
        removeViewSafe(menuView)
        menuView = null
    }

    private fun removeViewSafe(v: View?) {
        if (v != null && v.isAttachedToWindow) {
            try { windowManager.removeView(v) } catch (_: Exception) {}
        }
    }

    override fun onInterrupt() {
        hideDotAndMenu()
    }
}
