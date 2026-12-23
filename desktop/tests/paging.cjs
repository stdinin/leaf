// CHROMIUM_PATH=/tmp/chromium node tests/paging.cjs
// Add test names (e.g. imageFromScroll textFromScroll) to run a subset.
"use strict";
const {chromium} = require("playwright");
const assert = require("node:assert/strict");
const path = require("node:path");
const {setTimeout: delay} = require("node:timers/promises");
const {csp} = require("../tauri.conf.json").app.security;

const wide = {width:1440,height:860}, narrow = {width:860,height:570};
const sentence = "沿着旧河道走到石桥边，停下脚步听一听远处的钟声。";
const chapters = Array.from({length:10},(_,i) =>
  `<h2 id="c${i}">河岸第${i}节</h2>` + Array.from({length:8},(_,j) =>
    `<p id="p${i}-${j}">渡口${i}号第${j}站。${sentence.repeat(3)}</p>`).join("")).join("");
const longText = '<p id="long">' + Array.from({length:700},(_,i)=>i+sentence).join("") + "</p>";
const album = '<p>河流全景</p><img src="i1" alt="长卷"><p id="after">长卷结束</p>' + chapters;

async function setup(context,body,errors) {
  const items = [body,"<p>只有一页。</p>"].map((html,i)=>({
    id:String(i+1),meta:{title:i ? "短篇" : "河岸长篇"},body:html,prefs:{}
  }));
  const prefs = items[0].prefs;
  context.setDefaultTimeout(4000);
  await context.route("**/*",route=>{
    const url = new URL(route.request().url());
    if (url.origin!=="http://tauri.localhost") {
      errors.push(url.href);
      return route.abort();
    }
    return route.fulfill({path:path.join(__dirname,"../ui",path.basename(url.pathname)||"index.html"),
      headers:{"Content-Security-Policy":csp}});
  });
  await context.exposeFunction("bridge",(name,{action,data})=>{
    assert.equal(name,"request");
    if (action==="list") return data.trash ? [] : items.map(({id,meta,prefs})=>({
      id,...meta,...prefs,marks:JSON.parse(prefs.marks||"[]").length
    }));
    const item = items.find(a=>a.id===data.id);
    if (action==="get") return item;
    if (action==="save") {
      Object.assign(item.prefs,data.patch);
      return null;
    }
    errors.push(action);
    throw Error(action);
  });
  await context.addInitScript(()=>{
    async function invoke(name,data) {
      if (name!=="image") return window.bridge(name,data);
      const canvas = document.createElement("canvas");
      canvas.width = 360;
      canvas.height = 5400;
      canvas.getContext("2d").fillRect(0,0,360,5400);
      const blob = await new Promise(resolve=>canvas.toBlob(resolve));
      return blob.arrayBuffer();
    }
    const win = {isMaximized:async()=>false,close:async()=>{ window.didClose=true; }};
    window.__TAURI__ = {core:{invoke},window:{getCurrentWindow:()=>win}};
  });
  let page;
  const ui = s=>page.locator(s);
  const doc = s=>page.frameLocator("iframe").locator(s);
  const settle = ()=>doc("html").evaluate(async el=>{
    const w = el.ownerDocument.defaultView;
    await w.document.fonts.ready;
    await new Promise(resolve=>w.requestAnimationFrame(()=>w.requestAnimationFrame(()=>resolve())));
  });
  async function ready(i) {
    await doc("#headline").filter({hasText:items[i].meta.title}).waitFor();
    await ui("#actions:not([hidden])").waitFor();
    if (items[i].body===album) await doc("img[src]").evaluate(el=>el.decode());
    await settle();
    assert.equal(await ui("iframe").count(),1);
    assert.equal(await ui(".tab").count(),0);
  }
  async function start(i=0) {
    page = await context.newPage();
    page.on("pageerror",e=>errors.push(e.message));
    page.on("console",m=>{if (m.type()==="error") errors.push(m.text());});
    page.on("dialog",async d=>{errors.push(d.message()); await d.dismiss();});
    await page.goto("http://tauri.localhost/");
    await ready(i);
  }
  async function restart(i=0) {
    // Exercise the actual close/flush path. Only localStorage and IPC data survive.
    await ui("#quit").click();
    await page.waitForFunction(()=>window.didClose);
    await page.close();
    await start(i);
  }
  async function open(i) {
    await ui(".item").filter({hasText:items[i].meta.title}).click();
    await ready(i);
  }
  async function mode(value,smooth=false,idle="0") {
    await page.keyboard.press("Control+,");
    await ui("#general").waitFor();
    await ui("#idle").selectOption(idle);
    await ui("#smooth").setChecked(smooth);
    await ui("#readMode").selectOption(value);
    await ui("#back").click();
    await settle();
    assert.equal(await doc("html").getAttribute("data-read-mode"),value);
    assert.equal(await doc("#folio").isVisible(),value!=="scroll");
  }
  async function key(key) {
    await ui("iframe").focus();
    await page.keyboard.press(key);
    await settle();
  }
  async function pointer(x=.5,y=.5) {
    const box = await ui("iframe").boundingBox();
    await page.mouse.move(box.x+box.width*x,box.y+box.height*y);
  }
  async function wheel(dy) {
    await pointer();
    await page.mouse.wheel(0,dy);
  }
  async function edge(x) {
    await pointer(x);
    await page.mouse.down();
    await page.mouse.up();
  }
  async function resize(size) {
    await page.setViewportSize(size);
    await settle();
  }
  const folio = ()=>doc("#folio").textContent();
  async function saved(predicate) {
    for (let i=0;i<80;i++) {
      if (prefs.spot && predicate(prefs)) return JSON.parse(prefs.spot);
      await delay(30);
    }
    assert.fail("Expected progress save, got "+JSON.stringify(prefs));
  }
  await start();
  return {ui,doc,mode,key,pointer,wheel,edge,resize,open,restart,folio,settle,prefs,saved};
}

