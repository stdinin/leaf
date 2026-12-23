"use strict";
// Window and shelf preferences belong to this device, never the shared archive.
function windowButtons() {
  const win = window.__TAURI__?.window?.getCurrentWindow();
  $("windowControls").hidden = !win;
  if (!win) return;
  $("minimize").onclick = run(() => win.minimize());
  $("maximize").onclick = run(() => win.toggleMaximize());
  $("titleBar").ondblclick = e => {
    if (!e.target.closest("button")) run(() => win.toggleMaximize())();
  };
  $("quit").onclick = run(async () => { await flush(); await win.close(); });
  const update = run(async () => {
    const maximized = await win.isMaximized();
    const b = $("maximize");
    b.title = maximized ? "还原" : "最大化";
    b.setAttribute("aria-label",b.title);
    b.querySelector("path").setAttribute("d",maximized ? paths.restore : paths.square);
  });
  window.addEventListener("resize",update);
  update();
}

function resizeColumns() {
  const side = Math.round(Math.max(200, Math.min(480, Number(localStorage.sideGrip) ||
    Math.min(314,Math.max(218,innerWidth*.19)))));
  $("sidebar").style.setProperty("--sideGrip",side+"px");
  for (const [key,v] of Object.entries({now:side,min:200,max:480})) $("sideGrip").setAttribute("aria-value"+key,v);
  const available = innerWidth - ($("sidebar").hidden ? 0 : side) - 354;
  const hidden = document.body.classList.contains("noNav");
  const column = (id,preferred,min,max) => {
    const value = Math.round(Math.max(min, Math.min(max, Number(localStorage[id]) || preferred)));
    $("shelf").style.setProperty("--"+id,value+"px");
    for (const [key,v] of Object.entries({now:value,min,max})) $(id).setAttribute("aria-value"+key,v);
    return value;
  };
  const nav = column("navGrip", Math.min(316,innerWidth*.174),184,Math.min(410,available-228));
  column("listGrip",Math.min(388,innerWidth*.213),228,Math.min(720,available-(hidden?0:nav)));
}
function splitters() {
  for (const id of ["navGrip","listGrip","sideGrip"]) {
    const grip = $(id);
    const sign = id === "sideGrip" ? -1 : 1;
    const width = () => Number(grip.getAttribute("aria-valuenow"));
    function move(x) {
      $("resetColumns").textContent = "恢复默认宽度";
      localStorage[id] = x;
      resizeColumns();
      localStorage[id] = width();
    }
    grip.onpointerdown = e => {
      if (e.button !== 0) return;
      const start = width()-sign*e.clientX;
      grip.setPointerCapture(e.pointerId);
      document.body.classList.add("resizing");
      grip.onpointermove = e => move(start+sign*e.clientX);
    };
    grip.onlostpointercapture = () => {
      grip.onpointermove = null;
      document.body.classList.remove("resizing");
    };
    grip.onkeydown = e => {
      if (!["ArrowLeft","ArrowRight"].includes(e.key)) return;
      e.preventDefault();
      move(width()+sign*(e.key === "ArrowLeft" ? -12 : 12));
    };
    grip.ondblclick = () => { localStorage.removeItem(id); resizeColumns(); };
  }
  $("resetColumns").onclick = () => {
    for (const id of ["navGrip","listGrip","sideGrip"]) localStorage.removeItem(id);
    resizeColumns();
    $("resetColumns").textContent = "已恢复默认宽度";
  };
}

function storedArray(key) {
  try {
    const items = JSON.parse(localStorage[key]);
    if (Array.isArray(items)) return items;
  } catch { /* Older installs have no session history. */ }
  return [];
}
let hideTimer;
function hideTools() {
  if ($("idle").value === "0" || $("actions").querySelector(":focus-visible")) return;
  clearTimeout(hideTimer);
  $("actions").classList.add("idle");
}
function revealTools(e) {
  const bar = $("actions");
  if (bar.hidden) return;
  if (e?.type === "pointermove") {
    const inReader = e.target.ownerDocument !== document;
    if (e.buttons || (inReader ? e.clientY > 34 : !bar.contains(e.target))) return;
  }
  clearTimeout(hideTimer);
  bar.classList.remove("idle");
  const delay = Number($("idle").value);
  if (delay) hideTimer = setTimeout(() => {
    if (!bar.matches(":hover")) hideTools();
  }, delay);
}

