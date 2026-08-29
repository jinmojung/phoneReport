package com.jinmo.phonereport

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.core.content.ContextCompat

/**
 * 문자가 도착하면 발신자 이름을 붙여 폰에 저장하고 업로드를 예약한다.
 *
 * 앱이 꺼져 있어도 동작한다. SMS_RECEIVED 는 안드로이드의
 * 백그라운드 브로드캐스트 제한에서 제외된 몇 안 되는 신호다.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return

        // 장문은 여러 조각으로 나뉘어 오므로 하나로 합친다
        val number = parts[0].displayOriginatingAddress.orEmpty()
        val body = parts.joinToString("") { it.messageBody.orEmpty() }
        val receivedAt = parts[0].timestampMillis

        val name = lookupContactName(context, number)

        Db.get(context).insertSms(name, number, body, receivedAt)
        SyncScheduler.requestSync(context)
    }

    /**
     * 번호로 연락처 이름을 찾는다.
     * 저장 안 된 번호이거나 연락처 권한이 없으면 빈 문자열.
     */
    private fun lookupContactName(context: Context, number: String): String {
        if (number.isBlank()) return ""
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return ""
        }

        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }.orEmpty()
        } catch (e: Exception) {
            ""
        }
    }
}
