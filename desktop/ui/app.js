"use strict";
const $ = id => document.getElementById(id);
const invoke = (name, data) => window.__TAURI__.core.invoke(name, data);
const request = (action, data = {}) => invoke("request", {action, data});
const paths = {
  books:"M4 4v16M8 4v16M12 6v14M16 4l4 16",
  clock:"M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0M12 7v5l3 2",
  sync:"M3 10a9 9 0 0 1 16-3l2 3m0-6v6h-6M21 14a9 9 0 0 1-16 3l-2-3m0 6v-6h6",
  clip:"M10 13a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-2 2M14 11a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l2-2",
  command:"M4 5h16v14H4zM8 9l3 3-3 3M13 15h3",
  expand:"M9 4H4v5M15 4h5v5M9 20H4v-5M15 20h5v-5",
  shrink:"M4 9h5V4M20 9h-5V4M4 15h5v5M20 15h-5v5",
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

const systemTheme = matchMedia("(prefers-color-scheme: dark)");
const split = value => [...new Set((value || "").split(/[,，]/).map(s => s.trim()).filter(Boolean))];
const readTitle = a => a.prefs.name || a.meta.title || "无标题";
const indicators = new Map();
const detail = a => [a.marks ? a.marks + " 条标注" : "", a.done ? "已读" : (a.pct || 0) + "%"].filter(Boolean).join(" · ");
let toastTimer, active, reader, shelf = [], tabs = [], filter = "all", facet = "";
let generation = 0, searchVersion = 0, side = "", debounce;
const defaults = {font:"serif",fontSize:19,width:700,line:185};
const layout = {...defaults};
for (const key of ["width","line","fontSize"]) layout[key] = Number(localStorage[key]) || defaults[key];
layout.font = localStorage.font === "sans" ? "sans" : "serif";
function notify(message, sticky = false) {
  clearTimeout(toastTimer);
  $("status").textContent = message;
  $("status").hidden = false;
  if (!sticky) toastTimer = setTimeout(() => $("status").hidden = true, 4200);
}
const report = e => notify(e?.message || String(e), true);
const run = fn => (...args) => Promise.resolve().then(() => fn(...args)).catch(report);
function node(tag, text, cls) {
  const el = document.createElement(tag);
  el.textContent = text;
  if (cls) el.className = cls;
  return el;
}
function style(w = reader) {
  const mode = localStorage.theme || "auto";
  const dark = mode === "auto" ? systemTheme.matches : mode === "dark";
  const changed = document.documentElement.classList.contains("dark") !== dark;
  document.documentElement.classList.toggle("dark", dark);
  for (const b of document.querySelectorAll("[data-theme]")) b.setAttribute("aria-pressed", b.dataset.theme === mode);
  $("theme").title = "切换主题 · " + ({auto:"跟随系统",dark:"深色",light:"浅色"})[mode];
  $("font").value = layout.font;
  $("fontSize").value = layout.fontSize;
  for (const key of ["width","line"]) {
    $(key).value = layout[key];
    $(key+"Value").value = key === "line" ? (layout.line/100).toFixed(2) : layout.width+"px";
  }
  w?.layout(dark, getComputedStyle(document.documentElement).getPropertyValue("--paper"), layout.fontSize,
    layout.line, 44, layout.font === "sans", layout.width);
  if (changed && side === "notes") paintSide();
}
function configure(patch) {
  Object.assign(layout, patch);
  for (const key of Object.keys(patch)) localStorage[key] = patch[key];
  style();
}
systemTheme.addEventListener("change", () => { if (!localStorage.theme || localStorage.theme === "auto") style(); });
$("theme").onclick = () => {
  localStorage.theme = document.documentElement.classList.contains("dark") ? "light" : "dark";
  style();
};
for (const b of document.querySelectorAll("[data-theme]")) b.onclick = () => { localStorage.theme = b.dataset.theme; style(); };
for (const key of ["font","width","line"]) $(key).oninput = () => configure({[key]:key === "font" ? $(key).value : Number($(key).value)});
for (const [id, delta] of [["smaller",-1],["larger",1]]) {
  $(id).onclick = () => configure({fontSize:Math.max(14, Math.min(32, layout.fontSize + delta))});
}
$("defaults").onclick = () => configure(defaults);
$("typeset").onclick = () => $("settings").showModal();
for (const id of ["settings","palette"]) $(id).onclick = e => {
  if (e.target === $(id) && !$(id).matches(":hover")) $(id).close();
};

function arrange() {
  const narrow = side && innerWidth < 1090;
  const hidden = localStorage.nav === "off" || narrow;
  document.body.classList.toggle("noNav", !!hidden);
  $("navToggle").setAttribute("aria-expanded", !hidden);
  $("collapse").setAttribute("aria-expanded", !document.body.classList.contains("focus"));
}
window.addEventListener("resize", arrange);
$("navToggle").onclick = () => {
  const show = document.body.classList.contains("noNav");
  if (show && innerWidth < 1090) setSide("");
  localStorage.nav = show ? "on" : "off";
  arrange();
};
function immerse(value) {
  document.body.classList.toggle("immersive", value);
  if (value) reader?.focus();
}
$("immersive").onclick = () => immerse(true);
$("exit").onclick = () => immerse(false);
$("collapse").onclick = () => {
  immerse(false);
  document.body.classList.toggle("focus");
  arrange();
};
function choose(key, value = "") {
  filter = key;
  facet = value;
  paint();
  $("list").scrollTop = 0;
}
for (const b of $("filters").children) {
  b.dataset.label = b.textContent;
  b.append(node("small",""));
  b.onclick = () => choose(b.dataset.key);
}
function matches(a, key) {
  if (key === "all") return true;
  if (key === "unread") return !a.done;
  if (key === "tag" || key === "cat") return split(a[key]).includes(facet);
  return !!a[key];
}
function navigation() {
  for (const b of $("filters").children) {
    const key = b.dataset.key;
    b.classList.toggle("active", filter === key);
    b.lastChild.textContent = shelf.filter(a => matches(a,key)).length;
    if (filter === key) $("filterName").textContent = b.dataset.label;
  }
  for (const [key, id] of [["cat","categories"],["tag","tags"]]) {
    const counts = new Map();
    for (const a of shelf) for (const value of split(a[key])) counts.set(value, (counts.get(value) || 0) + 1);
    if (filter === key) {
      $("filterName").textContent = facet;
      if (!counts.has(facet)) counts.set(facet, 0);
    }
    const buttons = [];
    for (const [value,count] of counts) {
      const b = node("button","",filter === key && facet === value ? "active" : "");
      b.title = value;
      b.append(node("span",value),node("small",count));
      b.onclick = () => choose(key,value);
      buttons.push(b);
    }
    $(id).replaceChildren(...(buttons.length ? buttons : [node("p","暂无" + (key === "cat" ? "分类" : "标签"))]));
  }
}
function progress() {
  const pct = (active.prefs.pct || 0) + "%";
  $("progress").textContent = pct;
  $("meter").style.width = pct;
}
function paint() {
  navigation();
  indicators.clear();
  const shown = shelf.filter(a => matches(a,filter));
  $("count").textContent = shown.length;
  const rows = document.createDocumentFragment();
  for (const a of shown) {
    const b = node("button", "", "item" + (a.id === active?.id ? " active" : ""));
    b.append(node("strong", (a.star ? "★  " : "") + a.title));
    if (a.preview) b.append(node("span", a.preview, "desc"));
    const meta = node("span", "", "meta");
    const indicator = node("span", detail(a));
    indicators.set(a.id, indicator);
    meta.append(node("span", a.source || split(a.cat)[0] || "本地文章"), indicator);
    b.append(meta);
    b.onclick = run(() => openArticle(a.id));
    rows.append(b);
  }
  if (!shown.length) rows.append(node("p", $("search").value || filter !== "all" ? "没有匹配的文章" : "书架还是空的"));
  $("list").replaceChildren(rows);
  if (!active) return;
  progress();
  for (const key of ["done","star"]) {
    $(key).setAttribute("aria-pressed", !!active.prefs[key]);
    $(key).title = key === "done" ? (active.prefs.done ? "标为待读" : "标为已读") : (active.prefs.star ? "取消收藏" : "收藏");
    $(key).setAttribute("aria-label",$(key).title);
  }
}
async function refresh() {
  clearTimeout(debounce);
  const version = ++searchVersion;
  const result = await request("list", {query:$("search").value});
  if (version === searchVersion) { shelf = result; paint(); }
}
$("search").oninput = () => {
  searchVersion++;
  clearTimeout(debounce);
  debounce = setTimeout(run(refresh),160);
};
function resetFilters() {
  $("search").value = "";
  filter = "all";
  facet = "";
}

// Serialize whole annotation snapshots. Failed fields stay pending until a successful write.
let writes = Promise.resolve();
const failed = new Map();
function save(item, patch) {
  const id = item.id;
  Object.assign(item.prefs,patch);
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
    const summary = shelf.find(a => a.id === id);
    if (summary) {
      const {marks, ...other} = changes;
      Object.assign(summary, other);
      if (marks) summary.marks = JSON.parse(marks).filter(m => !m.deleted).length;
      if ("name" in changes) summary.title = readTitle(item);
      if ("summary" in changes) summary.preview = (changes.summary || item.meta.preview || "").slice(0,100);
    }
    if (Object.keys(changes).every(k => k === "spot" || k === "pct")) {
      if (active?.id === id) progress();
      if (summary && indicators.has(id)) indicators.get(id).textContent = detail(summary);
    } else {
      paint();
      if (item === active && "name" in changes) { reader?.updateInfo(); paintTabs(); }
    }
  }).catch(report);
  return writes;
}
async function flush() {
  reader?.commit();
  await writes;
  for (const id of Array.from(failed.keys())) await save(active?.id === id ? active : {id,prefs:{},meta:{}}, {});
  let tail;
  do { tail = writes; await tail; } while (tail !== writes);
  if (failed.size) throw new Error("保存失败，请检查磁盘空间并点击此处重试");
}
$("status").onclick = run(async () => { await flush(); $("status").hidden = true; });
for (const key of ["star","done"]) $(key).onclick = () => save(active,{[key]:!active.prefs[key]});
$("edit").onclick = () => {
  for (const key of ["name","cat","tag","summary"]) { $(key).setCustomValidity(""); $(key).value = active.prefs[key] || ""; }
  $("name").placeholder = active.meta.title || "无标题";
  $("summary").placeholder = active.meta.preview || "添加摘要";
  $("name").value ||= active.meta.title || "";
  $("summary").value ||= active.meta.preview || "";
  $("metadata").showModal();
};
$("editForm").onsubmit = e => {
  e.preventDefault();
  const item = active;
  const patch = {name:$("name").value.trim(),summary:$("summary").value.trim(),
    cat:split($("cat").value).join(","),tag:split($("tag").value).join(",")};
  for (const key of Object.keys(patch)) {
    if (new TextEncoder().encode(patch[key]).length > 16384) {
      $(key).setCustomValidity("内容过长，请缩短至 16 KiB 以内");
      $(key).oninput = () => $(key).setCustomValidity("");
      $(key).reportValidity();
      return;
    }
  }
  if (patch.name === item.meta.title) patch.name = "";
  if (patch.summary === item.meta.preview) patch.summary = "";
  $("metadata").close();
  run(async () => {
    await save(item,patch);
    await flush();
    if ((filter === "cat" || filter === "tag") && !shelf.some(a => matches(a,filter))) filter = "all";
    await refresh();
  })();
};

