package com.example.demineur_multi.ui

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.ViewConfiguration
import android.util.Log
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.example.demineur_multi.R
import com.example.demineur_multi.model.Cell
import com.example.demineur_multi.model.Game
import com.example.demineur_multi.model.GameStatus
import kotlin.math.max
import kotlin.math.min

class MinesweeperView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val spriteSheet = SpriteSheet(context)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var cells: List<List<Cell>> = emptyList()
    private var gameStatus: GameStatus = GameStatus.WAITING

    private val baseCellSize = 32f * resources.displayMetrics.density
    private var gridWidth = 0f
    private var gridHeight = 0f

    private val transform = Matrix()
    private val inverse = Matrix()
    private var currentScale = 1f
    private var minScale = 1f
    private val maxScale = 5f
    private var translationXValue = 0f
    private var translationYValue = 0f
    private var isPanning = false
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchDownTime = 0L
    private var touchMoved = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var ignoreMoveUntil = 0L

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean = cells.isNotEmpty()

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            if (cells.isEmpty()) return false

            val newScale = (currentScale * detector.scaleFactor).coerceIn(minScale, maxScale)
            if (kotlin.math.abs(newScale - currentScale) < 0.001f) return false

            // Compute inverse of current transform to map the gesture focus point
            // from view coordinates to content (grid) coordinates. Anchoring the
            // zoom on that content point keeps the camera stable across repeated zooms.
            val inv = Matrix()
            transform.invert(inv)
            val viewFocus = floatArrayOf(detector.focusX, detector.focusY)
            inv.mapPoints(viewFocus)
            val contentX = viewFocus[0]
            val contentY = viewFocus[1]

            // Apply the scale and update translation so that the content point
            // remains under the same view (screen) coordinate.
            currentScale = newScale
            translationXValue = detector.focusX - contentX * currentScale
            translationYValue = detector.focusY - contentY * currentScale

            clampTranslations()
            updateMatrix()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            clampTranslations()
            updateMatrix()
        }
    })

    private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        // Use onSingleTapUp to handle taps immediately (no 300ms single-tap confirmation delay)
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (cells.isEmpty()) return false
            handleTap(e.x, e.y, false)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (cells.isNotEmpty()) {
                handleTap(e.x, e.y, true)
            }
        }
    })

    var onCellInteraction: ((row: Int, col: Int, isLongPress: Boolean) -> Unit)? = null

    companion object {
        private const val TAG = "MinesweeperView"
    }

    fun setGameState(game: Game?) {
        // Preserve current transform (scale/translation) across frequent updates
        // unless the grid size changed or the new state is empty (reset)
        val oldRows = cells.size
        val oldCols = if (cells.isNotEmpty()) cells.first().size else 0

        val newCells = game?.cells ?: emptyList()
        val newRows = newCells.size
        val newCols = if (newCells.isNotEmpty()) newCells.first().size else 0

        cells = newCells
        gameStatus = game?.status ?: GameStatus.WAITING

        requestLayout()

        // Only reset the transform when the grid dimensions changed (new game or resize)
        // or when the grid becomes empty (explicit reset). Otherwise keep current zoom.
        val shouldReset = (oldRows != newRows) || (oldCols != newCols) || newRows == 0

        Log.d(TAG, "setGameState: old=${oldRows}x${oldCols} new=${newRows}x${newCols} shouldReset=$shouldReset currentScale=$currentScale")

        if (shouldReset) {
            post {
                resetTransform()
                invalidate()
            }
        } else {
            // Just redraw with current transform preserved
            post { invalidate() }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { resetTransform() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(ContextCompat.getColor(context, R.color.minefield_bg))

        if (cells.isEmpty()) {
            return
        }

        canvas.save()
        canvas.concat(transform)

        val rows = cells.size
        val cols = cells.first().size
        val visible = computeVisibleRange(rows, cols)
        val rect = RectF()

        for (row in visible.top until visible.bottom) {
            val rowList = cells[row]
            for (col in visible.left until visible.right) {
                val cell = rowList[col]
                rect.set(
                    col * baseCellSize,
                    row * baseCellSize,
                    (col + 1) * baseCellSize,
                    (row + 1) * baseCellSize
                )
                canvas.drawBitmap(spriteSheet.getBitmapFor(cell, gameStatus), null, rect, paint)
            }
        }

        canvas.restore()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
    // Only feed scale events when more than one pointer is present to avoid
    // accidental scale detection on single-finger moves.
    val scaleHandled = if (event.pointerCount > 1) scaleDetector.onTouchEvent(event) else false
    val tapHandled = tapDetector.onTouchEvent(event)
    val scaleInProgress = scaleDetector.isInProgress && event.pointerCount > 1

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                // If we recently handled a tap, ignore immediate panning to avoid
                // accidental pan/scale caused by quick tap+move sequences.
                val now = System.currentTimeMillis()
                isPanning = now >= ignoreMoveUntil
                touchDownX = event.x
                touchDownY = event.y
                touchDownTime = now
                touchMoved = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount > 1) {
                    isPanning = false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                // detect movement relative to initial down to decide if it's a tap
                val totalDx = event.x - touchDownX
                val totalDy = event.y - touchDownY
                val movedDistance = kotlin.math.hypot(totalDx.toDouble(), totalDy.toDouble())
                if (!touchMoved && movedDistance > touchSlop) {
                    touchMoved = true
                    // If movement exceeds touchSlop, start panning even if we're within
                    // the short ignore window — user intends to move.
                    if (!isPanning && !scaleInProgress) {
                        isPanning = true
                        // initialize last touch to avoid jump
                        lastTouchX = event.x
                        lastTouchY = event.y
                        Log.d(TAG, "Start panning due to movement: movedDistance=$movedDistance")
                    }
                }

                if (!scaleInProgress && isPanning) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    translationXValue += dx
                    translationYValue += dy
                    lastTouchX = event.x
                    lastTouchY = event.y
                    clampTranslations()
                    updateMatrix()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPanning = false
                clampTranslations()
                updateMatrix()
            }
        }

        // Fallback: if GestureDetector didn't handle the tap (tapHandled==false), but the touch
        // sequence looks like a quick tap (no significant move, short duration), handle it here.
        if ((event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) && !tapHandled && !scaleDetector.isInProgress) {
            val duration = System.currentTimeMillis() - touchDownTime
            if (!touchMoved && duration < 300) {
                Log.d(TAG, "Fallback tap detected: x=${event.x} y=${event.y} duration=$duration moved=$touchMoved")
                handleTap(event.x, event.y, false)
            }
        }

        return scaleHandled || tapHandled || isPanning || super.onTouchEvent(event)
    }

    private fun handleTap(x: Float, y: Float, longPress: Boolean) {
        Log.d(TAG, "handleTap: x=$x y=$y longPress=$longPress scale=$currentScale tx=$translationXValue ty=$translationYValue")
        // Suppress immediate panning for a short window after handling a tap
        ignoreMoveUntil = System.currentTimeMillis() + 200
        isPanning = false
        val point = floatArrayOf(x, y)
        // Ensure inverse matrix is up-to-date: compute it fresh from current transform
        val currentInverse = Matrix()
        if (!transform.invert(currentInverse)) {
            Log.w(TAG, "Failed to invert transform matrix, treating tap as identity")
            // If inversion fails, use the point as-is
        }
        currentInverse.mapPoints(point)
        val col = (point[0] / baseCellSize).toInt()
        val row = (point[1] / baseCellSize).toInt()
        Log.d(TAG, "mapped to row=$row col=$col (point after inverse: x=${point[0]} y=${point[1]} baseCellSize=$baseCellSize)")
        if (row in cells.indices && col in cells[row].indices) {
            onCellInteraction?.invoke(row, col, longPress)
        }
    }

    private fun computeVisibleRange(rows: Int, cols: Int): Rect {
        val viewRect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val mapped = RectF()
        val matrix = Matrix()
        transform.invert(matrix)
        matrix.mapRect(mapped, viewRect)

        val left = (mapped.left / baseCellSize).toInt().coerceIn(0, cols)
        val top = (mapped.top / baseCellSize).toInt().coerceIn(0, rows)
        val right = (mapped.right / baseCellSize).toInt().plus(2).coerceIn(0, cols)
        val bottom = (mapped.bottom / baseCellSize).toInt().plus(2).coerceIn(0, rows)
        return Rect(left, top, right, bottom)
    }

    private fun resetTransform() {
        if (cells.isEmpty() || width == 0 || height == 0) {
            transform.reset()
            inverse.reset()
            currentScale = 1f
            translationXValue = 0f
            translationYValue = 0f
            return
        }

        val rows = cells.size
        val cols = cells.first().size
        gridWidth = cols * baseCellSize
        gridHeight = rows * baseCellSize

        val fitScale = min(width / gridWidth, height / gridHeight).coerceAtMost(1f)
        minScale = fitScale
        currentScale = fitScale

        translationXValue = (width - gridWidth * currentScale) / 2f
        translationYValue = (height - gridHeight * currentScale) / 2f
        updateMatrix()
    }

    private fun clampTranslations() {
        if (gridWidth == 0f || gridHeight == 0f) return

        val scaledWidth = gridWidth * currentScale
        val scaledHeight = gridHeight * currentScale

        translationXValue = if (scaledWidth <= width) {
            (width - scaledWidth) / 2f
        } else {
            translationXValue.coerceIn(width - scaledWidth, 0f)
        }

        translationYValue = if (scaledHeight <= height) {
            (height - scaledHeight) / 2f
        } else {
            translationYValue.coerceIn(height - scaledHeight, 0f)
        }
    }

    private fun updateMatrix() {
        transform.reset()
        transform.postScale(currentScale, currentScale)
        transform.postTranslate(translationXValue, translationYValue)
        transform.invert(inverse)
        invalidate()
    }

    private class SpriteSheet(private val context: Context) {
        private val cache: Map<String, Bitmap> = mapOf(
            "hidden" to loadBitmap(R.drawable.cachee),
            "flag" to loadBitmap(R.drawable.drapeau),
            "flag_wrong" to loadBitmap(R.drawable.drapeau_incorrect),
            "mine" to loadBitmap(R.drawable.bombe),
            "mine_hit" to loadBitmap(R.drawable.bombe_explosee),
            "0" to loadBitmap(R.drawable.vide),
            "1" to loadBitmap(R.drawable.un),
            "2" to loadBitmap(R.drawable.deux),
            "3" to loadBitmap(R.drawable.trois),
            "4" to loadBitmap(R.drawable.quatre),
            "5" to loadBitmap(R.drawable.cinq),
            "6" to loadBitmap(R.drawable.six),
            "7" to loadBitmap(R.drawable.sept),
            "8" to loadBitmap(R.drawable.huit)
        )

        fun getBitmapFor(cell: Cell, status: GameStatus): Bitmap {
            return when {
                !cell.isRevealed && cell.isFlagged && status != GameStatus.LOST -> cache.getValue("flag")
                !cell.isRevealed -> {
                    if (status == GameStatus.LOST && cell.isMine) {
                        cache.getValue("mine")
                    } else if (status == GameStatus.LOST && cell.isFlagged && !cell.isMine) {
                        cache.getValue("flag_wrong")
                    } else {
                        cache.getValue("hidden")
                    }
                }
                cell.isMine -> {
                    if (status == GameStatus.LOST) cache.getValue("mine_hit") else cache.getValue("mine")
                }
                cell.adjacentMines in 1..8 -> cache.getValue(cell.adjacentMines.toString())
                else -> cache.getValue("0")
            }
        }

        private fun loadBitmap(@DrawableRes resId: Int): Bitmap =
            BitmapFactory.decodeResource(context.resources, resId)
    }
}

