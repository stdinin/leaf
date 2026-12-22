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

window.render = async (item, api) => {
  const {meta, body, prefs} = item;
  const article = document.querySelector("article");
  document.querySelector("#headline").textContent = prefs.name || meta.title || "无标题";
  document.querySelector("#info").textContent = [meta.source, meta.author, meta.date,
    prefs.tag, meta.manduExcerpts && "仅摘录"].filter(Boolean).join("   ·   ");
  if (meta.manduExcerpts) article.dataset.excerpt = "";
  const template = document.implementation.createHTMLDocument("").createElement("template");
  template.innerHTML = body;
  clean(template.content, article);
  const images = new Map();
  let interacted = false;
  for (const event of ["wheel", "pointerdown", "keydown"]) {
    document.addEventListener(event, () => { interacted = true; }, {passive:true});
  }
  window.LeafNotes = {
    save: marks => { api.save({marks}); return true; },
    outline: outline => api.save({outline}),
    position: spot => {
      if (!interacted) return;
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
  // Keep the selection intact while pressing the shared Android palette with a mouse.
  for (const container of document.querySelectorAll("body>div")) {
    const toolbar = container.shadowRoot?.querySelector("aside");
    toolbar?.addEventListener("mousedown", e => e.preventDefault());
  }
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
