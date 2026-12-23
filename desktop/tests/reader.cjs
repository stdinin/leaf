// Run after cargo test. Requires Playwright with Chromium (or CHROMIUM_PATH).
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { csp } = require("../tauri.conf.json").app.security;
(async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH});
  try {
    const page = await browser.newPage({viewport:{width:1180,height:768}});
    const errors = [];
    page.on("pageerror", e => errors.push(e.message));
    page.on("dialog", async d => { errors.push("unexpected dialog"); await d.dismiss(); });
    page.on("console", m => {
      // Chromium reports the fixture's rejected onerror even inside an inert template.
      if (m.type()==="error" && !m.text().startsWith("Executing inline event handler violates the following Content Security Policy")) errors.push(m.text());
    });
    await page.route("**/*", async route => {
      const url = new URL(route.request().url());
      assert.equal(url.origin,"http://tauri.localhost");
      const filename = path.basename(url.pathname) || "index.html";
      const headers = {"Content-Security-Policy":csp};
      // The optional capture extension may still be absent in a reader-only checkout.
      if (filename==="capture.js" && !fs.existsSync(path.join(__dirname,"../ui",filename))) {
        return route.fulfill({contentType:"text/javascript",body:""});
      }
      await route.fulfill({path:path.join(__dirname,"../ui",filename),headers});
    });
    const item = {
      id:"12",meta:{title:"在拾页留下第一条标注",source:"拾页"},
      body:'<p>试着用鼠标选中这句话，写下你的第一条批注。</p><h2>一、阅读</h2><p>点击左侧的文章，可以再次打开它。</p><script>throw Error("active")</script><img src="https://example.org/tracker" onerror="alert(1)"><a href="javascript:alert(1)">链接</a>',
      prefs:{tag:'阅读,学习',cat:'随笔,指南'}
    };
    const second = {id:"13",meta:{title:"另一篇文稿"},prefs:{cat:"摘录",tag:"学习"},
      body:"<h2>第一节</h2>"+"<p>留一段空白，慢慢读完这一节。</p>".repeat(25)+"<h3>第二节</h3>"+"<p>最后一节。</p>".repeat(30)};
    const items = [item,second];
    let fail = false;
    await page.exposeFunction("bridge", (name,{action,data})=>{
      assert.equal(name,"request");
      if(action==="list")return data.trash ? [] : items.map(a=>({id:a.id,title:a.prefs.name||a.meta.title,source:"拾页",
        ...a.prefs,marks:JSON.parse(a.prefs.marks||"[]").filter(n=>!n.deleted).length}))
        .filter(a=>JSON.stringify(a).includes(data.query));
      const record = items.find(a=>a.id===data.id);
      if(action==="get")return record;
      if(action==="save"){
        if(fail) throw Error("写入失败");
        Object.assign(record.prefs,data.patch);
        return null;
      }
      throw Error(action);
    });
    await page.addInitScript(()=>{window.__TAURI__={core:{invoke:window.bridge}}; localStorage.idle="0";});
    await page.goto("http://tauri.localhost/");
    page.setDefaultTimeout(4500);
    const frame = page.frameLocator("iframe");
    await page.locator("#notes").waitFor();
    assert.deepEqual(await page.evaluate(()=>Object.keys(window.leaf).sort()),["afterImport","flush","notify","openArticle","refresh","report","request","run"]);
    assert.equal(await page.locator("footer :is(#sync,#capture)").count(),2);
    await page.locator("#preferences").click();
    await page.locator("[data-page=storage]").click();
    await page.locator("#vault").click();
    await page.locator("#vaultBox").waitFor();
    await page.keyboard.press("Escape");
    await page.locator("#back").click();
    assert.equal(await frame.locator("article script, article [onerror], article a[href], article img[src]").count(),0);
    const para = frame.locator("article p").first();
    const rect = await para.boundingBox();
    await page.mouse.move(rect.x+1,rect.y+rect.height/2);
    await page.mouse.down();
    await page.mouse.move(rect.x+145,rect.y+rect.height/2,{steps:10});
    await page.mouse.up();
    const tool = frame.getByRole("toolbar");
    await tool.waitFor();
    const box = await tool.boundingBox();
    assert.ok(Math.abs(box.y+box.height-rect.y)<22,"palette anchored above selection");
    assert.ok(box.x>=0 && box.x+box.width<=1180);
    await frame.getByText("划线",{exact:true}).click();
    await frame.locator("mark[data-leaf]").first().waitFor();
    await page.locator("#star").click();
    await page.waitForSelector('#star[aria-pressed=true]');
    assert.equal(JSON.parse(item.prefs.marks)[0].under,true);
    assert.equal(item.prefs.star,true);
    await page.reload();
    await frame.locator("mark[data-leaf]").first().waitFor();
    await page.locator("#outline").click();
    await page.locator("#entries").getByText("一、阅读").click();
    await page.locator("#manage").click();
    await frame.getByText("文章目录",{exact:true}).waitFor();
    await frame.getByText("收起",{exact:true}).click();
    await page.locator("#notes").click();
    await page.locator("#entries").getByText("编辑").click();
    await frame.locator("textarea").fill("批注内容");
    await frame.locator("textarea").press("Control+Enter");
    await page.waitForFunction(()=>document.querySelector(".item")?.innerText.includes("标注"));
    await page.locator(".item").first().click();
    await frame.locator("mark[data-leaf]").first().click();
    assert.equal(await frame.locator("textarea").inputValue(),"批注内容");
    await frame.getByText("关闭",{exact:true}).click();
    await page.locator("#entries").getByText("批注内容").waitFor();
    await page.locator("#entries").getByText("编辑").click();
    await frame.locator("textarea").fill("切换文章前的编辑");
    await page.locator(".item").last().click();
    await frame.getByText("另一篇文稿").waitFor();
    assert.equal(JSON.parse(item.prefs.marks)[0].memo,"切换文章前的编辑");
    assert.equal(await page.locator(".tab").count(),0);
    await page.locator("#outline").click();
    await page.locator('#entries [title="折叠章节"]').click();
    await page.locator('#entries [title="展开章节"]').waitFor();
    assert.equal(await page.locator("#entries").getByText("第二节").count(),0);
    await page.locator('#entries [title="展开章节"]').click();
    await page.locator("#entries").getByText("第二节").click();
    await page.locator("#entries .current").getByText("第二节").waitFor();
    await frame.locator("html").evaluate(el=>el.scrollTop=0);
    await page.locator("#entries .current").getByText("回到开头").waitFor();
    await page.locator(".item").first().click();
    await frame.locator("mark[data-leaf]").first().waitFor();
    await page.locator("#hideSide").click();
    await page.locator("#categories").getByText("指南").click();
    assert.equal(await page.locator(".item").count(),1);
    await page.locator("#tags").getByText("学习").click();
    assert.equal(await page.locator(".item").count(),2);
    await page.locator('[data-key=all]').click();
    await page.locator("#edit").click();
    await page.locator("#name").fill("新的文章标题");
    await page.locator("#cat").fill("散文， 阅读");
    await page.locator("#tag").fill("新标签, 选读, 新标签");
    await page.locator("#summary").fill("更新后的摘要");
    await page.locator("#saveInfo").click();
    await frame.getByText("新的文章标题").waitFor();
    assert.equal(item.prefs.cat,"散文,阅读");
    assert.equal(item.prefs.tag,"新标签,选读");
    assert.equal(item.prefs.summary,"更新后的摘要");
    await page.keyboard.press("Control+p");
    await page.locator("#commandQuery").fill("另一篇");
    await page.keyboard.press("Enter");
    await frame.getByText("另一篇文稿").waitFor();
    await page.locator("#immersive").waitFor();
    await page.keyboard.press("F11");
    await page.locator("body.immersive").waitFor();
    assert.equal(await page.locator("#shelf").isVisible(),false);
    await page.keyboard.press("Escape");
    await page.locator("#shelf").waitFor();
    await page.keyboard.press("Control+k");
    await page.keyboard.type("xyz");
    await page.getByText("没有匹配的文章").waitFor();
    await page.locator("#search").fill("");
    await page.locator(".item").first().waitFor();
    fail = true;
    await page.locator("#done").click();
    await page.locator("#status").waitFor();
    await page.locator(".item").first().click();
    await page.getByText("保存失败",{exact:false}).waitFor();
    assert.equal(await frame.locator("#headline").textContent(),"另一篇文稿");
    fail = false;
    await page.locator("#status").click();
    await page.locator("#status").waitFor({state:"hidden"});
    assert.equal(second.prefs.done,true);
    await page.locator(".item").first().click();
    await frame.locator("mark[data-leaf]").first().waitFor();
    await page.locator("#typeset").click();
    await page.locator("#larger").click();
    await page.locator("#font").selectOption("sans");
    await page.locator("#line").press("ArrowRight");
    await page.locator("#width").press("ArrowRight");
    assert.deepEqual(await frame.locator("html").evaluate(e=>[e.style.fontSize,e.style.lineHeight,e.style.getPropertyValue("--tablet-width"),e.style.fontFamily]),["20px","1.9","720px","system-ui"]);
    await page.locator("[data-page=general]").click();
    await page.locator("[data-theme=auto]").click();
    await page.keyboard.press("Escape");
    await page.emulateMedia({colorScheme:"dark"});
    await frame.locator("html.night").waitFor();
    await page.emulateMedia({colorScheme:"light"});
    await frame.locator("html:not(.night)").waitFor();
    await page.setViewportSize({width:860,height:570});
    await page.locator("#notes").click();
    assert.ok(await page.locator("iframe").evaluate(el=>el.clientWidth>=350));
    await page.setViewportSize({width:1180,height:768});
    await page.locator("#theme").click();
    await frame.locator("html.night").waitFor();
    await page.reload();
    await frame.locator("mark[data-leaf]").first().waitFor();
    await page.locator("#notes").waitFor();
    assert.equal(await page.locator(".tab").count(),0);
    assert.equal(await frame.locator("#headline").textContent(),"新的文章标题");
    await page.keyboard.press("Control+b");
    await page.locator("#shelf").waitFor({state:"hidden"});
    await page.keyboard.press("Control+b");
    await page.locator("#navToggle").click();
    assert.equal(await page.locator("#navigation").isVisible(),false);
    await page.locator("#navToggle").click();
    await page.locator("#notes").click();
    await page.locator("#entries").getByText("切换文章前的编辑").waitFor();
    if(process.env.LEAF_SCREENSHOT) await page.screenshot({path:process.env.LEAF_SCREENSHOT});
    assert.deepEqual(errors,[]);
    console.log("selection, annotations, navigation, single reader, editing, retry, commands, layout, theme and inert article passed");
  } finally { await browser.close(); }
})().catch(e=>{ console.error(e); process.exitCode=1; });
