// CHROMIUM_PATH=/tmp/chromium node tests/collections.cjs
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const path = require("node:path");
const { csp } = require("../tauri.conf.json").app.security;

function library() {
  const paragraphs = "<p>经过田野，沿着山路一直往前走。</p>".repeat(45);
  const rows = [
    ["a","Delta 车站","旅行",0,[]],
    ["b","Alpha 河流","自然",35,[
      {text:"河岸的清晨",color:0,time:20},
      {id:"removed",deleted:true},
      {text:"桥下的旧书店",under:true,color:2,memo:"核对 [地图]",time:60},
      {text:"书签 · 河岸",bookmark:true,index:0,time:30}
    ]],
    ["c","Charlie 街巷","城市",5,[
      {text:"石板小路",manduId:"m1",time:10},
      {text:"老街的灯",color:2,memo:"夜景",time:50}
    ]],
    ["d","Bravo 海岸","",72,[{text:"傍晚的潮汐",color:1,time:40}]]
  ];
  return rows.map(([id,title,cat,pct,marks],i)=>({
    id, time:1700000000000-i*86400000, thumb:id==="b" ? "i2" : null, trash:false,
    meta:{title,source:"随笔",preview:title+"的故事"},
    prefs:{cat,pct,star:id==="b",done:id==="c",tag:"旧标签",marks:JSON.stringify(marks)},
    body:id==="b" ? "<p>河岸的清晨</p>"+paragraphs+"<p>桥下的旧书店</p>"+paragraphs :
      "<p>"+title+"</p>"+marks.map(m=>"<p>"+m.text+"</p>").join("")+paragraphs
  }));
}

async function setup(page,errors) {
  const items = library(), batches = [];
  const title = a=>a.prefs.name || a.meta.title;
  const marks = a=>JSON.parse(a.prefs.marks).filter(m=>!m.deleted);
  const find = id=>items.find(a=>a.id===id);
  function request(action,data) {
    if (action==="import") return null;
    if (action==="list") {
      assert.equal(typeof data.query,"string");
      return items.filter(a=>a.trash===!!data.trash && JSON.stringify(a).includes(data.query.trim()))
        .map(a=>{
          const {cat,tag,star,done,pct,summary} = a.prefs;
          return {id:a.id,title:title(a),time:a.time,thumb:a.thumb,source:a.meta.source,
            preview:summary || a.meta.preview,cat,tag,star,done,pct,marks:marks(a).length};
        });
    }
    if (action==="annotations") return items.filter(a=>!a.trash && marks(a).length)
      .map(a=>({id:a.id,title:title(a),marks:marks(a)}));
    if (action==="batch") {
      const {ids,op,value} = data;
      assert.ok(ids.length && ids.length===new Set(ids).size);
      assert.ok(["done","star","tag","cat","trash","restore"].includes(op));
      for (const id of ids) {
        const a = find(id);
        assert.equal(a.trash,op==="restore");
        if (op==="trash" || op==="restore") a.trash = op==="trash";
        else if (op==="cat" || op==="tag") {
          assert.equal(typeof value,"string");
          const names = (a.prefs[op]+","+value).split(/[,，]/).map(s=>s.trim()).filter(Boolean);
          a.prefs[op] = [...new Set(names)].join(",");
        } else {
          assert.equal(typeof value,"boolean");
          a.prefs[op] = value;
        }
      }
      batches.push(data);
      return ids.length;
    }
    const a = find(data.id);
    assert.ok(a && !a.trash,action+" requested an unavailable article: "+data.id);
    if (action==="get") return {id:a.id,meta:a.meta,prefs:a.prefs,body:a.body};
    if (action==="save") { Object.assign(a.prefs,data.patch); return null; }
    throw Error("Unexpected IPC: "+action);
  }
  page.setDefaultTimeout(4500);
  page.on("pageerror",e=>errors.push(e.message));
  page.on("console",m=>{ if (m.type()==="error") errors.push(m.text()); });
  page.on("dialog",async d=>{ errors.push(d.message()); await d.dismiss(); });
  await page.route("**/*",route=>{
    const url = new URL(route.request().url());
    assert.equal(url.origin,"http://tauri.localhost");
    return route.fulfill({path:path.join(__dirname,"../ui",path.basename(url.pathname)||"index.html"),
      headers:{"Content-Security-Policy":csp}});
  });
  await page.exposeFunction("bridge",(name,{action,data})=>{
    try {
      assert.equal(name,"request");
      return request(action,data);
    } catch (e) { errors.push(e.message); throw e; }
  });
  await page.addInitScript(()=>{
    window.images = [];
    window.__TAURI__ = {core:{invoke:async (name,data)=>{
      if (name!=="image") return window.bridge(name,data);
      window.images.push(data);
      const canvas = document.createElement("canvas");
      canvas.width = 32;
      canvas.height = 20;
      return (await new Promise(resolve=>canvas.toBlob(resolve))).arrayBuffer();
    }}};
  });
  const frame = page.frameLocator("#frame iframe");
  const row = id=>page.locator('.item[data-id="'+id+'"]');
  const click = selector=>page.locator(selector).click();
  const menu = label=>page.locator("#menu").getByRole("button",{name:label,exact:true}).click();
  const right = id=>row(id).click({button:"right"});
  const order = async ids=>assert.deepEqual(await page.locator("#list .item")
    .evaluateAll(rows=>rows.map(row=>row.dataset.id)),[...ids]);
  async function ready(id) {
    await frame.locator("#headline").filter({hasText:title(find(id))}).waitFor();
    await page.locator("#actions").waitFor();
    assert.equal(await page.locator("#currentTitle").textContent(),title(find(id)));
    assert.equal(await page.locator("#frame iframe").count(),1);
    assert.equal(await page.locator(".item.active").getAttribute("data-id"),id);
  }
  await page.goto("http://tauri.localhost/");
  await ready("a");
  return {page,frame,row,click,menu,right,order,ready,batches};
}

