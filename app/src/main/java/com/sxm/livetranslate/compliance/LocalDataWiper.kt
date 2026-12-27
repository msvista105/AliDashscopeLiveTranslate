package com.sxm.livetranslate.compliance

import android.content.Context
import com.sxm.livetranslate.AppSettings
import com.sxm.livetranslate.data.SessionStore
import com.sxm.livetranslate.service.TranslateManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 清除本机全部个人数据：会话与字幕（SQLite）、双轨录音与导出字幕（recordings 目录）、设置（含 API Key）。
 * 本应用无账号体系，"删除我的数据"对应一次完整的本地清除。隐私同意决定保留，清除后不必重新同意。
 */
object LocalDataWiper {

    suspend fun wipe(context: Context): Boolean = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        // 会话仍在跑时不能删：TranslateManager 会继续写 SQLite/WAV，删完又会留下新数据
        if (TranslateManager.hasRunningSession()) return@withContext false
        val store = SessionStore(app)
        store.listSessions().forEach { store.deleteSession(it.id) }
        store.close()
        File(app.getExternalFilesDir(null), "recordings").deleteRecursively()
        AppSettings(app).clearAll()
        true
    }
}