package com.heihun.pixivplus.core.imagetranslate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.heihun.pixivplus.core.config.ConfigKeys as K
import com.heihun.pixivplus.core.config.ConfigStore
import com.heihun.pixivplus.core.config.ImageTranslationPolicy
import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.media.MediaRepository
import com.heihun.pixivplus.core.media.OutputTransaction
import com.heihun.pixivplus.core.media.SavedFile
import com.heihun.pixivplus.core.task.TaskExecution
import com.heihun.pixivplus.core.task.TaskCancelledException
import com.heihun.pixivplus.core.translate.TranslationProvider
import java.io.File

internal class MangaProcessor(private val context: Context, private val store: ConfigStore) {
    private val cache = MangaCache(File(context.cacheDir, MangaCache.DIRECTORY))
    private val root = File(context.noBackupFilesDir, "pixivplus-ocr")
    private val vision = ImageService.vision(store)
    private val visionMode = vision?.let { ImageService.mode(store) }
    private val ai = vision != null || store.get(K.TRANSLATE_PROVIDER) == TranslationProvider.OPENAI_CHAT
    private fun settingsKey(): String {
        val useAi = ImageService.vision(store) != null || store.get(K.TRANSLATE_PROVIDER) == TranslationProvider.OPENAI_CHAT
        return MangaCache.key(store.get(K.TRANSLATE_TARGET), store.get(K.TRANSLATE_PROVIDER),
            if (useAi) store.get(K.TRANSLATE_AI_BASE_URL) else "", if (useAi) store.get(K.TRANSLATE_AI_MODEL) else "")
    }
    private val settings = settingsKey()
    private val direction = store.get(K.MANGA_DIRECTION)
    private val server = ImageService.activeServer(store)
    private val mode = OcrMode.selected(root, store)
    private val narPage = mode == OcrMode.NAR && server == null && !ai
    private val detector = if (server == null && visionMode != VisionMode.DIRECT) DetectorMode.active(root, store) else DetectorMode.NONE
    private val recognizer = when {
        visionMode == VisionMode.DIRECT -> "direct"
        server != null -> server
        detector != DetectorMode.NONE -> "${mode.cacheId}:${detector.cacheId}"
        else -> mode.cacheId
    }
    fun matchesRecognitionSettings() = settings == settingsKey() && direction == store.get(K.MANGA_DIRECTION) &&
        server == ImageService.activeServer(store) && vision == ImageService.vision(store) &&
        (server != null || visionMode == VisionMode.DIRECT ||
            (mode == OcrMode.selected(root, store) && detector == DetectorMode.active(root, store)))

    private fun translateStage() = when (visionMode) {
        VisionMode.ASSIST -> W.VISION_ASSIST()
        VisionMode.DIRECT -> W.VISION_DIRECT()
        VisionMode.HYBRID -> W.VISION_HYBRID()
        null -> if (ai) "OpenAI Chat" else "Google Translate"
    }

    fun pageKey(version: String, previous: String) = MangaCache.key("page-v5", BubbleLayout.VERSION, version, settings,
        if (ai) previous.takeLast(600) else "", direction, recognizer, vision.orEmpty())

    fun cachedPage(key: String) = cache.page(key)

    private fun checkEnabled() {
        TaskExecution.check()
        if (!ImageTranslationPolicy.enabled(store)) throw TaskCancelledException()
    }

