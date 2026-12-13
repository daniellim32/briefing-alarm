package com.briefing.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** 예약 시각에 호출: 알람 소리 서비스 시작 + 다음 알람 예약. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ContextCompat.startForegroundService(context, Intent(context, AlarmService::class.java))
        AlarmScheduler.schedule(context)
    }
}

/** 재부팅·시간 변경·앱 업데이트 뒤 알람 다시 예약. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmScheduler.schedule(context)
    }
}
