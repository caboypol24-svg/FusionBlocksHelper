package com.helper.fusionblocks

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Extracts the N×N board occupancy matrix and up to 3 candidate tray blocks
 * from a live screen frame using adaptive background color estimation.
 */
class BlockBoardDetector {

    data class DetectionResult(
        val board: Array<BooleanArray>,
        val pieces: List<BlockPiece>
    )

    fun detect(bitmap: Bitmap, cfg: CalibrationConfig): DetectionResult {
        val w = bitmap.width
        val h = bitmap.height
        val boardRect = cfg.boardRect(w, h)
        val trayRect = cfg.trayRect(w, h)

        val board = detectBoard(bitmap, boardRect, cfg.gridSize)
        val pieces = detectTrayPieces(bitmap, trayRect)
        return DetectionResult(board, pieces)
    }

    private fun detectBoard(bitmap: Bitmap, rect: RectF, gridSize: Int): Array<BooleanArray> {
        val cellW = rect.width() / gridSize
        val cellH = rect.height() / gridSize

        // Estimate background color using the darkest 25% of cell center pixels
        val samples = mutableListOf<Triple<Int, Int, Int>>()
        val gridRgb = Array(gridSize) { Array(gridSize) { Triple(0, 0, 0) } }

        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                val cx = (rect.left + (c + 0.5f) * cellW).toInt().coerceIn(0, bitmap.width - 1)
                val cy = (rect.top + (r + 0.5f) * cellH).toInt().coerceIn(0, bitmap.height - 1)
                val rgb = avgColor(bitmap, cx, cy, (min(cellW, cellH) * 0.18f).toInt().coerceAtLeast(2))
                gridRgb[r][c] = rgb
                samples.add(rgb)
            }
        }

        val sortedByLum = samples.sortedBy { lum(it) }
        val bgSlice = sortedByLum.take((sortedByLum.size / 4).coerceAtLeast(1))
        val bgR = bgSlice.map { it.first }.average()
        val bgG = bgSlice.map { it.second }.average()
        val bgB = bgSlice.map { it.third }.average()
        val bg = Triple(bgR.toInt(), bgG.toInt(), bgB.toInt())

        val board = Array(gridSize) { BooleanArray(gridSize) }
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                val rgb = gridRgb[r][c]
                val dist = colorDist(rgb, bg)
                val sat = saturation(rgb)
                // Occupied Fusion Blocks tiles have higher color contrast or saturation than the dark grid cell
                board[r][c] = dist > 48.0 || (sat > 0.35f && lum(rgb) > lum(bg) + 25.0)
            }
        }
        return board
    }

    private fun detectTrayPieces(bitmap: Bitmap, trayRect: RectF): List<BlockPiece> {
        val pieces = mutableListOf<BlockPiece>()
        val slotW = trayRect.width() / 3f

        for (slot in 0 until 3) {
            val sRect = RectF(
                trayRect.left + slot * slotW,
                trayRect.top,
                trayRect.left + (slot + 1) * slotW,
                trayRect.bottom
            )
            val shape = extractPieceInSlot(bitmap, sRect)
            if (shape != null) {
                pieces.add(BlockPiece(slot, shape, sRect))
            }
        }
        return pieces
    }

    private fun extractPieceInSlot(bitmap: Bitmap, slotRect: RectF): Array<BooleanArray>? {
        val left = slotRect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = slotRect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = slotRect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = slotRect.bottom.toInt().coerceIn(top + 1, bitmap.height)

        // Sample slot corners as background reference
        val bg = avgColor(bitmap, left + 4, top + 4, 3)

        val step = max(2, min(right - left, bottom - top) / 40)
        var minX = right
        var maxX = left
        var minY = bottom
        var maxY = top
        var found = false

        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val p = bitmap.getPixel(x, y)
                val rgb = Triple(Color.red(p), Color.green(p), Color.blue(p))
                if (colorDist(rgb, bg) > 52.0 && saturation(rgb) > 0.22f) {
                    found = true
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += step
            }
            y += step
        }

        if (!found || (maxX - minX) < 12 || (maxY - minY) < 12) return null

        // Estimate tile size by snapping bounding box into up to 5×5 unit cells
        val bw = (maxX - minX).toFloat()
        val bh = (maxY - minY).toFloat()
        val maxSpan = max(bw, bh)
        val cols = (bw / max(maxSpan / 5f, 18f)).toInt().coerceIn(1, 5)
        val rows = (bh / max(maxSpan / 5f, 18f)).toInt().coerceIn(1, 5)

        val grid = Array(rows) { BooleanArray(cols) }
        var anyFilled = false
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val cx = (minX + (c + 0.5f) * (bw / cols)).toInt().coerceIn(left, right - 1)
                val cy = (minY + (r + 0.5f) * (bh / rows)).toInt().coerceIn(top, bottom - 1)
                val rgb = avgColor(bitmap, cx, cy, 4)
                val filled = colorDist(rgb, bg) > 52.0 && saturation(rgb) > 0.22f
                grid[r][c] = filled
                if (filled) anyFilled = true
            }
        }
        return if (anyFilled) trim(grid) else null
    }

    private fun trim(grid: Array<BooleanArray>): Array<BooleanArray>? {
        val rows = grid.size
        val cols = grid[0].size
        var r0 = rows; var r1 = -1; var c0 = cols; var c1 = -1
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                if (grid[r][c]) {
                    r0 = min(r0, r); r1 = max(r1, r)
                    c0 = min(c0, c); c1 = max(c1, c)
                }
            }
        }
        if (r1 < r0 || c1 < c0) return null
        return Array(r1 - r0 + 1) { r ->
            BooleanArray(c1 - c0 + 1) { c -> grid[r0 + r][c0 + c] }
        }
    }

    private fun avgColor(bmp: Bitmap, cx: Int, cy: Int, radius: Int): Triple<Int, Int, Int> {
        var rSum = 0L; var gSum = 0L; var bSum = 0L; var count = 0L
        val x0 = (cx - radius).coerceAtLeast(0)
        val x1 = (cx + radius).coerceAtMost(bmp.width - 1)
        val y0 = (cy - radius).coerceAtLeast(0)
        val y1 = (cy + radius).coerceAtMost(bmp.height - 1)
        for (y in y0..y1) {
            for (x in x0..x1) {
                val p = bmp.getPixel(x, y)
                rSum += Color.red(p)
                gSum += Color.green(p)
                bSum += Color.blue(p)
                count++
            }
        }
        return if (count == 0L) Triple(0, 0, 0)
        else Triple((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
    }

    private fun colorDist(a: Triple<Int, Int, Int>, b: Triple<Int, Int, Int>): Double {
        val dr = a.first - b.first
        val dg = a.second - b.second
        val db = a.third - b.third
        return kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun lum(c: Triple<Int, Int, Int>): Double =
        0.299 * c.first + 0.587 * c.second + 0.114 * c.third

    private fun saturation(c: Triple<Int, Int, Int>): Float {
        val hsv = FloatArray(3)
        Color.RGBToHSV(c.first, c.second, c.third, hsv)
        return hsv[1]
    }
}
