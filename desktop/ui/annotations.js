"use strict";

async function openAnnotations() {
  const current = document.querySelector("#annotationsDialog[open]");
  if (current) {
    current.querySelector("input").focus();
    return;
  }

  const pageSize = 50, previewLength = 420;
  const palette = ["#f7bc29", "#5fce92", "#6caafa", "#fc8897", "#f38d30", "#36bac7"];
  const colors = ["黄色", "绿色", "蓝色", "红色", "橙色", "青色", "无色"];
  const types = {highlight:"高亮", underline:"划线", bookmark:"书签", excerpt:"摘录"};
  const dates = new Intl.DateTimeFormat("zh-CN", {
    year:"numeric", month:"2-digit", day:"2-digit", hour:"2-digit", minute:"2-digit", hour12:false
  });
  const dialog = document.createElement("dialog");
  dialog.id = "annotationsDialog";
  dialog.setAttribute("aria-labelledby", "annotationHeading");
  dialog.innerHTML = `
    <div class="annotation-head">
      <h2 id="annotationHeading">标注中心</h2>
      <span id="annotationCount" role="status"></span>
      <button id="annotationReset" hidden>清除筛选</button>
      <button id="annotationClose" title="关闭 (Esc)" aria-label="关闭标注中心">
        <svg aria-hidden="true" viewBox="0 0 24 24"><path d="M5 5l14 14M19 5L5 19"/></svg>
      </button>
    </div>
    <div class="annotation-tools">
      <label>
        <svg aria-hidden="true" viewBox="0 0 24 24"><circle cx="10" cy="10" r="7"/><path d="m15 15 6 6"/></svg>
        <input id="annotationQuery" type="search" placeholder="搜索摘录、笔记或文章标题"
          aria-label="搜索摘录、笔记或文章标题" maxlength="512" autocomplete="off" autofocus>
      </label>
      <select id="annotationType" aria-label="标注类型">
        <option value="">全部类型</option>
        <option value="memo">有笔记</option>
        <option value="highlight">高亮</option>
        <option value="underline">划线</option>
        <option value="bookmark">书签</option>
        <option value="excerpt">无样式摘录</option>
      </select>
      <select id="annotationColor" aria-label="标注颜色"><option value="">全部颜色</option></select>
      <select id="annotationSort" aria-label="排序方式">
        <option value="newest">最新在前</option>
        <option value="oldest">最早在前</option>
        <option value="article">按文章标题</option>
      </select>
    </div>
    <div id="annotationResults" role="region" aria-label="标注列表" tabindex="0"></div>
    <div class="annotation-pages" hidden>
      <button id="annotationPrev">上一页</button>
      <span id="annotationPage" aria-live="polite"></span>
      <button id="annotationNext">下一页</button>
    </div>
    <div id="annotationStatus" role="status" hidden></div>`;
  const get = id => dialog.querySelector("#annotation" + id);
  const query = get("Query"), type = get("Type"), color = get("Color"), sort = get("Sort");
  const count = get("Count"), reset = get("Reset"), results = get("Results"), status = get("Status");
  const pages = dialog.querySelector(".annotation-pages");
  const prev = get("Prev"), next = get("Next");
  colors.forEach((name, index) => color.add(new Option(name, String(index))));
  let rows, matches, pattern, page = 0, searchTimer, statusTimer;

  function element(tag, cls, text) {
    const el = document.createElement(tag);
    el.className = cls;
    if (text) el.textContent = text;
    return el;
  }

  function message(text) {
    clearTimeout(statusTimer);
    status.textContent = text;
    status.hidden = false;
    statusTimer = setTimeout(() => status.hidden = true, 2400);
  }

  function empty(title, hint, label, action) {
    const box = element("div", "annotation-empty");
    box.append(element("strong", "", title), element("p", "", hint));
    if (action) {
      const button = element("button", "", label);
      button.onclick = action;
      box.append(button);
    }
    results.replaceChildren(box);
    pages.hidden = true;
  }

  function collect(articles) {
    const entries = [];
    articles.forEach(({id, title, marks}, article) => {
      // Capture the live-mark index before sorting or applying any filters.
      marks.forEach((mark, index) => {
        if (!mark || mark.deleted) return;
        const text = typeof mark.text === "string" ? mark.text : "";
        const memo = typeof mark.memo === "string" ? mark.memo : "";
        const bare = mark.manduId && !mark.sourceColor && !mark.bgColor && !mark.textColor;
        const kind = mark.bookmark ? "bookmark" : mark.under ? "underline" : bare ? "excerpt" : "highlight";
        const code = Number(mark.color);
        const shade = mark.bookmark || bare ? 6 : palette[code] ? code : 0;
        const rgb = mark.sourceColor || mark.bgColor || mark.textColor;
        const swatch = shade === 6 ? "" : typeof rgb === "string" && /^[a-f\d]{6}([a-f\d]{2})?$/i.test(rgb)
          ? "#" + rgb.slice(0, 6) : palette[shade];
        const time = Number(mark.time || mark.updatedAt);
        entries.push({id, index, article, title:title || "无标题", text, memo, kind, shade, swatch,
          time:time > 0 && time <= 8.64e15 ? time : 0});
      });
    });
    return entries;
  }

  function sortRows() {
    if (!rows) return;
    if (sort.value === "article") {
      const collator = new Intl.Collator("zh-CN", {numeric:true});
      rows.sort((a, b) => a.article === b.article ? a.index - b.index :
        collator.compare(a.title, b.title) || a.article - b.article);
    } else {
      const direction = sort.value === "newest" ? -1 : 1;
      rows.sort((a, b) => a.time && b.time ? direction * (a.time - b.time) : b.time - a.time);
    }
    filter();
  }

  function filter() {
    clearTimeout(searchTimer);
    if (!rows) return;
    const term = query.value.trim(), kind = type.value, shade = color.value;
    pattern = term ? new RegExp(term.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"), "iu") : null;
    reset.hidden = !term && !kind && !shade;
    const ids = new Set();
    matches = rows.filter(row => {
      if (kind === "memo" ? !row.memo.trim() : kind && row.kind !== kind) return false;
      if (shade && row.shade !== Number(shade)) return false;
      if (pattern && !pattern.test(row.text) && !pattern.test(row.memo) && !pattern.test(row.title)) return false;
      ids.add(row.id);
      return true;
    });
    count.textContent = matches.length + " 条标注 · " + ids.size + " 篇文章";
    if (!rows.length) empty("还没有标注", "在正文中选中文字，高亮、划线或写下笔记后，就能在这里找到。");
    else if (!matches.length) empty("没有匹配的标注", "试试其他关键词，或放宽筛选条件。", "清除筛选", clearFilters);
    else showPage(0);
  }

  function clearFilters() {
    query.value = type.value = color.value = "";
    filter();
    query.focus();
  }

  // Keep the first hit visible even when the original excerpt is very long.
  function preview(cls, text, expanded) {
    const span = element("span", cls);
    const hit = pattern?.exec(text);
    const start = !expanded && text.length > previewLength && hit ? Math.max(0, hit.index - 100) : 0;
    const end = expanded ? text.length : Math.max(start + previewLength, hit ? hit.index + hit[0].length : 0);
    if (start) span.append("…");
    if (hit) {
      span.append(text.slice(start, hit.index), element("mark", "", hit[0]), text.slice(hit.index + hit[0].length, end));
    } else span.append(text.slice(start, end));
    if (end < text.length) span.append("…");
    return span;
  }

  function renderRow(row) {
    const {id, index, title, text, memo, shade, swatch, kind, time} = row;
    const item = element("article", "annotation-item");
    item.dataset.id = id;
    item.dataset.index = index;
    const jump = element("button", "annotation-jump");
    jump.title = "回到原文定位";
    const meta = element("span", "annotation-meta");
    const dot = element("span", "annotation-dot");
    dot.title = colors[shade];
    if (swatch) dot.style.backgroundColor = swatch;
    const source = preview("annotation-source", title, true);
    source.title = title;
    meta.append(dot, types[kind], source);
    if (time) meta.append(element("time", "", dates.format(time)));
    const content = element("span", "annotation-content");
    function fill(expanded) {
      content.replaceChildren();
      if (text) content.append(preview("annotation-quote", text, expanded));
      if (memo) content.append(preview("annotation-memo", memo, expanded));
    }
    fill(false);
    jump.append(meta, content);
    jump.onclick = async () => {
      dialog.close();
      try {
        await jumpAnnotation(id, index);
      } catch (error) {
        window.leaf.report(error);
      }
    };
    const actions = element("div", "annotation-actions");
    const copy = element("button", "annotation-copy", "复制");
    copy.title = memo ? "复制摘录和笔记" : "复制摘录";
    copy.onclick = async () => {
      try {
        await navigator.clipboard.writeText([text, memo].filter(Boolean).join("\n\n"));
        message("已复制");
      } catch {
        message("复制失败，请检查剪贴板权限");
      }
    };
    actions.append(copy);
    if (text.length > previewLength || memo.length > previewLength) {
      const toggle = element("button", "annotation-expand", "展开");
      toggle.setAttribute("aria-expanded", "false");
      toggle.onclick = () => {
        const expand = toggle.getAttribute("aria-expanded") !== "true";
        toggle.setAttribute("aria-expanded", String(expand));
        toggle.textContent = expand ? "收起" : "展开";
        fill(expand);
      };
      actions.append(toggle);
    }
    item.append(jump, actions);
    return item;
  }

  function showPage(number) {
    page = number;
    const total = Math.ceil(matches.length / pageSize);
    const offset = page * pageSize;
    results.replaceChildren(...matches.slice(offset, offset + pageSize).map(renderRow));
    results.scrollTop = 0;
    pages.hidden = total <= 1;
    prev.disabled = !page;
    next.disabled = page + 1 === total;
    get("Page").textContent = (page + 1) + " / " + total;
  }

  async function load() {
    results.setAttribute("aria-busy", "true");
    empty("正在读取标注…", "");
    try {
      await flush();
      if (!dialog.open) return;
      const articles = await request("annotations", {});
      if (!dialog.open) return;
      rows = collect(articles);
      sortRows();
    } catch (error) {
      if (dialog.open) empty("无法读取标注", error?.message || String(error), "重试", load);
    } finally {
      results.removeAttribute("aria-busy");
    }
  }

  query.oninput = query.oncompositionend = event => {
    clearTimeout(searchTimer);
    if (!event.isComposing && rows) searchTimer = setTimeout(filter, 150);
  };
  type.onchange = color.onchange = filter;
  sort.onchange = sortRows;
  prev.onclick = () => showPage(page - 1);
  next.onclick = () => showPage(page + 1);
  reset.onclick = clearFilters;
  get("Close").onclick = () => dialog.close();
  dialog.onclose = () => {
    clearTimeout(searchTimer);
    clearTimeout(statusTimer);
    dialog.remove();
  };
  document.body.append(dialog);
  dialog.showModal();
  await load();
}