const toolbarLabels = {star:"收藏",done:"标为已读",edit:"编辑信息",export:"导出标注",typeset:"字体排版",
  mode:"阅读模式",immersive:"沉浸阅读",outline:"目录",notes:"标注"};
function buildTools() {
  const defaults = Object.keys(toolbarLabels);
  const order = [...new Set([...storedArray("toolOrder"),...defaults])].filter(id=>defaults.includes(id));
  const hidden = new Set(storedArray("hiddenTools"));
  $("toolList").replaceChildren();
  for (const [i,id] of order.entries()) {
    const control = $(id);
    control.hidden = hidden.has(id);
    $("tune").before(control);
    const row = node("div","","setting");
    const label = node("label","","row");
    const enabled = node("input","");
    enabled.type = "checkbox";
    enabled.checked = !control.hidden;
    enabled.onchange = () => {
      if (enabled.checked) hidden.delete(id); else hidden.add(id);
      control.hidden = !enabled.checked;
      localStorage.hiddenTools = JSON.stringify([...hidden]);
    };
    label.append(enabled,toolbarLabels[id]);
    row.append(label);
    for (const delta of [-1,1]) {
      const move = node("button",delta === 1 ? "下移" : "上移",delta === -1?"push":"");
      move.disabled = !order[i+delta];
      move.onclick = () => {
        [order[i],order[i+delta]] = [order[i+delta],order[i]];
        localStorage.toolOrder = JSON.stringify(order);
        buildTools();
      };
      row.append(move);
    }
    $("toolList").append(row);
  }
  $("meter").before($("progress"));
}
function keyCombo(e) {
  if (e.key === "F11") return "F11";
  if (!(e.ctrlKey || e.metaKey) || e.altKey || e.key.length !== 1) return "";
  const key = e.key === "=" ? "+" : e.key.toUpperCase();
  return "Ctrl+" + (e.shiftKey && key !== "+" ? "Shift+" : "") + key;
}
function initKeys() {
  const actions = [...commands,...reading].filter(row=>row[1]);
  const defaults = actions.map(row=>row[1]);
  const custom = new Map(storedArray("keyBindings"));
  for (const row of actions) row[1] = custom.get(row[0]) || row[1];
  function draw() {
    $("keyList").replaceChildren();
    for (const item of actions) {
      const [label,combo,action] = item;
      const row = node("div",label,"setting");
      const button = node("button",combo);
      button.title = "更改"+label+"快捷键";
      if (typeof action === "string") {
        const control = $(action);
        control.title = label+" ("+combo+")";
        control.setAttribute("aria-label",control.title);
      }
      if (action === search) document.querySelector("#library kbd").textContent = combo;
      button.onclick = () => {
        button.textContent = "请输入组合键";
        button.onblur = () => { button.textContent = item[1]; button.onkeydown = null; };
        button.onkeydown = e => {
          if (e.key === "Tab") return;
          e.preventDefault();
          if (e.key === "Escape") return button.blur();
          if (["Control","Shift","Meta"].includes(e.key)) return;
          const key = keyCombo(e);
          if (!key || !/^(F11|Ctrl\+(Shift\+)?[A-Z0-9,+-])$/.test(key)) {
            button.textContent = "请用 Ctrl + 字母或数字";
            return;
          }
          const used = actions.find(a=>a!==item && a[1]===key);
          if (used) { button.textContent = "已用于"+used[0]; return; }
          item[1] = key;
          custom.set(label,key);
          localStorage.keyBindings = JSON.stringify([...custom]);
          draw();
        };
      };
      row.append(button);
      $("keyList").append(row);
    }
    for (const [label,key] of [["保存批注","Ctrl+Enter"],["上一页 / 下一页","Page Up / Page Down"],["浏览图片","← / →"]]) {
      const row = node("div",label,"setting");
      row.append(node("kbd",key));
      $("keyList").append(row);
    }
  }
  $("resetKeys").onclick = () => {
    localStorage.removeItem("keyBindings");
    custom.clear();
    actions.forEach((a,i)=>a[1]=defaults[i]);
    draw();
  };
  draw();
}
function initReading() {
  $("resume").checked = localStorage.resume !== "off";
  $("resume").onchange = e => { localStorage.resume = e.target.checked ? "on" : "off"; };
  $("idle").value = localStorage.idle || "1500";
  $("idle").onchange = e => { localStorage.idle = e.target.value; revealTools(); };
  $("actions").addEventListener("focusin",revealTools);
  $("actions").addEventListener("focusout",revealTools);
  $("actions").addEventListener("pointerleave",()=>{
    if (!$("actions").classList.contains("idle")) revealTools();
  });
  $("actions").addEventListener("pointermove",revealTools);
  $("actions").addEventListener("wheel",hideTools,{passive:true});
  $("tune").onclick = () => openSettings("toolbar");
  $("resetTools").onclick = () => {
    localStorage.removeItem("toolOrder");
    localStorage.removeItem("hiddenTools");
    buildTools();
  };
  buildTools();
  const mode = $("readMode");
  mode.value = localStorage.readMode || "scroll";
  $("smooth").checked = localStorage.smooth !== "off";
  mode.onchange = $("smooth").onchange = () => {
    localStorage.readMode = mode.value;
    localStorage.smooth = $("smooth").checked ? "on":"off";
    reader?.setReadMode(mode.value,$("smooth").checked);
  };
  $("mode").onclick = () => {
    const target = $("mode").hidden ? $("tune") : $("mode");
    const r = target.getBoundingClientRect();
    menuAt(r.left,r.bottom,Array.from(mode.options,opt=>[
      (opt.selected ? "✓  " : "")+opt.textContent,()=>{ mode.value=opt.value; mode.onchange(); }
    ]));
  };
  initKeys();
}

