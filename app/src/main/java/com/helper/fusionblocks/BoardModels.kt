package com.helper.fusionblocks

import android.graphics.RectF

data class BlockPiece(
    val slotIndex: Int,          // 0, 1, or 2 in the bottom tray
    val cells: Array<BooleanArray>,
    val trayBounds: RectF        // Screen-space bounds of the piece slot
) {
    val rows: Int get() = cells.size
    val cols: Int get() = if (cells.isNotEmpty()) cells[0].size else 0
}

data class PlacementHint(
    val slotIndex: Int,          // 0, 1, or 2 (displayed as 1, 2, 3)
    val row: Int,                // Top-left grid row on the board
    val col: Int,                // Top-left grid col on the board
    val cells: Array<BooleanArray>,
    val clearsLines: Int
)

data class CalibrationConfig(
    val gridSize: Int,
    val boardLeftRatio: Float,
    val boardTopRatio: Float,
    val boardRightRatio: Float,
    val boardBottomRatio: Float,
    val trayLeftRatio: Float,
    val trayTopRatio: Float,
    val trayRightRatio: Float,
    val trayBottomRatio: Float
) {
    fun boardRect(width: Int, height: Int): RectF = RectF(
        boardLeftRatio * width,
        boardTopRatio * height,
        boardRightRatio * width,
        boardBottomRatio * height
    )

    fun trayRect(width: Int, height: Int): RectF = RectF(
        trayLeftRatio * width,
        trayTopRatio * height,
        trayRightRatio * width,
        trayBottomRatio * height
    )

    companion object {
        // Calibrated directly from Fusion Blocks screenshot (with inline ad banner beside tray)
        val DEFAULT = CalibrationConfig(
            gridSize = 8,
            boardLeftRatio = 0.1076f,
            boardTopRatio = 0.1967f,
            boardRightRatio = 0.8916f,
            boardBottomRatio = 0.5818f,
            trayLeftRatio = 0.0756f,
            trayTopRatio = 0.7641f,
            trayRightRatio = 0.6427f,
            trayBottomRatio = 0.8997f
        )
    }
}
