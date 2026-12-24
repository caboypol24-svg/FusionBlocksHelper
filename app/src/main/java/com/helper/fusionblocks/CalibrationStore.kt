package com.helper.fusionblocks

import android.content.Context

object CalibrationStore {
    private const val PREF_NAME = "fusion_blocks_calibration_v2"

    fun load(context: Context): CalibrationConfig {
        val sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val d = CalibrationConfig.DEFAULT
        return CalibrationConfig(
            gridSize = sp.getInt("gridSize", d.gridSize),
            boardLeftRatio = sp.getFloat("bL", d.boardLeftRatio),
            boardTopRatio = sp.getFloat("bT", d.boardTopRatio),
            boardRightRatio = sp.getFloat("bR", d.boardRightRatio),
            boardBottomRatio = sp.getFloat("bB", d.boardBottomRatio),
            trayLeftRatio = sp.getFloat("tL", d.trayLeftRatio),
            trayTopRatio = sp.getFloat("tT", d.trayTopRatio),
            trayRightRatio = sp.getFloat("tR", d.trayRightRatio),
            trayBottomRatio = sp.getFloat("tB", d.trayBottomRatio)
        )
    }

    fun save(context: Context, cfg: CalibrationConfig) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("gridSize", cfg.gridSize)
            .putFloat("bL", cfg.boardLeftRatio)
            .putFloat("bT", cfg.boardTopRatio)
            .putFloat("bR", cfg.boardRightRatio)
            .putFloat("bB", cfg.boardBottomRatio)
            .putFloat("tL", cfg.trayLeftRatio)
            .putFloat("tT", cfg.trayTopRatio)
            .putFloat("tR", cfg.trayRightRatio)
            .putFloat("tB", cfg.trayBottomRatio)
            .apply()
    }
}
