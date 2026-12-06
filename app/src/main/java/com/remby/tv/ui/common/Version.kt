package com.remby.tv.ui.common

import com.remby.tv.BuildConfig

object Version {

    val label: String = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    val detail: String = "$label · ${BuildConfig.BUILD_TIME} · ${BuildConfig.GIT_HASH}"
}
