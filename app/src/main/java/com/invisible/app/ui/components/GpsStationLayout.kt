package com.invisible.app.ui.components

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Геометрия станции для старого Canvas-кода в GpsSonarScreen (сама 3D-модель удалена). */
object StationLayout {
    const val VIEW_H_FRAC = 0.23f
    const val AXIS_X_FRAC = 0.76f
    const val FOV_DEG = 45.0
    const val PITCH_DEG = 20f
    private const val DIST = 3.8f
    private const val TARGET_Y = 0.05f
    const val DOCK_MODEL_Y = -1.80f
    const val BEACON_MODEL_Y = 1.06f
    const val RED_BEACON_MODEL_Y = -1.50f

    /** Экранная координата Y (пиксели) точки оси станции на высоте [modelY] при высоте экрана [screenH]. */
    fun screenY(modelY: Float, screenH: Float): Float {
        val th = Math.toRadians(PITCH_DEG.toDouble())
        val vy = modelY - (TARGET_Y + DIST * sin(th))
        val vz = -(DIST * cos(th))
        val d = vy * (-sin(th)) + vz * (-cos(th))
        val up = vy * cos(th) + vz * (-sin(th))
        val ndc = up / (d * tan(Math.toRadians(FOV_DEG / 2.0)))
        return (screenH * VIEW_H_FRAC * (0.5 - 0.5 * ndc)).toFloat()
    }
}
