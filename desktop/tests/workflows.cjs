// WebView UI integration with deterministic native responses. Real Android
// transfers are exercised separately in sync::tests::android_interop.
const {chromium}=require("playwright");
const path=require("node:path");
const assert=require("node:assert/strict");
const {csp}=require("../tauri.conf.json").app.security;

(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH});
  try{
    const page=await browser.newPage({viewport:{width:1050,height:665}});
    page.setDefaultTimeout(5000);
    const errors=[],articles=[],requests=[];
    page.on("pageerror",e=>errors.push(e.message));
    page.on("console",m=>{if(m.type()==="error")errors.push(m.text())});
    await page.route("**/*",r=>{
      const url=new URL(r.request().url());
      assert.equal(url.origin,"http://tauri.localhost");
      return r.fulfill({path:path.join(__dirname,"../ui",path.basename(url.pathname)||"index.html"),headers:{"Content-Security-Policy":csp}});
    });
    let tick=0,url="",position=0;
    const answer="https://www.zhihu.com/question/3/answer/4";
    const wechat="https://mp.weixin.qq.com/s/leaf";
    const folder="https://www.zhihu.com/collection/22";
    await page.exposeFunction("bridge",async(name,{action,data})=>{
      requests.push(action);
      switch(action){
        case "list":return data.trash ? [] : articles.map(a=>({id:a.id,title:a.meta.title,marks:0}));
        case "get":return articles.find(a=>a.id===data.id);
        case "save":return null;
        case "sync_discover":return {ips:["192.168.1.3"],peers:{"192.168.1.8":"手机"}};
        case "sync_start":assert.equal(data.ip,"192.168.1.8");return null;
        case "sync_status":return tick++?{running:false,ok:true,phase:"同步完成"}:{running:true,phase:"下载",done:7,total:10};
        case "previous":return true;
        case "vault":return 2;
        case "capture_open":url=data.url;return {url};
        case "capture_status":return {url,ready:true};
        case "capture_extract":return {url,html:"<p>正文</p>",title:"文章",images:url===wechat?["https://img.example/a"]:[]};
        case "capture_image":return "abc";
        case "capture_existing":return data.urls.map(u=>articles.find(a=>a.meta.url===u)?.id);
        case "capture_save":{
          const id=String(articles.length+1);
          if(url===wechat)assert.equal(data.photos[0],"abc");
          if(url===answer)assert.equal(data.collectAt,1714100000000);
          articles.push({id,meta:{url,title:data.title},body:data.html,prefs:{}});
          return {id,saved:data.photos.length,total:data.images.length};
        }
        case "capture_list":return position?{rows:[[answer,"第二条",1714100000000]],folder:"22"}:{rows:[["https://www.zhihu.com/p/unsupported","无效链接"],["https://zhuanlan.zhihu.com/p/5","第一条"]],next:true,folder:"22"};
        case "capture_next":position++;return true;
        default:errors.push(action);throw Error(action);
      }
    });
    await page.addInitScript(()=>{window.__TAURI__={core:{invoke:window.bridge}}});
    await page.goto("http://tauri.localhost/");
    const click=s=>page.locator(s).click();
    await page.waitForSelector("#clipBox",{state:"attached"});
    await click("#sync");await click("#devices button");await click("#start");
    await page.getByText("同步完成",{exact:true}).waitFor();
    await click("#previous");await page.getByText("已另存上次同步前的 ZIP。").waitFor();
    await click("#syncBox .close");await click("#preferences");await click("[data-page=storage]");await click("#vault");await click("#writeVault");
    await page.getByText(/已导出 2 篇/).waitFor();await click("#vaultBox .close");await click("#back");
    await click("#capture");await page.fill("#clipUrl",wechat);await click("#browse");await click("#captureNow");
    await page.getByText(/离线图片 1 \/ 1/).waitFor();
    await page.fill("#clipUrl",folder);await click("#browse");await click("#collection");
    await page.getByText("未保存 2 / 2").waitFor();
    await click("#batch");
    await page.getByText(/新增 2 篇/).waitFor({timeout:12000});
    assert.equal(articles.length,3);
    assert.equal(articles[2].meta.url,answer);
    assert.equal(requests.filter(x=>x==="capture_next").length,1);
    page.once("dialog",d=>d.accept());
    await click("#watchFolder");
    await page.locator("#unwatch").waitFor();
    await page.reload();
    await page.getByText("此收藏夹暂无新文章。").waitFor();
    await click("#unwatch");
    assert.equal(await page.evaluate(()=>localStorage.getItem("zhFolder")),null);
    assert.equal(articles.length,3);
    assert.deepEqual(errors,[]);
    console.log("Discovery, sync, backup, export, clipping, pagination and batch import passed");
  }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
