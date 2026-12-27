# LiveTranslate 技术文档

> 实时语音翻译 Android 应用 —— 基于阿里云百炼（DashScope）**Qwen-LiveTranslate-Realtime** 模型。

本目录是 LiveTranslate 项目的技术文档集，涵盖系统架构、模块职责、核心流程、类与数据模型、通信协议以及资源与配置。

---

## 文档索引

| 编号 | 文档 | 内容 |
| --- | --- | --- |
| — | [README.md](README.md) | 文档索引与项目速览（本文件） |
| 01 | [01-架构总览.md](01-架构总览.md) | 分层架构、组件框图、关键技术选型 |
| 02 | [02-模块说明.md](02-模块说明.md) | 各源文件/模块的职责与关键实现 |
| 03 | [03-核心流程与时序.md](03-核心流程与时序.md) | 启动/停止/重连/换方向/画面辅助推帧/音频焦点 流程图与时序图 |
| 04 | [04-类图与数据模型.md](04-类图与数据模型.md) | 类图、状态机、ER 图、数据字典 |
| 05 | [05-通信协议规范.md](05-通信协议规范.md) | WebSocket 协议、事件清单、音频/图片上行、消息样例 |
| 06 | [06-资源与配置.md](06-资源与配置.md) | 权限、Manifest、资源、加密存储、构建与配置项 |

---

## 项目速览

| 项 | 值 |
| --- | --- |
| 项目名 | LiveTranslate（实时翻译） |
| 类型 | Android 单模块应用（`:app`） |
| 包名 / applicationId | `com.sxm.livetranslate` |
| 语言 | Kotlin |
| compileSdk / targetSdk / minSdk | 36 / 36 / 26 |
| JVM 目标 | 17 |
| 构建工具 | Android Gradle Plugin 8.11.1 + Kotlin 2.1.20 |
| 关键依赖 | OkHttp 4.12（WebSocket）、Coroutines 1.10.1、CameraX 1.4.2、Security Crypto、AndroidX、Material |
| 持久化 | 原生 SQLite（`SessionStore`）+ EncryptedSharedPreferences（`AppSettings`） |
| 后端模型 | `qwen3.8-livetranslate-flash-realtime`（WebSocket Realtime API） |

## 一句话概括

应用采集麦克风的 16kHz 单声道 PCM，通过 WebSocket 持续上传到百炼 Realtime 服务；开启画面辅助时同时每秒推一帧后摄 JPEG 帮助模型消歧义。服务端流式返回**转写文本**、**译文文本**与 **24kHz 译文语音 PCM**；前端实时渲染双语字幕、播放译音，并将原声/译音保存为 WAV、把字幕增量写入 SQLite，供历史记录查看、播放与 SRT 导出。

```mermaid
graph LR
    MIC["🎤 麦克风<br/>16k PCM"] --> APP["LiveTranslate<br/>Android 应用"]
    CAM["📷 后摄取景<br/>1 fps JPEG（可选）"] --> APP
    APP -->|"WebSocket<br/>input_audio_buffer.append<br/>input_image_buffer.append"| CLOUD["☁️ 百炼<br/>Qwen-LiveTranslate"]
    CLOUD -->|"转写 / 译文文本"| APP
    CLOUD -->|"译文语音 24k PCM"| APP
    APP --> SUB["📝 实时双语字幕"]
    APP --> SPK["🔊 译文语音播放"]
    APP --> DB["💾 WAV 录音 + SQLite 历史"]
```

## 阅读建议

- **快速了解全貌** → 阅读 [01-架构总览.md](01-架构总览.md)
- **定位某段代码的作用** → 阅读 [02-模块说明.md](02-模块说明.md)
- **理解运行时的交互过程** → 阅读 [03-核心流程与时序.md](03-核心流程与时序.md)
- **查看数据结构与接口** → 阅读 [04-类图与数据模型.md](04-类图与数据模型.md) 与 [05-通信协议规范.md](05-通信协议规范.md)

> 说明：文档中的 Mermaid 图需要在支持 Mermaid 的渲染器中查看（GitHub、GitLab、VS Code Markdown Preview Mermaid 插件、Typora、Obsidian 等）。