async function singleDocument({page,row,ready,click}) {
  await row("b").click();
  await ready("b");
  await row("c").click();
  await ready("c");
  assert.equal(await page.locator("#tabBar,.tab,#reopen,#restoreTabs,[role=tablist]").count(),0);
  await page.reload();
  await ready("c");
  await click("#preferences");
  await page.locator("#resume").uncheck();
  await click("#back");
  await page.reload();
  await row("a").waitFor();
  await page.locator("#welcome").waitFor();
  await click("#restore");
  assert.equal(await page.locator("#backupBox[open]").count(),0);
  assert.equal(await page.locator("#frame iframe,.item.active,#actions:visible").count(),0);
}

async function currentTools({page,row,ready}) {
  for (const [id,star,done,pct] of [["b",true,false,35],["c",false,true,5]]) {
    await row(id).click();
    await ready(id);
    assert.deepEqual(await page.locator("#star,#done").evaluateAll(nodes=>
      nodes.map(n=>n.getAttribute("aria-pressed"))),[String(star),String(done)],"toolbar for "+id);
    assert.equal(await page.locator("#progress").textContent(),pct+"%");
  }
}

async function readingAndStorage({page,click}) {
  const box = await page.locator("#frame iframe").boundingBox();
  const x = box.x+box.width/2;
  await page.mouse.move(x,box.y+240);
  await page.mouse.wheel(0,400);
  await page.waitForFunction(()=>getComputedStyle(document.querySelector("#actions")).opacity==="0");
  // The reader reports its position after scrolling settles. A final smooth-scroll
  // event would otherwise hide the toolbar again just as the pointer reaches it.
  await page.waitForFunction(()=>Number(document.querySelector(".item.active [role=progressbar]")
    .getAttribute("aria-valuenow"))>0);
  await page.mouse.move(x,box.y+12);
  await page.waitForFunction(()=>getComputedStyle(document.querySelector("#actions")).opacity==="1");
  await page.mouse.move(x,box.y+240);
  await page.locator("#actions.idle").waitFor();
  assert.equal(await page.locator("#backup,#vault").count(),2);
  assert.equal(await page.locator("#settings #storage :is(#backup,#vault)").count(),2);
  assert.equal(await page.getByRole("button",{name:/书架备份|导出书架|导出到 Obsidian/}).count(),0);
  await click("#commands");
  assert.doesNotMatch(await page.locator("#results").innerText(),/书架备份|导出书架|导出到 Obsidian/);
  await page.keyboard.press("Escape");
  await click("#preferences");
  await click('[data-page="storage"]');
  await click("#backup");
  await page.locator("#backupBox #saveZip").waitFor();
  await page.keyboard.press("Escape");
  await click("#vault");
  await page.locator("#vaultBox #writeVault").waitFor();
}

async function sorting({page,row,order,click,ready}) {
  await order("abcd");
  assert.doesNotMatch(await page.locator("#list").innerText(),/\d+%/);
  for (const [id,pct] of [["a",0],["b",35],["c",100],["d",72]]) {
    const ring = row(id).getByRole("progressbar",{name:"阅读进度"});
    await ring.waitFor();
    assert.equal(await ring.getAttribute("aria-valuenow"),String(pct));
    assert.equal(await ring.evaluate(el=>el.style.getPropertyValue("--fill")),pct+"%");
    assert.match(await ring.evaluate(el=>getComputedStyle(el).backgroundImage),/conic-gradient/);
  }
  const sort = key=>page.locator("#sort").selectOption(key);
  await click("#direction");
  await order("dcba");
  await sort("title");
  await order("bdca");
  await sort("pct");
  await order("abdc");
  await sort("marks");
  await order("adcb");
  await page.reload();
  await ready("a");
  await order("adcb");
  await click("#direction");
  await order("bcda");
  await click('[data-key="reading"]');
  await order("bd");
  await click('[data-key="uncategorized"]');
  await order("d");
}

