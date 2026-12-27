package com.sxm.livetranslate.compliance

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.sxm.livetranslate.databinding.ActivityLegalBinding

/** 通用法律/合规文档查看器，渲染 assets/legal 下的纯文本。不初始化任何会话资源。 */
class LegalActivity : AppCompatActivity() {

    companion object {
        const val DOC_PRIVACY = "legal/privacy_policy.txt"
        const val DOC_AGREEMENT = "legal/user_agreement.txt"
        const val DOC_INFO = "legal/personal_info_list.txt"
        const val DOC_SDK = "legal/sdk_list.txt"
        private const val EXTRA_DOC = "doc"
        private const val EXTRA_TITLE = "title"

        fun start(context: Context, doc: String, title: String) {
            context.startActivity(
                Intent(context, LegalActivity::class.java)
                    .putExtra(EXTRA_DOC, doc)
                    .putExtra(EXTRA_TITLE, title)
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityLegalBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        binding.toolbar.setNavigationIcon(android.R.drawable.ic_media_previous)
        binding.toolbar.setNavigationOnClickListener { finish() }
        val doc = intent.getStringExtra(EXTRA_DOC) ?: DOC_PRIVACY
        binding.tvContent.text = runCatching {
            assets.open(doc).bufferedReader().use { it.readText() }
        }.getOrDefault("文档加载失败。")
    }
}