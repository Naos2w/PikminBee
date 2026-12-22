package com.naos.pikminbee.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Destination clock uses resolved IANA data, never physical or mock GPS. */
object SavedPlaceTimePolicy {
    private val validZones: Set<String> = TimeZone.getAvailableIDs().toSet()

    fun validatedZone(zoneId: String?): TimeZone? =
        zoneId?.takeIf { it in validZones }
            ?.let(TimeZone::getTimeZone)

    // Conservative whitelist based on IANA tzdb zone1970.tab, not device time:
    // https://github.com/eggert/tz/blob/main/zone1970.tab (TW, JP).
    // Do not generalise this to countries with multiple civil time zones.
    fun effectiveZone(zoneId: String?, countryCode: String?): TimeZone? =
        validatedZone(zoneId) ?: validatedZone(when (countryCode?.trim()?.uppercase(Locale.ROOT)) {
            "TW" -> "Asia/Taipei"
            "JP" -> "Asia/Tokyo"
            else -> null
        })

    // SimpleDateFormat is mutable; keep just two instances per calling thread,
    // never a shared formatter or an unbounded per-zone cache.
    private class ClockFormats {
        val short = SimpleDateFormat("MM/dd HH:mm", Locale.US)
        val withYear = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
    }

    private val clockFormats = ThreadLocal.withInitial { ClockFormats() }

    fun localClock(zoneId: String?, nowMillis: Long, countryCode: String? = null): String? =
        effectiveZone(zoneId, countryCode)?.let { zone ->
            val date = Date(nowMillis)
            val formats = clockFormats.get()!!
            val local = formats.short.apply { timeZone = zone }.format(date)
            // Include the year at either side of New Year, consistently in App and Web.
            if (local.startsWith("12/31") || local.startsWith("01/01")) {
                formats.withYear.apply { timeZone = zone }.format(date)
            } else local
        }

    // One visible-list instant, shared lazily by composed rows on the UI thread.
    // A new snapshot never carries a formatted value across minute/DST changes.
    internal class ClockSnapshot(
        private val nowMillis: Long,
        private val format: (String?, Long, String?) -> String? = SavedPlaceTimePolicy::localClock,
    ) {
        private val values = HashMap<Pair<String?, String?>, String?>()

        fun localClock(zoneId: String?, countryCode: String?): String? {
            val key = zoneId to countryCode?.trim()?.uppercase(Locale.ROOT)
            if (values.containsKey(key)) return values[key]
            val value = format(key.first, nowMillis, key.second)
            if (values.size < 128) values[key] = value
            return value
        }
    }

    fun savedDate(createdAtMillis: Long): String =
        if (createdAtMillis <= 0) "收藏日期不明"
        else SimpleDateFormat("yyyy/MM/dd", Locale.TAIWAN).format(Date(createdAtMillis))

    /** The same packaged PNG is used by Android and the LAN browser. */
    fun flagAssetPath(countryCode: String?): String? {
        val code = countryCode?.trim()?.lowercase(Locale.ROOT)
        // Exact equivalent of [a-z]{2} after the existing normalization,
        // without compiling a regular expression on each cache lookup.
        return code?.takeIf { it.length == 2 && it[0] in 'a'..'z' && it[1] in 'a'..'z' }
            ?.let { "lan/flags/$it.png" }
    }
}