    fun process(version: String, previous: String, refresh: Boolean = false, source: () -> Bitmap): MangaPage {
        checkEnabled()
        val pageKey = pageKey(version, previous)
        MangaCache.reuse(refresh) { cache.page(pageKey) }?.let { return it }
        val bitmap = ImageFailure.during(W.IMAGE_LOAD_STAGE(), source)
        checkEnabled()
        val w = bitmap.width; val h = bitmap.height
        val blocks = server?.let { ImageFailure.during(W.MANGA_REMOTE()) { ImageService.recognize(store, it, bitmap) } }
        val ocr = MangaCache.key(recognizer, "ocr-v4", version)
        var cacheable = true
        val detected = if (visionMode == VisionMode.DIRECT) emptyList() else blocks?.map(ImageService::region) ?: cache.regions(ocr, w, h) ?: ImageFailure.during("OCR · ${mode.name}" + if (detector != DetectorMode.NONE) " + ${detector.name}" else "") {
            ImageOcr.recognize(root, bitmap, mode, detector) { cacheable = false }
        }.also {
            if (cacheable && it.isNotEmpty()) cache.store(ocr, w, h, it)
        }
        checkEnabled()
        val original = if (blocks != null || detected.size < 2) detected else MangaDialogue.order(
            detected.map { with(it.box) { VerticalText.Box(left, top, right, bottom) } }
        ).map { detected[it] }
        if (visionMode == VisionMode.DIRECT || visionMode == VisionMode.HYBRID) {
            checkEnabled()
            val result = ImageFailure.during(translateStage()) { ImageService.translate(store, requireNotNull(vision), bitmap, original, previous) }
            return ImageFailure.during(W.MANGA_LAYOUT()) { MangaPage.render(bitmap, result, direction) }.also {
                if (cacheable && (refresh || result.isNotEmpty())) cache.storePage(pageKey, it)
            }
        }
        if (original.isEmpty()) return MangaPage(w, h, emptyList(), "").also {
            if (refresh && cacheable) cache.storePage(pageKey, it)
        }
        checkEnabled()
        val translation = MangaCache.key(ocr, settings, vision.orEmpty(), if (ai) "dialogue-v2:${previous.takeLast(600)}" else "",
            *original.map { it.text }.toTypedArray())
        val cached = MangaCache.reuse(refresh) { cache.regions(translation, w, h) }?.takeIf { it.size == original.size }
        val translated = cached?.mapIndexed { i, line -> original[i].copy(text = line.text) } ?: ImageFailure.during(translateStage()) {
            if (vision != null) ImageService.translate(store, vision, bitmap, original, previous)
            else MangaText.translate(store, original, previous, narPage, refresh)
        }.also {
            cache.store(translation, w, h, it)
        }
        val display = if (narPage) translated.filterIndexed { i, item ->
            item.text.filterNot(Char::isWhitespace) != original[i].text.filterNot(Char::isWhitespace)
        } else translated
        return ImageFailure.during(W.MANGA_LAYOUT()) { MangaPage.render(bitmap, display, direction, blocks, narPage) }
            .also { if (cacheable) cache.storePage(pageKey, it) }
    }

    fun download(url: String): Bitmap {
        checkEnabled()
        val file = File.createTempFile("plp-manga", ".tmp", context.cacheDir)
        try {
            MediaRepository.download(store, url, file)
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, opts)
            check(opts.outWidth > 0 && opts.outHeight > 0)
            while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 3000)
                opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            opts.inJustDecodeBounds = false
            return sample(checkNotNull(BitmapFactory.decodeFile(file.path, opts)))
        } finally { file.delete() }
    }

    fun sample(bitmap: Bitmap): Bitmap {
        check(!bitmap.isRecycled && minOf(bitmap.width, bitmap.height) >= 80) { W.IMAGE_NOT_READY() }
        val scale = minOf(1.0, 1920.0 / maxOf(bitmap.width, bitmap.height))
        val reduced = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1), true)
        return if (reduced !== bitmap && reduced.isMutable && reduced.config == Bitmap.Config.ARGB_8888) reduced
            else checkNotNull(reduced.copy(Bitmap.Config.ARGB_8888, true))
    }

    /** Only the private working bitmap may be passed in. Host-owned bitmaps must never be painted on. */
    fun save(out: OutputTransaction, folder: OutputTransaction.Directory, name: String, bitmap: Bitmap,
             page: MangaPage): SavedFile {
        checkEnabled()
        page.draw(Canvas(bitmap), bitmap.width, bitmap.height)
        val file = File.createTempFile("plp-page", ".png", context.cacheDir)
        try {
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            return out.write(folder, "$name.png", "image/png") { file.inputStream() }
        } finally { file.delete() }
    }
}