// Off-screen columns are still "visible" to Playwright. Check the actual
// clipping rectangle without locator.click()/scrollIntoView moving the reader.
async function inView(locator,offset) {
  const result = await locator.evaluate((el,offset)=>{
    const d = el.ownerDocument, w = d.defaultView;
    const box = d.documentElement.classList.contains("paged") ?
      d.querySelector("#pages").getBoundingClientRect() : {left:0,right:w.innerWidth,top:0,bottom:w.innerHeight};
    let target = el;
    if (offset!==undefined) {
      target = d.createRange();
      target.setStart(el.firstChild,offset);
      target.setEnd(el.firstChild,offset+1);
    }
    const rects = Array.from(target.getClientRects());
    const visible = rects.some(r=>r.width>0 && r.height>0 && r.left>=box.left-1 &&
      r.right<=box.right+1 && r.top>=box.top-1 && r.bottom<=box.bottom+1);
    return {visible,rect:rects[0]?.toJSON(),box,folio:d.querySelector("#folio").textContent};
  },offset);
  assert.ok(result.visible,`${locator} @ ${offset??""} outside reader: ${JSON.stringify(result)}`);
}

async function single({ui,doc,mode,key,pointer,wheel,folio,saved}) {
  await mode("page",false,"5000");
  const total = Number((await folio()).split(" / ")[1]);
  assert.ok(total>8);
  assert.equal(await folio(),"1 / "+total);
  await key("ArrowLeft");
  assert.equal(await folio(),"1 / "+total);
  await pointer(.5,.02);
  await ui("#actions:not(.idle)").waitFor();
  await wheel(120);
  await doc("#folio").filter({hasText:/^2 \/ /}).waitFor();
  await ui("#actions.idle").waitFor({timeout:1000});
  await pointer(.45,.4);
  assert.equal(await ui("#actions.idle").count(),1);
  await pointer(.5,.02);
  await ui("#actions:not(.idle)").waitFor();
  await key("PageDown");
  assert.equal(await folio(),"3 / "+total);
  const pct = Math.round(200/(total-1));
  await saved(p=>p.pct===pct);
  await ui(`.item.active [role=progressbar][aria-valuenow="${pct}"]`).waitFor();
  assert.doesNotMatch(await ui(".item.active").innerText(),/\d+%/);
  await key("Shift+Space");
  assert.equal(await folio(),"2 / "+total);
  await key("End");
  await key("ArrowRight");
  assert.equal(await folio(),total+" / "+total);
  await inView(doc("#ref-p9-7"));
  await saved(p=>p.pct===100);
  await key("Home");
  await saved(p=>p.pct===0);
  await inView(doc("#headline"));
}

