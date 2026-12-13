package com.briefing.alarm

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** 한국어 음성 출력. 알람 볼륨으로 읽어 줍니다. */
class Speaker(context: Context, private val onReady: (Boolean) -> Unit) {
    private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS && setup()
        onReady(ready)
    }

    private fun setup(): Boolean {
        val r = tts.setLanguage(Locale.KOREAN)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) return false
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        tts.setSpeechRate(0.95f)
        return true
    }

    fun speak(text: String, onDone: () -> Unit = {}) {
        if (!ready) { onDone(); return }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = onDone()
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) = onDone()
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "briefing")
    }

    fun stop() = tts.stop()
    fun shutdown() { tts.stop(); tts.shutdown() }
}
