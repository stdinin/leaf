"use strict";

// The visible collection can be a filtered subset of either the live shelf or the trash.
let collection = [], selecting = false, rangeStart = null, pendingBatch = false;
const selected = new Set();
const shelfRows = new Map();
const categoryTones = [
  ["砂金","#f1dfb4"],["松绿","#d4e4da"],["雾蓝","#d6e1ee"],
  ["玫瑰","#f0dad8"],["丁香","#e3daed"],["青瓷","#d1e6e8"],
  ["栗色","#e4d7c8"],["灰白","#e6e6e6"]
];

// Highlight search terms inside titles and previews.
function marked(text) {
  const terms = $("search").value.trim().toLowerCase().split(/\s+/).filter(t=>t.length>1);
  if (!terms.length) return [text];
  const lower = text.toLowerCase(), parts = [];
  let at = 0;
  while (at < text.length) {
    let best = -1, len = 0;
    for (const t of terms) {
      const i = lower.indexOf(t, at);
      if (i >= 0 && (best < 0 || i < best)) { best = i; len = t.length; }
    }
    if (best < 0) break;
    if (best > at) parts.push(text.slice(at, best));
    parts.push(node("mark", text.slice(best, best+len), "hit"));
    at = best + len;
  }
  if (at < text.length) parts.push(text.slice(at));
  return parts.length ? parts : [text];
}
function menuAt(x,y,items) {
  const box = $("menu");
  if (box.open) box.close();
  box.replaceChildren();
  for (const [text,action,color] of items) {
    const b = node("button",text);
    if (color) {
      const dot = node("i","");
      dot.style.background = color;
      b.prepend(dot);
    }
    b.onclick = run(async () => { box.close(); await action(); });
    box.append(b);
  }
  box.showModal();
  box.style.left = Math.max(6, Math.min(x, innerWidth-box.offsetWidth-8))+"px";
  box.style.top = Math.max(6, Math.min(y, innerHeight-box.offsetHeight-8))+"px";
  box.onclick = e => { if (e.target===box) box.close(); };
  box.onkeydown = e => {
    if (!["ArrowDown","ArrowUp"].includes(e.key)) return;
    e.preventDefault();
    const d = e.key==="ArrowDown" ? 1 : -1;
    const i = [...box.children].indexOf(document.activeElement);
    box.children[(i+d+box.childElementCount)%box.childElementCount].focus();
  };
}

function decorateCategory(b,name,order,colors) {
  const fallback = Array.from(name).reduce((v,c)=>v+c.codePointAt(0),0)%categoryTones.length;
  b.style.setProperty("--tone", categoryTones[colors.get(name) ?? fallback][1]);
  b.title = name+" · 拖动排序，右键改色";
  b.draggable = true;
  b.ondragstart = e => {
    e.dataTransfer.setData("application/x-leaf-category",name);
    e.dataTransfer.effectAllowed = "move";
  };
  b.ondragover = e => {
    if (!e.dataTransfer.types.includes("application/x-leaf-category")) return;
    e.preventDefault();
    b.classList.add("drop");
  };
  b.ondragleave = () => b.classList.remove("drop");
  const reorder = (from,to) => {
    if (from<0 || to<0 || to>=order.length) return;
    order.splice(to,0,order.splice(from,1)[0]);
    localStorage.categoryOrder = JSON.stringify(order);
    drawFacets();
  };
  b.ondrop = e => {
    e.preventDefault();
    b.classList.remove("drop");
    reorder(order.indexOf(e.dataTransfer.getData("application/x-leaf-category")),order.indexOf(name));
  };
  b.oncontextmenu = e => {
    e.preventDefault();
    const i = order.indexOf(name);
    menuAt(e.clientX,e.clientY,[
      ...(i>0 ? [["向前移动",()=>reorder(i,i-1)]] : []),
      ...(i<order.length-1 ? [["向后移动",()=>reorder(i,i+1)]] : []),
      ...categoryTones.map(([label,color],tone)=>[label,()=>{
        colors.set(name,tone);
        localStorage.categoryColors = JSON.stringify([...colors]);
        drawFacets();
      },color])
    ]);
  };
}

