// CHROMIUM_PATH=/usr/bin/chromium LEAF_SCREENSHOT=/tmp/leaf.png node tests/desktop.cjs
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const path = require("node:path");
const { csp } = require("../tauri.conf.json").app.security;

function library() {
  const rows = [
    ["沿着河流，走进一座城","从渡口到旧书店，清晨的河岸藏着这座城市最早醒来的人。","城市漫步","随笔,江南","河岸手记"],
    ["山色与潮汐之间","两张照片，记录海边小镇从日出到落潮的光线变化。","自然观察","摄影,海岸","山海志"],
    ["给书房留一扇朝北的窗","一间小书房的改造笔记，谈谈光线、桌椅和随手可取的书。","生活美学","设计","日用之美"],
    ["在旧地图上寻找消失的街巷","把百年前的水系图叠在今天的街道上，重新认识熟悉的路口。","城市漫步","地图,江南","地方志"],
    ["一棵树的四季来信","从第一片新叶开始，记下一棵榉树与鸟群共同度过的春夏秋冬。","自然观察","物候","林间笔记"],
    ["重读一本做满批注的书","隔了十年再翻开旧书，页边的问号带来一场意外的对话。","阅读笔记","随笔","纸上时光"],
    ["铅字落在纸上的声音","走进街角的活字印刷坊，看一张书票从排版到上墨。","生活美学","设计,手艺","造物记"],
    ["春天的第一班慢车","沿着油菜花田驶向山里，在每一站记下一个地名。","旅行","随笔","途中"]
  ];
  const items = rows.map(([title,preview,cat,tag,source],i)=>({
    id:String(i+1),meta:{title,preview,source},prefs:{cat,tag},body:"<p>"+preview+"</p>"
  }));
  items[0].body = `
    <p>天刚蒙蒙亮，我从城南的渡口出发。河面上还浮着一层薄雾，对岸的屋顶只露出一道深灰色的轮廓。一艘小船从桥洞里钻出来，把水里的街灯揉成了碎金。</p>
    <p>我在这里住了七年，却从来没有沿着这条河完整地走过一次。平时赶路，总是从一座桥上穿过去，匆匆看一眼水面。今天没有约定的时间，也没有非去不可的地方。</p>
    <h2>渡口的早晨</h2>
    <p>石阶上已经坐着几位老人。有人提着竹篮等船，有人把收音机放在膝头，听一段断断续续的评弹。卖早点的阿姨揭开蒸笼，白汽一下子遮住了她身后的半扇窗。</p>
    <p>渡船每天六点开第一班。船夫说，从前对岸还没有那座新桥的时候，早上排队的人要一直站到巷子口。如今船小了，来往的多是熟客，连谁在哪一站下船他都记得。</p>
    <blockquote>沿河走路的时候，认路靠的是桥。过一座桥，街道的声音就换了一种。</blockquote>
    <h2>桥下的旧书店</h2>
    <p>沿着青石板路再往北走，河道拐了个弯。桥边有家旧书店，门口支着两张矮桌，最上面是一本摊开的地方志。书页发黄，夹缝里压着一张褪色的车票。</p>
    <p>店主递来一幅手绘地图。图上用蓝墨水标了十几条支流，有的地方如今已经成了马路。我用指尖沿着其中一条细线走，竟然走到了自己家门口。</p>
    <h2>河流的另一边</h2>
    <p>回程我坐了一次渡船。短短几分钟，刚才走过的街巷在眼前缓缓展开。书店的窗子、早点铺的棚子和一排晾晒的白衬衫，挨得比想象中近得多。</p>
    <p>靠岸时雾已经散了。我把地图折好，放进外套口袋，决定下次从另一头走回来。</p>`;
  items[1].body += '<img src="i1" alt="晨光"><img src="i2" alt="潮水">';
  items[2].body += '<img src="i1" alt="书房">';
  Object.assign(items[1].prefs,{star:true,pct:36});
  items[3].prefs.done = true;
  items[4].prefs.pct = 72;
  items[5].prefs.star = true;
  return items;
}

