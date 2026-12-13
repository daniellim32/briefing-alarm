package com.briefing.alarm

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 기온: 지금(초단기실황) vs 어제 같은 시각(초단기실황), 오늘 최저·최고(단기예보). */
data class TempInfo(
    val nowTemp: Double,
    val nowHour: Int,
    val yesterdayTemp: Double?,
    val yesterdayHour: Int?,
    val todayMin: Double?,
    val todayMax: Double?
)

/** 강수: 지금부터 오늘 자정까지의 최대 강수확률과 강수형태. */
data class RainInfo(val maxPop: Int, val type: RainType)

enum class RainType { NONE, RAIN, SNOW, MIXED }

/** 미세먼지: 가장 가까운 측정소의 실시간 측정값. */
data class DustInfo(
    val station: String,
    val dataTime: String,
    val pm10: Int?,
    val pm25: Int?,
    val pm10Grade: Int?,   // 1 좋음, 2 보통, 3 나쁨, 4 매우나쁨
    val pm25Grade: Int?
)

class ApiException(message: String) : Exception(message)

class WeatherRepository(private val serviceKey: String) {

    private val zone = ZoneId.of("Asia/Seoul")
    private val ymd = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val kmaBase = "https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0"
    private val airBase = "https://apis.data.go.kr/B552584"

    // ---------------- 기상청 ----------------

    fun temperature(nx: Int, ny: Int, now: LocalDateTime = LocalDateTime.now(zone)): TempInfo {
        // 초단기실황: 매시 정시 관측, 발표가 늦을 수 있어 40분 전 시각의 정시를 씀.
        val obsTime = now.minusMinutes(40).withMinute(0).withSecond(0).withNano(0)
        val nowTemp = ncstT1h(obsTime, nx, ny)
            ?: ncstT1h(obsTime.minusHours(1), nx, ny)
            ?: throw ApiException("현재 기온 자료가 아직 없습니다")

        // 어제 같은 시각. API가 최근 하루치만 주므로 안 되면 1시간 늦은 시각으로 재시도.
        var yHour: Int? = null
        var yTemp: Double? = null
        for (back in listOf(24L, 23L)) {
            val t = obsTime.minusHours(back)
            val v = runCatching { ncstT1h(t, nx, ny) }.getOrNull()
            if (v != null) { yTemp = v; yHour = t.hour; break }
        }

        // 오늘 최저/최고: 당일 TMN(06시)·TMX(15시)가 모두 들어 있는 발표본 사용.
        val today = now.toLocalDate()
        val (bd, bt) = if (now.toLocalTime().isAfter(java.time.LocalTime.of(2, 15)))
            today to "0200" else today.minusDays(1) to "2300"
        val items = vilageFcst(bd, bt, nx, ny)
        val todayStr = today.format(ymd)
        val tmn = items.firstOrNull { it.date == todayStr && it.category == "TMN" }?.value?.toDoubleOrNull()
        val tmx = items.firstOrNull { it.date == todayStr && it.category == "TMX" }?.value?.toDoubleOrNull()

        return TempInfo(nowTemp, obsTime.hour, yTemp, yHour, tmn, tmx)
    }

    fun rain(nx: Int, ny: Int, now: LocalDateTime = LocalDateTime.now(zone)): RainInfo {
        // 단기예보 발표: 02,05,08,11,14,17,20,23시 (발표 후 약 10분 뒤 제공). 가장 최근 발표본 사용.
        val ref = now.minusMinutes(15)
        val hours = listOf(2, 5, 8, 11, 14, 17, 20, 23)
        val h = hours.lastOrNull { it <= ref.hour }
        val (bd, bt) = if (h == null) ref.toLocalDate().minusDays(1) to "2300"
        else ref.toLocalDate() to "%02d00".format(h)
        val items = vilageFcst(bd, bt, nx, ny)

        val todayStr = now.toLocalDate().format(ymd)
        val fromTime = "%02d00".format(now.hour)
        val today = items.filter { it.date == todayStr && it.time >= fromTime }
        val maxPop = today.filter { it.category == "POP" }.mapNotNull { it.value.toIntOrNull() }.maxOrNull() ?: 0
        val ptys = today.filter { it.category == "PTY" }.mapNotNull { it.value.toIntOrNull() }.toSet()
        // PTY: 0 없음, 1 비, 2 비/눈, 3 눈, 4 소나기
        val hasRain = ptys.any { it == 1 || it == 4 }
        val hasSnow = ptys.contains(3)
        val type = when {
            ptys.contains(2) || (hasRain && hasSnow) -> RainType.MIXED
            hasSnow -> RainType.SNOW
            hasRain -> RainType.RAIN
            else -> RainType.NONE
        }
        return RainInfo(maxPop, type)
    }

