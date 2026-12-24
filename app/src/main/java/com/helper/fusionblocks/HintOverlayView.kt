package com.helper.fusionblocks

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * Transparent non-touchable overlay that draws glowing placement guides
 * directly on top of the Fusion Blocks board and labels tray pieces 1, 2, 3.
 */
class HintOverlayView(context: Context) : View(context) {

    private val slotColors = intArrayOf(
        Color.parseColor("#22D3EE"), // Slot 1 - Cyan
        Color.parseColor("#10B981"), // Slot 2 - Emerald
        Color.parseColor("#F59E0B")  // Slot 3 - Amber
    )

    private var config: CalibrationConfig = CalibrationConfig.DEFAULT
    private var hints: List<PlacementHint> = emptyList()
    private var active: Boolean = false
    private var showCalibrationBox: Boolean = false

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = 36f
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val calPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#F43F5E")
    }

    fun updateState(
        cfg: CalibrationConfig,
        newHints: List<PlacementHint>,
        isActive: Boolean,
        calibrating: Boolean
    ) {
        config = cfg
        hints = newHints
        active = isActive
        showCalibrationBox = calibrating
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val boardRect = config.boardRect(width, height)
        val trayRect = config.trayRect(width, height)

        if (showCalibrationBox) {
            canvas.drawRect(boardRect, calPaint)
            canvas.drawRect(trayRect, calPaint)
            val grid = config.gridSize
            val cw = boardRect.width() / grid
            val ch = boardRect.height() / grid
            calPaint.strokeWidth = 1.5f
            for (i in 1 until grid) {
                canvas.drawLine(boardRect.left + i * cw, boardRect.top, boardRect.left + i * cw, boardRect.bottom, calPaint)
                canvas.drawLine(boardRect.left, boardRect.top + i * ch, boardRect.right, boardRect.top + i * ch, calPaint)
            }
            calPaint.strokeWidth = 5f
            return
        }

        if (!active || hints.isEmpty()) return

        val n = config.gridSize
        val cellW = boardRect.width() / n
        val cellH = boardRect.height() / n

        // Draw each recommended placement (1, 2, 3) on the board
        hints.forEachIndexed { orderIdx, hint ->
            val color = slotColors[hint.slotIndex.coerceIn(0, 2)]
            val alphaFill = if (orderIdx == 0) 95 else 48
            fillPaint.color = Color.argb(alphaFill, Color.red(color), Color.green(color), Color.blue(color))
            strokePaint.color = color
            strokePaint.strokeWidth = if (orderIdx == 0) 7f else 4f

            var labelX = 0f
            var labelY = 0f
            var labelPlaced = false

            for (dr in hint.cells.indices) {
                for (dc in hint.cells[dr].indices) {
                    if (!hint.cells[dr][dc]) continue
                    val r = hint.row + dr
                    val c = hint.col + dc
                    val cellRect = RectF(
                        boardRect.left + c * cellW + 3f,
                        boardRect.top + r * cellH + 3f,
                        boardRect.left + (c + 1) * cellW - 3f,
                        boardRect.top + (r + 1) * cellH - 3f
                    )
                    canvas.drawRoundRect(cellRect, 10f, 10f, fillPaint)
                    canvas.drawRoundRect(cellRect, 10f, 10f, strokePaint)
                    if (!labelPlaced) {
                        labelX = cellRect.centerX()
                        labelY = cellRect.centerY()
                        labelPlaced = true
                    }
                }
            }

            // Draw step order badge on the target placement
            if (labelPlaced) {
                badgePaint.color = color
                canvas.drawCircle(labelX, labelY, 22f, badgePaint)
                canvas.drawText("${hint.slotIndex + 1}", labelX, labelY + 13f, textPaint)
            }

            // Draw matching badge above the corresponding slot in the bottom tray
            val slotW = trayRect.width() / 3f
            val tx = trayRect.left + (hint.slotIndex + 0.5f) * slotW
            val ty = trayRect.top - 16f
            badgePaint.color = color
            canvas.drawCircle(tx, ty, 20f, badgePaint)
            canvas.drawText("${hint.slotIndex + 1}", tx, ty + 12f, textPaint)
        }
    }
}