async function setup(page,errors) {
  const items = library(), saved = [];
  page.setDefaultTimeout(4500);
  page.on("pageerror",e=>errors.push(e.message));
  page.on("dialog",async d=>{ errors.push(d.message()); await d.dismiss(); });
  page.on("console",m=>{ if (m.type()==="error") errors.push(m.text()); });
  await page.route("**/*",route=>{
    const url = new URL(route.request().url());
    assert.equal(url.origin,"http://tauri.localhost");
    return route.fulfill({path:path.join(__dirname,"../ui",path.basename(url.pathname)||"index.html"),
      headers:{"Content-Security-Policy":csp}});
  });
  await page.exposeFunction("bridge",(name,{action,data})=>{
    assert.equal(name,"request");
    if (action==="list") return data.trash ? [] : items.map(({id,meta,prefs})=>({
      id,...meta,...prefs,marks:0
    })).filter(a=>JSON.stringify(a).includes(data.query));
    const item = items.find(a=>a.id===data.id);
    if (action==="get") return item;
    if (action==="save") { Object.assign(item.prefs,data.patch); return null; }
    if (action==="image_save") { saved.push(data); return true; }
    errors.push(action);
    throw Error(action);
  });
  await page.addInitScript(()=>{
    async function invoke(name,data) {
      if (name!=="image") return window.bridge(name,data);
      // Match Tauri's binary response. Large images also exercise panning at 2x.
      const canvas = document.createElement("canvas");
      canvas.width = 1600;
      canvas.height = 1000;
      const ctx = canvas.getContext("2d");
      ctx.fillStyle = data.name==="i1" ? "#e5ad76" : "#387a96";
      ctx.fillRect(0,0,canvas.width,canvas.height);
      const blob = await new Promise(resolve=>canvas.toBlob(resolve));
      return blob.arrayBuffer();
    }
    let maximized = false;
    window.calls = [];
    const win = {
      minimize:async()=>window.calls.push("minimize"),
      close:async()=>window.calls.push("close"),
      isMaximized:async()=>maximized,
      toggleMaximize:async()=>{
        maximized = !maximized;
        window.dispatchEvent(new Event("resize"));
      }
    };
    window.__TAURI__ = {core:{invoke},window:{getCurrentWindow:()=>win}};
  });
  const frame = page.frameLocator("iframe");
  const title = i=>items[i].meta.title;
  const ready = async i=>{
    await frame.locator("#headline").filter({hasText:title(i)}).waitFor();
    await page.locator("#actions").waitFor();
  };
  const open = async i=>{
    await page.locator(".item").filter({hasText:title(i)}).click();
    await ready(i);
  };
  const reload = async i=>{ await page.reload(); await ready(i); };
  await page.goto("http://tauri.localhost/");
  await ready(0);
  return {page,frame,items,title,ready,open,reload,saved,click:s=>page.locator(s).click()};
}

async function drag(page,locator,dx,dy=0) {
  const box = await locator.boundingBox();
  assert.ok(box && box.width && box.height,"missing drag target: "+locator);
  const x = Math.round(box.x+box.width/2), y = Math.round(box.y+box.height/2);
  await page.mouse.move(x,y);
  await page.mouse.down();
  await page.mouse.move(x+dx,y+dy,{steps:12});
  await page.mouse.up();
}

async function columns({page,frame,click,reload}) {
  const nav = page.locator("#navGrip"), list = page.locator("#listGrip");
  const widths = ()=>page.locator("#navigation,#library").evaluateAll(nodes=>nodes.map(n=>n.offsetWidth));
  const [a,b] = await widths();
  assert.ok(a>0 && b>0 && await frame.locator("html").evaluate(e=>e.scrollHeight>e.clientHeight));
  if (process.env.LEAF_SCREENSHOT) {
    await page.evaluate(()=>document.fonts.ready);
    await frame.locator("html").evaluate(e=>e.ownerDocument.fonts.ready);
    await page.screenshot({path:process.env.LEAF_SCREENSHOT,animations:"disabled"});
  }
  await drag(page,nav,50);
  assert.deepEqual(await widths(),[a+50,b]);
  await drag(page,list,90);
  assert.deepEqual(await widths(),[a+50,b+90]);
  assert.equal(await page.locator("body.resizing").count(),0);
  await nav.press("ArrowLeft");
  await list.press("ArrowRight");
  await reload(0);
  assert.deepEqual(await widths(),[a+38,b+102]);
  await drag(page,nav,-230);
  assert.equal((await widths())[0],184);
  await nav.dblclick();
  assert.deepEqual(await widths(),[a,b+102]);
  await drag(page,list,400);
  assert.equal((await widths())[1],Number(await list.getAttribute("aria-valuemax")));
  await page.setViewportSize({width:860,height:570});
  await page.waitForFunction(()=>document.querySelector("iframe").clientWidth>=350);
  await page.setViewportSize({width:1440,height:900});
  await click("#preferences");
  await click("#resetColumns");
  await click("#back");
  await reload(0);
  assert.deepEqual(await widths(),[a,b]);
}

