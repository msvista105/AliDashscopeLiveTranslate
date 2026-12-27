# LiveTranslate 在线文档站点

自包含的 HTML 文档站点：把 `../docs/*.md` 渲染为带侧边栏导航、Mermaid 图形、搜索、主题切换与打印/导出 PDF 的网页。

**无需联网、无需安装任何依赖**——Mermaid 与 Marked 已下载到 `vendor/`，直接双击 `index.html` 即可在浏览器打开。

## 目录结构

```
site/
├── index.html          ← 生成产物（自包含，双击即用）
├── template.html       ← 页面模板（含 <!--DOCS--> 占位符）
├── docs.json           ← 文档顺序 / id / 导航标题（UTF-8）
├── build.ps1           ← 生成脚本（读取 docs/*.md → index.html）
├── assets/
│   ├── style.css       ← 站点样式（明/暗主题、响应式）
│   └── app.js          ← 渲染逻辑（marked + mermaid + 路由）
└── vendor/
    ├── marked.min.js   ← Markdown 解析（v14.1.4）
    └── mermaid.min.js  ← 图形渲染（v11.4.1）
```

## 使用方式

### 1）本地查看（推荐）

直接双击 `site/index.html`，或在浏览器中打开该文件即可。

### 2）作为在线文档托管

把整个 `site/` 目录上传到任意静态托管服务即可（其内容不依赖后端）：

- **GitHub / Gitee Pages**：将 `site/` 内容放到 `docs/` 或 `gh-pages` 分支
- **Nginx / Apache / 对象存储（OSS/COS/S3）**：把 `site/` 作为站点根目录
- **内网共享**：拷贝 `site/` 整个文件夹后双击 `index.html`

### 3）本地起一个 HTTP 服务（可选）

若希望用 `http://` 访问（例如测试相对路径或剪贴板 API）：

```powershell
# 方式 A：Python
python -m http.server 8000 --directory site

# 方式 B：Node
npx --yes serve site
```

然后访问 <http://localhost:8000/>。

## 重新生成（修改文档后）

文档正文来自 `../docs/*.md`。修改后执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File site\build.ps1
```

新增文档时，在 `docs.json` 的 `docs` 数组里追加一项（`id` / `file` / `title`）即可。

> `build.ps1` 刻意保持纯 ASCII，中文标题与文件名统一放在 UTF-8 的 `docs.json` 中，以规避 Windows PowerShell 5.1 在无 BOM 时按 ANSI 解析脚本导致的中文乱码问题。

## 功能特性

| 特性 | 说明 |
| --- | --- |
| 侧边栏导航 | 由内联文档自动生成，当前页高亮 |
| 标题搜索 | 顶部搜索框按标题过滤导航项 |
| Markdown 渲染 | GFM 表格、代码块、引用、列表 |
| Mermaid 图形 | 流程图 / 时序图 / 类图 / 状态图 / ER 图，随主题重绘 |
| 主题切换 | 明/暗主题，记忆于 `localStorage` |
| 代码复制 | 悬停代码块右上角「复制」 |
| 打印 / 导出 PDF | 顶栏 🖨 按钮，打印样式已优化 |
| 锚点跳转 | 标题自动生成 GitHub 风格锚点，文内目录可点击 |
| 跨文档链接 | 文中 `xxx.md` 链接自动跳转到对应页面 |
| 响应式 | 窄屏下侧边栏折叠为抽屉导航 |