    private fun ncstT1h(t: LocalDateTime, nx: Int, ny: Int): Double? {
        val url = Uri.parse("$kmaBase/getUltraSrtNcst").buildUpon()
            .appendQueryParameter("serviceKey", serviceKey)
            .appendQueryParameter("pageNo", "1")
            .appendQueryParameter("numOfRows", "20")
            .appendQueryParameter("dataType", "JSON")
            .appendQueryParameter("base_date", t.toLocalDate().format(ymd))
            .appendQueryParameter("base_time", "%02d00".format(t.hour))
            .appendQueryParameter("nx", nx.toString())
            .appendQueryParameter("ny", ny.toString())
            .build().toString()
        val arr = kmaItems(get(url)) ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("category") == "T1H") return o.optString("obsrValue").toDoubleOrNull()
        }
        return null
    }

    private data class Fcst(val category: String, val date: String, val time: String, val value: String)

    private fun vilageFcst(baseDate: LocalDate, baseTime: String, nx: Int, ny: Int): List<Fcst> {
        val url = Uri.parse("$kmaBase/getVilageFcst").buildUpon()
            .appendQueryParameter("serviceKey", serviceKey)
            .appendQueryParameter("pageNo", "1")
            .appendQueryParameter("numOfRows", "1000")
            .appendQueryParameter("dataType", "JSON")
            .appendQueryParameter("base_date", baseDate.format(ymd))
            .appendQueryParameter("base_time", baseTime)
            .appendQueryParameter("nx", nx.toString())
            .appendQueryParameter("ny", ny.toString())
            .build().toString()
        val arr = kmaItems(get(url)) ?: throw ApiException("예보 자료가 없습니다 ($baseTime 발표)")
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Fcst(o.optString("category"), o.optString("fcstDate"), o.optString("fcstTime"), o.optString("fcstValue"))
        }
    }

    /** 기상청 응답에서 item 배열을 꺼냄. 자료 없음(03)이면 null. */
    private fun kmaItems(body: String): JSONArray? {
        val resp = JSONObject(body).getJSONObject("response")
        val header = resp.getJSONObject("header")
        val code = header.optString("resultCode")
        if (code == "03") return null
        if (code != "00") throw ApiException("기상청 오류 $code: ${header.optString("resultMsg")}")
        return resp.optJSONObject("body")?.optJSONObject("items")?.optJSONArray("item")
    }

    // ---------------- 에어코리아 ----------------

    fun dust(lat: Double, lon: Double): DustInfo {
        val (tmX, tmY) = GeoConvert.toTm(lat, lon)
        val nearUrl = Uri.parse("$airBase/MsrstnInfoInqireSvc/getNearbyMsrstnList").buildUpon()
            .appendQueryParameter("serviceKey", serviceKey)
            .appendQueryParameter("returnType", "json")
            .appendQueryParameter("tmX", String.format(java.util.Locale.US, "%.1f", tmX))
            .appendQueryParameter("tmY", String.format(java.util.Locale.US, "%.1f", tmY))
            .appendQueryParameter("ver", "1.1")
            .build().toString()
        val stations = airItems(get(nearUrl))
        if (stations.length() == 0) throw ApiException("가까운 측정소를 찾지 못했습니다")

        // 가까운 순으로 최대 3곳: 점검 중이라 값이 비면 다음 측정소로.
        var last: DustInfo? = null
        for (i in 0 until minOf(3, stations.length())) {
            val name = stations.getJSONObject(i).optString("stationName")
            val info = measure(name) ?: continue
            if (info.pm10 != null && info.pm25 != null) return info
            if (last == null) last = info
        }
        return last ?: throw ApiException("측정값을 받지 못했습니다")
    }

    private fun measure(station: String): DustInfo? {
        val url = Uri.parse("$airBase/ArpltnInforInqireSvc/getMsrstnAcctoRltmMesureDnsty").buildUpon()
            .appendQueryParameter("serviceKey", serviceKey)
            .appendQueryParameter("returnType", "json")
            .appendQueryParameter("numOfRows", "1")
            .appendQueryParameter("pageNo", "1")
            .appendQueryParameter("stationName", station)
            .appendQueryParameter("dataTerm", "DAILY")
            .appendQueryParameter("ver", "1.3")
            .build().toString()
        val items = airItems(get(url))
        if (items.length() == 0) return null
        val o = items.getJSONObject(0)
        val pm10 = o.optString("pm10Value").toIntOrNull()
        val pm25 = o.optString("pm25Value").toIntOrNull()
        // 1시간 등급(ver 1.3)이 있으면 그대로, 없으면 환경부 예보 기준으로 계산.
        val g10 = o.optString("pm10Grade1h").toIntOrNull()?.takeIf { it in 1..4 } ?: pm10?.let { Grades.pm10(it) }
        val g25 = o.optString("pm25Grade1h").toIntOrNull()?.takeIf { it in 1..4 } ?: pm25?.let { Grades.pm25(it) }
        return DustInfo(station, o.optString("dataTime"), pm10, pm25, g10, g25)
    }

    private fun airItems(body: String): JSONArray {
        val resp = JSONObject(body).getJSONObject("response")
        val header = resp.getJSONObject("header")
        val code = header.optString("resultCode")
        if (code == "03") return JSONArray()
        if (code != "00") throw ApiException("에어코리아 오류 $code: ${header.optString("resultMsg")}")
        return resp.optJSONObject("body")?.optJSONArray("items") ?: JSONArray()
    }

    // ---------------- 공통 ----------------

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            // 인증키 문제 등은 JSON 요청이어도 XML로 옵니다.
            if (text.trimStart().startsWith("<")) {
                val msg = Regex("<returnAuthMsg>(.*?)</returnAuthMsg>").find(text)?.groupValues?.get(1)
                    ?: Regex("<resultMsg>(.*?)</resultMsg>").find(text)?.groupValues?.get(1)
                    ?: "알 수 없는 응답"
                throw ApiException(keyHint(msg))
            }
            if (code !in 200..299) throw ApiException("HTTP $code")
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun keyHint(msg: String): String = when {
        msg.contains("SERVICE_KEY_IS_NOT_REGISTERED") ->
            "인증키가 아직 등록되지 않았거나 이 API에 활용신청이 안 됐습니다 ($msg)"
        msg.contains("LIMITED_NUMBER_OF_SERVICE_REQUESTS") -> "하루 호출 한도를 넘었습니다 ($msg)"
        else -> msg
    }
}

/** 환경부 예보 등급 기준 (㎍/㎥). API가 등급을 주지 않을 때만 사용. */
object Grades {
    fun pm10(v: Int) = when { v <= 30 -> 1; v <= 80 -> 2; v <= 150 -> 3; else -> 4 }
    fun pm25(v: Int) = when { v <= 15 -> 1; v <= 35 -> 2; v <= 75 -> 3; else -> 4 }
    fun label(g: Int?) = when (g) { 1 -> "좋음"; 2 -> "보통"; 3 -> "나쁨"; 4 -> "매우나쁨"; else -> "알 수 없음" }
}