async function cards({page,items,click,open,reload}) {
  await drag(page,page.locator("#listGrip"),200);
  await click("#view");
  await page.locator("#list.cards").waitFor();
  assert.equal(await page.locator("#view").getAttribute("aria-label"),"切换为列表");
  const rows = page.locator(".item");
  assert.equal((await rows.nth(0).boundingBox()).y,(await rows.nth(1).boundingBox()).y);
  await open(1);
  await reload(1);
  assert.equal(await page.locator(".cards .active .desc").textContent(),items[1].meta.preview);
  await page.locator("#facetQuery").fill("自然");
  assert.equal(await page.locator("#categories button").count(),1);
  assert.equal(await page.locator("#tags button").count(),0);
  await click("#categories button");
  assert.equal(await rows.count(),2);
  await click("#preferences");
  assert.equal(await page.locator("#shelfView").inputValue(),"cards");
  await page.locator("#shelfView").selectOption("list");
  await click("#back");
  assert.equal(await page.locator("#list.cards").count(),0);
  assert.equal(await rows.count(),2);
}

async function singleReader({page,title,open,reload,click}) {
  await open(1);
  await open(3);
  assert.equal(await page.locator("#tabs,.tab,#reopen,#restoreTabs").count(),0);
  assert.equal(await page.locator("#brand").textContent(),"");
  assert.equal(await page.locator("footer #vault,footer #backup").count(),0);
  await reload(3);
  assert.equal(await page.locator("iframe").count(),1);
  assert.equal(await page.locator("#currentTitle").textContent(),title(3));
  await click("#preferences");
  await click("[data-page=toolbar]");
  await page.locator("#toolList input").first().uncheck();
  await page.locator("#toolList .setting").first().getByText("下移").click();
  await click("[data-page=keys]");
  await page.getByTitle("更改添加文章快捷键").click();
  await page.keyboard.press("Control+u");
  await click("#back");
  await reload(3);
  assert.equal(await page.locator("#star").isVisible(),false);
  assert.equal(await page.locator("#actions button").first().getAttribute("id"),"done");
  await page.keyboard.press("Control+u");
  await page.locator("#addBox").waitFor();
}

async function largeShelf({page,items,reload,click,ready,title}) {
  while (items.length < 659) {
    const id = String(items.length+1);
    items.push({id,meta:{title:"书架文章 "+id},prefs:{},body:"<p>长列表定位</p>"});
  }
  await reload(0);
  const rows = page.locator("#list .item");
  assert.ok(await rows.count()<items.length,"only the first batch should be mounted");
  await click("#multi");
  await click("#selectAll");
  assert.equal(await page.locator("#selectedCount").innerText(),"659 篇");
  await click("#cancelMulti");
  await click("#commands");
  await page.locator("#commandQuery").fill(title(620));
  await page.keyboard.press("Enter");
  await ready(620);
  async function checkLocation() {
    assert.equal(await page.locator(".item.active").getAttribute("data-id"),items[620].id);
    assert.ok(await page.locator(".item.active").evaluate(row=>{
      const box=row.getBoundingClientRect(), viewport=row.parentNode.getBoundingClientRect();
      return box.top>=viewport.top-1 && box.bottom<=viewport.bottom+1;
    }));
  }
  await checkLocation();
  await reload(620);
  await checkLocation();
}

async function controls({page,frame,click}) {
  await click("#minimize");
  await click("#maximize");
  await page.locator('#maximize[aria-label="还原"]').waitFor();
  await click("#maximize");
  await page.locator('#maximize[aria-label="最大化"]').waitFor();
  await click("#preferences");
  await page.locator("#idle").selectOption("1500");
  await click("#back");
  await page.locator("#actions.idle").waitFor();
  await frame.locator("article p").first().hover();
  assert.equal(await page.locator("#actions.idle").count(),1);
  const rect = await page.locator("iframe").boundingBox();
  await page.mouse.move(rect.x+80,rect.y+12);
  await page.locator("#actions:not(.idle)").waitFor();
  await page.mouse.move(rect.x+80,rect.y+200);
  await page.mouse.wheel(0,240);
  await page.locator("#actions.idle").waitFor();
  await click("#quit");
  await page.waitForFunction(()=>window.calls.includes("close"));
  assert.deepEqual(await page.evaluate(()=>window.calls),["minimize","close"]);
}

