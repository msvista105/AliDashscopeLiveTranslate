package com.sxm.livetranslate.compliance

import android.content.Context

/**
 * 仅保存用户的隐私同意决定。读取这个本地标志本身不属于个人信息采集；它是决定 App 其余部分
 * （加密设置、Keystore、SQLite、会话核心）能否初始化的门禁。同意前不初始化任何功能、不采集。
 */
class ConsentRepository(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isAgreed(): Boolean = prefs.getBoolean(KEY_AGREED, false)

    fun agree() {
        prefs.edit().putBoolean(KEY_AGREED, true).apply()
    }

    private companion object {
        const val PREFS = "privacy_consent"
        const val KEY_AGREED = "agreed"
    }
}