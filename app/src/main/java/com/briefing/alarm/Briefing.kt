package com.briefing.alarm

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

data class BriefingResult(val speech: String, val details: String)

object Briefing {

    /** 위치를 잡고 세 가지 자료를 동시에 받아 문장으로 만듭니다. 한 가지가 실패해도 나머지는 읽어 줍니다. */
    suspend fun build(context: Context): BriefingResult = withContext(Dispatchers.IO) {
        val prefs = Prefs(context)
        if (prefs.apiKey.isBlank()) {
            return@withContext BriefingResult("인증키가 설정되지 않아 날씨를 알려드릴 수 없어요.", "앱 설정에서 인증키를 넣어 주세요.")
        }
        val loc = LocationHelper.current(context)
            ?: return@withContext BriefingResult("위치를 확인하지 못해 날씨를 알려드릴 수 없어요.", "위치 권한과 위치 설정을 확인해 주세요.")
        val (lat, lon, fresh) = loc
        val (nx, ny) = GeoConvert.toKmaGrid(lat, lon)
        val repo = WeatherRepository(prefs.apiKey)

        coroutineScope {
            val t = async { runCatching { repo.temperature(nx, ny) } }
            val r = async { runCatching { repo.rain(nx, ny) } }
            val d = async { runCatching { repo.dust(lat, lon) } }
            val temp = t.await(); val rain = r.await(); val dust = d.await()

            val speech = compose(
                LocalTime.now(ZoneId.of("Asia/Seoul")),
                temp.getOrNull(), rain.getOrNull(), dust.getOrNull()
            )
            val details = buildString {
                append("격자 $nx,$ny")
                if (!fresh) append(" (마지막 저장 위치 사용)")
                dust.getOrNull()?.let { append("\n측정소 ${it.station}, ${it.dataTime} 기준") }
                temp.exceptionOrNull()?.let { append("\n기온 오류: ${it.message}") }
                rain.exceptionOrNull()?.let { append("\n강수 오류: ${it.message}") }
                dust.exceptionOrNull()?.let { append("\n미세먼지 오류: ${it.message}") }
            }
            BriefingResult(speech, details)
        }
    }

    /** 읽어 줄 문장. 숫자 뒤 조사 문제를 피하려고 "숫자, 등급" 형태로 씁니다. */
    fun compose(now: LocalTime, temp: TempInfo?, rain: RainInfo?, dust: DustInfo?): String {
        val parts = mutableListOf<String>()
        parts += if (now.hour < 11) "좋은 아침이에요." else "알람 시간이에요."

        if (temp != null) {
            val nowT = deg(temp.nowTemp)
            val y = temp.yesterdayTemp
            parts += if (y == null) {
                "지금 기온은 ${nowT}예요."
            } else {
                val diff = temp.nowTemp - y
                val sameHour = temp.yesterdayHour == temp.nowHour
                val when_ = if (sameHour) "어제 이 시각" else "어제 ${temp.yesterdayHour}시"
                val cmp = when {
                    abs(diff) < 0.5 -> if (sameHour) "어제 이 시각과 비슷해요." else "${when_}와 비슷해요."
                    diff > 0 -> "${when_}보다 ${abs(diff).roundToInt()}도 높아요."
                    else -> "${when_}보다 ${abs(diff).roundToInt()}도 낮아요."
                }
                "지금 기온은 ${nowT}로, $cmp"
            }
            if (temp.todayMin != null && temp.todayMax != null) {
                parts += "오늘 최저 ${deg(temp.todayMin)}, 최고 ${deg(temp.todayMax)}예요."
            } else if (temp.todayMax != null) {
                parts += "오늘 최고 기온은 ${deg(temp.todayMax)}예요."
            }
        } else {
            parts += "기온 정보는 지금 받을 수 없어요."
        }

        if (rain != null) {
            val what = when (rain.type) {
                RainType.SNOW -> "눈"
                RainType.MIXED -> "비나 눈"
                else -> "비"
            }
            parts += if (rain.maxPop == 0) "오늘은 비 소식이 없어요."
            else "오늘 $what 올 확률은 최대 ${rain.maxPop}퍼센트예요."
            if (rain.maxPop >= 60 || rain.type != RainType.NONE) parts += "우산을 챙기세요."
        } else {
            parts += "강수 확률은 지금 받을 수 없어요."
        }

        if (dust != null) {
            val a = dust.pm10?.let { "미세먼지는 $it, ${Grades.label(dust.pm10Grade)}이고" } ?: "미세먼지는 측정값이 없고"
            val b = dust.pm25?.let { "초미세먼지는 $it, ${Grades.label(dust.pm25Grade)}이에요." } ?: "초미세먼지는 측정값이 없어요."
            parts += "$a $b".replace("매우나쁨", "매우 나쁨")
            if ((dust.pm10Grade ?: 0) >= 3 || (dust.pm25Grade ?: 0) >= 3) parts += "마스크를 챙기세요."
        } else {
            parts += "미세먼지 정보는 지금 받을 수 없어요."
        }
        return parts.joinToString(" ")
    }

    /** -3.4 → "영하 3도", 0.2 → "0도", 5.6 → "6도" */
    fun deg(v: Double): String {
        val r = v.roundToInt()
        return if (r < 0) "영하 ${-r}도" else "${r}도"
    }
}
