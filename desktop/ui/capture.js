"use strict";
(()=>{
  const {request,flush,afterImport}=window.leaf;
  const dialog=document.createElement("dialog");
  dialog.id="clipBox";
  dialog.style.width="550px";
  dialog.innerHTML=[
    '<button class="close" aria-label="关闭">✕</button><h2>网页剪藏</h2>',
    '<div class="row"><input id="clipUrl" type="url" placeholder="粘贴公众号、知乎或其他 HTTPS 链接" aria-label="网页地址"><button id="browse">打开</button></div>',
    '<p class="muted">在独立窗口阅读或登录，再回到这里保存。登录状态保留在本机。</p>',
    '<div id="portals" class="row" style="flex-wrap:wrap"></div>',
    '<p class="row"><button class="primary" id="captureNow">保存当前文章</button><button id="collection">读取知乎收藏</button><button id="stopClip" hidden>停止</button></p>',
    '<div id="queue" hidden><div class="row"><strong id="queueName"></strong><button id="batch" class="push">导入未保存项</button></div><div id="queueList" style="max-height:22vh;overflow:auto"></div></div>',
    '<div class="row"><button id="watchFolder" hidden>启动时导入此收藏夹</button><button id="unwatch" hidden>关闭自动导入</button></div>',
    '<p id="clipInfo" role="status" style="white-space:pre-wrap;overflow-wrap:anywhere"></p>',
    '<div class="row"><button id="closePage">关闭网页</button><button id="clearSession">清除网页登录状态</button></div>'
  ].join("");
  document.body.append(dialog);
  const $=id=>document.getElementById(id);
  const portals=[
    ["知乎收藏","https://www.zhihu.com/collections/mine"],
    ["B站稍后再看","https://www.bilibili.com/watchlater/list"],
    ["小红书","https://www.xiaohongshu.com/explore"],
    ["抖音收藏","https://www.douyin.com/user/self?showTab=favorite_collection"],
    ["X 书签","https://x.com/i/bookmarks"],["X 喜欢","https://x.com/i/history/likes"]
  ];
  const tell=text=>{$("clipInfo").textContent=text};
  const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
  let busy=false,stop=false,rows=[],pending=[],currentFolder="";
  function watchState(){
    const watched=localStorage.getItem("zhFolder");
    $("watchFolder").hidden=!currentFolder||currentFolder===watched;
    $("unwatch").hidden=!watched;
  }
  function unwatch(){
    localStorage.removeItem("zhFolder");
    watchState();
    tell("已关闭自动导入。");
  }
  $("unwatch").onclick=unwatch;
  $("watchFolder").onclick=()=>{
    if(!currentFolder||!confirm("每次启动拾页时打开此知乎收藏夹，自动剪藏未保存的文章？遇到登录或验证时会暂停。"))return;
    localStorage.setItem("zhFolder",currentFolder);
    watchState();
    tell("已开启。下次启动时将检查 "+currentFolder);
  };
  watchState();
  const guard=()=>{if(stop)throw Error("已停止，已保存的文章仍保留。")};
  const wrap=fn=>async()=>{
    if(busy)return;
    busy=true;stop=false;
    const buttons=[...dialog.querySelectorAll("button:not(#stopClip)")];
    buttons.forEach(b=>b.disabled=true);
    $("stopClip").hidden=false;
    try{await fn()}catch(e){tell(e.message||String(e))}
    finally{buttons.forEach(b=>b.disabled=false);$("stopClip").hidden=true;busy=false}
  };
  dialog.oncancel=e=>{if(busy)e.preventDefault()};
  dialog.querySelector(".close").onclick=()=>dialog.close();
  $("capture").onclick=()=>{dialog.showModal();$("clipUrl").focus()};
  $("stopClip").onclick=()=>{stop=true;tell("正在停止…")};
  const open=async(url,focus=false)=>{
    if(!/^https:\/\//i.test(url))throw Error("请输入完整的 HTTPS 地址。");
    await request("capture_open",{url,focus});
    tell("请在网页窗口中打开目标文章或收藏夹。");
  };
  for(const [title,url] of portals){
    const button=document.createElement("button");
    button.textContent=title;
    button.onclick=wrap(()=>open(url,true));
    $("portals").append(button);
  }
  $("browse").onclick=wrap(()=>open($("clipUrl").value.trim()));
  $("clipUrl").onkeydown=e=>{if(e.key==="Enter")$("browse").click()};
  $("closePage").onclick=wrap(async()=>{await request("capture_close");tell("已关闭网页窗口。")});
  $("clearSession").onclick=wrap(async()=>{
    if(!confirm("清除剪藏窗口内所有网站的登录状态与浏览数据？"))return;
    await request("capture_clear");
    rows=[];pending=[];currentFolder="";unwatch();$("queueList").replaceChildren();$("queue").hidden=true;
    tell("已清除网页登录状态。");
  });
  function identity(url){
    const u=new URL(url);
    return u.origin+u.pathname.replace(/\/+$/,"");
  }
  function zh(row,folder){
    if(!Array.isArray(row)||typeof row[0]!=="string")return false;
    return folder?/^https:\/\/www\.zhihu\.com\/collection\/\d+$/.test(row[0]):
      /^https:\/\/(?:zhuanlan\.zhihu\.com\/p\/\d+|www\.zhihu\.com\/(?:question\/\d+(?:\/answer\/\d+)?|pin\/\d+))$/.test(row[0]);
  }
  async function navigate(url){
    await open(url);
    for(let n=0;n<32;n++){
      await pause(500);guard();
      const s=await request("capture_status");
      if(s.ready&&s.url&&identity(s.url)===identity(url)){await pause(650);guard();return}
      if(s.url&&/\/(signin|unhuman|captcha|login)(?:[/?]|$)/.test(s.url))throw Error("请先在网页窗口登录或完成验证。");
    }
    throw Error("网页未加载完成，请在网页窗口检查。");
  }
  async function clip(row,position=""){
    guard();
    if(row)await navigate(row[0]);
    tell(position+"正在读取正文…");
    let page=await request("capture_extract",{batch:!!row});
    if(page.blocked&&row){await pause(1000);guard();page=await request("capture_extract",{batch:true})}
    if(page.blocked||!page.html)throw Error(page.blocked||"没有提取到正文，请展开文章后重试。");
    if(row&&identity(page.url)!==identity(row[0]))throw Error("网页已跳转，请手动保存。");
    if(page.warning){
      if(row)throw Error(page.warning);
      if(!confirm(String(page.warning).slice(0,500)+"\n继续保存？"))return;
    }
    const [existing]=await request("capture_existing",{urls:[page.url]});
    if(existing)return {id:existing,duplicate:true};
    const photos=[];
    let size=0;
    const count=Math.min(200,page.images?.length||0);
    for(let i=0;i<count;i++){
      guard();
      tell(position+"保存图片 "+(i+1)+" / "+count);
      const image=await request("capture_image",{index:i,url:page.url}).catch(()=>null);
      if(typeof image==="string"&&image.length<=12*1024*1024&&size+image.length<=60*1024*1024){
        photos[i]=image;size+=image.length;
      }
    }
    guard();
    return request("capture_save",{...page,photos,collectAt:row?.[2]||0,collectDay:!!row?.[3]});
  }
  $("captureNow").onclick=wrap(async()=>{
    await flush();
    const result=await clip();
    if(!result)return;
    await afterImport(result.id);
    tell(result.duplicate?"书架已有这篇文章，已打开。":"已保存正文"+(result.total?"，离线图片 "+result.saved+" / "+result.total:"")+"。");
  });
  async function render(folder){
    const exists=folder?[]:await request("capture_existing",{urls:rows.map(row=>row[0])});
    pending=rows.filter((row,i)=>!exists[i]);
    $("queue").hidden=false;
    $("batch").hidden=folder||!pending.length;
    $("queueName").textContent=folder?"选择收藏夹":"未保存 "+pending.length+" / "+rows.length;
    $("queueList").replaceChildren();
    rows.forEach((row,i)=>{
      const button=document.createElement("button");
      button.style.cssText="width:100%;display:block;text-align:left;overflow:hidden;text-overflow:ellipsis;white-space:nowrap";
      button.textContent=(exists[i]?"✓　":"")+(row[1]||row[0]);
      button.title=row[0];
      button.onclick=wrap(async()=>{
        if(folder){await navigate(row[0]);await collect()}
        else if(exists[i]){await afterImport(exists[i]);dialog.close()}
        else await open(row[0]);
      });
      $("queueList").append(button);
    });
  }
  async function collect(expected=""){
    const found=new Map();
    let data=await request("capture_list");
    if(data.blocked)throw Error(data.blocked);
    const folder=!!data.index;
    const base=!folder&&/^\d+$/.test(data.folder)?"https://www.zhihu.com/collection/"+data.folder:"";
    if(expected&&base!==expected)throw Error("当前页面与自动导入的收藏夹不符，请检查登录状态。");
    let truncated=false;
    for(let page=1;page<=50;page++){
      guard();
      if(data.blocked)throw Error(data.blocked);
      if(!!data.index!==folder||(base&&!base.endsWith("/"+data.folder)))throw Error("收藏页面已切换。");
      for(const r of data.rows||[])if(zh(r,folder))found.set(r[0],r);
      tell("第 "+page+" 页，已找到 "+found.size+" 项。");
      if(!data.next)break;
      truncated=true;
      if(page===50||found.size>=5000||!await request("capture_next"))break;
      const signature=JSON.stringify(data.rows);
      for(let n=0;n<12;n++){
        await pause(600);guard();
        const next=await request("capture_list");
        if(next.blocked)throw Error(next.blocked);
        if(next.rows?.length&&JSON.stringify(next.rows)!==signature){data=next;truncated=false;break}
      }
      if(truncated)break;
    }
    rows=[...found.values()];
    currentFolder=base;
    watchState();
    await render(folder);
    tell(truncated?"分页未完成，已列出当前读到的内容。":!rows.length?"未发现可导入内容，请检查网页是否加载完成。":folder?"选择一个收藏夹继续。":"已过滤书架已有链接。点击条目可在网页窗口查看。");
  }
  $("collection").onclick=wrap(collect);
  async function batch(){
    await flush();
    let saved=0,missed=0,problem="";
    try{
      for(const [i,row] of pending.entries()){
        guard();
        const result=await clip(row,"第 "+(i+1)+" / "+pending.length+" 篇　");
        if(!result.duplicate){saved++;missed+=result.total-result.saved}
        await pause(1000);
      }
    }catch(e){problem=e.message||String(e)}
    finally{
      if(saved)await afterImport();
      await render(false);
      tell("新增 "+saved+" 篇"+(missed?"，未能离线保存 "+missed+" 张图片":"")+"。"+(problem?"\n"+problem+" 可手动处理后继续。":""));
    }
  }
  $("batch").onclick=wrap(batch);
  const watched=localStorage.getItem("zhFolder");
  if(watched&&zh([watched],true)){
    const start=wrap(async()=>{
      dialog.showModal();
      await navigate(watched);
      await collect(watched);
      if(pending.length)await batch();
      else tell("此收藏夹暂无新文章。");
    });
    if(document.readyState==="complete")start();
    else window.addEventListener("load",start,{once:true});
  }
})();
