"use strict";
// Only rebuild inert formatting. Neither site scripts nor network resources belong in the reader.
const allowed = new Set("article section div span p h1 h2 h3 h4 h5 h6 strong b em i u s del ins mark a img figure figcaption blockquote pre code br hr sup sub ul ol li table thead tbody tfoot tr th td ruby rt rp details summary dl dt dd kbd small".split(" "));
const drop = new Set("script style link meta title base object embed iframe noscript svg math canvas template".split(" "));
const pendingImages = new Map();
function clean(root, dest, depth = 0) {
  if (depth > 180) { dest.append(root.textContent); return; }
  for (const node of root.childNodes) {
    if (node.nodeType === Node.TEXT_NODE) { dest.append(node.data); continue; }
    const tag = node.localName;
    if (!tag || drop.has(tag)) continue;
    if (!allowed.has(tag)) { clean(node, dest, depth + 1); continue; }
    const el = document.createElement(tag);
    dest.append(el);
    if (node.classList.contains("formula")) el.className = "formula";
    if (node.id) el.id = "ref-" + node.id;
    if (tag === "a") {
      const href = node.getAttribute("href") || "";
      if (href.startsWith("#")) el.setAttribute("href", "#ref-" + href.slice(1));
      else if (/^https?:\/\//i.test(href)) { el.dataset.url = href; el.title = "点击复制链接"; }
    }
    if (tag === "sup" && node.hasAttribute("data-note")) el.dataset.note = node.getAttribute("data-note");
    if (tag === "th" || tag === "td") {
      el.colSpan = Math.min(node.colSpan || 1, 100);
      el.rowSpan = Math.min(node.rowSpan || 1, 200);
    }
    if (tag === "img") {
      const key = node.getAttribute("src") || "";
      el.alt = node.getAttribute("alt") || "图片未离线保存";
      if (/^i\d{1,5}$/.test(key)) {
        el.dataset.key = key;
        if (!pendingImages.has(key)) pendingImages.set(key, []);
        pendingImages.get(key).push(el);
      }
    }
    clean(node, el, depth + 1);
  }
}

const load = src => new Promise((resolve, reject) => {
  const script = document.createElement("script");
  script.onload = resolve;
  script.onerror = () => reject(new Error("未能加载 " + src));
  script.src = src;
  document.head.append(script);
});

function imageType(bytes) {
  const h = Array.from(new Uint8Array(bytes).subarray(0, 12), b => String.fromCharCode(b)).join("");
  if (h.startsWith("\x89PNG\r\n\x1a\n")) return "image/png";
  if (h.startsWith("\xff\xd8\xff")) return "image/jpeg";
  if (h.startsWith("GIF8")) return "image/gif";
  if (h.slice(8) === "WEBP") return "image/webp";
  if (h.slice(4, 12) === "ftypavif") return "image/avif";
}

// Reuse the shared reader's ordered rows and their handlers. This keeps ambiguous
// matches, imported excerpts, custom headings and folds consistent with Android.
function desktop(article, item, api) {
  const outline = document.getElementById("chapter-ui").shadowRoot;
  const notes = Array.from(document.body.children).find(e => e.shadowRoot?.querySelector("main")).shadowRoot;
  const tool = notes.querySelector("aside");
  const sheet = notes.querySelector("section");
  const panel = outline.querySelector("section");
  const editor = () => sheet.hidden ? null : sheet.querySelector("textarea");
  let dirty = false, deferred = false, track, frame, dragging = false;
  for (const root of [notes,outline]) {
    const css = document.createElement("style");
    css.textContent = `
      :host{font:14px/1.55 "Segoe UI","Microsoft YaHei UI",sans-serif}
      button{cursor:pointer;border-radius:7px}
      button:hover{background:#8882}
      aside{border-radius:12px;padding:4px;box-shadow:0 4px 22px #19150922}
      aside button{min-height:33px;padding:5px 8px}
      section{box-shadow:0 0 24px #0002}
      textarea:focus{outline:1px solid #cf8449}
      header{z-index:1}
    `;
    root.append(css);
  }
  tool.setAttribute("role","toolbar");
  tool.setAttribute("aria-label","选区工具");
  tool.addEventListener("mousedown", e => e.preventDefault());
  function position() {
    if (tool.hidden) return;
    const selection = getSelection();
    const valid = !selection.isCollapsed && article.contains(selection.anchorNode);
    if (!valid) {
      tool.style.cssText = "";
      return;
    }
    const r = selection.getRangeAt(0).getBoundingClientRect();
    const w = tool.offsetWidth, h = tool.offsetHeight;
    const clamp = (x,max) => Math.max(6,Math.min(x,max-6));
    tool.style.visibility = dragging || r.bottom < 0 || r.top > innerHeight ? "hidden" : "";
    tool.style.transform = "none";
    tool.style.bottom = "auto";
    tool.style.left = clamp((r.left+r.right-w)/2, innerWidth-w)+"px";
    tool.style.top = clamp(r.top >= h+16 ? r.top-h-9 : r.bottom+9, innerHeight-h)+"px";
  }
  new MutationObserver(position).observe(tool,{childList:true,attributes:true,attributeFilter:["hidden"]});
  document.addEventListener("pointerdown", () => { dragging = true; });
  for (const event of ["pointerup","pointercancel"]) document.addEventListener(event, () => { dragging = false; position(); });
  document.addEventListener("selectionchange", position);
  function sync() {
    if (frame) return;
    frame = requestAnimationFrame(() => { frame = 0; position(); track?.(); });
  }
  window.addEventListener("scroll", sync, {passive:true});
  window.addEventListener("resize", sync);
  new ResizeObserver(sync).observe(article);
  window.track = (entries, select) => {
    if (!entries) { track = null; return; }
    let current;
    track = () => {
      let index = -1;
      const bottom = scrollY > 0 && scrollY+innerHeight >= document.documentElement.scrollHeight-1;
      for (let i=0; i<entries.length; i++) {
        const el = entries[i].target;
        if (!el?.isConnected) continue;
        const r = el.getBoundingClientRect();
        if (i === 0 && el.id === "headline" && scrollY < 8) { index = 0; break; }
        if (r.top <= innerHeight*.25 || bottom) index = i;
        else {
          if (index < 0 && r.top < innerHeight) index = i;
          break;
        }
      }
      if (current !== index) { current = index; select(index); }
    };
    sync();
  };

  notes.addEventListener("input", e => { if (e.target === editor()) dirty = true; });
  notes.addEventListener("click", e => {
    if (editor() && e.target.closest(".swatch,main div:first-of-type button")) dirty = true;
  },true);
  const observe = new MutationObserver(() => {
    if (sheet.hidden) dirty = false;
    if (deferred && sheet.hidden && panel.hidden && tool.hidden) {
      deferred = false;
      api.changed();
    }
  });
  for (const el of [sheet,panel,tool]) observe.observe(el,{attributes:true,attributeFilter:["hidden"]});
  // An incidental click in the article must not discard the editor.
  document.addEventListener("click", e => {
    if (editor() && dirty && !e.composedPath().includes(sheet)) {
      e.stopImmediatePropagation();
      e.preventDefault();
      editor().focus();
    }
  },true);
  window.dismiss = () => {
    if (editor() && dirty) { editor().focus(); return true; }
    const closed = window.closePanel();
    if (closed) getSelection().removeAllRanges();
    return closed;
  };
  window.commit = () => {
    if (dirty && editor()) {
      const save = sheet.querySelector("main div:last-child button:last-child");
      if (save?.textContent === "保存") save.click();
      if (editor()) throw new Error("笔记暂未保存，请先处理当前编辑");
      dirty = false;
    }
  };
  window.entries = kind => {
    if (!sheet.hidden || !panel.hidden || !tool.hidden) { deferred = true; return null; }
    deferred = false;
    const entries = [];
    const bind = b => () => {
      window.commit();
      window.closePanel();
      api.interact();
      b.click();
      sync();
    };
    if (kind === "outline") {
      window.showOutline();
      const headings = Array.from(article.querySelectorAll("[data-toc-id]"));
      let from = 0;
      for (const row of outline.querySelectorAll("nav > div")) {
        const [b,fold] = row.children;
        let target = document.getElementById("headline");
        if (entries.length) {
          while (from < headings.length && headings[from].innerText.trim().replace(/\s+/g," ") !== b.textContent) from++;
          target = headings[from++];
        }
        entries.push({title:b.textContent,indent:parseInt(b.style.paddingLeft),target,jump:bind(b),
          label:fold?.textContent,hint:fold?.getAttribute("aria-label"),
          action:fold && (() => { bind(fold)(); window.dismissOutline(); })});
      }
      window.dismissOutline();
    } else {
      window.showNotes();
      const marks = JSON.parse(item.prefs.marks || "[]").filter(n => n && !n.deleted && typeof n.text === "string");
      const targets = new Map();
      for (const el of article.querySelectorAll("mark[data-leaf]")) {
        for (const id of el.dataset.leaf.split(" ")) if (!targets.has(+id)) targets.set(+id,el);
      }
      const byText = new Map();
      for (const i of new Set([...targets.keys(), ...marks.keys()])) {
        const text = marks[i]?.text;
        if (!byText.has(text)) byText.set(text,[]);
        byText.get(text).push(i);
      }
      for (const row of notes.querySelectorAll("main > div")) {
        const [b,edit] = row.children;
        const title = b.firstChild?.textContent || "";
        const index = byText.get(title)?.shift();
        entries.push({title,target:targets.get(index),color:b.style.borderLeftColor,
          details:Array.from(b.querySelectorAll("small"),s => s.textContent),
          jump:bind(b),action:bind(edit),label:"编辑"});
      }
      window.dismissNotes();
    }
    return entries;
  };
}

window.render = async (item, api) => {
  const {meta, body, prefs} = item;
  const article = document.querySelector("article");
  window.updateInfo = () => {
    document.querySelector("#headline").textContent = prefs.name || meta.title || "无标题";
    document.querySelector("#info").textContent = [meta.source, meta.author, meta.date,
      prefs.cat, prefs.tag, meta.manduExcerpts && "仅摘录"].filter(Boolean).join("   ·   ");
  };
  window.updateInfo();
  if (meta.manduExcerpts) article.dataset.excerpt = "";
  const template = document.implementation.createHTMLDocument("").createElement("template");
  template.innerHTML = body;
  clean(template.content, article);
  const images = new Map();
  let interacted = false, lastY = 0;
  api.interact = () => { interacted = true; };
  for (const event of ["wheel", "pointerdown", "keydown"]) {
    document.addEventListener(event, api.interact, {passive:true});
  }
  window.LeafNotes = {
    save: marks => { api.save({marks}); queueMicrotask(api.changed); return true; },
    outline: outline => { api.save({outline}); queueMicrotask(api.changed); },
    position: spot => {
      if (!interacted || !window.frameElement) return;
      lastY = scrollY;
      const range = Math.max(1, document.documentElement.scrollHeight - innerHeight);
      api.save({spot, pct:Math.min(100, Math.max(0, Math.round(100 * scrollY / range)))});
    },
    copyText: api.copy,
    saveImage: src => api.saveImage(images.get(src)),
    toggle() {}
  };
  document.addEventListener("click", e => {
    const link = e.target.closest("a");
    if (link && !link.getAttribute("href")?.startsWith("#")) {
      e.preventDefault();
      e.stopImmediatePropagation();
      if (link.dataset.url) api.copy(link.dataset.url);
    }
  }, true);
  document.addEventListener("auxclick", e => e.preventDefault());
  document.addEventListener("keydown", api.shortcut);
  await load("outline.js");
  await load("notes.js");
  desktop(article,item,api);
  const commit = window.commit;
  window.commit = () => {
    commit();
    // The shared reader normally reports an anchored spot after 190 ms of idle time.
    if (interacted && scrollY !== lastY) {
      const ratio = scrollY / Math.max(1, document.documentElement.scrollHeight-innerHeight);
      window.LeafNotes.position(JSON.stringify({ratio}));
    }
  };
  const outline = JSON.parse(prefs.outline || "{}");
  window.initOutline(JSON.stringify({...outline, items:outline?.items || {}}));
  const marks = JSON.parse(prefs.marks || "[]");
  if (!Array.isArray(marks)) throw new Error("标注格式错误");
  window.initNotes(JSON.stringify(marks));
  api.style(window);
  window.restoreSpot(prefs.spot || JSON.stringify({ratio:(prefs.pct || 0) / 100}));

  async function fill() {
    for (const [name, nodes] of pendingImages) {
      if (!window.frameElement) break;
      try {
        const bytes = await api.image(name);
        const type = imageType(bytes);
        if (!type) continue;
        const src = URL.createObjectURL(new Blob([bytes], {type}));
        images.set(src, name);
        for (const img of nodes) img.src = src;
      } catch { /* Missing Android attachments keep their alt text. */ }
    }
  }
  void fill();
};
