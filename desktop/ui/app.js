"use strict";
const $ = id => document.getElementById(id);
const invoke = (name, data) => window.__TAURI__.core.invoke(name, data);
const request = (action, data = {}) => invoke("request", {action, data});
const paths = {
  book:"M12 6C9 4 6 4 2 4v15q6-1 10 2 4-3 10-2V4q-6 0-10 2v15",
  grid:"M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z",
  filter:"M3 6h18M6 12h12M10 18h4",progress:"M4 4h16v16H4zM8 8v8M12 8v8",
  settings:"M3 6h6m4 0h8M3 12h11m4 0h3M3 18h3m4 0h11M9 4h4v4H9zM14 10h4v4h-4zM6 16h4v4H6z",
  back:"M15 5l-7 7 7 7",next:"M9 5l7 7-7 7",undo:"M3 10a9 9 0 1 1 2 8M3 4v6h6M12 7v5l3 2",
  multi:"M3 6l2 2 4-5M12 6h9M3 16l2 2 4-5M12 16h9",
  trash:"M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7M14 10v7",
  sort:"M3 5h10M3 11h7M3 17h4M18 4v16m-4-4 4 4 4-4",
  folder:"M2 5h8l2 3h10v12H2z",tag:"M3 3h9l10 10-9 9L3 12zM8 8h.1",
  bookmark:"M6 3h12v18l-6-4-6 4z",dots:"M5 12h.1m6.9 0h.1m6.9 0h.1",
  minus:"M4 12h16",square:"M4 4h16v16H4z",restore:"M4 8h12v12H4zM8 8V4h12v12h-4",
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
let toastTimer, active, reader, shelf = [], trashRows = [], filter = "all", facet = "";
let generation = 0, searchVersion = 0, side = "", debounce;
const defaults = {font:"serif",fontSize:19,width:700,line:185,para:110,letter:2,family:"",paper:""};
const layout = {...defaults};
for (const [key,value] of Object.entries(defaults)) {
  if (localStorage.getItem(key) != null) layout[key] = typeof value === "number" ? Number(localStorage[key]) : localStorage[key];
}
function notify(message, sticky = false, actionLabel, action) {
  clearTimeout(toastTimer);
  const box = $("status");
  box.replaceChildren(node("span", message));
  if (actionLabel) {
    const b = node("button", actionLabel, "toastAction");
    b.onclick = e => { e.stopPropagation(); box.hidden = true; run(action)(); };
    box.append(b);
  }
  box.hidden = false;
  if (!sticky) toastTimer = setTimeout(() => box.hidden = true, actionLabel ? 8000 : 4200);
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
  applyTypography(w);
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
$("typeset").onclick = () => openSettings("typography");
for (const id of ["settings","palette"]) $(id).onclick = e => {
  if (e.target === $(id) && !$(id).matches(":hover")) $(id).close();
};

function arrange() {
  const narrow = side && innerWidth < 1090;
  const hidden = localStorage.nav === "off" || narrow;
  document.body.classList.toggle("noNav", !!hidden);
  resizeColumns();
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
  endSelection();
  filter = key;
  facet = value;
  paint();
  $("list").scrollTop = 0;
}
const filters = document.querySelectorAll("#navigation [data-key],#allNotes");
for (const b of filters) {
  b.dataset.label = b.textContent;
  b.append(node("small",""));
  b.onclick = b.id === "allNotes" ? run(openAnnotations) : () => choose(b.dataset.key);
}
function matches(a, key) {
  if (key === "reading") return !a.done && a.pct > 0;
  if (key === "all") return true;
  if (key === "unread") return !a.done;
  if (key === "unstarred") return !a.star;
  if (key === "uncategorized") return !split(a.cat).length;
  if (key === "tag" || key === "cat") return split(a[key]).includes(facet);
  return !!a[key];
}
function navigation() {
  const totals = {all:0,unread:0,done:0,reading:0,marks:0,star:0,unstarred:0,uncategorized:0,notes:0};
  for (const a of shelf) {
    totals.all++;
    totals.notes += a.marks || 0;
    if (a.done) totals.done++; else totals.unread++;
    if (!a.done && a.pct > 0) totals.reading++;
    if (a.marks) totals.marks++;
    if (a.star) totals.star++; else totals.unstarred++;
    if (!split(a.cat).length) totals.uncategorized++;
  }
  for (const b of filters) {
    const key = b.dataset.key;
    b.classList.toggle("active", filter === key);
    const count = key === "trash" ? trashRows.length : !key ? totals.notes : totals[key];
    b.lastChild.textContent = count;
    b.lastChild.classList.toggle("longCount",count>999);
    if (filter === key) $("filterName").textContent = b.dataset.label;
  }
  drawFacets();
}
function progress() {
  const pct = (active.prefs.pct || 0) + "%";
  $("progress").textContent = pct;
  $("meter").style.width = pct;
}
function paint() {
  navigation();
  const shown = filter === "trash" ? trashRows : shelf.filter(a => matches(a,filter));
  $("count").textContent = shown.length;
  drawShelf(shown);
  paintArticleTools();
}
function paintArticleTools() {
  if (!active) return;
  progress();
  for (const key of ["done","star"]) {
    $(key).setAttribute("aria-pressed", !!active.prefs[key]);
    $(key).title = key === "done" ? (active.prefs.done ? "标为待读" : "标为已读") : (active.prefs.star ? "取消收藏" : "收藏");
    $(key).setAttribute("aria-label",$(key).title);
    $(key).querySelector("span").textContent = key === "star" ? (active.prefs.star ? "已收藏" : "收藏") : (active.prefs.done ? "已读" : "标为已读");
  }
}
async function refresh() {
  clearTimeout(debounce);
  const version = ++searchVersion;
  const query = $("search").value;
  const [live,removed] = await Promise.all([request("list",{query}),request("list",{query,trash:true})]);
  if (version === searchVersion) { shelf = live; trashRows = removed; paint(); }
}
$("search").oninput = () => {
  searchVersion++;
  clearTimeout(debounce);
  debounce = setTimeout(run(refresh),160);
};
$("search").onkeydown = e => {
  if (e.key === "ArrowDown") { e.preventDefault(); $("list").querySelector(".item")?.focus(); }
  if (e.key === "Escape" && $("search").value) {
    e.stopPropagation();
    $("search").value = "";
    $("search").dispatchEvent(new Event("input"));
  }
};
function resetFilters() {
  endSelection();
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
      const wasReading = matches(summary,"reading");
      const {marks, ...other} = changes;
      Object.assign(summary, other);
      if (wasReading !== matches(summary,"reading")) {
        if (filter === "reading") paint();
        else navigation();
      }
      if (marks) summary.marks = JSON.parse(marks).filter(m => !m.deleted).length;
      if ("name" in changes) summary.title = readTitle(item);
      if ("summary" in changes) summary.preview = (changes.summary || item.meta.preview || "").slice(0,100);
    }
    if (Object.keys(changes).every(k => k === "spot" || k === "pct")) {
      if (active?.id === id) progress();
      if (summary) updateIndicator(summary);
    } else {
      paint();
      if (item === active) { reader?.updateInfo(); $("currentTitle").textContent = readTitle(item); }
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

function clearReader() {
  generation++;
  active = reader = null;
  $("frame").replaceChildren();
  $("currentTitle").textContent = "";
  $("welcome").hidden = false;
  $("actions").hidden = true;
  setSide("");
  immerse(false);
  document.body.classList.remove("focus");
  localStorage.removeItem("current");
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
async function openArticle(id, reload = false, onReady) {
  const turn = ++generation;
  if (active?.id === id && reader && !reload) {
    reader.focus();
    if (onReady) { await flush(); if (generation===turn) onReady(reader); }
    return;
  }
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
      shortcut, style, revealTools, hideTools, gallery:openGallery,
      readMode:$("readMode").value, smooth:$("smooth").checked,
      save:patch => { if (item === active) return save(item,patch); },
      changed:() => { if (active === item) paintSide(); },
      image:name => invoke("image",{id,name}),
      saveImage:run(name => request("image_save",{id,name})),
      copy:run(async text => { await navigator.clipboard.writeText(text); notify("已复制"); })
    });
    if (active !== item) return;
    reader = w;
    $("frame").querySelector(".skeleton")?.remove();
    $("actions").hidden = false;
    revealTools();
    paintSide();
    onReady?.(w);
    if (!$("search").matches(":focus") && !document.querySelector("dialog[open]")) frame.focus();
  });
  active = item;
  reader = null;
  $("welcome").hidden = $("actions").hidden = true;
  $("entries").replaceChildren();
  const skeleton = node("div","","skeleton");
  skeleton.setAttribute("aria-hidden","true");
  for (const w of [62,92,96,88,94,70]) {
    const line = node("i","");
    line.style.width = w+"%";
    skeleton.append(line);
  }
  $("frame").replaceChildren(frame, skeleton);
  localStorage.current = id;
  $("currentTitle").textContent = readTitle(item);
  paintArticleTools();
  updateActiveRow();
}

