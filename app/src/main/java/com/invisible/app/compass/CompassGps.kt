package com.invisible.app.compass

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.telephony.TelephonyManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

private const val LIMA_LAT = -12.05
private const val LIMA_LON = -77.04
private const val LIMA_RADIUS_M = 150_000f

/** Координаты, высота, скорость и курс для Compass из системного LocationManager. */
class CompassGps(context: Context) : LocationListener {
    private val app = context.applicationContext
    private val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var running = false
    private var lastGpsMs = 0L
    private var network: Location? = null
    private val phone = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    private val prefs = app.getSharedPreferences("compass_gps", Context.MODE_PRIVATE)
    private var savedMs = 0L
    private var lastSpoofMs = 0L

    /** 0 — подмены нет, 1 — GPS подменён, 2 — почерк РЭБ «Lima». */
    var spoof by mutableStateOf(0)
        private set

    var location by mutableStateOf<CompassLocation?>(loadSaved())
        private set
    var course by mutableStateOf<CompassGnssCourse?>(null)
        private set
    var status by mutableStateOf("Поиск спутников…")
        private set

    private fun loadSaved(): CompassLocation? {
        if (!prefs.contains("lat")) return null
        return CompassLocation(
            prefs.getFloat("lat", 0f).toDouble(), prefs.getFloat("lon", 0f).toDouble(),
            prefs.getFloat("alt", 0f).toDouble(), prefs.getLong("time", 0L)
        )
    }

    private val scratch = FloatArray(1)

    private fun distanceM(a: Location, lat: Double, lon: Double): Float {
        Location.distanceBetween(a.latitude, a.longitude, lat, lon, scratch)
        return scratch[0]
    }

    /**
     * Проверка произвольной точки по стране мобильной сети: украинская сеть и точка за пределами Украины —
     * подмена (1), рядом с Лимой — почерк РЭБ «Lima» (2). Нужна для координат, пришедших от вызывающего кода.
     */
    fun judge(lat: Double, lon: Double): Int {
        val ukraine = phone?.networkCountryIso.equals("ua", ignoreCase = true)
        if (!ukraine || !isOutsideUkraine(lat, lon)) return 0
        Location.distanceBetween(lat, lon, LIMA_LAT, LIMA_LON, scratch)
        return if (scratch[0] < LIMA_RADIUS_M) 2 else 1
    }

    private fun isOutsideUkraine(lat: Double, lon: Double) = lat !in 43.5..53.0 || lon !in 21.0..41.0

    /** Сверяет точку со страной мобильной сети и, для GPS, с сетевым положением. */
    private fun check(l: Location, fromGps: Boolean): Int {
        val byCountry = judge(l.latitude, l.longitude)
        if (byCountry != 0) return byCountry
        val net = network
        if (fromGps && net != null && l.time - net.time < 120_000L &&
            distanceM(l, net.latitude, net.longitude) > 200_000f
        ) return 1
        return 0
    }

    private fun granted(permission: String) =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun hasPermission() = granted(Manifest.permission.ACCESS_FINE_LOCATION)

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        if (!hasPermission() && !granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            status = "Нет разрешения на геолокацию"
            return
        }
        status = if (manager.isLocationEnabled) "Поиск спутников…" else "Включите геолокацию в телефоне"
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            runCatching {
                manager.getLastKnownLocation(provider)?.let { apply(it, live = false) }
                manager.requestLocationUpdates(provider, 1000L, 0f, this, Looper.getMainLooper())
                running = true
            }
        }
    }

    fun stop() {
        manager.removeUpdates(this)
        running = false
    }

    private fun apply(l: Location, live: Boolean) {
        val now = System.currentTimeMillis()
        val old = location
        val fromGps = l.provider == LocationManager.GPS_PROVIDER
        val verdict = check(l, fromGps)
        if (verdict != 0) {
            // Check freshness via monotonic elapsedRealtimeNanos (GPS timestamp is often spoofed during EW)
            val ageMs = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000L
            if (live && ageMs <= 30_000L) {
                spoof = verdict
                lastSpoofMs = now
                course = null
            }
            return
        }
        if (fromGps && live) {
            spoof = 0
            lastSpoofMs = 0L
        } else if (spoof != 0 && now - lastSpoofMs > 20_000L) {
            spoof = 0
            lastSpoofMs = 0L
        }
        if (!fromGps) network = l
        // сетевая точка не должна перебивать свежий спутниковый фикс
        if (!fromGps && spoof == 0 && l.time - lastGpsMs < 15_000L) return
        if (!live && spoof == 0 && old != null && old.timeMs >= l.time) return
        if (fromGps) lastGpsMs = l.time
        val altitude = if (l.hasAltitude()) l.altitude else old?.altitudeM ?: 0.0
        location = CompassLocation(l.latitude, l.longitude, altitude, l.time)
        if (l.time - savedMs > 60_000L) {
            savedMs = l.time
            prefs.edit()
                .putFloat("lat", l.latitude.toFloat()).putFloat("lon", l.longitude.toFloat())
                .putFloat("alt", altitude.toFloat()).putLong("time", l.time).apply()
        }
        if (live && spoof == 0 && l.hasSpeed()) course = CompassGnssCourse(l.bearing, l.speed, System.currentTimeMillis())
    }

    override fun onLocationChanged(location: Location) = apply(location, live = true)

    override fun onProviderEnabled(provider: String) {
        status = "Поиск спутников…"
    }

    override fun onProviderDisabled(provider: String) {
        if (!manager.isLocationEnabled) status = "Включите геолокацию в телефоне"
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
}


