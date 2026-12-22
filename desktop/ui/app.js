"use strict";
const $ = id => document.getElementById(id);
const invoke = (name, data) => window.__TAURI__.core.invoke(name, data);
const request = (action, data = {}) => invoke("request", {action, data});
const paths = {
  plus:"M12 4v16M4 12h16", close:"M5 5l14 14M19 5L5 19",
  search:"M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0M15 15l6 6",
  panel:"M4 4h16a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1M9 4v16",
  pen:"M4 16L17 3l4 4L8 20l-5 1zM14 6l4 4M14 20h7",
  list:"M8 6h13M8 12h13M8 18h13M3 6h.5M3 12h.5M3 18h.5",
  star:"M12 2l3 6.5 7 1-5 5 1 7-6-3.5-6 3.5 1-7-5-5 7-1z",
  check:"M3 12l6 6L21 5", moon:"M20.5 14A9 9 0 0 1 10 3.5a9 9 0 1 0 10.5 10.5Z",
  archive:"M2 4h20v5H2zM4 9v11h16V9M10 13h4",
  download:"M12 3v12m-5-5 5 5 5-5M4 16v5h16v-5",
  file:"M5 3h9l5 5v13H5zM14 3v6h5M9 13h6M9 17h4"
};
for (const el of document.querySelectorAll("[data-icon]")) {
  const key = el.dataset.icon;
  el.insertAdjacentHTML("afterbegin", '<svg aria-hidden="true" class="icon-'+key+'" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round" fill="none"><path d="'+paths[key]+'"/></svg>');
  if (el.title) el.setAttribute("aria-label", el.title);
}

