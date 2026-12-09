package com.invisible.app.data.system

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellIdentityNr
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

data class CellSnapshot(
    val operator: String,
    val networkType: String,
    val tech: String,
    val cellId: String,
    val area: String,
    val pci: String,
    val dbm: Int?,
    val level: Int,
    val asu: Int?,
    val timingAdvance: Int?,
    val mcc: String?,
    val mnc: String?,
    val cidNum: Long?,
    val areaNum: Int?,
    val simReady: Boolean
)

/** Запись о вышке из OpenCellID. [samples] — сколько измерений легло в её координаты (null — база не сообщила). */
data class TowerRecord(
    val lat: Double,
    val lon: Double,
    val samples: Int?,
    val rangeM: Int?
) {
    /** В одну запись легло одно измерение (или меньше): координаты могут быть просто случайной точкой. */
    val doubtful: Boolean get() = samples != null && samples <= 1
}

object CellularTools {

    /** Нужная форма слова по числу: 1 измерение, 2 измерения, 5 измерений, 11 измерений, 21 измерение. */
    fun plural(n: Int, one: String, few: String, many: String): String {
        val a = abs(n) % 100
        val b = a % 10
        return when {
            a in 11..19 -> many
            b == 1 -> one
            b in 2..4 -> few
            else -> many
        }
    }

    /** «1 измерение», «3 измерения», «12 измерений». */
    fun measurementsText(n: Int): String = "$n ${plural(n, "измерение", "измерения", "измерений")}"

    /** «1 замер», «3 замера», «12 замеров» — собственные замеры телефона. */
    fun samplesText(n: Int): String = "$n ${plural(n, "замер", "замера", "замеров")}"

