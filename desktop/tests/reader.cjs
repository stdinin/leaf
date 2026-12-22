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
      await route.fulfill({path:path.join(__dirname,"../ui",filename),headers});
    });
    const item = {
      id:"12",meta:{title:"在拾页留下第一条标注",source:"拾页"},
      body:'<p>试着用鼠标选中这句话，写下你的第一条批注。</p><h2>一、阅读</h2><p>点击左侧的文章，可以再次打开它。</p><script>throw Error("active")</script><img src="https://example.org/tracker" onerror="alert(1)"><a href="javascript:alert(1)">链接</a>',
      prefs:{}
    };
    await page.exposeFunction("bridge", (name,{action,data})=>{
      assert.equal(name,"request");
      if(action==="list")return [{id:item.id,title:item.meta.title,source:"拾页",marks:0}];
      if(action==="get")return item;
      if(action==="save"){Object.assign(item.prefs,data.patch);return null;}
      throw Error(action);
    });
    await page.addInitScript(()=>{window.__TAURI__={core:{invoke:window.bridge}};});
    await page.goto("http://tauri.localhost/");
    page.setDefaultTimeout(4500);
    const frame = page.frameLocator("iframe");
    await page.locator("#notes").waitFor();
    assert.equal(await frame.locator("article script, article [onerror], article a[href], article img[src]").count(),0);
    const para = frame.locator("article p").first();
    const rect = await para.boundingBox();
    await page.mouse.move(rect.x+1,rect.y+rect.height/2);
    await page.mouse.down();
    await page.mouse.move(rect.x+145,rect.y+rect.height/2,{steps:10});
    await page.mouse.up();
    await frame.getByText("划线",{exact:true}).click();
    await frame.locator("mark[data-leaf]").first().waitFor();
    await page.locator("#star").click();
    await page.waitForSelector('#star[aria-pressed=true]');
    assert.equal(JSON.parse(item.prefs.marks)[0].under,true);
    assert.equal(item.prefs.star,true);
    await page.reload();
    await frame.locator("mark[data-leaf]").first().waitFor();
    await page.locator("#outline").click();
    await frame.getByText("文章目录",{exact:true}).waitFor();
    await frame.getByText("收起",{exact:true}).click();
    await page.locator("#notes").click();
    await frame.getByText("标注列表 · 1",{exact:true}).waitFor();
    await frame.getByText("编辑",{exact:true}).filter({visible:true}).click();
    await frame.locator("textarea").fill("批注内容");
    await frame.getByText("保存",{exact:true}).click();
    await page.waitForFunction(()=>document.querySelector(".item")?.innerText.includes("标注"));
    await page.locator(".item").click();
    await frame.locator("mark[data-leaf]").first().click();
    assert.equal(await frame.locator("textarea").inputValue(),"批注内容");
    await frame.getByText("关闭",{exact:true}).click();
    await page.locator("#theme").click();
    await frame.locator("html.night").waitFor();
    if(process.env.LEAF_SCREENSHOT) await page.screenshot({path:process.env.LEAF_SCREENSHOT});
    assert.deepEqual(errors,[]);
    console.log("selection, persisted mark, star, outline, notes, night mode and inert article passed");
  } finally { await browser.close(); }
})().catch(e=>{ console.error(e); process.exitCode=1; });