let toastTimer, active, reader, filter = "all", generation = 0, searchVersion = 0, shelf = [];
let dark = localStorage.theme ? localStorage.theme === "dark" : matchMedia("(prefers-color-scheme: dark)").matches;
const indicators = new Map();
const detail = a => [a.marks ? a.marks + " 条标注" : "", a.done ? "已读" : (a.pct || 0) + "%"].filter(Boolean).join(" · ");
let size = Number(localStorage.fontSize) || 19;
function notify(message, sticky = false) {
  clearTimeout(toastTimer);
  $("status").textContent = message;
  $("status").hidden = false;
  if (!sticky) toastTimer = setTimeout(() => $("status").hidden = true, 4200);
}
const report = e => notify(e?.message || String(e), true);
const run = fn => (...args) => Promise.resolve().then(() => fn(...args)).catch(report);
function style(w = reader) {
  document.documentElement.classList.toggle("dark", dark);
  w?.layout(dark, dark ? "#1e1e1d" : "#fff", size, 188, 48, false, 696);
}
function shortcut(e) {
  if (!e.ctrlKey || e.altKey || document.querySelector("dialog[open]")) return;
  const key = e.key.toLowerCase();
  if (!["k","b","n"].includes(key)) return;
  e.preventDefault();
  if (key === "k") { document.body.classList.remove("focus"); $("search").focus(); $("search").select(); }
  if (key === "b") $("collapse").click();
  if (key === "n") $("add").click();
}
function node(tag, text, cls) {
  const el = document.createElement(tag);
  el.textContent = text;
  if (cls) el.className = cls;
  return el;
}
function paint() {
  indicators.clear();
  const shown = shelf.filter(a => filter === "all" || (filter === "unread" ? !a.done : a[filter]));
  $("count").textContent = shown.length + " 篇文章";
  const rows = document.createDocumentFragment();
  for (const a of shown) {
    const b = node("button", "", "item" + (a.id === active?.id ? " active" : ""));
    b.append(node("strong", (a.star ? "★  " : "") + a.title));
    if (a.preview) b.append(node("span", a.preview, "desc"));
    const meta = node("span", "", "meta");
    const indicator = node("span", detail(a));
    indicators.set(a.id, indicator);
    meta.append(node("span", a.source || "本地文章"), indicator);
    b.append(meta);
    b.onclick = run(() => openArticle(a.id));
    rows.append(b);
  }
  if (!shown.length) rows.append(node("p", $("search").value || filter !== "all" ? "没有匹配的文章" : "书架还是空的"));
  $("list").replaceChildren(rows);
  if (!active) return;
  $("progress").textContent = (active.prefs.pct || 0) + "%";
  for (const key of ["done","star"]) {
    $(key).setAttribute("aria-pressed", !!active.prefs[key]);
    $(key).title = key === "done" ? (active.prefs.done ? "标为待读" : "标为已读") : (active.prefs.star ? "取消收藏" : "收藏");
  }
}
async function refresh() {
  const version = ++searchVersion;
  const result = await request("list", {query:$("search").value});
  if (version === searchVersion) { shelf = result; paint(); }
}
function resetFilters() {
  $("search").value = "";
  filter = "all";
  for (const b of $("filters").children) b.classList.toggle("active", b.dataset.key === filter);
}
let writes = Promise.resolve();
const failed = new Map();
function save(item, patch) {
  const id = item.id;
  writes = writes.then(async () => {
    const changes = {...failed.get(id), ...patch};
    try {
      await request("save", {id,patch:changes});
    } catch (err) {
      failed.set(id, changes);
      notify("未保存，点击重试 · " + err, true);
      return;
    }
    if (failed.delete(id)) notify("修改已保存");
    Object.assign(item.prefs, changes);
    const summary = shelf.find(a => a.id === id);
    if (summary) {
      const {marks, ...other} = changes;
      Object.assign(summary, other);
      if (marks) summary.marks = JSON.parse(marks).filter(m => !m.deleted).length;
    }
    // The reader sends a position after each scroll. Keep the focused shelf row in place.
    if ("spot" in changes && Object.keys(changes).every(k => k === "spot" || k === "pct")) {
      if (active?.id === id) $("progress").textContent = item.prefs.pct + "%";
      if (summary && indicators.has(id)) indicators.get(id).textContent = detail(summary);
    } else paint();
  }).catch(report);
  return writes;
}
async function flush() {
  await writes;
  for (const [id] of Array.from(failed)) {
    await save(active?.id === id ? active : {id, prefs:{}}, {});
  }
  if (failed.size) throw new Error("保存失败，请检查磁盘空间并点击此处重试");
}
$("status").onclick = run(async () => { await flush(); $("status").hidden = true; });
async function openArticle(id) {
  const turn = ++generation;
  await flush();
  const item = await request("get",{id});
  if (turn !== generation) return;
  const frame = document.createElement("iframe");
  frame.title = "阅读正文";
  frame.src = "reader.html";
  frame.onload = run(async () => {
    const w = frame.contentWindow;
    await w.render(item, {
      shortcut, style, save:patch => save(item, patch),
      image:name => invoke("image",{id,name}),
      saveImage:run(name => request("image_save",{id,name})),
      copy:run(async text => { await navigator.clipboard.writeText(text); notify("已复制"); })
    });
    if (generation !== turn) return;
    reader = w;
    $("actions").hidden = false;
    frame.focus();
  });
  active = item;
  reader = null;
  $("welcome").hidden = true;
  $("actions").hidden = true;
  $("frame").replaceChildren(frame);
  localStorage.current = id;
  paint();
}

