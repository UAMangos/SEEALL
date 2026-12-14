package com.invisible.app.compass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.google.android.gms.location.DeviceOrientation
import com.google.android.gms.location.DeviceOrientationListener
import com.google.android.gms.location.DeviceOrientationRequest
import com.google.android.gms.location.FusedOrientationProviderClient
import com.google.android.gms.location.LocationServices
import kotlin.math.abs
import kotlin.math.sqrt

/** false отключает Fused целиком: остаётся только SensorManager (обязательный откат). */
private const val FUSED_ENABLED = true

/**
 * true: headingDegrees от Fused Orientation считается курсом относительно ИСТИННОГО севера.
 * Это допущение, его нужно сверить на устройстве (см. отчёт). Если окажется магнитным — поставить false.
 */
private const val FUSED_HEADING_IS_TRUE_NORTH = true

/** Если Fused молчит дольше этого времени, курс берётся из ROTATION_VECTOR. */
private const val FUSED_STALE_MS = 1500L

/**
 * Единый источник данных Compass.
 * Курс: FusedOrientationProviderClient (основной) → TYPE_ROTATION_VECTOR (откат).
 * Уровень (пузырёк) всегда считается из ROTATION_VECTOR. Плюс магнитометр и гироскоп.
 * Все колбэки приходят на главный поток. [stop] идемпотентен.
 */
class CompassSensors(context: Context) {

    private val app = context.applicationContext
    private val sm = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val rotSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val magSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val gyroSensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    val reading = CompassReading()

    val hasRotationSensor: Boolean get() = rotSensor != null
    val hasMagnetometer: Boolean get() = magSensor != null

    private val rot = FloatArray(9)
    private val rotRemapped = FloatArray(9)
    private val ori = FloatArray(3)

    private var upright = false
    private var rotValid = false
    private var rotAzimuth = 0f

    private var fusedClient: FusedOrientationProviderClient? = null
    private var fusedListener: DeviceOrientationListener? = null
    private var fusedHeading = 0f
    private var fusedAtMs = 0L

    private var started = false

    /** false при подмене GPS: Fused берёт склонение по системной (ложной) точке, поэтому его не слушаем. */
    var trustLocation = true

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> onRotation(event)
                Sensor.TYPE_MAGNETIC_FIELD -> onMagnetic(event)
                Sensor.TYPE_GYROSCOPE -> onGyro(event)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        if (started) return
        started = true
        val delay = SensorManager.SENSOR_DELAY_GAME
        rotSensor?.let { sm.registerListener(listener, it, delay) }
        magSensor?.let { sm.registerListener(listener, it, delay) }
        gyroSensor?.let { sm.registerListener(listener, it, delay) }
        startFused()
    }

    fun stop() {
        if (!started) return
        started = false
        sm.unregisterListener(listener)
        stopFused()
        fusedAtMs = 0L
    }

    // ---------- Fused Orientation (основной источник курса) ----------

    private fun startFused() {
        if (!FUSED_ENABLED) return
        try {
            val client = LocationServices.getFusedOrientationProviderClient(app)
            val request = DeviceOrientationRequest.Builder(DeviceOrientationRequest.OUTPUT_PERIOD_DEFAULT).build()
            val l = DeviceOrientationListener { o: DeviceOrientation -> onFused(o) }
            client.requestOrientationUpdates(request, app.mainExecutor, l)
                .addOnFailureListener { fusedAtMs = 0L }
            fusedClient = client
            fusedListener = l
        } catch (t: Throwable) {
            fusedClient = null
            fusedListener = null
        }
    }

    private fun stopFused() {
        val c = fusedClient
        val l = fusedListener
        fusedClient = null
        fusedListener = null
        if (c != null && l != null) {
            try {
                c.removeOrientationUpdates(l)
            } catch (t: Throwable) {
                // клиент уже снят: ничего не делаем
            }
        }
    }

    private fun onFused(o: DeviceOrientation) {
        val h = o.headingDegrees
        if (h.isNaN()) return
        fusedHeading = h
        fusedAtMs = SystemClock.elapsedRealtime()
        publishHeading()
    }

    // ---------- SensorManager ----------

    private fun onRotation(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rot, e.values)

        // Уровень: «вверх» в осях телефона (третья строка матрицы).
        val r = reading
        r.levelX = rot[6]
        r.levelY = rot[7]
        r.levelZ = rot[8]

        // Когда телефон стоит почти вертикально, курс по оси Y неустойчив:
        // переходим на ось камеры (remapCoordinateSystem X, Z). Гистерезис против дребезга.
        val flatness = abs(rot[8])
        if (!upright && flatness < 0.55f) upright = true
        else if (upright && flatness > 0.75f) upright = false

        val source = if (upright && SensorManager.remapCoordinateSystem(
                rot, SensorManager.AXIS_X, SensorManager.AXIS_Z, rotRemapped
            )
        ) rotRemapped else rot
        SensorManager.getOrientation(source, ori)
        rotAzimuth = wrap360(Math.toDegrees(ori[0].toDouble()).toFloat())
        rotValid = true
        publishHeading()
    }

    private fun onMagnetic(e: SensorEvent) {
        val r = reading
        val x = e.values[0]
        val y = e.values[1]
        val z = e.values[2]
        r.bxUt = x
        r.byUt = y
        r.bzUt = z
        r.fieldUt = sqrt(x * x + y * y + z * z)
        r.hasField = true
    }

    private fun onGyro(e: SensorEvent) {
        val x = e.values[0]
        val y = e.values[1]
        val z = e.values[2]
        reading.gyroDps = sqrt(x * x + y * y + z * z) * RAD2DEG
        reading.hasGyro = true
    }

    private fun publishHeading() {
        val r = reading
        val now = SystemClock.elapsedRealtime()
        if (FUSED_ENABLED && trustLocation && fusedAtMs != 0L && now - fusedAtMs < FUSED_STALE_MS) {
            r.azimuthDeg = wrap360(fusedHeading)
            r.northRef = if (FUSED_HEADING_IS_TRUE_NORTH) NorthRef.TRUE else NorthRef.MAGNETIC
            r.fusedActive = true
            r.hasHeading = true
        } else if (rotValid) {
            r.azimuthDeg = rotAzimuth
            r.northRef = NorthRef.MAGNETIC
            r.fusedActive = false
            r.hasHeading = true
        }
    }
}