async function afterImport(id) {
  resetFilters();
  await refresh();
  const target = id || (shelf.some(a => a.id === active?.id) ? active.id : shelf[0]?.id);
  if (target) await openArticle(target,true);
  else if (active) clearReader();
}

async function jumpAnnotation(id,index) {
  resetFilters();
  await refresh();
  setSide("");
  await openArticle(id,false,w=>{
    w.dismiss();
    if (!w.jumpToNote(index)) {
      setSide("notes");
      notify("这条摘录在正文中没有唯一位置，可在标注列表里重新定位。");
    }
  });
  revealActiveRow();
}
function search() {
  immerse(false);
  document.body.classList.remove("focus");
  arrange();
  $("search").focus();
  $("search").select();
}
const commands = [
  ["设置","Ctrl+,","preferences"],["全局标注中心","Ctrl+Shift+M","allNotes"],["命令面板","Ctrl+P","commands"],
  ["搜索文章和标注","Ctrl+K",search],["添加文章","Ctrl+N","add"],
  ["全部文章","Ctrl+1",()=>choose("all")],["待读列表","Ctrl+2",()=>choose("unread")],
  ["收藏列表","Ctrl+3",()=>choose("star")],["有标注列表","Ctrl+4",()=>choose("marks")],
  ["回收站","Ctrl+5",()=>choose("trash")],
  ["切换书架","Ctrl+B","collapse"],["切换分类与标签","Ctrl+Shift+B","navToggle"],
  ["切换主题","","theme"],["阅读设置","","typeset"],["数据与同步","",()=>openSettings("storage")],
  ["剪藏文章","","capture"],["同步","","sync"]
];
const reading = [
  ["沉浸阅读","F11",()=>immerse(!document.body.classList.contains("immersive"))],["文章目录","Ctrl+O","outline"],["文章标注","Ctrl+M","notes"],
  ["编辑文章信息","Ctrl+E","edit"],["切换收藏","Ctrl+D","star"],["切换已读状态","","done"],
  ["导出标注","","export"],["放大字号","Ctrl++","larger"],["缩小字号","Ctrl+-","smaller"],
  ["切换阅读模式","Ctrl+L","mode"],["保存进度","Ctrl+S",run(flush)]
];
function execute(action) { if (typeof action === "string") $(action).click(); else action(); }
// Subsequence match; returns score and matched indexes, or null.
function fuzzy(label, q) {
  const text = label.toLowerCase();
  let at = 0, score = 0;
  const hits = [];
  for (const ch of q) {
    const found = text.indexOf(ch, at);
    if (found < 0) return null;
    score += found === at ? 3 : 1;
    if (found === 0 || " ·/：:（(".includes(text[found-1])) score += 2;
    hits.push(found);
    at = found + 1;
  }
  return {score: score - label.length / 100, hits};
}
function highlighted(label, hits) {
  const span = node("span", "");
  let last = 0;
  for (const i of hits) {
    span.append(label.slice(last, i), node("mark", label[i]));
    last = i + 1;
  }
  span.append(label.slice(last));
  return span;
}
function results() {
  const q = $("commandQuery").value.trim().toLowerCase();
  const readingFirst = [...shelf].sort((a,b)=>
    (!b.done && b.pct>0) - (!a.done && a.pct>0) || (b.time||0)-(a.time||0));
  const options = [...commands,...(reader ? reading : []),
    ...readingFirst.map(a => [a.title, !a.done && a.pct>0 ? "在读" : "文章",
      run(async () => { await openArticle(a.id); revealActiveRow(); })])];
  const scored = [];
  for (const [label,key,action] of options) {
    if (!q) { scored.push({label,key,action,score:0,hits:[]}); continue; }
    const hit = fuzzy(label, q) || (key.toLowerCase().includes(q) ? {score:0,hits:[]} : null);
    if (hit) scored.push({label,key,action,...hit});
  }
  if (q) scored.sort((a,b) => b.score - a.score);
  const rows = scored.slice(0, 60).map(({label,key,action,hits}, i) => {
    const b = node("button","",i ? "" : "active");
    b.append(hits.length ? highlighted(label, hits) : node("span",label));
    if (key) b.append(node(key === "文章" || key === "在读" ? "span" : "kbd",key,key === "文章" || key === "在读" ? "kind" : ""));
    b.onclick = () => { $("palette").close(); execute(action); };
    return b;
  });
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
  if (e.isComposing || e.defaultPrevented || e.altKey || document.querySelector("dialog[open]")) return;
  const key = e.key.toLowerCase();
  const ctrl = e.ctrlKey || e.metaKey;
  if (key === "escape") {
    if (selecting) { endSelection(); return; }
    if (reader?.dismiss()) return;
    if (document.body.classList.contains("immersive")) immerse(false);
    else if (side) setSide("");
    return;
  }
  if (!ctrl && key !== "f11") {
    if (e.target?.matches?.("input,textarea,select,[contenteditable]")) return;
    if (key === "/") { e.preventDefault(); search(); }
    else if (key === "?") { e.preventDefault(); openSettings("keys"); }
    return;
  }
  const combo = keyCombo(e);
  const action = [...commands,...(reader ? reading : [])].find(c => c[1] && c[1] === combo)?.[2];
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
    "试着用鼠标选中这句话，选一种颜色，或点「笔记」写下想法。再次点击高亮，就可以修改或删除批注。\n\n## 让正文占满窗口\n\n按 Ctrl+B 收起书架，用右上角的 Aa 调整排版，按 F11 进入沉浸阅读。点「目录」可以直接跳到下一节。\n\n## 从手机带来你的书架\n\n在手机拾页的「备份与导出」里生成完整 ZIP，传到电脑，再到「设置 → 数据与同步 → 书架备份」导入。\n\n### 找回一段文字\n\n按 Ctrl+K 搜索标题、正文或批注。点「有标注」可以只看做过笔记的文章。"});
  await afterImport(id);
});
for (const type of ["file","mandu"]) $(type).onclick = () => {
  $("picker").value = ""; $("picker").dataset.type = type; $("picker").click();
};
async function importFile(f, type) {
  if (f.size > 16*1024*1024) throw new Error(f.name + " 超过 16 MiB");
  const bytes = new Uint8Array(await f.arrayBuffer());
  const encoding = bytes[0]===255 && bytes[1]===254 ? "utf-16le" : bytes[0]===254 && bytes[1]===255 ? "utf-16be" : "utf-8";
  const text = new TextDecoder(encoding,{fatal:true}).decode(bytes);
  if (type === "mandu" || text.includes("[[LEAF-MARK-V1]]")) {
    await flush();
    const r = await request("mandu",{text});
    notify("新增 " + r.added + " 条标注，跳过 " + r.skipped + " 条重复，异常 " + r.invalid + " 条");
    return null;
  }
  return request("file",{text,title:f.name.replace(/\.[^.]*$/,""),markdown:!f.name.toLowerCase().endsWith(".txt")});
}
$("picker").onchange = run(async e => {
  const f = e.target.files[0];
  if (!f) return;
  $("addBox").close();
  await afterImport(await importFile(f, e.target.dataset.type));
});
// Drop TXT / Markdown files anywhere on the window to import them.
const dropHint = node("div", "松开以导入到书架", "dropHint");
dropHint.hidden = true;
document.body.append(dropHint);
let dragDepth = 0;
addEventListener("dragenter", e => {
  if (!e.dataTransfer?.types.includes("Files")) return;
  dragDepth++;
  dropHint.hidden = false;
});
addEventListener("dragleave", () => { if (--dragDepth <= 0) { dragDepth = 0; dropHint.hidden = true; } });
addEventListener("dragover", e => { if (e.dataTransfer?.types.includes("Files")) e.preventDefault(); });
addEventListener("drop", run(async e => {
  dragDepth = 0;
  dropHint.hidden = true;
  const files = [...(e.dataTransfer?.files || [])]
    .filter(f => /\.(txt|md|markdown)$/i.test(f.name));
  if (!files.length) return;
  e.preventDefault();
  let last = null;
  for (const f of files) last = await importFile(f) || last;
  await afterImport(last);
  if (files.length > 1) notify("已导入 " + files.length + " 个文件");
}));
// Pasting a link opens clipping with it filled in; pasting long text opens the add box.
addEventListener("paste", e => {
  if (document.querySelector("dialog[open]")) return;
  if (e.target?.matches?.("input,textarea,select,[contenteditable]")) return;
  const text = e.clipboardData?.getData("text")?.trim() || "";
  if (/^https?:\/\/\S+$/.test(text)) {
    e.preventDefault();
    $("capture").click();
    const url = $("clipUrl");
    if (url) { url.value = text; url.focus(); url.select(); }
  } else if (text.length > 200) {
    e.preventDefault();
    $("text").value = text;
    $("addBox").showModal();
    $("title").focus();
  }
});
$("restore").onclick = () => $("import").click();
for (const [button,action] of [["import","import"],["saveZip","backup"]]) {
  $(button).onclick = run(async () => {
    $("backupBox").close();
    $("settings").close();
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
initDesktop();
style();
arrange();
run(async () => {
  await refresh();
  if (!shelf.length || generation) return;
  if (!$("resume").checked) return;
  const current = shelf.find(a => a.id === localStorage.current);
  await openArticle(current?.id || shelf[0].id);
  revealActiveRow();
})();
