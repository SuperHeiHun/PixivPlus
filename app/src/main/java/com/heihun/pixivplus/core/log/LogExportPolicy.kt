package com.heihun.pixivplus.core.log

internal object LogExportPolicy {
    const val RELATIVE_DIRECTORY = "Download/pixivplus/log/"
    const val DIRECTORY_NAME = "pixivplus/log"
    const val DEFAULT_LOCATION = "/sdcard/Download/pixivplus/log"

    /** 文件名前缀不能逃逸目标目录；失败不创建文件。 */
    fun requirePrefix(prefix: String) {
        require(prefix.length in 1..64 && prefix.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }) {
            "Invalid log filename prefix"
        }
    }
}
