package com.jinmo.phonereport

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 설정 화면 겸 상태 화면.
 *
 * 평소에는 앱을 열 일이 없다. 문자와 녹음은 뒤에서 알아서 올라간다.
 * 이 화면은 주소·토큰을 넣고, 잘 올라가고 있는지 확인하는 용도다.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var settings: Settings
    private lateinit var urlInput: EditText
    private lateinit var tokenInput: EditText
    private lateinit var status: TextView

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refresh()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        setContentView(buildUi())

        SyncScheduler.schedulePeriodic(this)
        askPermissions()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ------------------------------------------------------------------ 화면

    private fun buildUi(): ViewGroup {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        root.addView(label("Apps Script 주소 (/exec 로 끝나는 것)"))
        urlInput = EditText(this).apply {
            setText(settings.webAppUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            hint = "https://script.google.com/macros/s/.../exec"
        }
        root.addView(urlInput)

        root.addView(label("토큰 (스크립트의 TOKEN 과 같은 값)"))
        tokenInput = EditText(this).apply {
            setText(settings.token)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(tokenInput)

        root.addView(button("저장") { save() })
        root.addView(button("권한 다시 요청") { askPermissions() })
        root.addView(button("지금 올리기") { syncNow() })

        status = TextView(this).apply { textSize = 13f; setTextIsSelectable(true) }
        root.addView(
            ScrollView(this).apply { addView(status) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )
        return root
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setPadding(0, dp(12), 0, dp(2))
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ 동작

    private fun save() {
        settings.webAppUrl = urlInput.text.toString()
        settings.token = tokenInput.text.toString()
        Toast.makeText(this, "저장했습니다", Toast.LENGTH_SHORT).show()
        refresh()
    }

    private fun askPermissions() {
        val needed = buildList {
            add(Manifest.permission.RECEIVE_SMS)
            add(Manifest.permission.READ_SMS)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.READ_MEDIA_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.filter { !granted(it) }

        if (needed.isEmpty()) {
            Toast.makeText(this, "권한이 모두 허용되어 있습니다", Toast.LENGTH_SHORT).show()
        } else {
            requestPermissions.launch(needed.toTypedArray())
        }
    }

    private fun syncNow() {
        if (!settings.isReady) {
            Toast.makeText(this, "주소와 토큰을 먼저 저장하세요", Toast.LENGTH_LONG).show()
            return
        }
        SyncScheduler.requestSync(this)
        Toast.makeText(this, "올리는 중입니다", Toast.LENGTH_SHORT).show()
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun refresh() {
        scope.launch {
            val text = withContext(Dispatchers.IO) { buildStatus() }
            status.text = text
        }
    }

    private fun buildStatus(): String = buildString {
        val db = Db.get(this@MainActivity)

        appendLine("=== 설정 ===")
        appendLine("주소: " + if (settings.webAppUrl.isBlank()) "없음" else "입력됨")
        appendLine("토큰: " + if (settings.token.isBlank()) "없음" else "입력됨")
        appendLine("상태: " + if (settings.isReady) "준비됨" else "설정 필요")
        appendLine()

        appendLine("=== 권한 ===")
        appendLine("문자 수신 : " + mark(Manifest.permission.RECEIVE_SMS))
        appendLine("문자 읽기 : " + mark(Manifest.permission.READ_SMS))
        appendLine("연락처    : " + mark(Manifest.permission.READ_CONTACTS))
        appendLine("녹음 파일 : " + mark(Manifest.permission.READ_MEDIA_AUDIO))
        appendLine()

        appendLine("=== 문자 ===")
        appendLine("올림: ${db.countSms(synced = true)}건 / 대기: ${db.countSms(synced = false)}건")
        appendLine()

        appendLine("=== 통화 녹음 ===")
        appendLine("올림: ${db.countCalls()}건")
        val pending = CallScanner.findNew(this@MainActivity)
        appendLine("대기: ${pending.size}건")
        pending.take(5).forEach {
            appendLine("  - ${it.counterpart}  (${it.sizeBytes / 1024}KB)")
        }
        if (!granted(Manifest.permission.READ_MEDIA_AUDIO)) {
            appendLine("  * 녹음 파일 권한이 없어 확인할 수 없습니다")
        }
        appendLine()

        val defaultSms = Telephony.Sms.getDefaultSmsPackage(this@MainActivity)
        appendLine("참고: 기본 문자앱 = $defaultSms")
    }

    private fun mark(permission: String) = if (granted(permission)) "허용" else "거부"
}
