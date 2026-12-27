# 第三方 SDK / 服务清单

应用内展示版见 `assets/legal/sdk_list.txt`。本文件补充提审所需的备案与协议细节。

| 名称 | 提供方 | 类型 | 收集信息 | 目的 |
|---|---|---|---|---|
| 阿里云百炼 DashScope（Qwen LiveTranslate） | 阿里云计算有限公司 | 云端生成式 AI 服务（OkHttp WebSocket 直连，非本地 SDK） | 语音音频；画面辅助时的摄像头图像 | 识别、翻译、译文语音合成 |
| OkHttp / Okio | Square, Inc. | 网络通信库 | 不主动收集 | WSS 请求 |
| AndroidX Security Crypto（Tink） | Google | 加密存储 | 不收集 | Keystore 加密保存 API Key |
| AndroidX CameraX | Google | 相机框架 | 开启画面辅助并授权后采集图像 | 取景推帧 |
| AndroidX / Material Components | Google | UI 框架 | 不收集 | 界面渲染 |
| kotlinx.coroutines | JetBrains | 异步框架 | 不收集 | 线程调度 |

## DashScope 备案与合作协议（提审关键）

- 模型：`qwen3.8-livetranslate-flash-realtime`
- 算法备案编号：【向阿里云获取后填写】
- 备案类型：生成合成类（深度合成）
- 合作协议：【向阿里云百炼申请，正文须含算法名称或备案编号】
- 阿里云隐私/服务条款：【填写官方链接】

> 商店要求：第三方算法备案查询截图（beian.cac.gov.cn）+ 双方合作协议（含算法名称/备案编号）。见 `qualifications-checklist.md`。

## 权限清单

| 权限 | 用途 | 敏感 |
|---|---|---|
| RECORD_AUDIO | 录制语音实时翻译 | 是（单独同意 + 用途说明） |
| CAMERA | 画面辅助取景 | 是（单独同意 + 用途说明） |
| POST_NOTIFICATIONS | 后台翻译前台服务通知 | 否 |
| FOREGROUND_SERVICE / _MICROPHONE / _MEDIA_PLAYBACK | 保活会话 | 否 |
| WAKE_LOCK | 息屏不断流 | 否 |
| INTERNET / ACCESS_NETWORK_STATE | 连接服务 | 否 |