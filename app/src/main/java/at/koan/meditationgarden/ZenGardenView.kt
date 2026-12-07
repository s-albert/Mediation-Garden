package at.koan.meditationgarden

import android.content.Context
import org.json.JSONObject
import org.json.JSONException
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import org.json.JSONArray
import android.graphics.RectF
import android.graphics.Shader
import android.os.VibrationEffect
import android.os.Vibrator
import android.media.AudioAttributes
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
    private val rakeIndicatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xff79502e.toInt()
        strokeWidth = 4f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private val rakeHalfBar = 20f * resources.displayMetrics.density
    private val rakeHandleLength = rakeHalfBar * 4f
    private val rakeHandlePaint = Paint(rakeIndicatorPaint).apply {
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val grooveWidths = floatArrayOf(8f, 5f, 2.5f)
    private val grooveAlphas = intArrayOf(18, 38, 85)

    private fun drawSoftGroove(canvas: Canvas, path: Path, color: Int) {
        // Translucent strokes soften the edge on hardware-accelerated canvases.
        groovePaint.color = color
        for (i in grooveWidths.indices) {
            groovePaint.strokeWidth = grooveWidths[i]
            groovePaint.alpha = grooveAlphas[i]
            canvas.drawPath(path, groovePaint)
        }
    }
    private val rakeMask = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xeb000000.toInt()
        style = Paint.Style.FILL_AND_STROKE
        strokeWidth = 6f
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    }
    private val rakeVibrator = context.getSystemService(Vibrator::class.java)
    private val rakeVibration = VibrationEffect.createOneShot(
        15L,
        if (rakeVibrator?.hasAmplitudeControl() == true) 60 else VibrationEffect.DEFAULT_AMPLITUDE
    )
    private val rakeVibrationAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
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
    private var alignmentOffset: Double? = null
    private var rakePreviewX = 0f
    private var rakePreviewY = 0f
    private var lift = false
    private var hapticX = 0f
    private var hapticY = 0f
    private var lastHapticTime = 0L
    private var tool: String? = "Rake"
    var teeth: Int
        private set
    var spacing: Int
        private set
    var angle: Int
        private set
    var strength: Int
        private set
    private var changed = Runnable {}

    init {
        setContentDescription("Zen Garden. Drag to rake, outline a stone, or plant grass.")
        prefs = context.getSharedPreferences("zen_garden", Context.MODE_PRIVATE)
        teeth = prefs.getInt("teeth", 9)
        spacing = prefs.getInt("spacing", 5)
        angle = prefs.getInt("angle", 0)
        strength = prefs.getInt("strength", 5).coerceIn(1, 10)
        direction = prefs.getFloat("rake_direction", Math.toRadians(angle.toDouble()).toFloat()).toDouble()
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

    fun captureBitmap(): Bitmap {
        val w = if (width > 0) width else 1000
        val h = if (height > 0) height else 1000
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        draw(canvas)
        return bitmap
    }

    fun rotateRake(degrees: Int): Boolean {
        if (current?.optString("tool") != "Rake") return false
        val x = rakePreviewX
        val y = rakePreviewY
        val oldDx = cos(direction).toFloat() * width
        val oldDy = sin(direction).toFloat() * height
        val oldLength = hypot(oldDx, oldDy).coerceAtLeast(1f)
        val fingerX = x - oldDy / oldLength * rakeHandleLength
        val fingerY = y + oldDx / oldLength * rakeHandleLength
        direction += Math.toRadians(degrees.toDouble())
        val dx = cos(direction).toFloat() * width
        val dy = sin(direction).toFloat() * height
        val length = hypot(dx, dy).coerceAtLeast(1f)
        rakePreviewX = fingerX + dy / length * rakeHandleLength
        rakePreviewY = fingerY - dx / length * rakeHandleLength
        if (secondaryId < 0) {
            point(rakePreviewX, rakePreviewY, clamp = false)
            directions!!.put(direction)
            breaks!!.put(lift)
            lift = false
        }
        invalidate()
        return true
    }

    fun canUndo(): Boolean {
        return !actions.isEmpty()
    }

    fun canRedo(): Boolean {
        return !undone.isEmpty()
    }

    fun configure(count: Int, gap: Int, degrees: Int, rakeStrength: Int) {
        require(rakeStrength in 1..10) { "Strength must be between 1 and 10." }
        strength = rakeStrength
        teeth = count
        spacing = gap
        angle = degrees
        direction = Math.toRadians(degrees.toDouble())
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
        direction = Math.toRadians(angle.toDouble())
        alignmentOffset = null
        save()
    }

    private fun save() {
        drawingCacheDirty = true
        prefs.edit().putString("drawing", JSONArray(actions).toString())
            .putString("undone", JSONArray(undone).toString()).putInt("teeth", teeth)
            .putInt("spacing", spacing).putInt("angle", angle).putInt("strength", strength)
            .putFloat("rake_direction", direction.toFloat()).apply()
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

    private var sandCache: Bitmap? = null
    private var rakeCache: Bitmap? = null
    private var decorationCache: Bitmap? = null
    private var drawingCacheDirty = true
    private val cacheBounds = RectF(0f, 0f, 1000f, 1000f)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun ensureDrawingCache() {
        // Bound memory to three images with a maximum dimension of 1024 pixels.
        val scale = min(1f, 1024f / max(width, height).coerceAtLeast(1))
        val cacheWidth = max(1, (width * scale).toInt())
        val cacheHeight = max(1, (height * scale).toInt())
        if (sandCache?.width != cacheWidth || sandCache?.height != cacheHeight) {
            sandCache = Bitmap.createBitmap(cacheWidth, cacheHeight, Bitmap.Config.ARGB_8888)
            rakeCache = Bitmap.createBitmap(cacheWidth, cacheHeight, Bitmap.Config.ARGB_8888)
            decorationCache = Bitmap.createBitmap(cacheWidth, cacheHeight, Bitmap.Config.ARGB_8888)
            val sandCanvas = Canvas(sandCache!!)
            sandCanvas.scale(cacheWidth / 1000f, cacheHeight / 1000f)
            drawSand(sandCanvas)
            drawingCacheDirty = true
        }
        if (drawingCacheDirty) {
            rakeCache!!.eraseColor(android.graphics.Color.TRANSPARENT)
            val rakeCanvas = Canvas(rakeCache!!)
            rakeCanvas.scale(cacheWidth / 1000f, cacheHeight / 1000f)
            drawRakes(rakeCanvas, actions)
            decorationCache!!.eraseColor(android.graphics.Color.TRANSPARENT)
            val decorationCanvas = Canvas(decorationCache!!)
            decorationCanvas.scale(cacheWidth / 1000f, cacheHeight / 1000f)
            drawStones(decorationCanvas, actions)
            drawGrass(decorationCanvas, actions)
            drawingCacheDirty = false
        }
    }

    private fun drawSand(canvas: Canvas) {
        canvas.drawColor(0xffc5c5c5.toInt())
        // A stable grain pattern avoids flicker while drawing.
        grain.setSeed(41)
        paint.setStyle(Paint.Style.FILL)
        paint.setColor(0x28757575)
        for (i in 0..5999) canvas.drawCircle(
            grain.nextInt(1000).toFloat(),
            grain.nextInt(1000).toFloat(),
            .7f,
            paint
        )
    }

    private fun drawRakes(canvas: Canvas, drawing: List<JSONObject>) {
        for (a in drawing) if ("Rake" == a.optString("tool")) {
            paint.setStyle(Paint.Style.STROKE)
            paint.setStrokeWidth(2f)
            paint.setStrokeCap(Paint.Cap.ROUND)
            val pts = a.optJSONArray("points")
            val dirs = a.optJSONArray("directions")
            val gaps = a.optJSONArray("breaks")
            if (pts == null) continue
            // Fade older grooves only within the area swept by this rake.
            tempPath.reset()
            val halfWidth = (a.optInt("teeth", 9) - 1) * a.optInt("spacing", 5).toFloat()
            var sample = 2
            while (sample + 1 < pts.length()) {
                if (gaps?.optBoolean(sample / 2) != true) {
                    val previousAngle = dirs?.optDouble(sample / 2 - 1)
                        ?: Math.toRadians(a.optInt("angle").toDouble())
                    val nextAngle = dirs?.optDouble(sample / 2)
                        ?: Math.toRadians(a.optInt("angle").toDouble())
                    val x0 = pts.optDouble(sample - 2).toFloat()
                    val y0 = pts.optDouble(sample - 1).toFloat()
                    val x1 = pts.optDouble(sample).toFloat()
                    val y1 = pts.optDouble(sample + 1).toFloat()
                    val dx0 = cos(previousAngle).toFloat() * halfWidth
                    val dy0 = sin(previousAngle).toFloat() * halfWidth
                    val dx1 = cos(nextAngle).toFloat() * halfWidth
                    val dy1 = sin(nextAngle).toFloat() * halfWidth
                    tempPath.moveTo(x0 - dx0, y0 - dy0)
                    tempPath.lineTo(x0 + dx0, y0 + dy0)
                    tempPath.lineTo(x1 + dx1, y1 + dy1)
                    tempPath.lineTo(x1 - dx1, y1 - dy1)
                    tempPath.close()
                }
                sample += 2
            }
            canvas.drawPath(tempPath, rakeMask)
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
                val shade = 193 - 12 * a.optInt("strength", 5).coerceIn(1, 10)
                drawSoftGroove(canvas, tempPath, android.graphics.Color.rgb(shade, shade, shade))
                canvas.save()
                canvas.translate(2f, 2f)
                drawSoftGroove(canvas, tempPath, 0xffe4e4e4.toInt())
                canvas.restore()
            }
        }
    }

    private fun drawStones(canvas: Canvas, drawing: List<JSONObject>) {
        for (a in drawing) if ("Stone" == a.optString("tool")) {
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
    }

    private fun drawGrass(canvas: Canvas, drawing: List<JSONObject>) {
        for (a in drawing) if ("Grass" == a.optString("tool")) {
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
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        ensureDrawingCache()
        canvas.save()
        canvas.scale(width / 1000f, height / 1000f)
        canvas.drawBitmap(sandCache!!, null, cacheBounds, bitmapPaint)
        // Isolate grooves so the active stroke can fade the cached grooves.
        canvas.saveLayer(0f, 0f, 1000f, 1000f, null)
        canvas.drawBitmap(rakeCache!!, null, cacheBounds, bitmapPaint)
        val active = current
        if (active?.optString("tool") == "Rake") {
            drawRakes(canvas, listOf(active))
        }
        canvas.restore()
        if (active == null || active.optString("tool") == "Rake") {
            canvas.drawBitmap(decorationCache!!, null, cacheBounds, bitmapPaint)
        } else {
            visible.clear()
            visible.addAll(actions)
            visible.add(active)
            drawStones(canvas, visible)
            drawGrass(canvas, visible)
        }
        canvas.restore()
        if (current?.optString("tool") == "Rake") {
            val x = rakePreviewX
            val y = rakePreviewY
            // Match the grooves' angle after the garden's non-square scaling.
            val dx = cos(direction).toFloat() * width
            val dy = sin(direction).toFloat() * height
            val length = hypot(dx, dy).coerceAtLeast(1f)
            val halfBar = rakeHalfBar
            val offsetX = dx / length * halfBar
            val offsetY = dy / length * halfBar
            canvas.drawLine(x, y, x - offsetY * 4f, y + offsetX * 4f, rakeHandlePaint)
            canvas.drawLine(x - offsetX, y - offsetY, x + offsetX, y + offsetY, rakeIndicatorPaint)
        }
    }

    private fun point(x: Float, y: Float, clamp: Boolean = true) {
        val gardenX = x * 1000 / max(1, width)
        val gardenY = y * 1000 / max(1, height)
        points!!.put(Math.round(if (clamp) gardenX.coerceIn(0f, 1000f) else gardenX))
        points!!.put(Math.round(if (clamp) gardenY.coerceIn(0f, 1000f) else gardenY))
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
            if (hypot(dx.toDouble(), dy.toDouble()) > 1) {
                val fingerAngle = atan2(
                    (dy / max(1, height)).toDouble(),
                    (dx / max(1, width)).toDouble()
                )
                // Start the two-finger preview at the remembered rake angle.
                // Subsequent finger rotation turns it relative to that angle.
                val offset = alignmentOffset ?: (direction - fingerAngle).also {
                    alignmentOffset = it
                }
                direction = fingerAngle + offset
            }
        }
        if (current!!.optString("tool") == "Rake") {
            val dx = cos(direction).toFloat() * width
            val dy = sin(direction).toFloat() * height
            val length = hypot(dx, dy).coerceAtLeast(1f)
            // The touch grips the handle's end; the head draws ahead of it.
            // Allow the head off-canvas rather than shortening the handle at an edge.
            rakePreviewX = x + dy / length * rakeHandleLength
            rakePreviewY = y - dx / length * rakeHandleLength
            if (second >= 0) {
                // Alignment moves only the preview, never the recorded grooves.
                lift = true
                return
            }
            point(rakePreviewX, rakePreviewY, clamp = false)
        } else {
            point(x, y)
        }
        try {
            directions!!.put(direction)
            breaks!!.put(lift)
        } catch (impossible: JSONException) {
            throw IllegalStateException(impossible)
        }
        lift = false
    }

    private fun rakeHaptic(event: MotionEvent) {
        if (current?.optString("tool") != "Rake" || secondaryId >= 0) return
        val index = event.findPointerIndex(primaryId)
        if (index < 0) return
        val x = event.getX(index)
        val y = event.getY(index)
        if (x < 0 || x > width || y < 0 || y > height) return
        val distance = hypot(x - hapticX, y - hapticY)
        if (distance >= 6 * resources.displayMetrics.density &&
            event.eventTime - lastHapticTime >= 60L) {
            if (rakeVibrator?.hasVibrator() == true) {
                rakeVibrator.vibrate(rakeVibration, rakeVibrationAttributes)
            }
            hapticX = x
            hapticY = y
            lastHapticTime = event.eventTime
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.getActionMasked()) {
            MotionEvent.ACTION_DOWN -> {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true)
                primaryId = event.getPointerId(0)
                hapticX = event.x
                hapticY = event.y
                lastHapticTime = event.eventTime - 60L
                secondaryId = -1
                alignmentOffset = null
                lift = false
                points = JSONArray()
                directions = JSONArray()
                breaks = JSONArray()
                current = JSONObject()
                try {
                    current!!.put("tool", tool).put("teeth", teeth).put("spacing", spacing)
                        .put("angle", angle).put("strength", strength)
                        .put("points", points).put("directions", directions).put("breaks", breaks)
                } catch (impossible: JSONException) {
                    throw IllegalStateException(impossible)
                }
                sample(event, -1)
            }

            MotionEvent.ACTION_POINTER_DOWN -> if (current != null) {
                if (secondaryId < 0) {
                    secondaryId = event.getPointerId(event.actionIndex)
                    alignmentOffset = null
                }
                sample(event, -1)
            }

            MotionEvent.ACTION_MOVE -> if (current != null) {
                rakeHaptic(event)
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
                    val next = event.findPointerIndex(primaryId)
                    if (next >= 0) {
                        hapticX = event.getX(next)
                        hapticY = event.getY(next)
                    }
                    lift = true // Do not draw a line between the two finger positions.
                }
                secondaryId = -1
                alignmentOffset = null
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
                    val activeTool = current!!.optString("tool")
                    if (activeTool != "Rake" || !lift) sample(event, -1)
                    val hasRakeSegment = activeTool != "Rake" ||
                        (1 until points!!.length() / 2).any { index ->
                            !breaks!!.optBoolean(index) &&
                                (points!!.optInt(index * 2) != points!!.optInt(index * 2 - 2) ||
                                 points!!.optInt(index * 2 + 1) != points!!.optInt(index * 2 - 1))
                        }
                    if (hasRakeSegment && (activeTool != "Stone" || points!!.length() >= 6)) {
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
                alignmentOffset = null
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
