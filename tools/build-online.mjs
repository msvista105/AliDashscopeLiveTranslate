// ============================================================
//  build-online.mjs
//  生成"可直接导入国产在线文档（飞书/语雀/钉钉等）"的图片版文档。
//
//  做三件事：
//   1. 读取 docs/*.md，抽出所有 ```mermaid 代码块
//   2. 用 mermaid-cli（真实浏览器内核）把每张图渲染成高清 PNG
//   3. 把文档改写为 ![](images/xxx.png) 引用，输出到 docs-online/
//
//  用法： node tools/build-online.mjs
// ============================================================

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { execSync } from 'node:child_process';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');
const docsDir = path.join(rootDir, 'docs');
const outDir = path.join(rootDir, 'docs-online');
const imagesDir = path.join(outDir, 'images');
const workDir = path.join(os.tmpdir(), 'lt-docs-online-work');

// ---- 准备目录 ----
fs.rmSync(outDir, { recursive: true, force: true });
fs.mkdirSync(imagesDir, { recursive: true });
fs.mkdirSync(workDir, { recursive: true });

// ---- 找一个可用的浏览器内核给 mermaid-cli 用 ----
function findBrowser() {
  const candidates = [
    'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
    'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
    'C:/Program Files/Google/Chrome/Application/chrome.exe',
    'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe'
  ];
  return candidates.find(p => fs.existsSync(p)) || null;
}

const browser = findBrowser();
let puppeteerCfg = null;
if (browser) {
  puppeteerCfg = path.join(workDir, 'puppeteer-config.json');
  fs.writeFileSync(puppeteerCfg,
    JSON.stringify({ executablePath: browser.replace(/\//g, '\\'), args: ['--no-sandbox', '--disable-setuid-sandbox'] }, null, 2));
}

// ---- 读取文档列表 ----
const files = fs.readdirSync(docsDir).filter(f => f.toLowerCase().endsWith('.md')).sort();
const mdRe = /```mermaid\r?\n([\s\S]*?)```/g;

let totalFigs = 0, rendered = 0, failed = [];
const manifest = [];

for (const f of files) {
  const src = fs.readFileSync(path.join(docsDir, f), 'utf8');
  const docBase = f.replace(/\.md$/i, '');
  let out = '';
  let last = 0, seq = 0;
  let m;

  mdRe.lastIndex = 0;
  while ((m = mdRe.exec(src)) !== null) {
    const blockStart = m.index;
    seq++; totalFigs++;

    // 找到该代码块之前最近的标题作为图注
    const before = src.slice(0, blockStart);
    const heads = [...before.matchAll(/^#{1,6}[ \t]+(.+?)[ \t]*$/gm)];
    let heading = heads.length ? heads[heads.length - 1][1] : `图 ${seq}`;
    heading = heading.replace(/[`*_]/g, '').replace(/[\[\]]/g, '').trim();

    const base = `${docBase}__${seq}`;
    const mmdPath = path.join(workDir, `${base}.mmd`);
    const pngPath = path.join(imagesDir, `${base}.png`);
    fs.writeFileSync(mmdPath, m[1].replace(/^\uFEFF/, ''), 'utf8');

    // 渲染 PNG（白底、2 倍缩放，兼顾浅色文档观感与清晰度）
    const cmd = `npx.cmd -y @mermaid-js/mermaid-cli` +
      (puppeteerCfg ? ` -p "${puppeteerCfg}"` : '') +
      ` -i "${mmdPath}" -o "${pngPath}" -b white -s 2`;
    let ok = false;
    for (let attempt = 1; attempt <= 3 && !ok; attempt++) {
      try {
        execSync(cmd, { stdio: 'ignore', env: { ...process.env, PUPPETEER_SKIP_DOWNLOAD: 'true' } });
        ok = true;
      } catch (e) { /* 偶发启动失败，重试 */ }
    }
    if (ok) rendered++; else failed.push(base);

    out += src.slice(last, blockStart);
    out += `![${heading}](images/${base}.png)`;
    last = blockStart + m[0].length;
  }
  out += src.slice(last);

  // 跨文档 .md 链接在在线文档里没意义，降级为纯文本
  out = out.replace(/\[([^\]]+)\]\(([^)\s]+\.md)(#[^)]*)?\)/g, '$1');

  fs.writeFileSync(path.join(outDir, f), out, 'utf8');
  manifest.push({ file: f, figs: seq });
}

// ---- 合并版（单文件，方便一次性导入）----
const parts = [];
parts.push('# LiveTranslate 技术文档（合订版）\n');
for (const f of files) {
  const txt = fs.readFileSync(path.join(outDir, f), 'utf8').trim();
  parts.push(txt);
}
fs.writeFileSync(path.join(outDir, '00-合订版.md'), parts.join('\n\n---\n\n') + '\n', 'utf8');

// ---- 说明文件 ----
fs.writeFileSync(path.join(outDir, '导入说明.md'),
`# 导入说明（飞书 / 语雀 / 钉钉等）

本目录是按**图片版**导出的文档：所有 Mermaid 图已渲染为 \`images/\` 下的高清 PNG，
正文用 \`![](images/xxx.png)\` 引用，因此在任何在线文档平台都能正常显示。

## 文件
- \`00-合订版.md\`：全部内容合并成一个文件（推荐一次性导入）
- \`01-架构总览.md\` … \`06-资源与配置.md\`：分篇文件（按需导入）
- \`images/\`：${totalFigs} 张图的 PNG
- \`docs-online.zip\`：包含以上全部内容，便于上传

## 导入方式
- **语雀**：新建知识库 → 导入 → 选择 Markdown / 压缩包；本地相对路径图片会被自动上传
- **飞书云文档**：新建文档 → 导入 → 上传 \`.md\`（或 \`.zip\`）
- **钉钉文档**：导入本地文件时选择 Markdown

## 注意
- 请**保持 md 与 images 的相对路径不变**再导入，否则图片无法自动上传
- 若平台不识别相对路径，可手动把 \`images/\` 中的图拖入文档对应位置
- 图片为白底 2 倍图，适合浅色主题；深色主题下建议改用 SVG 版本

> 由 \`tools/build-online.mjs\` 自动生成。源文档见 \`docs/*.md\`。
`, 'utf8');

console.log(`browser: ${browser || '(puppeteer default)'}`);
console.log(`documents: ${files.length}  figures: ${totalFigs}  rendered: ${rendered}`);
if (failed.length) console.log(`FAILED: ${failed.join(', ')}`);
process.exit(failed.length ? 1 : 0);