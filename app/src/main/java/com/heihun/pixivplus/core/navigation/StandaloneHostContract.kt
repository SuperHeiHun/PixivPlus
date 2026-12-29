package com.heihun.pixivplus.core.navigation

/** Both local manifests declare the same non-exported, standard AboutActivity shell. */
internal object StandaloneHostContract {
    fun supports(name: String, code: Long): Boolean =
        (name == "6.192.1" && code == 67458L) || (name == "6.208.0" && code == 71335L)

    fun acceptsShell(packageName: String, className: String, exported: Boolean, enabled: Boolean,
        launchMode: Int, processName: String?, permission: String?): Boolean =
        packageName == AuthorBlacklistEntryPolicy.HOST && className == AuthorBlacklistEntryPolicy.STUB &&
            !exported && enabled && launchMode == 0 && processName == AuthorBlacklistEntryPolicy.HOST &&
            permission.isNullOrEmpty()
}