function paintTabs() {
  const controls = [];
  for (const tab of tabs) {
    const current = tab.id === active?.id;
    if (current) tab.title = readTitle(active);
    const group = node("div","","tab" + (current ? " active" : ""));
    const title = node("button","","tabTitle");
    title.title = tab.title;
    title.setAttribute("aria-current", current);
    title.append(node("span",tab.title));
    title.onclick = run(() => openArticle(tab.id));
    const close = node("button","");
    close.append($("hideSide").firstElementChild.cloneNode(true));
    close.title = "关闭 " + tab.title;
    close.setAttribute("aria-label", close.title);
    close.onclick = run(() => closeTab(tab.id));
    group.onauxclick = e => { if (e.button === 1) close.click(); };
    group.append(title,close);
    controls.push(group);
  }
  $("tabs").replaceChildren(...controls);
  $("tabs").querySelector(".active")?.scrollIntoView({block:"nearest",inline:"nearest"});
  localStorage.openTabs = JSON.stringify(tabs.map(t => t.id));
}
$("tabs").onwheel = e => { $("tabs").scrollLeft += e.deltaY; };
async function closeTab(id) {
  const index = tabs.findIndex(t => t.id === id);
  if (index < 0) return;
  if (id === active?.id) {
    const next = tabs[index+1] || tabs[index-1];
    if (next) {
      await openArticle(next.id);
      if (active?.id === id) return;
    } else {
      const turn = ++generation;
      await flush();
      if (turn !== generation) return;
      active = reader = null;
      $("frame").replaceChildren();
      $("welcome").hidden = false;
      $("actions").hidden = true;
      setSide("");
      immerse(false);
      document.body.classList.remove("focus");
      localStorage.removeItem("current");
      paint();
    }
  }
  tabs = tabs.filter(t => t.id !== id);
  paintTabs();
}
function setSide(key) {
  side = key;
  $("sidebar").hidden = !side;
  $("manage").hidden = side !== "outline";
  for (const id of ["outline","notes"]) $(id).setAttribute("aria-pressed",id === key);
  arrange();
  reader?.track(null);
  $("entries").replaceChildren();
  $("sideTitle").textContent = key === "notes" ? "标注" : "文章目录";
  $("entries").scrollTop = 0;
  paintSide();
}
function paintSide() {
  if (!reader || !side) return;
  const entries = reader.entries(side);
  if (!entries) {
    $("entries").replaceChildren(node("p","请先完成正文中的操作。"));
    return;
  }
  $("sideTitle").textContent = side === "outline" ? "文章目录" : "标注 · " + entries.length;
  const list = [];
  for (const entry of entries) {
    const row = node("div","","entry");
    const b = node("button","");
    if (side === "notes") {
      const quote = node("blockquote",entry.title);
      quote.style.borderColor = entry.color;
      b.append(quote);
      for (const line of entry.details) b.append(node("small",line));
    } else {
      b.textContent = entry.title;
      b.style.paddingLeft = entry.indent + "px";
    }
    b.onclick = run(entry.jump);
    row.append(b);
    if (entry.action) {
      const extra = node("button",entry.label);
      extra.title = entry.hint || entry.label;
      extra.onclick = run(entry.action);
      row.append(extra);
    }
    list.push(row);
  }
  if (!entries.length) list.push(node("p","选中正文后，可以高亮、划线或写笔记。"));
  if (side === "outline" && entries.length === 1) list.push(node("p","选中文字后点击「目录」，可手动添加标题。"));
  $("entries").replaceChildren(...list);
  reader.track(entries, index => {
    $("entries").querySelector(".current")?.classList.remove("current");
    if (index < 0) return;
    list[index].classList.add("current");
    if (!$("entries").matches(":hover")) list[index].scrollIntoView({block:"nearest"});
  });
}
for (const id of ["outline","notes"]) $(id).onclick = () => {
  immerse(false);
  setSide(side === id ? "" : id);
};
$("hideSide").onclick = () => setSide("");
$("manage").onclick = run(() => { reader.commit(); reader.showOutline(); });
async function openArticle(id, reload = false) {
  const turn = ++generation;
  if (active?.id === id && reader && !reload) { reader.focus(); return; }
  await flush();
  if (turn !== generation) return;
  const item = await request("get",{id});
  if (turn !== generation) return;
  // The previous reader stayed interactive while IPC was in flight.
  await flush();
  if (turn !== generation) return;
  const frame = document.createElement("iframe");
  frame.title = "阅读正文";
  frame.src = "reader.html";
  frame.onload = run(async () => {
    const w = frame.contentWindow;
    await w.render(item, {
      shortcut, style, save:patch => save(item, patch),
      changed:() => { if (active === item) paintSide(); },
      image:name => invoke("image",{id,name}),
      saveImage:run(name => request("image_save",{id,name})),
      copy:run(async text => { await navigator.clipboard.writeText(text); notify("已复制"); })
    });
    if (active !== item) return;
    reader = w;
    $("actions").hidden = false;
    paintSide();
    if (!$("search").matches(":focus") && !document.querySelector("dialog[open]")) frame.focus();
  });
  active = item;
  reader = null;
  $("welcome").hidden = $("actions").hidden = true;
  $("entries").replaceChildren();
  $("frame").replaceChildren(frame);
  localStorage.current = id;
  if (!tabs.some(t => t.id === id)) tabs.push({id,title:readTitle(item)});
  paintTabs();
  paint();
}