    private fun networkTypeName(t: Int): String = when (t) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G (NR)"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G (LTE)"
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_GSM -> "2G"
        else -> "Неизвестно"
    }

    private fun valid(v: Int): Int? = if (v == Int.MAX_VALUE || v < 0) null else v

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun read(context: Context): CellSnapshot {
        val tm = context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val op = tm.networkOperatorName?.takeIf { it.isNotBlank() } ?: "—"
        val simReady = tm.simState == TelephonyManager.SIM_STATE_READY
        val typeCode = try {
            tm.dataNetworkType
        } catch (_: Exception) {
            TelephonyManager.NETWORK_TYPE_UNKNOWN
        }
        val netType = networkTypeName(typeCode)

        val cells: List<CellInfo> = try {
            tm.allCellInfo ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
        val c = cells.firstOrNull { it.isRegistered } ?: cells.firstOrNull()

        var tech = "—"
        var cellId = "—"
        var area = "—"
        var pci = "—"
        var dbm: Int? = null
        var level = 0
        var asu: Int? = null
        var ta: Int? = null
        var mcc: String? = null
        var mnc: String? = null
        var cidNum: Long? = null
        var areaNum: Int? = null

        try {
            if (c is CellInfoLte) {
                val id = c.cellIdentity
                val ss = c.cellSignalStrength
                tech = "LTE"
                valid(id.ci)?.let { cellId = it.toString(); cidNum = it.toLong() }
                valid(id.tac)?.let { area = it.toString(); areaNum = it }
                valid(id.pci)?.let { pci = it.toString() }
                mcc = id.mccString
                mnc = id.mncString
                dbm = ss.dbm.takeIf { it != Int.MAX_VALUE && it < 0 }
                level = ss.level
                asu = ss.asuLevel
                ta = ss.timingAdvance.takeIf { it != Int.MAX_VALUE && it >= 0 }
            } else if (c is CellInfoNr) {
                val id = c.cellIdentity as CellIdentityNr
                val ss = c.cellSignalStrength as CellSignalStrengthNr
                tech = "5G NR"
                if (id.nci != Long.MAX_VALUE) {
                    cellId = id.nci.toString()
                    cidNum = id.nci
                }
                valid(id.tac)?.let { area = it.toString(); areaNum = it }
                valid(id.pci)?.let { pci = it.toString() }
                mcc = id.mccString
                mnc = id.mncString
                dbm = ss.dbm.takeIf { it != Int.MAX_VALUE && it < 0 }
                level = ss.level
                asu = ss.asuLevel
            } else if (c is CellInfoGsm) {
                val id = c.cellIdentity
                val ss = c.cellSignalStrength
                tech = "GSM"
                valid(id.cid)?.let { cellId = it.toString(); cidNum = it.toLong() }
                valid(id.lac)?.let { area = it.toString(); areaNum = it }
                mcc = id.mccString
                mnc = id.mncString
                dbm = ss.dbm.takeIf { it != Int.MAX_VALUE && it < 0 }
                level = ss.level
                asu = ss.asuLevel
            } else if (c is CellInfoWcdma) {
                val id = c.cellIdentity
                val ss = c.cellSignalStrength
                tech = "3G WCDMA"
                valid(id.cid)?.let { cellId = it.toString(); cidNum = it.toLong() }
                valid(id.lac)?.let { area = it.toString(); areaNum = it }
                mcc = id.mccString
                mnc = id.mncString
                dbm = ss.dbm.takeIf { it != Int.MAX_VALUE && it < 0 }
                level = ss.level
                asu = ss.asuLevel
            }
        } catch (_: Exception) {
            // часть полей может быть недоступна, показываем что есть
        }

        return CellSnapshot(
            operator = op,
            networkType = netType,
            tech = tech,
            cellId = cellId,
            area = area,
            pci = pci,
            dbm = dbm,
            level = level,
            asu = asu,
            timingAdvance = ta,
            mcc = mcc,
            mnc = mnc,
            cidNum = cidNum,
            areaNum = areaNum,
            simReady = simReady
        )
    }

    /** Оценка расстояния до вышки в метрах и пояснение. Всегда приблизительная. */
    fun estimateDistance(s: CellSnapshot): Pair<Double, String>? {
        s.timingAdvance?.let {
            if (it in 0..1282) return Pair(it * 78.12, "по Timing Advance, примерно")
        }
        s.dbm?.let {
            val d = 100.0 * 10.0.pow((-65.0 - it) / 30.0)
            return Pair(d.coerceIn(50.0, 20000.0), "по уровню сигнала, примерно")
        }
        return null
    }

    fun formatDistance(m: Double): String =
        if (m >= 1000.0) String.format(java.util.Locale.US, "%.1f км", m / 1000.0)
        else String.format(java.util.Locale.US, "%.0f м", m)

    /** Ближе этого расстояния точнее не скажет ни Timing Advance (шаг 78 м), ни GPS: пишем «рядом». */
    const val NEAR_M = 80.0

    /** Подпись расстояния для человека: «рядом», «~230 м», «~1.4 км». Метры округляются до 5. */
    fun formatDistanceHuman(m: Double): String = when {
        m < NEAR_M -> "рядом"
        m < 1000.0 -> "~${(m / 5.0).roundToInt() * 5} м"
        else -> String.format(java.util.Locale.US, "~%.1f км", m / 1000.0)
    }

    /** Координаты вышки из базы OpenCellID (нужен ключ пользователя). */
    suspend fun fetchTowerPosition(key: String, s: CellSnapshot): Pair<Double, Double>? =
        fetchTowerRecord(key, s)?.let { Pair(it.lat, it.lon) }

    /** Запись вышки из OpenCellID: координаты, число измерений и радиус охвата. Null — нет в базе или нет сети. */
    suspend fun fetchTowerRecord(key: String, s: CellSnapshot): TowerRecord? =
        withContext(Dispatchers.IO) { fetchBlocking(key, s) }

    /** Запись соседней вышки по её идентификаторам (если телефон их сообщил). */
    suspend fun fetchTowerRecordFor(key: String, mcc: String, mnc: String, lac: Int, cid: Long): TowerRecord? =
        withContext(Dispatchers.IO) { fetchById(key, mcc, mnc, lac, cid) }

    private fun fetchBlocking(key: String, s: CellSnapshot): TowerRecord? {
        val mcc = s.mcc ?: return null
        val mnc = s.mnc ?: return null
        val lac = s.areaNum ?: return null
        val cid = s.cidNum ?: return null
        return fetchById(key, mcc, mnc, lac, cid)
    }

    private fun fetchById(key: String, mcc: String, mnc: String, lac: Int, cid: Long): TowerRecord? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(
                "https://opencellid.org/cell/get?key=$key&mcc=$mcc&mnc=$mnc&lac=$lac&cellid=$cid&format=json"
            )
            conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            if (!json.has("lat") || !json.has("lon")) return null
            TowerRecord(
                lat = json.getDouble("lat"),
                lon = json.getDouble("lon"),
                samples = if (json.has("samples")) json.optInt("samples", -1).takeIf { it >= 0 } else null,
                rangeM = if (json.has("range")) json.optInt("range", -1).takeIf { it >= 0 } else null
            )
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
