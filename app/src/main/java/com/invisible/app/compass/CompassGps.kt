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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Координаты, высота, скорость и курс для Compass из системного LocationManager. */
class CompassGps(context: Context) : LocationListener {
    private val app = context.applicationContext
    private val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var running = false
    private var lastGpsMs = 0L

    var location by mutableStateOf<CompassLocation?>(null)
        private set
    var course by mutableStateOf<CompassGnssCourse?>(null)
        private set
    var status by mutableStateOf("Поиск спутников…")
        private set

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
        val old = location
        val fromGps = l.provider == LocationManager.GPS_PROVIDER
        // сетевая точка не должна перебивать свежий спутниковый фикс
        if (!fromGps && l.time - lastGpsMs < 15_000L) return
        if (!live && old != null && old.timeMs >= l.time) return
        if (fromGps) lastGpsMs = l.time
        val altitude = if (l.hasAltitude()) l.altitude else old?.altitudeM ?: 0.0
        location = CompassLocation(l.latitude, l.longitude, altitude, l.time)
        if (live && l.hasSpeed()) course = CompassGnssCourse(l.bearing, l.speed, System.currentTimeMillis())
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
