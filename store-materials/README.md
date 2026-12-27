# 上架物料（store-materials）

LiveTranslate（实时翻译，包名 `com.sxm.livetranslate`）各 Android 商店提审所需文书与物料模板。`【待填写】` 处替换为真实信息后再提交。

## 目录

| 文件 | 用途 |
|---|---|
| `qualifications-checklist.md` | 资质清单与办理状态 |
| `app-metadata.md` | 各商店共用的名称、简介、描述、更新说明、分类、关键词 |
| `store-requirements.md` | 各商店账号、截图尺寸、特殊要求与审核周期 |
| `privacy-policy.md` / `user-agreement.md` | 托管版政策/协议（取得公开 URL 填入后台） |
| `sdk-list.md` | 第三方 SDK / 服务清单，含 DashScope 备案与合作协议要点 |
| `scripts/generate-keystore.sh` | 生成 release 签名 keystore |
| `screenshots/` | 各商店截图 |

## 提审流程

1. **先办资质**（最耗时，并行）：软著 → App 备案 → 向阿里云百炼申请算法备案材料 + 合作协议 → 安全评估。见 `qualifications-checklist.md`。
2. **备齐物料**：填 `app-metadata.md`，按 `store-requirements.md` 导出图标/截图，托管隐私政策取得 URL。
3. **生成签名**：`bash store-materials/scripts/generate-keystore.sh`，复制 `keystore.properties.template` 为根目录 `keystore.properties` 填值。**同一把 key 签署所有更新，务必备份。**
4. **构建 release**：`./gradlew assembleRelease`，产物在 `app/build/outputs/apk/release/`。
5. **提审**：先华为/小米试水，按驳回整改，再铺其余渠道。
6. **审核备注**：核心功能需用户自备 DashScope API Key，备注中提供可用测试 Key 或演示说明，否则可能因"无法体验功能"被拒。画面辅助需相机权限，请在真机测试。

## 一致性铁律

所有资质文件、商店后台、应用内关于页中的**应用名称**与**主体名称**必须完全一致——最高频驳回原因。

## 应用内已实现的合规

首启同意门禁、隐私政策/用户协议/信息清单/SDK清单（关于页）、麦克风/相机/通知权限用途说明、画面辅助图像上传单独同意、AI 生成标识（界面 + SRT 导出）、清除全部本地数据、release 签名/混淆、关备份/禁明文。