async function thumbnails({page,click,ready}) {
  const image = page.locator("#list .thumbnail");
  async function loaded() {
    await page.locator('#list .item[data-id="b"] .thumbnail[src^="blob:"]').waitFor();
    assert.equal(await image.evaluate(async img=>{ await img.decode(); return img.naturalWidth; }),32);
    assert.deepEqual(await page.evaluate(()=>window.images[0]),{id:"b",name:"i2"});
  }
  await loaded();
  await click("#preferences");
  await page.locator("#thumbnails").uncheck();
  await click("#back");
  assert.equal(await image.count(),0);
  await page.reload();
  await ready("a");
  assert.deepEqual(await page.evaluate(()=>window.images),[]);
  await click("#preferences");
  await page.locator("#thumbnails").check();
  await click("#back");
  await click("#view");
  await page.locator("#list.cards").waitFor();
  await loaded();
}

async function contextMenu({page,right,menu,ready,click,batches,row}) {
  await right("b");
  await menu("编辑文章信息");
  await page.locator("#metadata").waitFor();
  await ready("b");
  assert.equal(await page.locator("#name").inputValue(),"Alpha 河流");
  await page.locator("#name").fill("Alpha 渡口");
  await click("#saveInfo");
  await row("b").filter({hasText:"Alpha 渡口"}).waitFor();
  await right("b");
  await menu("取消收藏");
  await page.locator('#star[aria-pressed="false"]').waitFor();
  await page.getByText("已更新 · 1 篇",{exact:true}).waitFor();
  assert.deepEqual(batches,[{op:"star",ids:["b"],value:false}]);
  await right("b");
  await menu("标为已读");
  await row("b").locator('[role="progressbar"][aria-valuenow="100"]').waitFor();
  assert.deepEqual(batches.at(-1),{op:"done",ids:["b"],value:true});
  await right("b");
  await menu("多选文章");
  assert.equal(await row("b").getAttribute("aria-pressed"),"true");
  await page.keyboard.press("Escape");
  await page.locator("#selection").waitFor({state:"hidden"});
}

async function multiSelect({page,row,click,menu,batches,order,frame}) {
  await row("a").click({modifiers:["Control"]});
  await row("c").click({modifiers:["Shift"]});
  assert.equal(await page.locator("#selectedCount").textContent(),"3 篇");
  await row("b").click();
  assert.deepEqual(await page.locator('.item[aria-pressed="true"]').evaluateAll(
    rows=>rows.map(r=>r.dataset.id)),["a","c"]);
  await click("#batchMenu");
  await menu("添加分类");
  await page.locator("#batchValue").fill("研读，旅行");
  await click("#batchConfirm");
  await frame.locator("#info").filter({hasText:"旅行,研读"}).waitFor();
  assert.deepEqual(batches[0],{op:"cat",ids:["a","c"],value:"研读，旅行"});
  await page.locator("#categories button").filter({hasText:"研读"}).click();
  await order("ac");
  await click("#multi");
  assert.ok(await page.locator("#batchMenu").isDisabled());
  await click("#selectAll");
  assert.equal(await page.locator("#selectedCount").textContent(),"2 篇");
  await click("#selectAll");
  assert.equal(await page.locator("#selectedCount").textContent(),"0 篇");
  await page.keyboard.press("Control+a");
  await row("c").click({button:"right"});
  await menu("添加标签");
  await page.locator("#batchValue").fill("重看");
  await click("#batchConfirm");
  await frame.locator("#info").filter({hasText:"旧标签,重看"}).waitFor();
  assert.deepEqual(batches[1],{op:"tag",ids:["a","c"],value:"重看"});
  await page.locator("#tags button").filter({hasText:"重看"}).click();
  await order("ac");
}

async function categories({page,click,menu,ready,order}) {
  const category = name=>page.locator("#categories button").filter({hasText:name});
  const names = ()=>page.locator("#categories button span").allTextContents();
  const tone = ()=>category("旅行").evaluate(el=>getComputedStyle(el).backgroundColor);
  const before = await tone();
  await category("旅行").click({button:"right"});
  await menu("丁香");
  const after = await tone();
  assert.notEqual(after,before);
  assert.equal(after,"rgb(227, 218, 237)");
  await category("城市").click({button:"right"});
  await menu("向前移动");
  assert.deepEqual(await names(),["旅行","城市","自然"]);
  await click("#moreLists summary");
  await category("旅行").dragTo(category("自然"));
  assert.deepEqual(await names(),["城市","自然","旅行"]);
  await page.reload();
  await ready("a");
  assert.deepEqual(await names(),["城市","自然","旅行"]);
  assert.equal(await tone(),after);
  await category("旅行").click();
  await order("a");
}