function drawFacets() {
  const q = $("facetQuery").value.trim().toLowerCase();
  const colors = new Map(storedArray("categoryColors"));
  const facetCounts = {cat:new Map(),tag:new Map()};
  for (const a of shelf) for (const key of ["cat","tag"])
    for (const value of split(a[key]))
      facetCounts[key].set(value,1+(facetCounts[key].get(value)||0));
  for (const [key,id] of [["cat","categories"],["tag","tags"]]) {
    const counts = facetCounts[key];
    if (filter===key) $("filterName").textContent = facet;
    const order = key==="cat" ? [...new Set([...storedArray("categoryOrder"),...counts.keys()])] : [...counts.keys()];
    const buttons = [];
    for (const value of order) {
      if (!counts.has(value) || !value.toLowerCase().includes(q)) continue;
      const b = node("button","",filter===key && facet===value ? "active" : "");
      b.title = value;
      b.append(node("span",value),node("small",counts.get(value)));
      if (key==="cat") decorateCategory(b,value,order,colors);
      b.onclick = () => choose(key,value);
      buttons.push(b);
    }
    $(key+"Count").textContent = counts.size;
    $(id).replaceChildren(...(buttons.length ? buttons : [node("p",q ? "无匹配项" : key==="cat"?"暂无分类":"暂无标签")]));
  }
}

function updateIndicator(a) {
  const ring = indicators.get(a.id);
  if (!ring) return;
  const pct = a.done ? 100 : Math.max(0,Math.min(100,Number(a.pct)||0));
  ring.style.setProperty("--fill",pct+"%");
  ring.setAttribute("aria-valuenow",pct);
  ring.title = a.done ? "已读" : "阅读进度 "+pct+"%";
}
function updateActiveRow() {
  $("list").querySelector(".active")?.classList.remove("active");
  shelfRows.get(active?.id)?.classList.add("active");
}
// Session restore and jumps may target an article outside the first batch.
function revealActiveRow() {
  if (!active) return;
  if (!shelfRows.has(active.id)) {
    const index = collection.findIndex(a=>a.id===active.id);
    if (index<0) return;
    extendShelf(index+1-shelfRows.size);
  }
  shelfRows.get(active.id)?.scrollIntoView({block:"nearest"});
}
function selectUI() {
  $("selection").hidden = !selecting;
  $("shelfTools").hidden = selecting;
  $("selectedCount").textContent = selected.size+" 篇";
  $("selectAll").textContent = selected.size && selected.size===collection.length ? "全不选" : "全选";
  $("batchMenu").disabled = !selected.size;
  $("list").classList.toggle("selecting",selecting);
  for (const [id,row] of shelfRows) {
    if (selecting) row.setAttribute("aria-pressed",selected.has(id));
    else row.removeAttribute("aria-pressed");
  }
}
function endSelection() {
  selecting = false;
  selected.clear();
  rangeStart = null;
  selectUI();
}
function toggleSelection(a,range) {
  selecting = true;
  const from = collection.findIndex(item=>item.id===rangeStart);
  const to = collection.indexOf(a);
  if (range && from>=0) {
    for (let i=Math.min(from,to);i<=Math.max(from,to);i++) selected.add(collection[i].id);
  } else if (selected.has(a.id)) selected.delete(a.id);
  else selected.add(a.id);
  rangeStart = a.id;
  selectUI();
}

