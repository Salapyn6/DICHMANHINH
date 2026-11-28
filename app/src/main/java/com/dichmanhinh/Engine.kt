package com.dichmanhinh

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class Line(val text: String, val box: Rect, val lang: String)
data class Res(val box: Rect, val text: String)

object Script {
    private const val VI = "ăâđêôơưàáạảãầấậẩẫằắặẳẵèéẹẻẽềếệểễìíịỉĩòóọỏõồốộổỗờớợởỡùúụủũừứựửữỳýỵỷỹ"

    /** Đoán ngôn ngữ của một đoạn chữ theo bảng chữ viết. */
    fun lang(s: String): String? {
        var han = 0; var kana = 0; var hg = 0; var th = 0; var la = 0; var vi = 0
        for (ch in s) {
            val c = ch.code
            when {
                c in 0xAC00..0xD7AF || c in 0x1100..0x11FF || c in 0x3130..0x318F -> hg++
                c in 0x3040..0x30FF -> kana++
                c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF -> han++
                c in 0x0E00..0x0E7F -> th++
                ch.isLetter() && (c < 0x250 || c in 0x1E00..0x1EFF) -> {
                    la++
                    if (VI.indexOf(ch.lowercaseChar()) >= 0) vi++
                }
            }
        }
        return when {
            hg > 0 -> "ko"
            kana > 0 -> "ja"
            han > 0 -> "zh"
            th > 0 -> "th"
            la >= 2 -> if (vi > 0) "vi" else "en"
            else -> null
        }
    }
}

fun overlaps(a: Rect, b: Rect): Boolean {
    val i = Rect()
    if (!i.setIntersect(a, b)) return false
    val ia = i.width().toLong() * i.height()
    val m = minOf(a.width().toLong() * a.height(), b.width().toLong() * b.height())
    return m > 0 && ia * 10 > m * 4
}

object Ocr {
    private class R(val client: TextRecognizer, val lang: String)

    private val rs by lazy {
        listOf(
            R(TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()), "ko"),
            R(TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()), "ja"),
            R(TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()), "zh"),
            R(TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS), "en")
        )
    }

    suspend fun run(bmp: Bitmap): List<Line> = coroutineScope {
        val img = InputImage.fromBitmap(bmp, 0)
        val results = rs.map { r -> async { r to r.client.process(img).await() } }.awaitAll()
        val out = mutableListOf<Line>()
        for ((r, text) in results) {
            for (b in text.textBlocks) {
                val box = b.boundingBox ?: continue
                val sep = if (r.lang == "zh" || r.lang == "ja") "" else " "
                val joined = b.lines.joinToString(sep) { it.text }.trim()
                if (joined.length < 2) continue
                if (Script.lang(joined) != r.lang) continue
                if (out.any { overlaps(it.box, box) }) continue
                out += Line(joined, box, r.lang)
            }
        }
        out
    }
}

object ThaiOcr {
    private const val URL_TH =
        "https://github.com/tesseract-ocr/tessdata_fast/raw/main/tha.traineddata"
    private var api: TessBaseAPI? = null
    private val mutex = Mutex()

    private fun dataFile(ctx: Context) = File(ctx.filesDir, "tess/tessdata/tha.traineddata")

    /** Tải dữ liệu tiếng Thái (làm 1 lần). Chạy trên luồng nền. */
    fun download(ctx: Context) {
        val f = dataFile(ctx)
        if (f.exists() && f.length() > 500_000) return
        f.parentFile!!.mkdirs()
        val tmp = File(f.path + ".tmp")
        val conn = URL(URL_TH).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        if (!tmp.renameTo(f)) throw IllegalStateException("Không lưu được dữ liệu tiếng Thái")
    }

    suspend fun recognize(ctx: Context, bmp: Bitmap): List<Line> = mutex.withLock {
        withContext(Dispatchers.IO) {
            download(ctx)
            val a = api ?: TessBaseAPI().also {
                if (!it.init(File(ctx.filesDir, "tess").path, "tha"))
                    throw IllegalStateException("Không khởi tạo được OCR tiếng Thái")
                it.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                api = it
            }
            a.setImage(bmp)
            a.getUTF8Text()
            val out = mutableListOf<Line>()
            val iter = a.getResultIterator()
            if (iter != null) {
                val lvl = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
                iter.begin()
                do {
                    val t = iter.getUTF8Text(lvl)?.trim().orEmpty()
                    val r = iter.getBoundingRect(lvl)
                    if (t.length >= 2 && iter.confidence(lvl) >= 50f && Script.lang(t) == "th") {
                        out += Line(t, Rect(r), "th")
                    }
                } while (iter.next(lvl))
                iter.delete()
            }
            out
        }
    }

    fun release() {
        api?.recycle()
        api = null
    }
}

object Tr {
    private val map = ConcurrentHashMap<String, Translator>()

    private fun get(src: String): Translator = map.getOrPut(src) {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(src)
                .setTargetLanguage(TranslateLanguage.VIETNAMESE)
                .build()
        )
    }

    suspend fun download(src: String) {
        get(src).downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
    }

    suspend fun translate(src: String, text: String): String {
        val t = get(src)
        t.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        return t.translate(text).await()
    }

    val ALL = listOf(
        TranslateLanguage.ENGLISH, TranslateLanguage.CHINESE, TranslateLanguage.JAPANESE,
        TranslateLanguage.KOREAN, TranslateLanguage.THAI
    )
}

object Pipeline {
    suspend fun run(ctx: Context, bmp: Bitmap, mode: Int): List<Res> = coroutineScope {
        val found = mutableListOf<Line>()
        if (mode == 0 || mode == 2) found += Ocr.run(bmp)
        if (mode == 1 || mode == 2) {
            for (l in ThaiOcr.recognize(ctx, bmp)) {
                if (found.none { overlaps(it.box, l.box) }) found += l
            }
        }
        found.map { l ->
            async {
                val t = Tr.translate(l.lang, l.text).trim()
                if (t.isNotEmpty() && t != l.text) Res(l.box, t) else null
            }
        }.awaitAll().filterNotNull()
    }
}