function applyTypography(w) {
  $("customRow").hidden = layout.font !== "custom";
  for (const key of ["font","family","fontSize","line","width","para","letter"]) {
    $(key).value = layout[key];
    if ($(key+"Value")) $(key+"Value").value = key === "width" ? layout.width+"px" :
      (layout[key]/100).toFixed(2)+(key === "line" ? "" : "em");
  }
  const paper = /^#[0-9a-f]{6}$/i.test(layout.paper) ? layout.paper : getComputedStyle(document.documentElement).getPropertyValue("--paper").trim();
  $("paperColor").value = paper;
  for (const b of document.querySelectorAll("[data-paper]")) b.setAttribute("aria-pressed",b.dataset.paper===layout.paper);
  const [r,g,b] = paper.slice(1).match(/../g).map(v=>parseInt(v,16));
  const night = (r*299 + g*587 + b*114) < 149000;
  const custom = layout.family.trim();
  const family = layout.font==="custom" && custom ? '"'+CSS.escape(custom)+'",serif' :
    layout.font==="sans" ? "system-ui" : '"Noto Serif CJK SC",SimSun,serif';
  const preview = $("specimen");
  Object.assign(preview.style,{background:paper,color:night?"#ededed":"#202020",fontFamily:family,
    fontSize:layout.fontSize+"px",lineHeight:layout.line/100,letterSpacing:layout.letter/100+"em"});
  preview.lastChild.style.marginTop = layout.para/100+"em";
  if (!w) return;
  w.layout(night,paper,layout.fontSize,layout.line,44,layout.font==="sans",layout.width);
  const root = w.document.documentElement.style;
  if (layout.font === "custom") root.fontFamily = family;
  root.setProperty("--para",layout.para/100+"em");
  root.setProperty("--letter",layout.letter/100+"em");
}
function openSettings(page) {
  for (const b of document.querySelectorAll("[data-page]")) {
    $(b.dataset.page).hidden = b.dataset.page !== page;
    b.setAttribute("aria-pressed",b.dataset.page===page);
  }
  $("pages").scrollTop = 0;
  if (!$("settings").open) $("settings").showModal();
}
function setView(view) {
  const cards = view === "cards";
  $("shelfView").value = localStorage.shelfView = cards ? "cards" : "list";
  $("list").classList.toggle("cards",cards);
  $("view").querySelector("path").setAttribute("d",cards ? paths.list : paths.grid);
  $("view").title = cards ? "切换为列表" : "切换为卡片";
  $("view").setAttribute("aria-label",$("view").title);
  revealActiveRow();
}

