package io.github.romanvht.byedpi.activities

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.diagnostics.OpticalDraw
import io.github.romanvht.byedpi.diagnostics.OpticalEvents
import io.github.romanvht.byedpi.diagnostics.OpticalSeries
import io.github.romanvht.byedpi.diagnostics.OpticalSnapshot
import io.github.romanvht.byedpi.ui.R2Ui
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fixed geometry, steady background, one new draw request per dwell period. */
internal class OpticalPanel(context: Context, private val observed: (OpticalDraw) -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private var series = 0L
    private var index = -1
    private var sent = false
    private var label = ""
    private var number = ""
    private var phase = ""

    fun present(id: Long, next: Int) {
        series = id
        index = next
        sent = false
        label = OpticalEvents.code(id)
        number = OpticalEvents.digits(next)
        phase = context.getString(when (next) {
            0 -> R.string.optical_begin
            OpticalEvents.COUNT - 1 -> R.string.optical_end
            else -> R.string.optical_step
        })
        contentDescription = "$label · $number · $phase"
        invalidate()
    }

    fun clear() {
        index = -1
        contentDescription = null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (index < 0 || !isShown || !isAttachedToWindow || windowVisibility != VISIBLE ||
            width <= 0 || height <= 0) return
        val begin = SystemClock.elapsedRealtimeNanos()
        val side = minOf(width * .92f, height * .97f)
        val x = width / 2f
        val y = height / 2f
        fun line(text: String, center: Float, size: Float, color: Int) {
            paint.color = color
            paint.textSize = size
            canvas.drawText(text, x, center - (paint.ascent() + paint.descent()) / 2, paint)
        }
        line(label, y - side * .395f, side * .109f, Color.WHITE)
        line(number, y, side * .55f, Color.WHITE)
        line(phase, y + side * .401f, side * .084f, Color.rgb(114, 227, 208))
        if (!sent) {
            sent = true
            observed(OpticalDraw(series, index, begin, SystemClock.elapsedRealtimeNanos()))
        }
    }
}

class OpticalEventsActivity : BaseActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val draws = ArrayList<OpticalDraw>(OpticalEvents.COUNT)
    private lateinit var panel: OpticalPanel
    private lateinit var instructions: ScrollView
    private lateinit var result: TextView
    private lateinit var action: MaterialButton
    private var last: OpticalSnapshot? = null
    private var active: OpticalSeries? = null
    private var saving = false
    private var notice = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = R2Ui(this)
        val background = Color.rgb(12, 20, 32)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(background)
        }
        root.addView(MaterialToolbar(this).apply {
            title = getText(R.string.optical_title)
            setTitleTextColor(Color.WHITE)
            setNavigationIconTint(Color.WHITE)
            setNavigationIcon(R.drawable.ic_r2_library_back)
            navigationContentDescription = getText(android.R.string.cancel)
            setNavigationOnClickListener { cancelSeries(); finish() }
        }, LinearLayout.LayoutParams(-1, ui.dp(52)))
        panel = OpticalPanel(this, ::observed).apply { tag = "optical-panel" }
        result = TextView(this).apply {
            tag = "optical-summary"
            setTextColor(Color.rgb(196, 211, 226))
            textSize = 16f
            gravity = Gravity.CENTER
            setText(R.string.local_timing_loading)
        }
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(12))
            addView(TextView(context).apply {
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setText(R.string.optical_instructions)
            }, LinearLayout.LayoutParams(-1, -2))
            addView(result, LinearLayout.LayoutParams(-1, -2).apply { topMargin = ui.dp(20) })
        }
        instructions = ScrollView(this).apply {
            isFillViewport = true
            addView(copy)
        }
        root.addView(FrameLayout(this).apply {
            addView(panel, FrameLayout.LayoutParams(-1, -1))
            addView(instructions, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        action = MaterialButton(this).apply {
            tag = "optical-action"
            isEnabled = false
            isAllCaps = false
            setText(R.string.optical_start)
            setTextColor(background)
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(114, 227, 208))
            setOnClickListener { if (active == null) begin() else cancelSeries() }
        }
        root.addView(action, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(ui.dp(20), ui.dp(6), ui.dp(20), ui.dp(12))
        })
        setContentView(root)
        lifecycleScope.launch {
            last = withContext(Dispatchers.IO) { OpticalEvents.read(applicationContext) }
            display()
        }
    }

    private fun display() {
        result.text = listOfNotNull(notice.takeIf { it.isNotEmpty() }, last?.summary(this)).joinToString("\n\n")
        action.isEnabled = !saving && last != null
        action.setText(R.string.optical_start)
        instructions.visibility = View.VISIBLE
    }

    private fun begin() {
        if (saving || active != null || last == null) return
        val row = OpticalEvents.start(last?.seriesCode)
        active = row
        notice = ""
        draws.clear()
        instructions.visibility = View.GONE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        action.setText(android.R.string.cancel)
        handler.postDelayed({ if (active === row) cancelSeries(R.string.optical_incomplete) },
            OpticalEvents.LIMIT_MS)
        panel.present(row.id, 0)
    }

    private fun observed(point: OpticalDraw) {
        val row = active ?: return
        if (point.series != row.id || point.index != draws.size || draws.size >= OpticalEvents.COUNT) {
            handler.post { if (active === row) cancelSeries(R.string.optical_invalid) }
            return
        }
        draws += point
        handler.postDelayed({
            if (active === row) {
                val now = SystemClock.elapsedRealtimeNanos()
                when {
                    now - row.started > OpticalEvents.LIMIT_MS * 1_000_000 ->
                        cancelSeries(R.string.optical_incomplete)
                    draws.size < OpticalEvents.COUNT -> panel.present(row.id, draws.size)
                    else -> complete(row.copy(finished = now, draws = draws.toList()))
                }
            }
        }, 1000L)
    }

    private fun reset() {
        handler.removeCallbacksAndMessages(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        active = null
        draws.clear()
        panel.clear()
    }

    private fun complete(row: OpticalSeries) {
        reset()
        saving = true
        action.isEnabled = false
        action.setText(R.string.optical_saving)
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) { OpticalEvents.save(applicationContext, row) }
            if (saved.status == "MEASURED") last = saved else notice = saved.summary(this@OpticalEventsActivity)
            saving = false
            display()
        }
    }

    private fun cancelSeries(reason: Int = R.string.optical_cancelled) {
        if (active == null) return
        reset()
        notice = getString(reason)
        display()
    }

    override fun onPause() {
        cancelSeries()
        super.onPause()
    }
}
