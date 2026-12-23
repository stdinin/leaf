"use strict";

function setupPaging(article, api, refresh, initial) {
  const root = document.documentElement;
  const pages = document.getElementById("pages");
  const flow = document.getElementById("flow");
  const folio = document.getElementById("folio");
  const blocks = [...article.querySelectorAll("[data-leaf-index]"), article];
  const leaves = [...article.querySelectorAll("[data-leaf-index],img")].filter(el => !el.querySelector("[data-leaf-index]"));
  if (!leaves.length) leaves.push(article);
  const pictures = Array.from(article.querySelectorAll("img"));
  let mode, smooth = false, columns = 1, step = 1, count = 1, page = 0;
  let anchor = initial, moving = false, pending = false, timer, reflowFrame, destination, restoredY;
  const paged = () => mode !== "scroll";
  const last = () => Math.ceil(count / columns) - 1;
  const ratio = () => paged() ? page / Math.max(1, last()) :
    scrollY / Math.max(1, root.scrollHeight - innerHeight);
  const column = rect => Math.floor((rect.left - flow.getBoundingClientRect().left + 2) * columns / step);
  const pageOf = el => Math.floor(column(el.getClientRects()[0] || el.getBoundingClientRect()) / columns);

  // Use the shared reader's block index, quote and within-block fraction.
  // A paragraph can have hundreds of column fragments in a long document.
  function current() {
    if (paged() ? page === 0 : scrollY < 8) return {top:true};
    const left = flow.getBoundingClientRect().left + page * step;
    let lo = 0, hi = leaves.length;
    while (lo < hi) {
      const mid = (lo + hi) >> 1;
      const r = leaves[mid].getBoundingClientRect();
      if (paged() ? r.right > left + 1 : r.bottom > 5) hi = mid;
      else lo = mid + 1;
    }
    const el = leaves[lo];
    if (!el) return {ratio:ratio()};
    if (el.localName === "img") {
      const rect = el.getBoundingClientRect();
      return {image:pictures.indexOf(el), ratio:ratio(),
        fraction:paged() ? 0 : -rect.top / Math.max(1,rect.height)};
    }
    const rects = Array.from(el.getClientRects());
    const height = rects.reduce((sum, r) => sum + r.height, 0);
    if (!height) return {ratio:ratio()};
    const y = paged() ? rects.reduce((sum, r) => sum + (r.right <= left + 1 ? r.height : 0), 0) : -rects[0].top;
    const spot = {i:+el.dataset.leafIndex, quote:el.textContent.trim().slice(0,32),
      fraction:y / height, ratio:ratio()};
    // In a very long paragraph use a character, not a page number, as the
    // precise reflow anchor. The fraction remains usable by older readers.
    if (y > 0 && el.childNodes.length === 1 && el.firstChild.nodeType === Node.TEXT_NODE) {
      const range = document.createRange();
      let a = 0, b = el.firstChild.length;
      while (a < b) {
        const mid = (a + b) >> 1;
        range.setStart(el.firstChild, mid);
        range.setEnd(el.firstChild, mid + 1);
        const r = range.getBoundingClientRect();
        if (paged() ? r.left >= left - 1 : r.bottom > 5) b = mid;
        else a = mid + 1;
      }
      if (a < el.firstChild.length) spot.offset = a;
    }
    return spot;
  }
  function resolve(s) {
    if (Number.isInteger(s.image)) return pictures[s.image];
    let el = blocks[s.i];
    if (s.quote && !el?.textContent.trim().startsWith(s.quote)) {
      el = blocks.find(b => b.textContent.trim().startsWith(s.quote)) || el;
    }
    return el;
  }
  function restore(s) {
    const el = resolve(s);
    const fraction = Number(s.fraction) || 0;
    let caret;
    if (Number.isInteger(s.offset) && s.offset >= 0 && el?.childNodes.length === 1 &&
        el.firstChild.nodeType === Node.TEXT_NODE && s.offset < el.firstChild.length) {
      const range = document.createRange();
      range.setStart(el.firstChild, s.offset);
      range.setEnd(el.firstChild, s.offset + 1);
      caret = range.getBoundingClientRect();
    }
    if (!paged()) {
      const r = el?.getBoundingClientRect();
      const y = r ? scrollY + (caret ? caret.top - 8 : r.top + r.height * fraction) : (s.ratio || 0) * (root.scrollHeight - innerHeight);
      window.scrollTo({top:y, behavior:"instant"});
      restoredY = scrollY;
      return;
    }
    let target = Math.round((s.ratio || 0) * last());
    if (destination?.isConnected) target = pageOf(destination);
    else if (caret) target = Math.floor(column(caret) / columns);
    else if (el) {
      const rects = Array.from(el.getClientRects());
      let offset = rects.reduce((sum, r) => sum + r.height, 0) * fraction;
      for (const r of rects) {
        target = Math.floor(column(r) / columns);
        if (offset < r.height - .5) break;
        offset -= r.height;
      }
    }
    show(target, false, destination);
  }
  function flush() {
    clearTimeout(timer);
    if (!pending || !window.frameElement) return;
    pending = false;
    api.save({spot:JSON.stringify(anchor), pct:Math.round(ratio() * 100)});
  }
  function show(target, user, focus) {
    const before = page;
    page = Math.max(0, Math.min(last(), target));
    const start = page * columns + 1;
    const end = Math.min(start + columns - 1, count);
    folio.textContent = (start === end ? start : start + "–" + end) + " / " + count;
    moving = smooth && user && Math.abs(before - page) === 1;
    pages.scrollTo({left:page * step, top:0, behavior:moving ? "smooth" : "instant"});
    if (user) {
      destination = focus;
      api.interact();
      api.hideTools?.();
      anchor = current();
      pending = true;
      clearTimeout(timer);
      timer = setTimeout(flush, 190);
    }
    refresh(focus);
  }
  function measure() {
    if (!paged() || !pages.clientWidth) return;
    columns = mode === "spread" && innerWidth >= 680 ? 2 : 1;
    root.classList.toggle("spread",columns===2);
    // Integer column widths prevent cumulative subpixel drift on long articles.
    const width = Math.floor(pages.getBoundingClientRect().width / columns) * columns;
    flow.style.width = width + "px";
    const gap = parseFloat(getComputedStyle(flow).columnGap);
    step = width + gap;
    count = Math.max(1, Math.round((flow.scrollWidth + gap) * columns / step));
    if (count === 2 && columns === 2 && article.getBoundingClientRect().right <= flow.getBoundingClientRect().left + step / 2) count = 1;
    pages.style.setProperty("--extent", (last() * step + pages.clientWidth) + "px");
    restore(anchor);
  }
  function queueMeasure() {
    if (!paged() || reflowFrame) return;
    reflowFrame = requestAnimationFrame(() => { reflowFrame = 0; measure(); });
  }
  window.setReadMode = (next, animated = smooth) => {
    smooth = !!animated;
    if (!["page","spread"].includes(next)) next = "scroll";
    if (mode === next) return;
    flush();
    const first = !mode;
    if (mode === "scroll" && scrollY !== restoredY) {
      // A quick mode switch can precede the shared reader's delayed scroll save.
      window.commit();
      anchor = current();
      destination = null;
    }
    mode = next;
    root.dataset.readMode = mode;
    root.classList.toggle("paged", paged());
    if (!paged()) root.classList.remove("spread");
    folio.hidden = !paged();
    if (paged()) {
      window.scrollTo(0,0);
      measure();
    } else if (first) window.restoreSpot(JSON.stringify(initial));
    else {
      flow.style.removeProperty("width");
      pages.scrollLeft = 0;
      restore(anchor);
      refresh();
    }
  };
  window.addEventListener("resize", queueMeasure);
  window.addEventListener("scroll", () => {
    if (!paged() && scrollY !== restoredY) restoredY = undefined;
  }, {passive:true});
  document.fonts.addEventListener("loadingdone", queueMeasure);
  flow.addEventListener("load", queueMeasure, true);
  flow.addEventListener("toggle", queueMeasure, true);
  new MutationObserver(queueMeasure).observe(root, {attributes:true, attributeFilter:["style"]});
  new MutationObserver(queueMeasure).observe(flow, {childList:true, subtree:true, attributes:true, attributeFilter:["style"]});
  document.addEventListener("visibilitychange", () => { if (document.hidden) flush(); });
  // Native scrollIntoView from the shared outline and footnotes may land
  // between columns. Align in the direction of that jump.
  pages.addEventListener("scroll", () => {
    if (!paged()) return;
    const x = pages.scrollLeft / step;
    if (!moving && Math.abs(x - page) > .001) show(x > page ? Math.ceil(x) : Math.floor(x), true);
  });
  pages.addEventListener("scrollend", () => {
    moving = false;
    if (paged() && Math.abs(pages.scrollLeft - page * step) > 1) show(page, false);
  });

  const controls = "a,button,input,textarea,select,summary,mark,sup,img,table,pre,.formula,[contenteditable]";
  function blocked(e) {
    return e.defaultPrevented || e.ctrlKey || e.altKey || e.metaKey || e.isComposing ||
      e.target.shadowRoot || e.target.closest?.("input,textarea,select,button,[contenteditable]") ||
      window.outlineOpen();
  }
  function turn(direction) {
    if (paged()) show(page + direction, true);
    else window.scrollBy({top:direction * Math.max(1, innerHeight - 75), behavior:smooth ? "smooth" : "instant"});
  }
  document.addEventListener("keydown", e => {
    if (blocked(e) || (e.shiftKey && e.key !== " ")) return;
    const key = e.key;
    if (!paged() && !["ArrowLeft","ArrowRight","PageUp","PageDown"," "].includes(key)) return;
    if (["ArrowLeft","ArrowUp","PageUp"].includes(key)) turn(-1);
    else if (["ArrowRight","ArrowDown","PageDown"," "].includes(key)) turn(e.shiftKey ? -1 : 1);
    else if (key === "Home" || key === "End") show(key === "Home" ? 0 : last(), true);
    else return;
    e.preventDefault();
  });
  let wheelAt = 0, wheelDir = 0, distance = 0, scrollTarget = 0, scrollAt = -Infinity;
  document.addEventListener("wheel", e => {
    if (blocked(e)) return;
    const box = e.target.closest?.("pre,table,.formula,mjx-container");
    if (box && (Math.abs(e.deltaX) > Math.abs(e.deltaY) ? box.scrollWidth > box.clientWidth :
        e.deltaY < 0 ? box.scrollTop > 0 : box.scrollTop + box.clientHeight < box.scrollHeight - 1)) return;
    const delta = Math.abs(e.deltaX) > Math.abs(e.deltaY) ? e.deltaX : e.deltaY;
    if (!delta || e.shiftKey) return;
    if (!paged()) {
      if (!smooth || !e.deltaY || Math.abs(e.deltaX) > Math.abs(e.deltaY)) return;
      e.preventDefault();
      const now = performance.now();
      if (now - scrollAt > 160 || (scrollTarget - scrollY) * e.deltaY < 0) scrollTarget = scrollY;
      scrollAt = now;
      const amount = e.deltaY * (e.deltaMode === 1 ? 32 : e.deltaMode === 2 ? innerHeight : 1);
      scrollTarget = Math.max(0, Math.min(root.scrollHeight - innerHeight, scrollTarget + amount));
      window.scrollTo({top:scrollTarget, behavior:"smooth"});
      return;
    }
    e.preventDefault();
    const now = performance.now(), dir = Math.sign(delta);
    if (dir !== wheelDir || now - wheelAt > 155 || (Math.abs(delta) >= 80 && now - wheelAt > 65)) distance = 0;
    wheelAt = now;
    wheelDir = dir;
    distance += Math.abs(delta) * (e.deltaMode ? 24 : 1);
    if (distance >= 24) { distance = -Infinity; turn(dir); }
  }, {passive:false});
  let down;
  document.addEventListener("pointerdown", e => {
    down = paged() && !blocked(e) && e.button === 0 && getSelection().isCollapsed &&
      !e.target.closest(controls) ? {x:e.clientX, y:e.clientY, touch:e.pointerType === "touch"} : null;
  });
  document.addEventListener("pointerup", e => {
    if (!down?.touch || !paged() || !getSelection().isCollapsed) return;
    const dx = e.clientX - down.x;
    if (Math.abs(dx) > 45 && Math.abs(dx) > Math.abs(e.clientY - down.y)) {
      down = null;
      turn(dx < 0 ? 1 : -1);
    }
  });
  document.addEventListener("click", e => {
    if (!down || !paged() || blocked(e) || !getSelection().isCollapsed || e.target.closest(controls) ||
        Math.hypot(e.clientX - down.x, e.clientY - down.y) > 5) return;
    if (e.clientX < innerWidth * .23) turn(-1);
    else if (e.clientX > innerWidth * .77) turn(1);
  });
  window.setReadMode(api.readMode, api.smooth);
  return {paged, current, flush, pageOf, index:() => page, jump:el => {
    if (reflowFrame) { cancelAnimationFrame(reflowFrame); reflowFrame = 0; measure(); }
    show(pageOf(el), true, el);
  }};
}