function openGallery(source,items,save) {
  const box = $("lightbox"), stage = $("stage"), photo = $("photo");
  let index = items.indexOf(source), scale, x, y;
  function draw() {
    const dx = Math.max(0,(photo.offsetWidth*scale-stage.clientWidth)/2);
    const dy = Math.max(0,(photo.offsetHeight*scale-stage.clientHeight)/2);
    x = Math.max(-dx,Math.min(dx,x));
    y = Math.max(-dy,Math.min(dy,y));
    photo.style.transform = "translate("+x+"px,"+y+"px) scale("+scale+")";
    $("zoomReset").textContent = Math.round(scale*100)+"%";
    $("zoomIn").disabled = scale >= 8;
    $("zoomOut").disabled = scale <= .5;
  }
  function zoom(next) {
    scale = Math.min(8,Math.max(.5,next));
    draw();
  }
  function reset() { x=y=0; zoom(1); }
  function step(delta) {
    index = (index+delta+items.length)%items.length;
    photo.src = items[index].src;
    photo.alt = items[index].alt;
    $("photoIndex").textContent = (index+1)+" / "+items.length;
    reset();
  }
  $("prevPhoto").hidden = $("nextPhoto").hidden = items.length === 1;
  $("prevPhoto").onclick = () => step(-1);
  $("nextPhoto").onclick = () => step(1);
  $("zoomIn").onclick = () => zoom(scale*1.25);
  $("zoomOut").onclick = () => zoom(scale/1.25);
  $("zoomReset").onclick = reset;
  $("savePhoto").onclick = () => save(photo.src);
  $("closePhoto").onclick = () => box.close();
  stage.onclick = e => { if (e.target === stage) box.close(); };
  stage.onwheel = e => { e.preventDefault(); zoom(scale*(e.deltaY<0 ? 1.15 : 1/1.15)); };
  photo.ondblclick = () => scale===1 ? zoom(2) : reset();
  photo.onpointerdown = e => {
    const sx = e.clientX-x, sy = e.clientY-y;
    photo.setPointerCapture(e.pointerId);
    photo.onpointermove = e => { x=e.clientX-sx; y=e.clientY-sy; draw(); };
  };
  photo.onlostpointercapture = () => { photo.onpointermove=null; };
  box.onkeydown = e => {
    if (e.key === "ArrowRight") step(1);
    else if (e.key === "ArrowLeft") step(-1);
    else if (["=","+"].includes(e.key)) zoom(scale*1.25);
    else if (e.key === "-") zoom(scale/1.25);
    else if (e.key === "0") reset();
    else return;
    e.preventDefault();
  };
  box.onclose = () => {
    photo.removeAttribute("src");
    for (const el of box.querySelectorAll("button")) el.onclick = null;
    box.onkeydown = box.onclose = stage.onwheel = stage.onclick = null;
    photo.onpointerdown = photo.ondblclick = photo.onlostpointercapture = photo.onpointermove = null;
  };
  box.showModal();
  step(0);
}

function initDesktop() {
  windowButtons();
  splitters();
  initShelf();
  initReading();
  $("find").onclick = search;
  $("quickAdd").onclick = () => $("add").click();
  $("clipLink").onclick = () => $("capture").click();
  $("facetQuery").oninput = navigation;
  $("view").onclick = () => setView($("list").classList.contains("cards")?"list":"cards");
  $("shelfView").onchange = e => setView(e.target.value);
  setView(localStorage.shelfView);
  $("preferences").onclick = () => openSettings("general");
  $("back").onclick = () => $("settings").close();
  for (const b of document.querySelectorAll("[data-page]")) b.onclick = () => openSettings(b.dataset.page);
  for (const b of document.querySelectorAll("[data-open]")) b.onclick = () => {
    $("settings").close();
    if (b.dataset.open==="check") $("vault").click();
    $(b.dataset.open).click();
  };
  for (const b of document.querySelectorAll("[data-paper]")) b.onclick = () => configure({paper:b.dataset.paper});
  $("paperColor").oninput = e => configure({paper:e.target.value});
  $("family").oninput = e => configure({family:e.target.value});
  for (const key of ["para","letter"]) $(key).oninput = e => configure({[key]:Number(e.target.value)});
}
