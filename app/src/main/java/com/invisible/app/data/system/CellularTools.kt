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
import kotlin.math.pow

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

object CellularTools {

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

    /** Запись вышки из базы OpenCellID: координаты, радиус покрытия и число измерений, по которым она построена. */
    class TowerFix(val lat: Double, val lon: Double, val rangeM: Int?, val samples: Int?)

    /** Ответ базы: найдено или причина неудачи (текст сервера, а не общее «не найдена»). */
    sealed interface TowerLookup {
        class Found(val fix: TowerFix) : TowerLookup
        class Failed(val reason: String) : TowerLookup
    }

    /** Насколько можно верить расстоянию по базе. */
    enum class Trust { OK, DOUBTFUL, REJECTED }

    /**
     * Проверка правдоподобия. Сота LTE/5G не покрывает больше ~50 км, поэтому дальше запись в базе ошибочна.
     * Если телефон сам оценил расстояние по Timing Advance (±78 м) и база расходится в 10 раз и больше, запись сомнительна.
     */
    fun trustOf(baseM: Double, est: Pair<Double, String>?, byTa: Boolean): Trust {
        if (baseM > 50_000.0) return Trust.REJECTED
        if (est != null && byTa && baseM > est.first * 10.0 + 2000.0) return Trust.DOUBTFUL
        if (est != null && byTa && est.first > baseM * 10.0 + 2000.0) return Trust.DOUBTFUL
        return Trust.OK
    }

    /** Название технологии для параметра radio у OpenCellID: одинаковые Cell ID бывают у разных технологий. */
    private fun radioOf(tech: String): String? = when {
        tech.startsWith("LTE") -> "LTE"
        tech.startsWith("GSM") -> "GSM"
        tech.startsWith("3G") -> "UMTS"
        else -> null
    }

    /** Координаты вышки из базы OpenCellID (нужен ключ пользователя). */
    suspend fun fetchTowerPosition(key: String, s: CellSnapshot): TowerLookup =
        withContext(Dispatchers.IO) { fetchBlocking(key.trim(), s) }

    private fun fetchBlocking(key: String, s: CellSnapshot): TowerLookup {
        val mcc = s.mcc ?: return TowerLookup.Failed("нет кода страны (MCC) у текущей соты")
        val mnc = s.mnc ?: return TowerLookup.Failed("нет кода оператора (MNC) у текущей соты")
        val lac = s.areaNum ?: return TowerLookup.Failed("нет TAC/LAC у текущей соты")
        val cid = s.cidNum ?: return TowerLookup.Failed("нет Cell ID у текущей соты")
        var conn: HttpURLConnection? = null
        return try {
            val radio = radioOf(s.tech)?.let { "&radio=$it" } ?: ""
            val url = URL(
                "https://opencellid.org/cell/get?key=$key&mcc=$mcc&mnc=$mnc&lac=$lac&cellid=$cid$radio&format=json"
            )
            conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = try { JSONObject(body) } catch (_: Exception) { null }
            if (json != null && json.has("lat") && json.has("lon")) {
                TowerLookup.Found(
                    TowerFix(
                        json.getDouble("lat"), json.getDouble("lon"),
                        json.optInt("range", -1).takeIf { it >= 0 },
                        json.optInt("samples", -1).takeIf { it >= 0 }
                    )
                )
            } else {
                // сервер отвечает текстом ошибки (неверный ключ, дневной лимит, сота не найдена)
                val msg = json?.let {
                    it.optString("msg").ifBlank { it.optString("message") }.ifBlank { it.optString("error") }
                }.orEmpty().ifBlank { body.take(120) }
                val tail = when {
                    code == 429 -> "превышен дневной лимит запросов"
                    code == 403 || code == 401 -> "ключ не принят"
                    msg.isNotBlank() -> msg
                    code != 200 -> "HTTP $code"
                    else -> "в базе нет такой соты"
                }
                TowerLookup.Failed(if (msg.isNotBlank() && tail != msg) "$tail ($msg)" else tail)
            }
        } catch (_: java.io.IOException) {
            TowerLookup.Failed("нет связи с сервером OpenCellID")
        } catch (e: Exception) {
            TowerLookup.Failed("ошибка запроса: ${e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }
}
