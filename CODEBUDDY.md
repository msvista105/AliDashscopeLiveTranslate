# CODEBUDDY.md

This file provides guidance to CodeBuddy Code when working with code in this repository.

## 项目概览

LiveTranslate：Android 实时语音翻译 App（单模块 `:app`，包名 `com.sxm.livetranslate`，Kotlin）。麦克风采集 16kHz PCM 经 WebSocket 直连阿里云百炼 `qwen3.8-livetranslate-flash-realtime` 模型，滚动显示双语字幕并播放 24kHz 译音；会话与字幕落 SQLite，音频双轨存 WAV，可回放、导出 SRT。**无后端服务器**。

- 工具链：AGP 8.11.1、Kotlin 2.1.20、Gradle wrapper 8.13、compileSdk/targetSdk 36、minSdk 26、JVM target 17。
- UI 用 ViewBinding + XML 布局（非 Compose）。
- 详细技术文档在 `docs/`（Mermaid 源文件）、`docs-online/`（图片版）、`site/`（HTML 站点），根目录 `README.md` 含协议踩坑与实测记录。

## 常用命令

在 Windows / Git Bash 下用 `sh ./gradlew ...` 调用 wrapper（wrapper 已钉死 Gradle 8.13，无需预装）。

```bash
sh ./gradlew assembleDebug          # 构建 debug 包
sh ./gradlew assembleRelease        # 构建 release 包（无 keystore.properties 时产出未签名但已混淆的包）
sh ./gradlew lintDebug              # Android lint
sh ./gradlew testDebugUnitTest      # 协议层 MockWebServer 单测（纯 JVM）
adb install -r app/build/outputs/apk/debug/app-debug.apk   # 安装
```

产物：`app/build/outputs/apk/debug/app-debug.apk`。

**测试**：协议层单测在 `app/src/test/java/com/sxm/livetranslate/LiveTranslateClientTest.kt`，用 MockWebServer 覆盖握手顺序、`session.update`、事件解析、时间轴偏移、发送门控与收尾等待。`LiveTranslateClient` 的 Base64 / 时钟 / URL 已可注入，测试依赖 `org.json:json` 提供 JVM 真实实现。`TranslateManager` 重连状态机与 SRT 导出仍无单测，可作为后续补充（见 `docs/02-模块说明.md` 的 L4）。

**换环境必须改的两处本机配置**：
- `gradle.properties` 的 `org.gradle.java.home` 指向 Android Studio 自带 JBR 21（系统默认 JDK 18 编不过 AGP 8.11）。
- `local.properties` 的 `sdk.dir`（不入库，各机器自建）。

`gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 指向腾讯镜像并带 `distributionSha256Sum`；依赖仓库在 `settings.gradle.kts` 里以阿里云镜像优先（`RepositoriesMode.FAIL_ON_PROJECT_REPOS`，不能在模块里另加仓库）。

**文档再生成**（改 `docs/*.md` 后）：
```powershell
node tools/build-online.mjs                                    # 渲染 Mermaid 为 PNG → docs-online/
powershell -NoProfile -ExecutionPolicy Bypass -File site\build.ps1  # 重建 site/index.html
```
新增文档时须在 `site/docs.json` 的 `docs` 数组追加 `id`/`file`/`title`。

## 架构与分层

关键约定（修改前务必遵守）：

- **`LiveTranslateClient` 只做协议编解码**：拼 URL、发 `session.update` / `input_audio_buffer.append` / `input_image_buffer.append` / `session.finish`、把服务端事件解析成回调。它不碰数据库和 UI，也不参与重连决策——这层最稳定。改协议前先读该文件里的注释。
- **会话资源归 `TranslateManager`**（`service/TranslateManager.kt`，进程内单例）：持有 client、麦克风、播放器、WAV writer、DB 连接，是会话真正的拥有者。UI 只是 `StateFlow<UiState>` / `StateFlow<List<SegmentUi>>` 的订阅者，Activity 旋转/关闭不会掐断翻译；`SessionViewModel.stop()` 刻意不走 `viewModelScope`。
- **`TranslateService` 只是前台服务/生命周期容器**，负责保活与常驻通知；`SessionViewModel` 是薄代理，先起 Service 再调 Manager。
- **线程边界**：麦克风采集线程只调 `sendAudio`（断线后静默丢帧，不抛异常）；WebSocket 回调切主线程更新状态；磁盘写走单线程 executor；画面辅助的 JPEG 编码在 CameraX 分析线程做，只调 `sendImage`。

源码主要文件：
```
UI        MainActivity.kt · history/HistoryActivity.kt · history/SessionDetailActivity.kt
状态      SessionViewModel.kt（薄代理）
核心单例  service/TranslateManager.kt
服务      service/TranslateService.kt
协议      LiveTranslateClient.kt
能力      MicRecorder.kt · PcmPlayer.kt · camera/ImageAssist.kt
数据      data/SessionStore.kt（SQLite）· data/PcmFileWriter.kt（WAV）· AppSettings.kt（EncryptedSharedPreferences）
合规      compliance/*（隐私同意、本地数据清除、法务页）
```

数据表：`sessions(_id, start_time, end_time, source_lang, target_lang, mic_file, translated_file)` 与 `segments(_id, session_id, start_ms, end_ms, audio_start_ms, audio_end_ms, speaker_id, source_text, translation_text)`，外键级联删除。`start_ms/end_ms` 是原声轨时间（优先服务端 `audio_start_ms`/`audio_end_ms`，缺失时退回客户端到达时刻）；`audio_*` 是译音轨偏移，由下行 PCM 字节数按 `TRANSLATED_BYTES_PER_MS = 48` 换算。DB v1→v2 用 `ALTER TABLE` 原地迁移，不丢历史数据。

配置（`AppSettings`）：API Key 存 `EncryptedSharedPreferences`（AES256_GCM，密钥在 Android Keystore），旧明文设置首次启动自动迁移并清空；Keystore 不可用时兜底明文。热词每行 `原文=译文`，随 `session.update` 下发到 `translation.corpus.phrases`，上限 1000 条。

## 协议硬约束（改协议层前必读）

连接 `wss://{host}/api-ws/v1/realtime?model=qwen3.8-livetranslate-flash-realtime`，`Authorization: Bearer <key>`。时序是硬性的：等 `session.created` → 发 `session.update` → 等 `session.updated` → 才能灌音频；结束**必须**发 `session.finish` 并等 `session.finished` 再关连接，否则译文被截断。

实测踩坑（详见根目录 `README.md`「协议要点」与 `LiveTranslateClient.kt` 注释）：

1. 带音频输出时 `voice` 字段不可省，否则服务端默认 `Chelsie` 被 `<400> InternalError.Algo.InvalidParameter` 拒绝；音色固定 `Tina`（唯一实测可用）。声音复刻 `enable_voice_clone` 实测不产出任何内容，已从 UI/设置/协议层移除。
2. 灌音频后**不能再发第二次 `session.update`**（服务端 `1007 session already started or finished or failed.` 直接断连）。因此双语对话换方向不能原地改语言，`TranslateManager.switchDirection()` 走 `session.finish` 冲刷后重开连接；冲刷窗口内麦克风仍采集并写原声 WAV，但不再上报。
3. `sendAudio` 只在 `state == ACTIVE` 时发送（早先只挡 CLOSED 会让麦克风线程在 `session.finish` 后继续上报，导致会话被误判异常中断）。
4. 画面辅助：`session.update` 须显式写 `input_modalities = ["audio","video"]` 服务端才处理图片，之后用 `input_image_buffer.append` 推 Base64 JPEG，≤2 张/秒；本仓取景 1 fps、长边 ≤640、q60、只推后摄、仅 App 前台运行。开关对下次建连生效，会话中修改不重建连接。
5. 断线重连：传输层失败指数退避 1s/2s/4s，最多 3 次（`MAX_RECONNECT`），复用同一会话与同一对 WAV；服务端错误不进入重连路径。重连时把已写字节数传给新客户端换算时间轴偏移；`freezeSegments()` 在重连/换方向前固化旧字幕，发布时 `frozenSegments + live` 拼接。

## 注意事项

- 已知限制集中在 `README.md`「已知限制」与 `docs/02-模块说明.md` 第 12 节：字幕行按索引复用可能错位、音色不可选、会话记录只存最后一个方向、换方向有音频空档、断线重连与音频焦点未真机验证、模拟器麦克风是虚拟静音（语音效果必须真机）。
- `versionCode = 1`、`versionName = "1.0"` 在 `app/build.gradle.kts`；release 签名读 `keystore.properties`（模板 `keystore.properties.template`，密钥不入库）。
- 法务/合规文本在 `app/src/main/assets/legal/` 与 `store-materials/`，API Key 等敏感信息绝不入库、不进日志。
