package com.jinmo.phonereport

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/** 아직 안 올린 통화 녹음 한 건 */
data class CallRecording(
    val mediaId: Long,
    val fileName: String,
    val counterpart: String,
    val recordedAt: Long,
    val sizeBytes: Long,
    val mimeType: String
) {
    val uri: Uri
        get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
}

/**
 * 갤럭시 기본 전화앱이 만든 통화 녹음을 찾아낸다.
 *
 * 1단계 검증에서 확인한 사실:
 *  - 녹음은 MediaStore 에 정상 색인된다
 *  - IS_RECORDING = 1 플래그가 붙는다  <- 경로 문자열보다 이 쪽이 견고하다
 *  - READ_MEDIA_AUDIO 권한만으로 읽을 수 있다
 */
object CallScanner {

    /** 아직 업로드하지 않은 녹음을 오래된 것부터 돌려준다. */
    fun findNew(context: Context, limit: Int = 20): List<CallRecording> {
        val db = Db.get(context)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE
        )

        return try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.IS_RECORDING} = 1",
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} ASC"
            )?.use { c ->
                buildList {
                    while (c.moveToNext() && size < limit) {
                        val id = c.getLong(0)
                        if (db.isCallUploaded(id)) continue

                        val name = c.getString(1).orEmpty()
                        add(
                            CallRecording(
                                mediaId = id,
                                fileName = name,
                                counterpart = parseCounterpart(name),
                                recordedAt = c.getLong(2) * 1000,   // DATE_ADDED 는 초 단위
                                sizeBytes = c.getLong(3),
                                mimeType = c.getString(4) ?: "audio/mp4"
                            )
                        )
                    }
                }
            }.orEmpty()
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * 파일 이름에서 상대방을 뽑아낸다.
     *
     *   통화 114_260829_114019.m4a               -> 114
     *   통화 녹음 +19014629410_260401_122455.m4a -> +19014629410
     *   통화 누나_260829_132944.m4a              -> 누나
     *
     * 접두사가 "통화 " 와 "통화 녹음 " 두 가지로 관찰되어 고정으로 자르지 않는다.
     * 뒤쪽의 _YYMMDD_HHMMSS 는 일정하므로 그것을 기준으로 삼는다.
     */
    fun parseCounterpart(fileName: String): String {
        val withoutExtension = fileName.substringBeforeLast('.')
        val match = TRAILING_TIMESTAMP.find(withoutExtension) ?: return withoutExtension
        val head = withoutExtension.substring(0, match.range.first)
        return head.removePrefix("통화 녹음 ").removePrefix("통화 ").trim()
            .ifBlank { withoutExtension }
    }

    private val TRAILING_TIMESTAMP = Regex("_\\d{6}_\\d{6}$")
}