async function batchArticles(ids,op,value) {
  if (!ids.length || pendingBatch) return;
  pendingBatch = true;
  const affectsCurrent = ids.includes(active?.id);
  const old = active;
  try {
    await flush();
    await request("batch",{ids,op,value});
    endSelection();
    if (affectsCurrent && active===old && op==="trash") clearReader();
    await refresh();
    if (affectsCurrent && active===old) {
      const updated = shelf.find(a=>a.id===old.id) || (await request("get",{id:old.id})).prefs;
      old.prefs[op] = updated[op];
      reader?.updateInfo();
      paint();
    }
    notify((op==="trash"?"已移入回收站":op==="restore"?"已还原":"已更新")+" · "+ids.length+" 篇",
      false, op==="trash" ? "撤销" : null, () => batchArticles(ids,"restore"));
  } finally { pendingBatch = false; }
}
function confirmBatch(ids,op) {
  const name = {cat:"添加分类",tag:"添加标签",trash:"移入回收站"}[op];
  const box = $("batchBox"), input = $("batchValue");
  $("batchTitle").textContent = name;
  $("batchConfirm").textContent = name;
  $("batchInfo").textContent = op==="trash" ?
    "将 "+ids.length+" 篇文章移入回收站？可以随时还原。回收站里的内容不参与备份、同步和导出。" :
    "为 "+ids.length+" 篇文章追加"+name.slice(2)+"，多个名称用逗号分隔。";
  input.hidden = input.disabled = op==="trash";
  input.value = "";
  input.placeholder = name.slice(2)+"名称";
  $("batchForm").onsubmit = e => {
    e.preventDefault();
    if (!input.disabled && !split(input.value).length) return input.focus();
    box.close();
    run(batchArticles)(ids,op,input.value);
  };
  box.showModal();
  if (!input.hidden) input.focus();
}
function manageArticles(x,y,ids,article) {
  const batch = new Set(ids);
  const items = collection.filter(a=>batch.has(a.id));
  const read = items.every(a=>a.done);
  const star = items.every(a=>a.star);
  menuAt(x,y,filter==="trash" ? [["还原到书架",()=>batchArticles(ids,"restore")]] : [
    ...(article ? [["编辑文章信息",async()=>{
      await openArticle(article.id);
      if (active?.id===article.id) $("edit").click();
    }],["多选文章",()=>toggleSelection(article,false)]] : []),
    [read?"标为待读":"标为已读",()=>batchArticles(ids,"done",!read)],
    [star?"取消收藏":"添加收藏",()=>batchArticles(ids,"star",!star)],
    ["添加分类",()=>confirmBatch(ids,"cat")],["添加标签",()=>confirmBatch(ids,"tag")],
    ["移入回收站",()=>confirmBatch(ids,"trash")]
  ]);
}

