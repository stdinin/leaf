"use strict";
(() => {
  const {request,flush,afterImport}=window.leaf;
  const panel=(id,title,content)=>{
    const d=document.createElement("dialog");
    d.id=id;
    d.innerHTML='<button class="close" aria-label="关闭">✕</button><h2>'+title+'</h2>'+content+'<p role="status" style="white-space:pre-wrap;overflow-wrap:anywhere"></p>';
    document.body.append(d);
    d.querySelector(".close").onclick=()=>d.close();
    return d;
  };
  const sync=panel("syncBox","与手机同步",[
    '<p>在手机或平板上打开拾页的局域网同步页，在此选择设备，再在手机上确认。请仅在可信网络中交换完整书架。</p>',
    '<div id="devices"></div><div class="row"><input id="address" aria-label="手机 IP" placeholder="手机 IPv4 地址" autocomplete="off"><button id="scan">重新发现</button></div>',
    '<p class="muted" id="network"></p><progress id="transfer" hidden style="width:100%;accent-color:var(--accent)"></progress>',
    '<div class="row"><button class="primary" id="start">双向同步</button><button id="pause" hidden>暂停</button><button id="previous">另存同步前备份</button></div>'
  ].join(""));
  const status=sync.querySelector('[role="status"]');
  const $=id=>document.getElementById(id);
  const delay=n=>new Promise(r=>setTimeout(r,n));
  let busy=false,seq=0;
  const job=(d,fn)=>async()=>{
    try{await fn()}catch(e){d.querySelector('[role="status"]').textContent=e.message||String(e)}
  };
  const scan=job(sync,async()=>{
    const token=++seq;
    $("devices").replaceChildren();
    $("network").textContent="正在查找同一网络中的设备…";
    status.textContent="";
    const {peers,ips}=await request("sync_discover");
    if(token!==seq||busy)return;
    $("network").textContent=(ips.length?"本机 "+ips.join(" · ")+"。":"")+(Object.keys(peers).length?"请选择设备。":"未发现设备，可手动输入 IP。若网络隔离，请改用手机热点。");
    for(const [ip,name] of Object.entries(peers)){
      const b=document.createElement("button");
      b.textContent=(name||"拾页")+"　"+ip;
      b.onclick=()=>{$("address").value=ip;$("start").focus()};
      $("devices").append(b);
    }
  });
  $("scan").onclick=scan;
  $("sync").onclick=()=>{sync.showModal();if(!busy)scan()};
  $("previous").onclick=job(sync,async()=>{if(await request("previous"))status.textContent="已另存上次同步前的 ZIP。"});
  sync.oncancel=e=>{if(busy)e.preventDefault()};
  $("pause").onclick=job(sync,async()=>{await request("sync_cancel");$("pause").disabled=true;status.textContent="正在暂停…"});
  $("start").onclick=job(sync,async()=>{
    const ip=$("address").value.trim();
    if(!ip)throw Error("请选择设备或输入手机 IP。");
    if(busy)return;
    ++seq;busy=true;
    const controls=[...sync.querySelectorAll("button:not(#pause),input")];
    controls.forEach(el=>el.disabled=true);
    status.textContent="正在保存进度…";
    try{
      await flush();
      await request("sync_start",{ip});
      $("pause").hidden=false;
      $("transfer").hidden=false;
      for(;;){
        const s=await request("sync_status");
        $("pause").disabled=!!s.applying;
        if(s.total>0){$("transfer").max=s.total;$("transfer").value=s.done}
        else $("transfer").removeAttribute("value");
        status.textContent=[s.phase,s.total>0?Math.floor(s.done*100/s.total)+"%":"",s.detail].filter(Boolean).join("\n");
        if(!s.running){if(s.ok)await afterImport();break}
        await delay(280);
      }
    }finally{
      busy=false;
      $("pause").hidden=$("transfer").hidden=true;
      $("pause").disabled=false;
      controls.forEach(el=>el.disabled=false);
    }
  });
  const vault=panel("vaultBox","导出到 Obsidian",[
    '<p>在所选文件夹内新建独立的 Leaf 目录。每篇文章保存为 Markdown，附带来源、分类、标签和批注，离线图片存入 media 子目录。</p>',
    '<div class="row"><button id="writeVault" class="primary">选择目录并导出</button><button id="check">检查更新</button></div>',
    '<p class="muted">Leaf Desktop · 0.4.0</p>'
  ].join(""));
  const info=vault.querySelector('[role="status"]');
  $("vault").onclick=()=>{info.textContent="";vault.showModal()};
  $("writeVault").onclick=job(vault,async()=>{
    $("writeVault").disabled=true;
    try{
      await flush();
      info.textContent="正在导出…";
      const count=await request("vault");
      info.textContent=count?"已导出 "+count+" 篇文章。可在 Obsidian 中将新目录作为仓库打开。":"";
    }finally{$("writeVault").disabled=false}
  });
  $("check").onclick=job(vault,async()=>{
    $("check").disabled=true;
    try{
      info.textContent="检查中…";
      const version=await request("update");
      info.textContent=version?"可用版本 "+version:"已是最新版本";
      if(version&&confirm("下载并安装 "+version+"？")){
        await flush();
        info.textContent="正在下载并校验签名…";
        await request("update",{version});
      }
    }finally{$("check").disabled=false}
  });
  const script=document.createElement("script");
  script.src="capture.js";
  document.head.append(script);
})();