async function spread({ui,doc,mode,key,open,restart,folio,prefs}) {
  await mode("spread");
  const first = await folio();
  assert.match(first,/^1–2 \/ /);
  await key("Space");
  assert.match(await folio(),/^3–4 \/ /);
  assert.equal(await ui("#actions.idle").count(),0);
  await key("PageUp");
  assert.equal(await folio(),first);
  await key("End");
  const end = await folio();
  await inView(doc("#ref-p9-7"));
  await open(1);
  assert.equal(prefs.pct,100);
  assert.equal(await folio(),"1 / 1");
  await restart(1);
  assert.equal(await folio(),"1 / 1");
  await open(0);
  assert.equal(await folio(),end);
  await inView(doc("#ref-p9-7"));
}

async function reflow({doc,mode,key,resize,restart,folio,saved}) {
  await mode("page");
  for (let i=0;i<7;i++) await key("PageDown");
  const before = await folio();
  assert.match(before,/^8 \/ /);
  const total = Number(before.split(" / ")[1]);
  const {offset} = await saved(p=>p.pct===Math.round(700/(total-1)));
  assert.ok(Number.isInteger(offset) && offset>0,"expected a saved character within the paragraph");
  const check = ()=>inView(doc("#ref-long"),offset);
  await check();
  await mode("spread");
  assert.match(await folio(),/^\d+–\d+ \/ /);
  await check();
  await resize(narrow);
  assert.match(await folio(),/^\d+ \/ /,"narrow spread should fall back to one column");
  assert.equal(await doc("html").getAttribute("data-read-mode"),"spread");
  await check();
  await resize(wide);
  assert.match(await folio(),/^\d+–\d+ \/ /,"wide spread should restore both columns");
  await check();
  await restart();
  assert.equal(await doc("html").getAttribute("data-read-mode"),"spread");
  await check();
  await mode("scroll");
  await check();
  await mode("page");
  await check();
  assert.equal(await folio(),before);
}

async function smoothScroll({ui,doc,mode,wheel,saved,restart}) {
  await mode("scroll",true);
  await doc("html").evaluate(el=>{
    const w = el.ownerDocument.defaultView;
    w.samples = [];
    w.addEventListener("scroll",()=>w.samples.push(w.scrollY));
  });
  await wheel(640);
  await saved(p=>p.pct>0);
  const samples = await doc("html").evaluate(el=>el.ownerDocument.defaultView.samples);
  assert.ok(samples.some(y=>y>0 && y<640),"no intermediate scroll frame");
  assert.ok(Math.abs(samples.at(-1)-640)<=1);
  await restart();
  assert.ok(await ui("#smooth").isChecked());
  assert.ok(Math.abs(await doc("html").evaluate(el=>el.scrollTop)-640)<=1);
}

async function outlineAndMark({ui,doc,mode,key,settle,restart}) {
  await mode("page");
  await ui("#outline").click();
  await ui("#entries").getByText("河岸第6节",{exact:true}).click();
  await ui("#entries .current").getByText("河岸第6节",{exact:true}).waitFor();
  await inView(doc("#ref-c6"));
  await ui("#hideSide").click();
  await settle();
  await inView(doc("#ref-c6"));
  await doc("#ref-c6").evaluate(el=>{
    const range = el.ownerDocument.createRange();
    range.selectNodeContents(el);
    el.ownerDocument.getSelection().addRange(range);
  });
  await doc("aside").getByText("划线",{exact:true}).click();
  await inView(doc("mark[data-leaf]"));
  await key("Home");
  await restart();
  await mode("spread");
  await ui("#notes").click();
  await ui("#entries blockquote").filter({hasText:"河岸第6节"}).click();
  await ui("#entries .current blockquote").waitFor();
  await inView(doc("mark[data-leaf]"));
  await ui("#hideSide").click();
  await settle();
  await inView(doc("mark[data-leaf]"));
}

