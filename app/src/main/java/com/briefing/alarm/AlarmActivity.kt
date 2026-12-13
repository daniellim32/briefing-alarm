package com.briefing.alarm

import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalTime

/** 알람이 울릴 때 잠금화면 위에 뜨는 화면. 울리는 동안 미리 날씨를 받아 두고, 끄면 바로 읽어 줍니다. */
class AlarmActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var mainBtn: Button
    private lateinit var quietBtn: Button
    private lateinit var briefing: Deferred<BriefingResult>
    private lateinit var speaker: Speaker
    private val ttsReady = CompletableDeferred<Boolean>()
    private var dismissed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val now = LocalTime.now()
        val clock = TextView(this).apply {
            text = "%02d:%02d".format(now.hour, now.minute)
            textSize = 64f
            gravity = Gravity.CENTER
        }
        status = TextView(this).apply {
            text = "오늘 날씨를 받아 오는 중이에요…"
            textSize = 18f
            setPadding(0, 32, 0, 32)
        }
        mainBtn = Button(this).apply { text = "끄고 브리핑 듣기"; textSize = 22f }
        quietBtn = Button(this).apply { text = "그냥 끄기" }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 120, 48, 48)
            addView(clock); addView(status); addView(mainBtn); addView(quietBtn)
        }
        setContentView(root)
        applySystemBarPadding(root)

        speaker = Speaker(this) { ok -> ttsReady.complete(ok) }
        // 화면이 떠 있는 동안(앱이 앞에 있는 상태) 위치와 날씨를 받아 둠
        briefing = lifecycleScope.async { Briefing.build(this@AlarmActivity) }

        mainBtn.setOnClickListener { if (!dismissed) dismissAndSpeak() else finish() }
        quietBtn.setOnClickListener { stopAlarm(); finish() }
    }

    private fun stopAlarm() {
        dismissed = true
        AlarmService.stop(this)
        getSystemService(NotificationManager::class.java).cancel(AlarmService.NOTIF_ID)
    }

    private fun dismissAndSpeak() {
        stopAlarm()
        quietBtn.isEnabled = false
        mainBtn.text = "닫기"
        lifecycleScope.launch {
            val r = briefing.await()
            status.text = r.speech + "\n\n" + r.details
            val ok = withTimeoutOrNull(5000) { ttsReady.await() } ?: false
            if (ok) speaker.speak(r.speech)
            else status.append("\n\n(한국어 음성 엔진을 쓸 수 없어 글로만 보여드려요)")
        }
    }

    override fun onDestroy() {
        speaker.shutdown()
        super.onDestroy()
    }
}