async function afterImport(id) {
  resetFilters();
  await refresh();
  const index = new Map(shelf.map(a => [a.id,a]));
  tabs = tabs.map(t => index.get(t.id)).filter(Boolean);
  const target = id || (shelf.some(a => a.id === active?.id) ? active.id : shelf[0]?.id);
  if (target) await openArticle(target,true);
  else if (active) { tabs.push({id:active.id}); await closeTab(active.id); }
}
function search() {
  immerse(false);
  document.body.classList.remove("focus");
  arrange();
  $("search").focus();
  $("search").select();
}
const commands = [
  ["搜索文章和标注","Ctrl+K",search],["添加文章","Ctrl+N","add"],
  ["切换书架","Ctrl+B","collapse"],["切换分类与标签","Ctrl+Shift+B","navToggle"],
  ["切换主题","","theme"],["阅读设置","","typeset"],["书架备份","","backup"],
  ["剪藏文章","","capture"],["同步","","sync"],["导出到 Obsidian","","vault"]
];
const reading = [
  ["沉浸阅读","F11","immersive"],["文章目录","Ctrl+O","outline"],["文章标注","Ctrl+M","notes"],
  ["编辑文章信息","Ctrl+E","edit"],["切换收藏","Ctrl+D","star"],["切换已读状态","","done"],
  ["导出标注","","export"],["放大字号","Ctrl++","larger"],["缩小字号","Ctrl+-","smaller"],
  ["下一标签页","Ctrl+Tab",() => cycle(1)],["上一标签页","Ctrl+Shift+Tab",() => cycle(-1)],
  ["关闭标签页","Ctrl+W",run(() => closeTab(active.id))]
];
function cycle(delta) {
  const index = tabs.findIndex(t => t.id === active.id);
  run(() => openArticle(tabs[(index+delta+tabs.length)%tabs.length].id))();
}
function execute(action) { if (typeof action === "string") $(action).click(); else action(); }
function results() {
  const q = $("commandQuery").value.trim().toLowerCase();
  const options = [...commands,...(reader ? reading : []),...shelf.map(a => [a.title,"文章",run(() => openArticle(a.id))])];
  const rows = [];
  for (const [label,key,action] of options) {
    if (!(label+key).toLowerCase().includes(q)) continue;
    const b = node("button","",!rows.length ? "active" : "");
    b.append(node("span",label));
    if (key) b.append(node("kbd",key));
    b.onclick = () => { $("palette").close(); execute(action); };
    rows.push(b);
    if (rows.length === 60) break;
  }
  $("results").replaceChildren(...(rows.length ? rows : [node("p","没有匹配的命令或文章")]));
  $("results").scrollTop = 0;
}
$("commands").onclick = () => {
  $("commandQuery").value = "";
  results();
  $("palette").showModal();
  $("commandQuery").focus();
};
$("commandQuery").oninput = results;
$("commandQuery").onkeydown = e => {
  if (e.isComposing) return;
  const selected = $("results").querySelector(".active");
  if (!selected) return;
  if (e.key === "Enter") { e.preventDefault(); selected.click(); }
  if (["ArrowDown","ArrowUp"].includes(e.key)) {
    e.preventDefault();
    const next = e.key === "ArrowDown" ? selected.nextElementSibling || $("results").firstChild : selected.previousElementSibling || $("results").lastChild;
    selected.classList.remove("active");
    next.classList.add("active");
    next.scrollIntoView({block:"nearest"});
  }
};
function shortcut(e) {
  if (e.isComposing || e.altKey || document.querySelector("dialog[open]")) return;
  const key = e.key.toLowerCase();
  const ctrl = e.ctrlKey || e.metaKey;
  if (key === "escape") {
    if (reader?.dismiss()) return;
    if (document.body.classList.contains("immersive")) immerse(false);
    else if (side) setSide("");
    return;
  }
  if (!ctrl && key !== "f11") return;
  let action;
  if (key === "p") action = "commands";
  else if (key === "f11" && reader) action = () => immerse(!document.body.classList.contains("immersive"));
  else if (key === "s" && reader) action = run(flush);
  else {
    const combo = "ctrl+" + (e.shiftKey && ["b","tab"].includes(key) ? "shift+" : "") + (key === "=" ? "+" : key);
    action = [...commands,...(reader ? reading : [])].find(c => c[1].toLowerCase() === combo)?.[2];
  }
  if (!action) return;
  e.preventDefault();
  execute(action);
}
document.addEventListener("keydown",shortcut);
$("add").onclick = () => { $("addBox").showModal(); $("title").focus(); };
$("backup").onclick = () => $("backupBox").showModal();
$("create").onclick = run(async () => {
  const text = $("text").value;
  if (!text.trim()) return $("text").focus();
  $("addBox").close();
  const title = $("title").value;
  const id = await request("create",{title,text});
  if ($("title").value === title && $("text").value === text) $("text").value = $("title").value = "";
  await afterImport(id);
});
$("sample").onclick = run(async () => {
  const id = await request("create",{title:"在拾页留下第一条标注",text:
    "试着用鼠标选中这句话，选一种颜色，或点「笔记」写下想法。再次点击高亮，就可以修改或删除批注。\n\n## 让正文占满窗口\n\n按 Ctrl+B 收起书架，用右上角的 Aa 调整排版，按 F11 进入沉浸阅读。点「目录」可以直接跳到下一节。\n\n## 从手机带来你的书架\n\n在手机拾页的「备份与导出」里生成完整 ZIP，传到电脑，再点左下角的「备份」导入。\n\n### 找回一段文字\n\n按 Ctrl+K 搜索标题、正文或批注。点「有标注」可以只看做过笔记的文章。"});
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
window.leaf = {request,run,notify,flush,afterImport,refresh,openArticle,report};
style();
arrange();
run(async () => {
  await refresh();
  if (!shelf.length || generation) return;
  const index = new Map(shelf.map(a => [a.id,a]));
  let ids = [];
  try { ids = JSON.parse(localStorage.openTabs || "[]"); } catch { /* Rebuild from the current article. */ }
  if (Array.isArray(ids)) tabs = [...new Set(ids)].map(id => index.get(id)).filter(Boolean);
  await openArticle(index.get(localStorage.current)?.id || shelf[0].id);
})();
