package com.invisible.app.compass

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Относительно какого севера измерен курс. */
enum class NorthRef { MAGNETIC, TRUE }

/**
 * Последняя известная координата. Её передаёт вызывающий код (GPS / погода),
 * сам Compass геолокацию не запрашивает и разрешений не просит.
 * [timeMs] — время фикса в миллисекундах эпохи (как у android.location.Location.time).
 */
data class CompassLocation(
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Double,
    val timeMs: Long
)

/**
 * Необязательный курс движения от GNSS (относительно истинного севера).
 * Рисуется отдельной меткой и никогда не смешивается с курсом корпуса.
 */
data class CompassGnssCourse(
    val bearingDeg: Float,
    val speedMps: Float,
    val timeMs: Long
)

/**
 * Единый поток данных для всех режимов. Один объект, поля обновляются на главном потоке
 * (без аллокаций на каждое событие датчика).
 */
class CompassReading {
    /** Курс корпуса, градусы [0, 360), относительно [northRef]. */
    var azimuthDeg = 0f
    var northRef = NorthRef.MAGNETIC
    var hasHeading = false

    /** true, если сейчас курс идёт от FusedOrientationProviderClient, false — от SensorManager. */
    var fusedActive = false

    /** Вектор «вверх» в системе координат телефона (третья строка матрицы поворота): для пузырька уровня. */
    var levelX = 0f
    var levelY = 0f
    var levelZ = 1f

    /** Магнитное поле, мкТл. */
    var bxUt = 0f
    var byUt = 0f
    var bzUt = 0f
    var fieldUt = 0f
    var hasField = false

    /** Модуль угловой скорости, °/с. */
    var gyroDps = 0f
    var hasGyro = false
}

internal const val DEG2RAD = 0.017453292f
internal const val RAD2DEG = 57.29578f

/** Приведение угла к [0, 360). Это только оборачивание, усреднения градусов нет. */
internal fun wrap360(a: Float): Float {
    var r = a % 360f
    if (r < 0f) r += 360f
    if (r >= 360f) r -= 360f
    return r
}

/** Кратчайшая знаковая разность углов (to − from) в (−180, 180] через sin/cos и atan2. */
internal fun angleDiff(to: Float, from: Float): Float {
    val d = (to - from) * DEG2RAD
    return atan2(sin(d), cos(d)) * RAD2DEG
}
