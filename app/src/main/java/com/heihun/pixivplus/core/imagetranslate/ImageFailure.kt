package com.heihun.pixivplus.core.imagetranslate

import com.heihun.pixivplus.core.i18n.WorkText as W
import com.heihun.pixivplus.core.task.TaskExecution
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal class ImageFailure(val stage: String, cause: Throwable) : Exception(stage, cause) {
    companion object {
        inline fun <T> during(stage: String, action: () -> T): T = try {
            action()
        } catch (t: Throwable) {
            if (t is ImageFailure || t is InterruptedException || t is java.util.concurrent.CancellationException ||
                (t !is Exception && t !is LinkageError)) throw t
            TaskExecution.check()
            throw ImageFailure(stage, t)
        }
    }
}

internal class ImageIssue(val kind: Kind, val number: Int? = null, val mapping: Mapping? = null) : IllegalArgumentException(kind.name) {
    enum class Mapping { INVALID_JSON, INVALID_SHAPE, INVALID_LINE, WRONG_COUNT, INVALID_ID, DUPLICATE_ID, EMPTY_TEXT, TOO_LONG }
    enum class Kind { HTTP, LIMIT, AUTH, RESPONSE, BOUNDS, OVERLAP, IDS, TEXT, NETWORK, CONFIG }
}

/** Exception messages may contain URLs, credentials, or the whole malformed JSON response. */
internal object ImageDiagnostics {
    fun technical(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.take(6).toList()
        val types = chain.filterNot { it is ImageFailure }.map {
            if (it is ImageIssue) listOfNotNull(it.kind.name, it.mapping?.name, it.number).joinToString(" ")
            else it.javaClass.simpleName.ifEmpty { "Throwable" }
        }.distinct().joinToString(" → ")
        val site = chain.asReversed().firstNotNullOfOrNull { t -> t.stackTrace.firstOrNull {
            it.className.startsWith("com.heihun.pixivplus.") && it.lineNumber > 0
        } }
        val location = site?.let { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        return listOfNotNull(types, location).joinToString("\n").take(500)
    }

    fun hint(error: Throwable): String? {
        val cause = (error as? ImageFailure)?.cause ?: error
        return when (cause) {
            is ImageIssue -> when (cause.kind) {
                ImageIssue.Kind.HTTP -> when (cause.number ?: 0) {
                    401, 403 -> W.IMAGE_AUTH_ERROR()
                    404 -> W.IMAGE_CONFIG_ERROR()
                    429 -> W.IMAGE_RATE_ERROR()
                    in 500..599 -> W.IMAGE_SERVER_ERROR()
                    else -> W.MANGA_REMOTE_ERROR()
                }
                ImageIssue.Kind.AUTH -> W.IMAGE_AUTH_ERROR()
                ImageIssue.Kind.CONFIG -> W.IMAGE_CONFIG_ERROR()
                ImageIssue.Kind.LIMIT -> W.IMAGE_LIMIT_ERROR()
                ImageIssue.Kind.NETWORK -> W.IMAGE_NETWORK_ERROR()
                ImageIssue.Kind.BOUNDS, ImageIssue.Kind.OVERLAP -> W.IMAGE_BOX_ERROR()
                ImageIssue.Kind.IDS, ImageIssue.Kind.TEXT -> W.IMAGE_MAPPING_ERROR()
                ImageIssue.Kind.RESPONSE -> W.IMAGE_FORMAT_ERROR()
            }
            is SocketTimeoutException, is UnknownHostException, is SSLException, is java.net.SocketException -> W.IMAGE_NETWORK_ERROR()
            is org.json.JSONException, is ClassCastException -> W.IMAGE_FORMAT_ERROR()
            else -> null
        }
    }
}
