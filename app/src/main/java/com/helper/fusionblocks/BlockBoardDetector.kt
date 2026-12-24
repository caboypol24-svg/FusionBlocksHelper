package com.helper.fusionblocks

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Extracts the N×N board occupancy matrix and up to 3 candidate tray blocks
 * using exact calibrated ratios, glowing-border insets, and median background subtraction.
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

    /** Computes a quick fingerprint of the tray interior to detect when a piece is placed. */
    fun traySignature(bitmap: Bitmap, cfg: CalibrationConfig): Long {
        val tray = cfg.trayRect(bitmap.width, bitmap.height)
        val padX = tray.width() * 0.045f
        val padY = tray.height() * 0.10f
        val x0 = (tray.left + padX).toInt().coerceIn(0, bitmap.width - 1)
        val x1 = (tray.right - padX).toInt().coerceIn(x0 + 1, bitmap.width)
        val y0 = (tray.top + padY).toInt().coerceIn(0, bitmap.height - 1)
        val y1 = (tray.bottom - padY).toInt().coerceIn(y0 + 1, bitmap.height)

        var hash = 1125899906842597L
        val cols = 18
        val rows = 6
        for (r in 0 until rows) {
            val py = (y0 + (r + 0.5f) * (y1 - y0) / rows).toInt().coerceIn(y0, y1 - 1)
            for (c in 0 until cols) {
                val px = (x0 + (c + 0.5f) * (x1 - x0) / cols).toInt().coerceIn(x0, x1 - 1)
                val p = bitmap.getPixel(px, py)
                val quant = ((Color.red(p) shr 5) shl 6) or ((Color.green(p) shr 5) shl 3) or (Color.blue(p) shr 5)
                hash = hash * 31L + quant
            }
        }
        return hash
    }

    private fun detectBoard(bitmap: Bitmap, rect: RectF, gridSize: Int): Array<BooleanArray> {
        val cellW = rect.width() / gridSize
        val cellH = rect.height() / gridSize
        val samples = mutableListOf<Triple<Int, Int, Int>>()
        val gridRgb = Array(gridSize) { Array(gridSize) { Triple(0, 0, 0) } }

        // Sample only the inner center of each cell so bright cyan grid borders are avoided
        val radius = (min(cellW, cellH) * 0.16f).toInt().coerceAtLeast(3)
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                val cx = (rect.left + (c + 0.5f) * cellW).toInt().coerceIn(0, bitmap.width - 1)
                val cy = (rect.top + (r + 0.5f) * cellH).toInt().coerceIn(0, bitmap.height - 1)
                val rgb = avgColor(bitmap, cx, cy, radius)
                gridRgb[r][c] = rgb
                samples.add(rgb)
            }
        }

        // Empty board cells are uniform dark navy (lowest luminance cluster)
        val sortedByLum = samples.sortedBy { lum(it) }
        val bgSlice = sortedByLum.take((sortedByLum.size / 3).coerceAtLeast(1))
        val bg = Triple(
            bgSlice.map { it.first }.average().toInt(),
            bgSlice.map { it.second }.average().toInt(),
            bgSlice.map { it.third }.average().toInt()
        )

        val board = Array(gridSize) { BooleanArray(gridSize) }
        for (r in 0 until gridSize) {
            for (c in 0 until gridSize) {
                val rgb = gridRgb[r][c]
                val dist = colorDist(rgb, bg)
                val dLum = lum(rgb) - lum(bg)
                board[r][c] = dist > 55.0 || dLum > 42.0
            }
        }
        return board
    }

    private fun detectTrayPieces(bitmap: Bitmap, trayRect: RectF): List<BlockPiece> {
        val pieces = mutableListOf<BlockPiece>()
        // Inset removes the glowing blue border around the tray container
        val padX = trayRect.width() * 0.045f
        val padY = trayRect.height() * 0.10f
        val innerLeft = trayRect.left + padX
        val innerRight = trayRect.right - padX
        val innerTop = trayRect.top + padY
        val innerBottom = trayRect.bottom - padY
        val slotW = (innerRight - innerLeft) / 3f
        val tilePx = max(trayRect.height() * 0.138f, 16f)

        for (slot in 0 until 3) {
            val sRect = RectF(
                innerLeft + slot * slotW,
                innerTop,
                innerLeft + (slot + 1) * slotW,
                innerBottom
            )
            val shape = extractPieceInSlot(bitmap, sRect, tilePx)
            if (shape != null) {
                pieces.add(BlockPiece(slot, shape, sRect))
            }
        }
        return pieces
    }

    private fun extractPieceInSlot(
        bitmap: Bitmap,
        slotRect: RectF,
        tilePx: Float
    ): Array<BooleanArray>? {
        val left = slotRect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = slotRect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = slotRect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = slotRect.bottom.toInt().coerceIn(top + 1, bitmap.height)

        // Median RGB across the slot reliably gives the dark navy tray background
        val rs = ArrayList<Int>(400)
        val gs = ArrayList<Int>(400)
        val bs = ArrayList<Int>(400)
        val step = max(2, min(right - left, bottom - top) / 28)

        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val p = bitmap.getPixel(x, y)
                rs.add(Color.red(p))
                gs.add(Color.green(p))
                bs.add(Color.blue(p))
                x += step
            }
            y += step
        }
        if (rs.isEmpty()) return null
        rs.sort(); gs.sort(); bs.sort()
        val mid = rs.size / 2
        val bg = Triple(rs[mid], gs[mid], bs[mid])

        var minX = right
        var maxX = left
        var minY = bottom
        var maxY = top
        var count = 0

        y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val p = bitmap.getPixel(x, y)
                val rgb = Triple(Color.red(p), Color.green(p), Color.blue(p))
                if (colorDist(rgb, bg) > 60.0) {
                    count++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                x += step
            }
            y += step
        }

        if (count < 8 || (maxX - minX) < 12 || (maxY - minY) < 12) return null

        val bw = (maxX - minX + step).toFloat()
        val bh = (maxY - minY + step).toFloat()
        val cols = (bw / tilePx).roundToInt().coerceIn(1, 5)
        val rows = (bh / tilePx).roundToInt().coerceIn(1, 5)

        val grid = Array(rows) { BooleanArray(cols) }
        var anyFilled = false
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val cx = (minX + (c + 0.5f) * (bw / cols)).toInt().coerceIn(left, right - 1)
                val cy = (minY + (r + 0.5f) * (bh / rows)).toInt().coerceIn(top, bottom - 1)
                val rgb = avgColor(bitmap, cx, cy, 4)
                val filled = colorDist(rgb, bg) > 60.0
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
        return sqrt((dr * dr + dg * dg + db * db).toDouble())
    }

    private fun lum(c: Triple<Int, Int, Int>): Double =
        0.299 * c.first + 0.587 * c.second + 0.114 * c.third
}