async function trash({page,row,right,click,menu,order,ready,batches}) {
  await right("a");
  await menu("移入回收站");
  await page.keyboard.press("Escape");
  assert.equal(batches.length,0);
  await row("a").click({modifiers:["Control"]});
  await row("b").click();
  await click("#batchMenu");
  await menu("移入回收站");
  assert.match(await page.locator("#batchInfo").textContent(),/2 篇/);
  await click("#batchConfirm");
  await page.getByText("已移入回收站 · 2 篇",{exact:true}).waitFor();
  await order("cd");
  assert.equal(await page.locator("#frame iframe").count(),0);
  assert.equal(await page.locator("#allNotes small").textContent(),"3");
  assert.equal(await page.evaluate(()=>localStorage.getItem("current")),null);
  await click('[data-key="trash"]');
  await order("ab");
  assert.equal(await page.locator("#list .thumbnail").count(),0);
  await row("b").click();
  assert.deepEqual(await page.locator("#menu button").allTextContents(),["还原到书架"]);
  await menu("还原到书架");
  await page.getByText("已还原 · 1 篇",{exact:true}).waitFor();
  await order("a");
  await click('[data-key="all"]');
  await order("bcd");
  await row("b").click();
  await ready("b");
  assert.equal(await row("b").locator(".markCount").textContent(),"3 条标注");
  assert.deepEqual(batches.map(b=>[b.op,b.ids]),[["trash",["a","b"]],["restore",["b"]]]);
}

async function annotations({page,frame,click,order,ready}) {
  const rows = page.locator(".annotation-item");
  const select = (name,value)=>page.locator("#annotation"+name).selectOption(value);
  const search = term=>page.locator("#annotationQuery").fill(term);
  const count = async (n,articles)=>{
    await page.locator("#annotationCount").getByText(n+" 条标注 · "+articles+" 篇文章",{exact:true}).waitFor();
    assert.equal(await rows.count(),n);
  };
  await page.locator("#search").fill("Delta");
  await page.locator('.item[data-id="b"]').waitFor({state:"detached"});
  await order("a");
  await click("#allNotes");
  await count(6,3);
  assert.equal(await rows.first().locator(".annotation-quote").textContent(),"桥下的旧书店");
  await select("Sort","oldest");
  assert.equal(await rows.first().locator(".annotation-quote").textContent(),"石板小路");
  await select("Sort","article");
  assert.deepEqual(await rows.evaluateAll(ns=>ns.map(n=>n.dataset.id)),[..."bbbdcc"]);
  await search("alpha");
  await count(3,1);
  await select("Type","bookmark");
  await count(1,1);
  await select("Color","2");
  await count(0,0);
  await page.getByText("没有匹配的标注",{exact:true}).waitFor();
  await click("#annotationReset");
  await count(6,3);
  await select("Color","6");
  await count(2,2);
  await select("Type","excerpt");
  await count(1,1);
  await click("#annotationReset");
  await search("潮汐");
  await count(1,1);
  await page.locator(".annotation-quote mark").getByText("潮汐").waitFor();
  await click("#annotationReset");
  await select("Type","memo");
  await select("Color","2");
  await count(2,2);
  await search("[地图]");
  await count(1,1);
  await select("Type","underline");
  assert.equal(await rows.getAttribute("data-index"),"1");
  await rows.locator(".annotation-jump").click();
  await page.locator("#annotationsDialog").waitFor({state:"detached"});
  await ready("b");
  assert.equal(await page.locator("#search").inputValue(),"");
  await order("abcd");
  // A tombstone precedes this mark. Its raw array index would jump to the bookmark.
  const target = frame.locator('article mark[data-leaf~="1"]');
  assert.equal(await target.textContent(),"桥下的旧书店");
  await page.waitForFunction(()=>{
    const w = document.querySelector("#frame iframe").contentWindow;
    const box = w.document.querySelector('mark[data-leaf~="1"]').getBoundingClientRect();
    return w.scrollY>0 && box.top>0 && box.bottom<w.innerHeight;
  });
  await page.keyboard.press("Control+Shift+m");
  await count(6,3);
  await select("Type","highlight");
  await select("Color","0");
  await count(1,1);
  await rows.locator(".annotation-jump").click();
  await page.locator("#annotationsDialog").waitFor({state:"detached"});
  await page.waitForFunction(()=>document.querySelector("#frame iframe").contentWindow.scrollY===0);
  await ready("b");
}

(async()=>{
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH});
  try {
    for (const test of [singleDocument,currentTools,readingAndStorage,sorting,thumbnails,
      contextMenu,multiSelect,categories,trash,annotations]) {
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
