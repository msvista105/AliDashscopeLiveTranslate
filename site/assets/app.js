/* ============================================================
   LiveTranslate 技术文档 — 站点脚本
   纯前端：内联 Markdown → marked 渲染 → Mermaid 绘图
   ============================================================ */
(function () {
  'use strict';

  // ---------- 收集内联文档 ----------
  var docs = [];
  var byId = {};
  var byFile = {};

  Array.prototype.forEach.call(
    document.querySelectorAll('script[type="text/markdown"][data-id]'),
    function (s) {
      var d = {
        id: s.getAttribute('data-id'),
        file: s.getAttribute('data-file'),
        title: s.getAttribute('data-title'),
        md: s.textContent.replace(/^\s*\n/, '')
      };
      docs.push(d);
      byId[d.id] = d;
      byFile[d.file] = d;
      byFile[d.file.toLowerCase()] = d;
    }
  );

  var currentId = null;
  var contentEl = document.getElementById('content');
  var navEl = document.getElementById('nav');
  var crumbEl = document.getElementById('crumb');
  var root = document.documentElement;

  if (!docs.length) {
    contentEl.innerHTML = '<h1>未找到文档</h1><p>请先运行 <code>site/build.ps1</code> 生成 <code>index.html</code>。</p>';
    return;
  }

  // ---------- 主题 ----------
  var theme = localStorage.getItem('lt-theme') || 'light';

  function mermaidConfig() {
    return {
      startOnLoad: false,
      securityLevel: 'loose',
      theme: theme === 'dark' ? 'dark' : 'default',
      fontFamily: 'inherit',
      flowchart: { useMaxWidth: true, htmlLabels: true, curve: 'basis' },
      sequence: { useMaxWidth: true },
      er: { useMaxWidth: true },
      class: { useMaxWidth: true }
    };
  }

  function applyTheme(t, rerender) {
    theme = t;
    root.setAttribute('data-theme', t);
    try { localStorage.setItem('lt-theme', t); } catch (e) {}
    var btn = document.getElementById('themeBtn');
    if (btn) btn.textContent = t === 'dark' ? '☀' : '☾';
    try { mermaid.initialize(mermaidConfig()); } catch (e) {}
    if (rerender && currentId) render(currentId);
  }

  // ---------- 工具 ----------
  function slugify(text) {
    // 类 GitHub 锚点：小写、去标点、空白转连字符，保留中日韩等字母数字
    return String(text)
      .trim()
      .toLowerCase()
      .replace(/\s+/g, '-')
      .replace(/[^\p{L}\p{N}\-_]/gu, '');
  }

  function safeDecode(s) {
    try { return decodeURIComponent(s); } catch (e) { return s; }
  }

  function scrollToAnchor(id) {
    if (!id) return;
    var el = document.getElementById(id);
    if (el) el.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }

  // ---------- 导航 ----------
  docs.forEach(function (d) {
    var a = document.createElement('a');
    a.href = '#' + d.id;
    a.setAttribute('data-doc', d.id);
    a.textContent = d.title;
    navEl.appendChild(a);
  });

  navEl.addEventListener('click', function (e) {
    var a = e.target.closest ? e.target.closest('a[data-doc]') : null;
    if (!a) return;
    e.preventDefault();
    closeNav();
    location.hash = a.getAttribute('data-doc');
  });

  // ---------- Markdown 渲染 ----------
  function addCopyButtons() {
    Array.prototype.forEach.call(contentEl.querySelectorAll('pre'), function (pre) {
      if (pre.querySelector('.copy-btn')) return;
      var btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'copy-btn';
      btn.textContent = '复制';
      btn.addEventListener('click', function () {
        var code = pre.querySelector('code');
        var text = code ? code.innerText : pre.innerText;
        var done = function () {
          btn.textContent = '已复制';
          setTimeout(function () { btn.textContent = '复制'; }, 1200);
        };
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(text).then(done, function () { fallbackCopy(text, done); });
        } else {
          fallbackCopy(text, done);
        }
      });
      pre.appendChild(btn);
    });
  }

  function fallbackCopy(text, done) {
    try {
      var ta = document.createElement('textarea');
      ta.value = text;
      ta.style.position = 'fixed';
      ta.style.opacity = '0';
      document.body.appendChild(ta);
      ta.select();
      document.execCommand('copy');
      document.body.removeChild(ta);
      done();
    } catch (e) { /* ignore */ }
  }

  function render(id, anchor) {
    var d = byId[id] || docs[0];
    currentId = d.id;

    Array.prototype.forEach.call(navEl.querySelectorAll('a'), function (a) {
      a.classList.toggle('active', a.getAttribute('data-doc') === d.id);
    });
    crumbEl.textContent = d.title;

    contentEl.innerHTML = marked.parse(d.md, { gfm: true, breaks: false });

    // 标题锚点 id
    Array.prototype.forEach.call(contentEl.querySelectorAll('h1,h2,h3,h4,h5,h6'), function (h) {
      if (!h.id) h.id = slugify(h.textContent);
    });

    // mermaid 代码块 → 渲染容器
    var nodes = [];
    Array.prototype.forEach.call(contentEl.querySelectorAll('pre > code'), function (code) {
      var cls = code.className || '';
      if (/(^|\s)language-mermaid(\s|$)/.test(cls)) {
        var div = document.createElement('div');
        div.className = 'mermaid';
        div.textContent = code.textContent;
        code.parentElement.replaceWith(div);
        nodes.push(div);
      }
    });

    // 外链新窗口
    Array.prototype.forEach.call(contentEl.querySelectorAll('a[href^="http"]'), function (a) {
      a.target = '_blank';
      a.rel = 'noopener noreferrer';
    });

    addCopyButtons();

    if (nodes.length) {
      try {
        Promise.resolve(mermaid.run({ nodes: nodes })).catch(function (e) {
          console.error('Mermaid 渲染失败:', e);
        });
      } catch (e) {
        console.error('Mermaid 渲染失败:', e);
      }
    }

    if (anchor) {
      setTimeout(function () { scrollToAnchor(anchor); }, 60);
    } else {
      window.scrollTo(0, 0);
    }
  }

  // ---------- 内容内链接 / 锚点拦截 ----------
  contentEl.addEventListener('click', function (e) {
    var a = e.target.closest ? e.target.closest('a') : null;
    if (!a) return;
    var raw = a.getAttribute('href') || '';
    var href = safeDecode(raw);

    if (href.charAt(0) === '#') {
      e.preventDefault();
      scrollToAnchor(href.slice(1));
      return;
    }

    var m = href.match(/([^/\\?#]+\.md)(?:#(.*))?$/i);
    if (m) {
      var target = byFile[m[1]] || byFile[m[1].toLowerCase()];
      if (target) {
        e.preventDefault();
        location.hash = target.id;
        if (m[2]) setTimeout(function () { scrollToAnchor(m[2]); }, 80);
      }
    }
  });

  // ---------- 搜索 ----------
  var search = document.getElementById('search');
  search.addEventListener('input', function () {
    var q = search.value.trim().toLowerCase();
    Array.prototype.forEach.call(navEl.querySelectorAll('a'), function (a) {
      a.style.display = (!q || a.textContent.toLowerCase().indexOf(q) >= 0) ? '' : 'none';
    });
  });

  // ---------- 移动端导航 ----------
  function closeNav() { document.body.classList.remove('nav-open'); }
  document.getElementById('menuBtn').addEventListener('click', function () {
    document.body.classList.toggle('nav-open');
  });
  document.getElementById('overlay').addEventListener('click', closeNav);

  // ---------- 主题 / 打印 / 回顶 ----------
  document.getElementById('themeBtn').addEventListener('click', function () {
    applyTheme(theme === 'dark' ? 'light' : 'dark', true);
  });
  document.getElementById('printBtn').addEventListener('click', function () {
    window.print();
  });
  document.getElementById('topLink').addEventListener('click', function (e) {
    e.preventDefault();
    window.scrollTo({ top: 0, behavior: 'smooth' });
  });

  // ---------- 路由 ----------
  function idFromHash() {
    var h = safeDecode(location.hash.replace(/^#/, ''));
    return byId[h] ? h : docs[0].id;
  }

  window.addEventListener('hashchange', function () {
    var h = safeDecode(location.hash.replace(/^#/, ''));
    if (byId[h] && h !== currentId) render(h);
  });

  // ---------- 启动 ----------
  applyTheme(theme, false);
  render(idFromHash());
})();