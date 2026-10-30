package at.koan.meditationhub

import android.content.Context
import org.json.JSONObject
import org.json.JSONException
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import java.lang.IllegalStateException
import java.util.ArrayList
import java.util.Random
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Touch adaptation of WebMoment ZenGarden's sand, rake, stones and grass.  */
class ZenGardenView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val actions = ArrayList<JSONObject>()
    private val undone = ArrayList<JSONObject>()
    private val visible = ArrayList<JSONObject>()
    private val grain = Random(41)
    private val grassRandom = Random()
    private val tempPath = Path()
    private val bounds = RectF()
    private val stoneShader =
        LinearGradient(0f, 0f, 1f, 1f, -0x676273, -0xbbb3bc, Shader.TileMode.CLAMP)
    private val shaderMatrix = Matrix()
    private val prefs: SharedPreferences
    private var current: JSONObject? = null
    private var points: JSONArray? = null
    private var directions: JSONArray? = null
    private var breaks: JSONArray? = null
    private var primaryId = 0
    private var secondaryId = -1
    private var direction = 0.0
    private var lift = false
    private var tool: String? = "Rake"
    var teeth: Int
        private set
    var spacing: Int
        private set
    var angle: Int
        private set
    private var changed = Runnable {}

    init {
        setContentDescription("Zen Garden. Drag to rake, outline a stone, or plant grass.")
        prefs = context.getSharedPreferences("zen_garden", Context.MODE_PRIVATE)
        teeth = prefs.getInt("teeth", 9)
        spacing = prefs.getInt("spacing", 5)
        angle = prefs.getInt("angle", 0)
        try {
            val saved = JSONArray(prefs.getString("drawing", "[]"))
            for (i in 0..<saved.length()) actions.add(saved.getJSONObject(i))
            val redo = JSONArray(prefs.getString("undone", "[]"))
            for (i in 0..<redo.length()) undone.add(redo.getJSONObject(i))
        } catch (ignored: JSONException) {
            actions.clear()
            undone.clear()
        }
    }

    fun setOnChanged(listener: Runnable) {
        changed = listener
    }

    fun canUndo(): Boolean {
        return !actions.isEmpty()
    }

    fun canRedo(): Boolean {
        return !undone.isEmpty()
    }

    fun configure(count: Int, gap: Int, degrees: Int) {
        teeth = count
        spacing = gap
        angle = degrees
        save()
    }

    fun setTool(value: String?) {
        tool = value
    }

    fun undo() {
        if (canUndo()) {
            undone.add(actions.removeAt(actions.size - 1))
            save()
        }
    }

    fun redo() {
        if (canRedo()) {
            actions.add(undone.removeAt(undone.size - 1))
            save()
        }
    }

    fun clear() {
        actions.clear()
        undone.clear()
        current = null
        save()
    }

    private fun save() {
        prefs.edit().putString("drawing", JSONArray(actions).toString())
            .putString("undone", JSONArray(undone).toString()).putInt("teeth", teeth)
            .putInt("spacing", spacing).putInt("angle", angle).apply()
        invalidate()
        changed.run()
    }

    private fun path(action: JSONObject, p: Path): Path {
        p.reset()
        val a = action.optJSONArray("points")
        if (a != null) {
            var i = 0
            while (i + 1 < a.length()) {
                val x = a.optDouble(i).toFloat()
                val y = a.optDouble(i + 1).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                i += 2
            }
        }
        return p
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(-0x26365b)
        canvas.save()
        canvas.scale(getWidth() / 1000f, getHeight() / 1000f)
        // A stable grain pattern avoids flicker while drawing.
        grain.setSeed(41)
        paint.setStyle(Paint.Style.FILL)
        paint.setColor(0x28908364)
        for (i in 0..5999) canvas.drawCircle(
            grain.nextInt(1000).toFloat(),
            grain.nextInt(1000).toFloat(),
            .7f,
            paint
        )
        visible.clear()
        visible.addAll(actions)
        if (current != null) visible.add(current!!)
        // Stones mask the rake: grooves cannot cross their surface.
        for (a in visible) if ("Rake" == a.optString("tool")) {
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(2f)
            paint.setStrokeCap(Paint.Cap.ROUND)
            val pts = a.optJSONArray("points")
            val dirs = a.optJSONArray("directions")
            val gaps = a.optJSONArray("breaks")
            if (pts == null) continue
            for (t in 0..<a.optInt("teeth", 9)) {
                val offset = (t - (a.optInt("teeth", 9) - 1) / 2f) * a.optInt("spacing", 5) * 2
                tempPath.reset()
                var i = 0
                while (i + 1 < pts.length()) {
                    val rad = if (dirs == null) Math.toRadians(
                        a.optInt("angle").toDouble()
                    ) else dirs.optDouble(i / 2)
                    val x = pts.optDouble(i).toFloat() + cos(rad).toFloat() * offset
                    val y = pts.optDouble(i + 1).toFloat() + sin(rad).toFloat() * offset
                    if (i == 0 || (gaps != null && gaps.optBoolean(i / 2))) tempPath.moveTo(
                        x,
                        y
                    ) else tempPath.lineTo(x, y)
                    i += 2
                }
                paint.setColor(-0x5c6c8c)
                canvas.drawPath(tempPath, paint)
                canvas.save()
                canvas.translate(2f, 2f)
                paint.setColor(-0x111f43)
                canvas.drawPath(tempPath, paint)
                canvas.restore()
            }
        }
        for (a in visible) if ("Stone" == a.optString("tool")) {
            val p = path(a, tempPath)
            p.close()
            p.computeBounds(bounds, true)
            paint.setStyle(Paint.Style.FILL)
            shaderMatrix.setScale(bounds.width() + 1, bounds.height() + 1)
            shaderMatrix.postTranslate(bounds.left, bounds.top)
            stoneShader.setLocalMatrix(shaderMatrix)
            paint.setShader(stoneShader)
            canvas.drawPath(p, paint)
            paint.setShader(null)
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(3f)
            paint.setColor(-0xaaa2b0)
            canvas.drawPath(p, paint)
        }
        for (a in visible) if ("Grass" == a.optString("tool")) {
            val pts = a.optJSONArray("points")
            if (pts == null || pts.length() < 4) continue
            val x = pts.optDouble(0).toFloat()
            val y = pts.optDouble(1).toFloat()
            var radius = max(
                12f,
                hypot(
                    pts.optDouble(pts.length() - 2) - x,
                    pts.optDouble(pts.length() - 1) - y
                ).toFloat()
            )
            radius = min(radius, 150f)
            grassRandom.setSeed(pts.toString().hashCode().toLong())
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(2f)
            for (i in 0..99) {
                val gx = x + (grassRandom.nextFloat() - .5f) * radius * 2
                val gy = y + (grassRandom.nextFloat() - .5f) * radius
                paint.setColor(if (i % 2 == 0) -0xad95c3 else -0x7e6aad)
                canvas.drawLine(
                    gx,
                    gy,
                    gx + (grassRandom.nextFloat() - .5f) * 20,
                    gy - 10 - grassRandom.nextFloat() * 35,
                    paint
                )
            }
        }
        canvas.restore()
    }

    private fun point(x: Float, y: Float) {
        points!!.put(Math.round(max(0f, min(1000f, x * 1000 / max(1, getWidth())))))
        points!!.put(Math.round(max(0f, min(1000f, y * 1000 / max(1, getHeight())))))
    }

    private fun sample(event: MotionEvent, history: Int) {
        val first = event.findPointerIndex(primaryId)
        val second = event.findPointerIndex(secondaryId)
        if (first < 0) return
        val x = if (history < 0) event.getX(first) else event.getHistoricalX(first, history)
        val y = if (history < 0) event.getY(first) else event.getHistoricalY(first, history)
        if ("Rake" == current!!.optString("tool") && second >= 0) {
            val dx =
                (if (history < 0) event.getX(second) else event.getHistoricalX(second, history)) - x
            val dy =
                (if (history < 0) event.getY(second) else event.getHistoricalY(second, history)) - y
            // Convert to the garden's proportional coordinates so the rendered rake
            // follows the fingers even when the view is not square.
            if (hypot(dx.toDouble(), dy.toDouble()) > 1) direction =
                atan2((dy / max(1, getHeight())).toDouble(), (dx / max(1, getWidth())).toDouble())
        }
        point(x, y)
        try {
            directions!!.put(direction)
            breaks!!.put(lift)
        } catch (impossible: JSONException) {
            throw IllegalStateException(impossible)
        }
        lift = false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.getActionMasked()) {
            MotionEvent.ACTION_DOWN -> {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true)
                primaryId = event.getPointerId(0)
                secondaryId = -1
                lift = false
                direction = Math.toRadians(angle.toDouble())
                points = JSONArray()
                directions = JSONArray()
                breaks = JSONArray()
                current = JSONObject()
                try {
                    current!!.put("tool", tool).put("teeth", teeth).put("spacing", spacing)
                        .put("angle", angle)
                        .put("points", points).put("directions", directions).put("breaks", breaks)
                } catch (impossible: JSONException) {
                    throw IllegalStateException(impossible)
                }
                sample(event, -1)
            }

            MotionEvent.ACTION_POINTER_DOWN -> if (current != null) {
                if (secondaryId < 0) secondaryId = event.getPointerId(event.getActionIndex())
                sample(event, -1)
            }

            MotionEvent.ACTION_MOVE -> if (current != null) {
                var i = 0
                while (i < event.getHistorySize()) {
                    sample(event, i)
                    i++
                }
                sample(event, -1)
            }

            MotionEvent.ACTION_POINTER_UP -> if (current != null) {
                sample(event, -1)
                val removed = event.getPointerId(event.getActionIndex())
                if (removed == primaryId) {
                    primaryId = -1
                    var i = 0
                    while (i < event.getPointerCount()) {
                        if (i != event.getActionIndex()) {
                            primaryId = event.getPointerId(i)
                            break
                        }
                        i++
                    }
                    lift = true // Do not draw a line between the two finger positions.
                }
                secondaryId = -1
                var i = 0
                while (i < event.getPointerCount()) {
                    val id = event.getPointerId(i)
                    if (id != removed && id != primaryId) {
                        secondaryId = id
                        break
                    }
                    i++
                }
            }

            MotionEvent.ACTION_UP -> {
                if (current != null) {
                    sample(event, -1)
                    if ("Stone" != current!!.optString("tool") || points!!.length() >= 6) {
                        actions.add(current!!)
                        undone.clear()
                    }
                    current = null
                    save()
                }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false)
                performClick()
            }

            MotionEvent.ACTION_CANCEL -> {
                current = null
                secondaryId = -1
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false)
            }

            else -> return false
        }
        invalidate()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
