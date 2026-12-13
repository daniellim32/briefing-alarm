package com.briefing.alarm

import android.content.Context
import java.util.Calendar

/** 설정 저장소 (인증키, 알람 시각, 요일, 마지막 위치). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("briefing_alarm", Context.MODE_PRIVATE)

    /** 공공데이터포털 일반 인증키(Decoding). 기상청·에어코리아 모두 같은 키를 씁니다. */
    var apiKey: String
        get() = sp.getString("apiKey", "") ?: ""
        set(v) = sp.edit().putString("apiKey", v.trim()).apply()

    var hour: Int
        get() = sp.getInt("hour", 6)
        set(v) = sp.edit().putInt("hour", v).apply()

    var minute: Int
        get() = sp.getInt("minute", 30)
        set(v) = sp.edit().putInt("minute", v).apply()

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    /** Calendar.DAY_OF_WEEK 값(일=1 … 토=7) 모음. 기본: 매일. */
    var days: Set<Int>
        get() = (sp.getString("days", "1,2,3,4,5,6,7") ?: "")
            .split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        set(v) = sp.edit().putString("days", v.sorted().joinToString(",")).apply()

    /** 위치를 못 잡았을 때 쓰는 마지막 성공 위치. */
    var lastLat: Double?
        get() = sp.getString("lastLat", null)?.toDoubleOrNull()
        set(v) = sp.edit().putString("lastLat", v?.toString()).apply()

    var lastLon: Double?
        get() = sp.getString("lastLon", null)?.toDoubleOrNull()
        set(v) = sp.edit().putString("lastLon", v?.toString()).apply()

    companion object {
        val DAY_LABELS = listOf(
            Calendar.MONDAY to "월", Calendar.TUESDAY to "화", Calendar.WEDNESDAY to "수",
            Calendar.THURSDAY to "목", Calendar.FRIDAY to "금", Calendar.SATURDAY to "토",
            Calendar.SUNDAY to "일"
        )
    }
}
