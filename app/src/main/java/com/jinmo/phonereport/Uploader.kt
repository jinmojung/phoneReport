package com.jinmo.phonereport

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 업로드 결과. 성공이면 error 가 null. */
data class UploadResult(val ok: Boolean, val error: String? = null)

/**
 * Apps Script 웹앱으로 보낸다.
 *
 * 구글 로그인(OAuth)을 앱에 넣지 않기 위해 이 방식을 쓴다.
 * 드라이브 저장은 스크립트가 사장님 계정 권한으로 처리한다.
 */
object Uploader {

    fun uploadSms(settings: Settings, rows: List<SmsRow>): UploadResult {
        val messages = JSONArray()
        rows.forEach { row ->
            messages.put(
                JSONObject().apply {
                    put("receivedAt", row.receivedAt)
                    put("sender", row.senderName)
                    put("number", row.number)
                    put("body", row.body)
                }
            )
        }
        val payload = JSONObject().apply {
            put("token", settings.token)
            put("type", "sms")
            put("messages", messages)
        }
        return post(settings.webAppUrl, payload)
    }

    fun uploadCall(
        context: Context,
        settings: Settings,
        recording: CallRecording
    ): UploadResult {
        val bytes = try {
            context.contentResolver.openInputStream(recording.uri)?.use { it.readBytes() }
                ?: return UploadResult(false, "녹음 파일을 열 수 없습니다")
        } catch (e: Exception) {
            return UploadResult(false, "파일 읽기 실패: ${e.message}")
        }

        val payload = JSONObject().apply {
            put("token", settings.token)
            put("type", "call")
            put("name", recording.counterpart)
            put("receivedAt", recording.recordedAt)
            put("mimeType", recording.mimeType)
            put("dataBase64", Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        return post(settings.webAppUrl, payload)
    }

    private fun post(url: String, payload: JSONObject): UploadResult {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 20_000
                readTimeout = 120_000       // 녹음 파일은 클 수 있다
                // Apps Script 는 POST 응답을 302 로 돌려보낸다. 자동으로 따라가면
                // 본문이 사라진 GET 이 되므로, 직접 따라가서 결과를 읽는다.
                instanceFollowRedirects = false
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }

            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val body = when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    connection.inputStream.bufferedReader().use { it.readText() }

                HttpURLConnection.HTTP_MOVED_TEMP,
                HttpURLConnection.HTTP_SEE_OTHER,
                307 -> {
                    val location = connection.getHeaderField("Location")
                        ?: return UploadResult(false, "리다이렉트 주소가 없습니다")
                    readGet(location)
                }

                else -> return UploadResult(false, "서버 응답 $code")
            }

            val json = JSONObject(body)
            if (json.optBoolean("ok", false)) {
                UploadResult(true)
            } else {
                UploadResult(false, json.optString("error", "알 수 없는 오류"))
            }
        } catch (e: Exception) {
            UploadResult(false, e.message ?: e.toString())
        } finally {
            connection?.disconnect()
        }
    }

    private fun readGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 60_000
        }
        return try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