async function smoothTurn({doc,mode,edge,folio,restart}) {
  await mode("page",true);
  await doc("#pages").evaluate(el=>{
    const xs = [];
    el.addEventListener("scroll",()=>xs.push(el.scrollLeft));
    el.addEventListener("scrollend",()=>{ el.dataset.samples=JSON.stringify(xs); },{once:true});
  });
  await edge(.93);
  const xs = JSON.parse(await doc("#pages[data-samples]").getAttribute("data-samples"));
  assert.ok(xs.some(x=>x>0 && x<xs.at(-1)),"no intermediate turn frame");
  const second = await folio();
  assert.match(second,/^2 \/ /);
  await restart();
  assert.equal(await folio(),second);
  await mode("page",false);
  await edge(.07);
  assert.match(await folio(),/^1 \/ /);
  assert.equal(await doc("#pages").evaluate(el=>el.scrollLeft),0);
}

async function toImage({doc,mode,wheel,saved,folio}) {
  await mode("scroll");
  await wheel(2400);
  await saved(p=>p.pct>0);
  const top = await doc("img").evaluate(el=>el.getBoundingClientRect().top);
  assert.ok(top < -1500 && top > -3500,"expected middle of tall image");
  await mode("page");
  await inView(doc("img"));
  return {top,before:await folio()};
}

async function imageFromScroll(reader) {
  const {before} = await toImage(reader);
  await reader.restart();
  assert.equal(await reader.folio(),before,"image position after restart: "+reader.prefs.spot);
  await inView(reader.doc("img"));
}

async function imageRoundTrip(reader) {
  const {top} = await toImage(reader);
  await reader.mode("scroll");
  const after = await reader.doc("img").evaluate(el=>el.getBoundingClientRect().top);
  assert.ok(Math.abs(top-after)<40,`image top moved from ${top} to ${after} after mode round trip`);
}

async function textFromScroll({doc,mode,wheel,saved,folio,restart,prefs}) {
  await mode("scroll");
  const dy = await doc("html").evaluate(el=>Math.round(el.scrollHeight*.58));
  await wheel(dy);
  await saved(p=>p.pct>50);
  await mode("spread");
  const before = await folio();
  assert.match(before,/^[1-9]\d+–\d+ \/ /);
  await restart();
  assert.equal(await folio(),before,"long paragraph after restart: "+prefs.spot);
}

async function tallImage({doc,mode,key,resize,restart,folio}) {
  assert.equal(await doc("img").evaluate(el=>el.naturalHeight),5400);
  await mode("page");
  await key("PageDown");
  await inView(doc("img"));
  const atImage = await folio();
  await restart();
  assert.equal(await folio(),atImage);
  await inView(doc("img"));
  await resize(narrow);
  await inView(doc("img"));
  await mode("spread");
  await inView(doc("img"));
  await resize(wide);
  await inView(doc("img"));
  await mode("page");
  await key("PageDown");
  await inView(doc("#ref-after"));
}

(async()=>{
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH});
  try {
    const tests = [[single,chapters],[spread,chapters],[reflow,longText],[smoothScroll,chapters],
      [outlineAndMark,chapters],[tallImage,album],[imageFromScroll,album],[imageRoundTrip,album],
      [textFromScroll,longText],[smoothTurn,chapters]];
    const names = process.argv.slice(2);
    for (const name of names) assert.ok(tests.some(([test])=>test.name===name),"Unknown test "+name);
    for (const [test,body] of tests) {
      if (names.length && !names.includes(test.name)) continue;
      const context = await browser.newContext({viewport:wide});
      const errors = [];
      try {
        await test(await setup(context,body,errors));
        assert.deepEqual(errors,[]);
        console.log(test.name,"passed");
      } catch (e) {
        const page = context.pages()[0];
        console.error(test.name,e,errors,await page?.locator("#status").textContent({timeout:500}).catch(()=>""));
        process.exitCode = 1;
      } finally { await context.close(); }
    }
  } finally { await browser.close(); }
})().catch(e=>{console.error(e); process.exitCode=1;});