// Only retain object URLs for thumbnails near the viewport. A request finishing
// after a filter change must not leak the old article's image into the next list.
const waitingImages = new Set();
let loadingImages = 0;
function fillThumbs() {
  while (loadingImages<3 && waitingImages.size) {
    const img = waitingImages.values().next().value;
    waitingImages.delete(img);
    if (!img.isConnected || !img.near || img.loadingThumb) continue;
    img.loadingThumb = true;
    loadingImages++;
    invoke("image",{id:img.dataset.id,name:img.dataset.name}).then(bytes=>{
      if (!img.isConnected || !img.near) return;
      img.src = URL.createObjectURL(new Blob([bytes]));
    }).catch(()=>{img.hidden = true;}).finally(()=>{
      loadingImages--;
      img.loadingThumb = false;
      fillThumbs();
    });
  }
}
function releaseThumb(img) {
  waitingImages.delete(img);
  img.near = false;
  if (img.src) URL.revokeObjectURL(img.src);
  img.removeAttribute("src");
}
const shortDate = new Intl.DateTimeFormat("zh-CN",{month:"2-digit",day:"2-digit"});
const longDate = new Intl.DateTimeFormat("zh-CN",{year:"2-digit",month:"2-digit",day:"2-digit"});
let thumbObserver,moreObserver,extendShelf;
function drawShelf(shown) {
  const key = $("sort").value;
  const direction = localStorage.orderDir==="asc" ? 1 : -1;
  const cmp = (a,b)=>key==="title" ? a.title.localeCompare(b.title,"zh-CN") :
    key==="pct" ? (a.done?100:a.pct||0)-(b.done?100:b.pct||0) : (a[key]||0)-(b[key]||0);
  collection = [...shown].sort((a,b)=>direction*cmp(a,b));
  const allowed = new Set(shown.map(a=>a.id));
  for (const id of selected) if (!allowed.has(id)) selected.delete(id);
  const list = $("list");
  const scroll = list.scrollTop;
  const prev = shelfRows.size;
  thumbObserver.disconnect();
  moreObserver?.disconnect();
  extendShelf = null;
  list.querySelectorAll(".thumbnail").forEach(releaseThumb);
  indicators.clear();
  shelfRows.clear();
  list.replaceChildren();
  $("multi").disabled = !shown.length;
  if (!shown.length) {
    const empty = node("div","","emptyState");
    const searching = $("search").value;
    empty.append(node("p",searching?"没有匹配的文章":filter==="trash"?"回收站是空的":filter==="all"?"书架还是空的":"这个列表暂无文章"));
    empty.append(node("small",searching?"换个关键词，或检查分类与标签筛选"
      :filter==="trash"?"移入回收站的文章会出现在这里，可以随时还原"
      :"把 TXT / Markdown 文件拖进窗口，或粘贴链接剪藏一篇文章"));
    list.append(empty);
    selectUI();
    return;
  }
  const sentinel = node("div","","sentinel");
  list.append(sentinel);
  function append(n) {
    const rows = document.createDocumentFragment();
    for (const a of collection.slice(shelfRows.size,shelfRows.size+n)) {
      const b = node("button","","item"+(a.id===active?.id?" active":"")+(a.done?" done":""));
      b.title = a.title;
      shelfRows.set(a.id,b);
      b.dataset.id = a.id;
      if (selecting) b.setAttribute("aria-pressed",selected.has(a.id));
      const meta = node("span","","meta");
      const source = node("span",a.source || split(a.cat)[0] || "本地文章","source");
      meta.append(source);
      if (a.marks) meta.append(node("span",a.marks+" 条标注","markCount"));
      if (a.time>0) {
        const time = new Date(a.time), now = new Date();
        const day = 86400000;
        const startOf = d => new Date(d.getFullYear(),d.getMonth(),d.getDate()).getTime();
        const diff = Math.round((startOf(now)-startOf(time))/day);
        const label = diff===0 ? time.toLocaleTimeString("zh-CN",{hour:"2-digit",minute:"2-digit",hour12:false})
          : diff===1 ? "昨天"
          : (time.getFullYear()===now.getFullYear() ? shortDate : longDate).format(time);
        const stamp = node("time",label,"stamp");
        stamp.title = time.toLocaleString("zh-CN");
        meta.append(stamp);
      }
      const ring = node("span","","progressRing");
      ring.setAttribute("role","progressbar");
      ring.setAttribute("aria-label","阅读进度");
      indicators.set(a.id,ring);
      updateIndicator(a);
      meta.append(ring);
      const text = node("div","","synopsis");
      if (a.thumb && $("thumbnails").checked && filter!=="trash") {
        const img = document.createElement("img");
        img.alt = "";
        img.className = "thumbnail";
        img.dataset.id = a.id;
        img.dataset.name = a.thumb;
        img.onload = () => img.classList.add("loaded");
        img.onerror = () => { if (img.src) img.hidden=true; };
        text.append(img);
        thumbObserver.observe(img);
      }
      const head = node("strong","");
      if (a.star) head.append(node("span","★","starMark"));
      head.append(...marked(a.title));
      text.append(head);
      if (a.preview) {
        const desc = node("span","","desc");
        desc.append(...marked(a.preview));
        text.append(desc);
      }
      b.append(text,meta);
      if (filter!=="trash") {
        const quick = node("span","","quick");
        for (const [label,title,act] of [
          [a.star?"★":"☆",a.star?"取消收藏":"收藏",()=>batchArticles([a.id],"star",!a.star)],
          ["✓",a.done?"标为待读":"标为已读",()=>batchArticles([a.id],"done",!a.done)],
          ["···","更多操作",e=>manageArticles(e.clientX,e.clientY,[a.id],a)]]) {
          const q = node("span",label,"quickBtn"+(label==="★"||(label==="✓"&&a.done)?" on":""));
          q.title = title;
          q.onclick = run(e=>{ e.stopPropagation(); act(e); });
          quick.append(q);
        }
        b.append(quick);
      }
      b.onclick = run(e=>{
        if (selecting || e.ctrlKey || e.shiftKey) return toggleSelection(a,e.shiftKey);
        if (filter==="trash") {
          const rect = b.getBoundingClientRect();
          return manageArticles(rect.left+12,rect.top+20,[a.id]);
        }
        return openArticle(a.id);
      });
      b.oncontextmenu = e=>{
        e.preventDefault();
        if (selecting && !selected.has(a.id)) toggleSelection(a,false);
        manageArticles(e.clientX,e.clientY,selecting?[...selected]:[a.id],selecting?null:a);
      };
      rows.append(b);
    }
    sentinel.before(rows);
    if (shelfRows.size>=collection.length) {
      moreObserver.disconnect();
      sentinel.remove();
    }
  }
  moreObserver = new IntersectionObserver(entries=>{
    if (sentinel.isConnected && entries.some(e=>e.isIntersecting)) append(80);
  },{root:list,rootMargin:"450px 0px"});
  moreObserver.observe(sentinel);
  extendShelf = append;
  append(Math.max(80,scroll?prev:0));
  list.scrollTop = scroll;
  selectUI();
}
function initShelf() {
  thumbObserver = new IntersectionObserver(entries=>{
    for (const entry of entries) {
      const img = entry.target;
      if (!entry.isIntersecting) releaseThumb(img);
      else if (!img.src) { img.near = true; waitingImages.add(img); }
    }
    fillThumbs();
  },{root:$("list"),rootMargin:"180px 0px"});
  for (const d of document.querySelectorAll("#navigation details")) {
    d.open = localStorage[d.id]!=="closed";
    d.ontoggle = ()=>{localStorage[d.id] = d.open ? "open" : "closed";};
  }
  $("thumbnails").checked = localStorage.thumbnails!=="off";
  $("thumbnails").onchange = e=>{
    localStorage.thumbnails = e.target.checked?"on":"off";
    paint();
  };
  $("sort").value = localStorage.shelfSort || "time";
  $("sort").onchange = e=>{
    localStorage.shelfSort = e.target.value;
    $("list").scrollTop = 0;
    paint();
  };
  const arrow = () => {
    $("direction").classList.toggle("asc",localStorage.orderDir==="asc");
    $("direction").title = localStorage.orderDir==="asc"?"升序，点击改为降序":"降序，点击改为升序";
  };
  arrow();
  $("direction").onclick = ()=>{
    localStorage.orderDir = localStorage.orderDir==="asc"?"desc":"asc";
    arrow();
    $("list").scrollTop = 0;
    paint();
  };
  $("multi").onclick = ()=>{selecting=true;selectUI();};
  $("cancelMulti").onclick = endSelection;
  $("selectAll").onclick = ()=>{
    if (selected.size===collection.length) selected.clear();
    else for (const a of collection) selected.add(a.id);
    selectUI();
  };
  $("batchMenu").onclick = ()=>{
    const r = $("batchMenu").getBoundingClientRect();
    manageArticles(r.left,r.bottom,[...selected]);
  };
  document.addEventListener("keydown",e=>{
    if (!selecting || document.querySelector("dialog[open]") || e.target.matches("input,textarea,select")) return;
    if (e.key==="Escape") endSelection();
    if (e.ctrlKey && e.key==="a") { e.preventDefault(); $("selectAll").click(); }
  });
  // Arrow keys and j/k walk the shelf list when focus is inside it.
  document.addEventListener("keydown",e=>{
    if (e.isComposing || e.ctrlKey || e.metaKey || e.altKey) return;
    if (document.querySelector("dialog[open]")) return;
    const el = document.activeElement;
    if (!el?.closest?.("#list")) return;
    const items = [...$("list").querySelectorAll(".item")];
    const at = items.indexOf(el);
    let next;
    if (e.key==="ArrowDown" || e.key==="j") next = items[Math.min(items.length-1,at+1)];
    else if (e.key==="ArrowUp" || e.key==="k") next = items[Math.max(0,at-1)];
    else if (e.key==="Home") next = items[0];
    else if (e.key==="End") next = items[items.length-1];
    if (!next || next===el) return;
    e.preventDefault();
    next.focus();
    next.scrollIntoView({block:"nearest"});
  });
}
