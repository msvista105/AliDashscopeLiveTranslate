package com.sxm.livetranslate.compliance

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.sxm.livetranslate.R
import com.sxm.livetranslate.databinding.ActivityAboutBinding
import kotlinx.coroutines.launch

/** 关于页：版本、备案占位、合规文档入口与清除全部本地数据。 */
class AboutActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.toolbar.setTitle(R.string.about)
        binding.toolbar.setNavigationIcon(android.R.drawable.ic_media_previous)
        binding.toolbar.setNavigationOnClickListener { finish() }

        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "1.0"
        binding.tvVersion.text = getString(R.string.about_version, version)

        binding.btnPolicy.setOnClickListener {
            LegalActivity.start(this, LegalActivity.DOC_PRIVACY, getString(R.string.privacy_policy))
        }
        binding.btnAgreement.setOnClickListener {
            LegalActivity.start(this, LegalActivity.DOC_AGREEMENT, getString(R.string.user_agreement))
        }
        binding.btnInfo.setOnClickListener {
            LegalActivity.start(this, LegalActivity.DOC_INFO, getString(R.string.personal_info_list))
        }
        binding.btnSdk.setOnClickListener {
            LegalActivity.start(this, LegalActivity.DOC_SDK, getString(R.string.sdk_list))
        }
        binding.btnWipe.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.wipe_data)
                .setMessage(R.string.wipe_confirm)
                .setPositiveButton(R.string.wipe_data) { _, _ ->
                    lifecycleScope.launch {
                        LocalDataWiper.wipe(this@AboutActivity)
                        Snackbar.make(binding.root, R.string.wipe_done, Snackbar.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }
}