async function settings({page,frame,click,reload}) {
  const style = el=>[el.style.backgroundColor,el.style.fontFamily,
    el.style.getPropertyValue("--para"),el.style.getPropertyValue("--letter")];
  const root = frame.locator("html");
  const defaults = await root.evaluate(style);
  await page.keyboard.press("Control+,");
  await page.locator("#general").waitFor();
  await page.locator("#idle").selectOption("0");
  await click("[data-page=keys]");
  await page.locator("#keys").getByText("Ctrl+Shift+M",{exact:true}).waitFor();
  await click("[data-page=storage]");
  await click("#backup");
  await page.locator("#backupBox").waitFor();
  await page.keyboard.press("Escape");
  await click("#back");
  await click("#typeset");
  await page.locator("#font").selectOption("custom");
  await page.locator("#family").fill("宋体");
  await page.locator("#para").press("ArrowRight");
  await page.locator("#letter").press("End");
  await click('[data-paper="#f6f1e5"]');
  const changed = await root.evaluate(style);
  assert.deepEqual(changed.slice(2),["1.15em","0.2em"]);
  assert.match(changed[1],/宋体/);
  assert.equal(changed[0],"rgb(246, 241, 229)");
  assert.deepEqual((await page.locator("#specimen").evaluate(style)).slice(0,2),changed.slice(0,2));
  await reload(0);
  assert.deepEqual(await root.evaluate(style),changed);
  await click("#typeset");
  await click("#defaults");
  assert.deepEqual(await root.evaluate(style),defaults);
  assert.equal(await page.locator("#customRow").isVisible(),false);
  await click("[data-page=general]");
  assert.equal(await page.locator("#idle").inputValue(),"0");
  await page.locator("#resume").uncheck();
  await page.reload();
  await page.locator(".item").first().waitFor();
  await page.locator("#welcome").waitFor();
  assert.equal(await page.locator(".tab").count(),0);
}

async function gallery({page,frame,open,click,saved}) {
  await open(1);
  const pics = frame.locator("article img[src]");
  await pics.nth(1).waitFor();
  await pics.first().click();
  const photo = page.locator("#photo");
  await photo.waitFor();
  const zoom = async value=>assert.equal(await page.locator("#zoomReset").textContent(),value);
  assert.equal(await page.locator("#photoIndex").textContent(),"1 / 2");
  await photo.dblclick();
  await zoom("200%");
  await drag(page,photo,80,45);
  assert.deepEqual(await photo.evaluate(el=>{
    const m = new DOMMatrix(getComputedStyle(el).transform);
    return [m.e,m.f];
  }),[80,45]);
  await page.keyboard.press("ArrowLeft");
  await zoom("100%");
  assert.equal(await photo.getAttribute("alt"),"潮水");
  await click("#savePhoto");
  assert.deepEqual(saved,[{id:"2",name:"i2"}]);
  await click("#nextPhoto");
  assert.equal(await photo.getAttribute("alt"),"晨光");
  await click("#zoomIn");
  await zoom("125%");
  await click("#zoomReset");
  await photo.hover();
  await page.mouse.wheel(0,-120);
  await page.getByText("115%",{exact:true}).waitFor();
  await page.keyboard.press("Escape");
  await page.locator("#photo[src]").waitFor({state:"detached"});
  await open(2);
  await pics.first().click();
  await photo.waitFor();
  assert.equal(await page.locator("#prevPhoto:visible,#nextPhoto:visible").count(),0);
  await click("#closePhoto");
  await page.locator("#lightbox").waitFor({state:"hidden"});
}

(async()=>{
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH});
  try {
    for (const test of [columns,cards,singleReader,largeShelf,settings,gallery,controls]) {
      const page = await browser.newPage({viewport:{width:1440,height:900}});
      const errors = [];
      try {
        await test(await setup(page,errors));
        assert.deepEqual(errors,[]);
        console.log(test.name,"passed");
      } catch (e) {
        console.error(test.name,e,errors,await page.locator("#status").textContent().catch(()=>""));
        process.exitCode = 1;
      } finally { await page.close(); }
    }
  } finally { await browser.close(); }
})().catch(e=>{ console.error(e); process.exitCode=1; });
