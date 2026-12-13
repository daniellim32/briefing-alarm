package com.briefing.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

object AlarmScheduler {

    /** 다음 울릴 시각(epoch ms). 꺼져 있거나 요일이 없으면 null. */
    fun nextTrigger(prefs: Prefs, from: LocalDateTime = LocalDateTime.now()): Long? {
        if (!prefs.enabled || prefs.days.isEmpty()) return null
        for (add in 0..7) {
            val day = from.toLocalDate().plusDays(add.toLong())
            val t = day.atTime(prefs.hour, prefs.minute)
            // java.time 요일(월=1…일=7) → Calendar 요일(일=1…토=7)
            val calDow = day.dayOfWeek.value % 7 + 1
            if (t.isAfter(from) && calDow in prefs.days) {
                return t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }
        }
        return null
    }

    /** 다음 알람을 예약(또는 취소). 예약된 시각을 돌려줍니다. */
    fun schedule(context: Context): Long? {
        val prefs = Prefs(context)
        val am = context.getSystemService(AlarmManager::class.java)
        val op = PendingIntent.getBroadcast(
            context, 0, Intent(context, AlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(op)
        val at = nextTrigger(prefs) ?: return null
        val show = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), op)
            at
        } catch (e: SecurityException) {
            null
        }
    }

    fun describe(at: Long?): String =
        if (at == null) "예약된 알람 없음"
        else LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault()).let {
            "다음 알람: %d월 %d일 %02d:%02d".format(it.monthValue, it.dayOfMonth, it.hour, it.minute)
        }
}
