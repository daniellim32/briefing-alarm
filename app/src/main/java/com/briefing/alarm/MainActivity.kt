package com.briefing.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.TimePicker
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/** 설정 화면: 인증키, 알람 시각·요일, 켜기/끄기, 권한 점검, 바로 들어보기. */
class MainActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var nextText: TextView
    private lateinit var resultText: TextView
    private lateinit var permText: TextView
    private var speaker: Speaker? = null

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshPermText() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        AlarmService.createChannel(this)
        speaker = Speaker(this) {}

        val keyEdit = EditText(this).apply {
            hint = "여기에 인증키를 붙여 넣으세요"
            setText(prefs.apiKey)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            isSingleLine = true
        }
        // 인증키 안내: 키가 없을 때만 펼쳐 보임
        val keyGuide = TextView(this).apply {
            textSize = 15f
            setPadding(0, 8, 0, 8)
            text = """
                날씨를 받으려면 공공데이터포털 인증키가 한 번 필요해요. 무료예요.
                1. 아래 '공공데이터포털 열기'를 눌러 로그인해요.
                2. 검색창에서 아래 세 가지를 찾아 각각 '활용신청'을 눌러요.
                   · 기상청_단기예보 조회서비스
                   · 한국환경공단_에어코리아_대기오염정보
                   · 한국환경공단_에어코리아_측정소정보
                3. 마이페이지 > 개발계정에서 '일반 인증키(Decoding)'를 복사해요.
                4. 이 앱으로 돌아와 '복사한 키 붙여넣기'를 눌러요.
                신청 직후에는 키가 통하기까지 1시간쯤 걸릴 수 있어요.
            """.trimIndent()
        }
        val openPortal = Button(this).apply { text = "공공데이터포털 열기" }
        val pasteKey = Button(this).apply { text = "복사한 키 붙여넣기" }
        val keySaved = TextView(this).apply { textSize = 15f }
        val changeKey = Button(this).apply { text = "인증키 바꾸기" }
        val keyInputViews = listOf<View>(keyGuide, openPortal, keyEdit, pasteKey)
        fun showKeyState() {
            val has = prefs.apiKey.isNotBlank()
            keyInputViews.forEach { it.visibility = if (has) View.GONE else View.VISIBLE }
            keySaved.visibility = if (has) View.VISIBLE else View.GONE
            changeKey.visibility = if (has) View.VISIBLE else View.GONE
            keySaved.text = "인증키 저장됨 (끝자리 ${prefs.apiKey.takeLast(4)})"
        }
        openPortal.setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.data.go.kr")))
        }
        pasteKey.setOnClickListener {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (text.isNullOrBlank()) {
                Toast.makeText(this, "복사된 키가 없어요. 포털에서 키를 먼저 복사해 주세요.", Toast.LENGTH_LONG).show()
            } else {
                keyEdit.setText(text)
                prefs.apiKey = text
                showKeyState()
                Toast.makeText(this, "인증키를 저장했어요. '지금 브리핑 들어보기'로 확인해 보세요.", Toast.LENGTH_LONG).show()
            }
        }
        changeKey.setOnClickListener {
            keyInputViews.forEach { it.visibility = View.VISIBLE }
            keySaved.visibility = View.GONE
            changeKey.visibility = View.GONE
        }
        val picker = TimePicker(this).apply {
            setIs24HourView(true)
            hour = prefs.hour
            minute = prefs.minute
        }
        val dayBoxes = Prefs.DAY_LABELS.map { (dow, label) ->
            CheckBox(this).apply { text = label; isChecked = dow in prefs.days; tag = dow }
        }
        val dayRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            dayBoxes.forEach { addView(it) }
        }
        val enable = Switch(this).apply { text = "알람 켜기"; isChecked = prefs.enabled; textSize = 18f }
        val save = Button(this).apply { text = "저장" }
        nextText = TextView(this).apply { textSize = 16f; setPadding(0, 16, 0, 32) }
        val test = Button(this).apply { text = "지금 브리핑 들어보기" }
        resultText = TextView(this).apply { textSize = 15f; setPadding(0, 16, 0, 32) }
        permText = TextView(this).apply { textSize = 14f }
        val permBtn = Button(this).apply { text = "권한·설정 점검" }
        val batteryBtn = Button(this).apply { text = "배터리 최적화 예외 설정 열기" }

        save.setOnClickListener {
            if (keyEdit.text.isNotBlank()) prefs.apiKey = keyEdit.text.toString()
            showKeyState()
            prefs.hour = picker.hour
            prefs.minute = picker.minute
            prefs.days = dayBoxes.filter { it.isChecked }.map { it.tag as Int }.toSet()
            prefs.enabled = enable.isChecked
            val at = AlarmScheduler.schedule(this)
            nextText.text = AlarmScheduler.describe(at)
            if (prefs.enabled && at == null) {
                Toast.makeText(this, "알람을 예약하지 못했어요. 요일과 정확한 알람 권한을 확인해 주세요.", Toast.LENGTH_LONG).show()
            }
        }

        test.setOnClickListener {
            if (keyEdit.text.isNotBlank()) prefs.apiKey = keyEdit.text.toString()
            showKeyState()
            resultText.text = "받아 오는 중…"
            lifecycleScope.launch {
                val r = Briefing.build(this@MainActivity)
                resultText.text = r.speech + "\n\n" + r.details
                speaker?.speak(r.speech)
            }
        }

        permBtn.setOnClickListener { requestNeeded() }
        batteryBtn.setOnClickListener {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }

        val root = ScrollView(this).apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(40, 40, 40, 40)
                addView(TextView(this@MainActivity).apply { text = "인증키"; textSize = 18f })
                addView(keyGuide)
                addView(openPortal)
                addView(keyEdit)
                addView(pasteKey)
                addView(keySaved)
                addView(changeKey)
                addView(picker)
                addView(dayRow)
                addView(enable)
                addView(save)
                addView(nextText)
                addView(test)
                addView(resultText)
                addView(permBtn)
                addView(permText)
                addView(batteryBtn)
                addView(TextView(this@MainActivity).apply {
                    textSize = 12f
                    setPadding(0, 32, 0, 0)
                    text = "자료: 기상청, 한국환경공단 에어코리아 (공공누리 제1유형). 미세먼지는 확정 전 실시간 자료예요.\n위치는 날씨 조회에만 쓰고 따로 모으지 않아요."
                })
            })
        }
        setContentView(root)
        applySystemBarPadding(root)
        showKeyState()

        nextText.text = AlarmScheduler.describe(AlarmScheduler.nextTrigger(prefs))
        requestNeeded()
    }

    override fun onResume() {
        super.onResume()
        refreshPermText()
    }

    /** 위치·알림 권한 요청, 정확한 알람(12L 이하)·전체화면 알림(14 이상) 설정 화면 열기. */
    private fun requestNeeded() {
        val perms = mutableListOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
        permLauncher.launch(perms.toTypedArray())

        val am = getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT in 31..32 && !am.canScheduleExactAlarms()) {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
        }
    }

    private fun refreshPermText() {
        val nm = getSystemService(NotificationManager::class.java)
        val am = getSystemService(AlarmManager::class.java)
        val lines = listOf(
            "위치: " + ok(LocationHelper.hasPermission(this)),
            "알림: " + ok(nm.areNotificationsEnabled()),
            "정확한 알람: " + ok(Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()),
            "잠금화면 전체화면 알람: " + ok(Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent())
        )
        permText.text = lines.joinToString("\n")
    }

    private fun ok(b: Boolean) = if (b) "허용됨" else "필요함"

    override fun onDestroy() {
        speaker?.shutdown()
        super.onDestroy()
    }
}