async function afterImport(id) {
  resetFilters();
  await refresh();
  const target = id || (shelf.some(a => a.id === active?.id) ? active.id : shelf[0]?.id);
  if (target) await openArticle(target);
}
$("theme").onclick = () => { dark = !dark; localStorage.theme = dark ? "dark" : "light"; style(); };
for (const [id, delta] of [["smaller",-1],["larger",1]]) {
  $(id).onclick = () => { size = Math.max(14, Math.min(32, size + delta)); localStorage.fontSize = size; style(); };
}
$("collapse").onclick = () => document.body.classList.toggle("focus");
$("outline").onclick = () => reader.showOutline();
$("notes").onclick = () => reader.showNotes();
for (const key of ["star","done"]) $(key).onclick = () => save(active,{[key]:!active.prefs[key]});
document.addEventListener("keydown",shortcut);
let debounce;
$("search").oninput = () => { clearTimeout(debounce); debounce = setTimeout(run(refresh),160); };
for (const b of $("filters").children) b.onclick = () => {
  filter = b.dataset.key;
  for (const el of $("filters").children) el.classList.toggle("active", el === b);
  paint();
};
$("add").onclick = () => { $("addBox").showModal(); $("title").focus(); };
$("backup").onclick = () => $("backupBox").showModal();
$("create").onclick = run(async () => {
  const text = $("text").value;
  if (!text.trim()) return $("text").focus();
  $("addBox").close();
  const id = await request("create",{title:$("title").value,text});
  $("text").value = $("title").value = "";
  await afterImport(id);
});
$("sample").onclick = run(async () => {
  const id = await request("create",{title:"在拾页留下第一条标注",text:
    "试着用鼠标选中这句话，选一种颜色，或点「笔记」写下想法。再次点击高亮，就可以修改或删除批注。\n\n## 让正文占满窗口\n\n按 Ctrl+B 收起书架，用右上角的 A− 和 A+ 调整字号。点「目录」可以直接跳到下一节。\n\n## 从手机带来你的书架\n\n在手机拾页的「备份与导出」里生成完整 ZIP，传到电脑，再点左下角的「备份」导入。\n\n### 找回一段文字\n\n按 Ctrl+K 搜索标题、正文或批注。点「有标注」可以只看做过笔记的文章。"});
  await afterImport(id);
});
for (const type of ["file","mandu"]) $(type).onclick = () => {
  $("picker").value = ""; $("picker").dataset.type = type; $("picker").click();
};
$("picker").onchange = run(async e => {
  const f = e.target.files[0];
  if (!f) return;
  $("addBox").close();
  if (f.size > 16*1024*1024) throw new Error("文件超过 16 MiB");
  const bytes = new Uint8Array(await f.arrayBuffer());
  const encoding = bytes[0]===255 && bytes[1]===254 ? "utf-16le" : bytes[0]===254 && bytes[1]===255 ? "utf-16be" : "utf-8";
  const text = new TextDecoder(encoding,{fatal:true}).decode(bytes);
  if (e.target.dataset.type === "mandu" || text.includes("[[LEAF-MARK-V1]]")) {
    await flush();
    const r = await request("mandu",{text});
    await afterImport();
    notify("新增 " + r.added + " 条标注，跳过 " + r.skipped + " 条重复，异常 " + r.invalid + " 条");
  } else {
    await afterImport(await request("file",{text,title:f.name.replace(/\.[^.]*$/,""),markdown:!f.name.toLowerCase().endsWith(".txt")}));
  }
});
$("restore").onclick = () => $("backupBox").showModal();
for (const [button,action] of [["import","import"],["saveZip","backup"]]) {
  $(button).onclick = run(async () => {
    $("backupBox").close();
    await flush();
    notify("正在处理书架备份…", true);
    const result = await request(action);
    $("status").hidden = true;
    if (result === null) return;
    if (action === "import") {
      await afterImport();
      notify("新增 " + result + " 篇文章，已有文章保持原样");
    } else notify("完整备份已导出");
  });
}
$("export").onclick = run(async () => {
  await flush();
  const {prefs, meta} = active;
  const notes = JSON.parse(prefs.marks || "[]").filter(n => !n.deleted);
  if (!notes.length) return notify("这篇文章还没有标注");
  const title = prefs.name || meta.title || "拾页";
  const out = ["# " + title, meta.url || ""];
  for (const n of notes) out.push("> " + n.text.replace(/\n/g,"\n> "), n.memo || "");
  if (await request("markdown", {text:out.join("\n\n")})) notify("标注已导出");
});
style();
run(async () => {
  await refresh();
  if (shelf.length) await openArticle(shelf.find(a => a.id === localStorage.current)?.id || shelf[0].id);
})();
