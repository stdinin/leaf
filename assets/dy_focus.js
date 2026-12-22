(()=>{
// Distraction-free Douyin Collections guard + mobile-width reflow for Leaf WebView.
// - Kills body inline min-width:1024px, hides left sidebar/header/profile-card/#user-tabbar/footer.
// - Reflows Collections grid into 2-column mobile cards and stacks 收藏夹 folder view cleanly.
// - Converts #videoSideCard (desktop 336px side column that crushes player to 54px) into a mobile bottom sheet
//   so the video plays full-width and comments remain spacious, readable & interactive.
const FAV_URL='https://www.douyin.com/user/self?showTab=favorite_collection'
const STYLE_ID='leaf-dy-focus-style'
const STATE=window.__leafDyState||(window.__leafDyState={unlocked:false,installed:false,lastBlock:0,lastLoginHint:0,redirecting:false,readySent:false,lastModalId:'',userOpenedSide:false})

function isAuthHost(h){
 h=(h||'').toLowerCase()
 return h==='sso.douyin.com'||h==='passport.douyin.com'||h==='open.douyin.com'||h==='verify.snssdk.com'||h==='rmc.bytedance.com'
}

function ensureViewport(){
 if(isAuthHost(location.hostname))return
 let vp=document.querySelector('meta[name="viewport"]')
 if(!vp){
  vp=document.createElement('meta')
  vp.name='viewport'
  if(document.head)document.head.appendChild(vp)
 }
 if(vp&&!/width\s*=\s*device-width/i.test(vp.content||'')){
  vp.content='width=device-width, initial-scale=1.0, maximum-scale=2.0'
 }
}

function visible(el){
 return !!(el&&el.getClientRects&&el.getClientRects().length>0&&getComputedStyle(el).visibility!=='hidden'&&getComputedStyle(el).display!=='none')
}

function hasLoginOrCaptcha(){
 if(isAuthHost(location.hostname))return true
 if(/^\/(?:passport|login|verify|captcha)/.test(location.pathname))return true
 if([...document.querySelectorAll('#login-pannel,[id*="login-full-panel"],.login-mask-enter-done,.captcha_verify_container,[class*="captcha_verify"],iframe[src*="verify"],iframe[src*="captcha"]')].some(visible))return true
 // Unauthenticated /user/self shows "登录后即可观看喜欢、收藏的视频"
 if(location.pathname.replace(/\/+$/,'')==='/user/self'&&!document.querySelector('[data-e2e="scroll-list"] li, [data-e2e="user-post-list"] a[href*="/video/"]')){
  const txt=(document.body&&document.body.innerText||'').slice(0,400)
  if(/(登录后即可观看|扫码登录|验证码登录|未登录)/.test(txt))return true
 }
 return false
}

function isAllowedUrl(raw){
 if(!raw)return true
 let u
 try{u=new URL(raw,location.href)}catch(e){return false}
 if(u.protocol!=='https:')return false
 const h=u.hostname.toLowerCase()
 if(isAuthHost(h))return true
 if(h!=='www.douyin.com'&&h!=='douyin.com')return false
 const p=u.pathname.replace(/\/+$/,'')
 if(/^\/(?:passport|login|verify|captcha)/.test(p))return true
 if(p==='/user/self'){
  const tab=u.searchParams.get('showTab')
  return !tab||tab==='favorite_collection'
 }
 if(/^\/(?:video|note)\/[0-9]+$/.test(p))return true
 return false
}

function notifyBlocked(msg){
 const now=Date.now()
 if(now-STATE.lastBlock<1500)return
 STATE.lastBlock=now
 if(window.LeafDy&&window.LeafDy.blocked)window.LeafDy.blocked(msg||'专注模式：仅限浏览抖音收藏')
}

function focusActive(){
 return !STATE.unlocked&&!hasLoginOrCaptcha()
}

function buildCss(){
 return [
  'html,body,#root,#root>div{width:100%!important;max-width:100vw!important;min-width:0!important;overflow-x:hidden!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  /* Hide left navigation sidebar, top search header, footer, follow icon, and runtime-tagged chrome */
  '[data-e2e="douyin-navigation"],header,[data-e2e="page-footer"],.user-page-footer,#user-tabbar,[data-e2e="feed-follow-icon"],.leaf-dy-hide{display:none!important}',
  /* Reclaim 72px sidebar & 30px desktop gutter on /user/self */
  '[data-e2e="user-detail"],[data-e2e="user-detail"]>div,[data-e2e="user-post-list"],[data-e2e="scroll-list"]{width:100%!important;max-width:100vw!important;min-width:0!important;margin-left:0!important;margin-right:0!important;left:0!important;box-sizing:border-box!important}',
  '[data-e2e="user-detail"]{padding:4px 8px 24px!important}',
  '[data-e2e="user-post-list"],[data-e2e="scroll-list"]{padding-left:0!important;padding-right:0!important}',
  /* Collections sub-tabs (收藏夹 / 视频 / 音乐 / 合集 / 短剧) flush at top */
  '[role="tablist"].semi-tabs-bar-button{width:100%!important;max-width:100%!important;min-width:0!important;display:flex!important;flex-wrap:wrap!important;gap:6px!important;padding:4px 0 8px!important;margin:0!important}',
  '.semi-tabs-tab-button{margin:0!important;flex:0 0 auto!important}',
  /* 2-column responsive video grid on phone (replaces 3-col 892px desktop grid) */
  '[data-e2e="user-post-list"] ul,[data-e2e="scroll-list"] ul{display:grid!important;grid-template-columns:repeat(2,minmax(0,1fr))!important;gap:8px!important;width:100%!important;max-width:100%!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  '[data-e2e="user-post-list"] li,[data-e2e="scroll-list"] li{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  '[data-e2e="user-post-list"] li a,[data-e2e="scroll-list"] li a{width:100%!important;max-width:100%!important;min-width:0!important;display:block!important;box-sizing:border-box!important}',
  '[data-e2e="user-post-list"] li img,[data-e2e="scroll-list"] li img{width:100%!important;height:auto!important;max-width:100%!important;object-fit:cover!important}',
  /* Stack 收藏夹 folder list & folder items vertically on phone */
  '.leaf-dy-folder-wrap{display:flex!important;flex-direction:column!important;width:100%!important;max-width:100%!important;min-width:0!important;gap:8px!important}',
  '.leaf-dy-folder-wrap>div{width:100%!important;max-width:100%!important;min-width:0!important;margin:0!important}',
  /* Video modal player: full-bleed 100% phone width even when comments bottom sheet opens */
  '[data-e2e="modal-video-container"],.modal-video-container,#slideMode,[data-e2e="feed-active-video"]{width:100vw!important;max-width:100vw!important;min-width:0!important;left:0!important;right:0!important;overflow:hidden!important}',
  '[data-e2e="modal-video-container"] .xgplayer,#slideMode .xgplayer{width:100%!important;max-width:100vw!important;min-width:0!important}',
  '[data-e2e="modal-video-container"] video,#slideMode video{max-width:100vw!important}',
  /* Turn desktop 336px right sidebar (#videoSideCard) into a native mobile bottom sheet */
  '#videoSideCard,#relatedVideoCard{position:fixed!important;left:0!important;right:0!important;bottom:0!important;top:auto!important;width:100vw!important;max-width:100vw!important;min-width:0!important;height:62vh!important;max-height:68vh!important;z-index:9999!important;border-radius:14px 14px 0 0!important;box-shadow:0 -4px 20px rgba(0,0,0,0.45)!important;overflow:hidden!important;box-sizing:border-box!important}',
  '#videoSideCard #merge-all-comment-container,#relatedVideoCard #merge-all-comment-container{width:100%!important;max-width:100%!important;min-width:0!important;height:calc(62vh - 48px)!important;box-sizing:border-box!important}',
  '#videoSideCard [data-e2e="comment-list"],#relatedVideoCard [data-e2e="comment-list"]{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '#videoSideCard [data-e2e="comment-item"],#relatedVideoCard [data-e2e="comment-item"]{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  /* Keep comment links to user profiles/search non-escaping */
  '[data-e2e="comment-item"] a[href*="/user/"],[data-e2e="comment-item"] a[href*="/search/"]{pointer-events:none!important}',
  /* Compact modal close button so it never overlaps content */
  '.leaf-dy-close-btn{top:10px!important;left:10px!important;width:38px!important;height:38px!important}'
 ].join('\n')
}

function syncCss(){
 const active=focusActive()
 let style=document.getElementById(STYLE_ID)
 if(!active){
  if(style)style.remove()
  return
 }
 if(!style){
  style=document.createElement('style')
  style.id=STYLE_ID
  style.textContent=buildCss()
  ;(document.head||document.documentElement).appendChild(style)
 }
}

function findSideCloseBtn(side){
 if(!side)return null
 const btns=side.querySelectorAll('button,[role="button"],div,svg')
 for(const b of btns){
  const al=(b.getAttribute&&b.getAttribute('aria-label')||'')
  const cls=typeof b.className==='string'?b.className:''
  if(/关闭|close/i.test(al)||/close/i.test(cls))return b.closest('button,[role="button"],div')||b
 }
 // Top-right X icon inside #videoSideCard header
 const sr=side.getBoundingClientRect()
 for(const el of side.querySelectorAll('div,button,span')){
  const r=el.getBoundingClientRect()
  if(r.width>=16&&r.width<=44&&r.height>=16&&r.height<=44&&r.top<=sr.top+56&&r.right>=sr.right-48&&el.querySelector('svg')){
   return el
  }
 }
 return null
}

function cleanDom(){
 ensureViewport()
 const loginNow=hasLoginOrCaptcha()
 if(loginNow){
  STATE.readySent=false
  const now=Date.now()
  if(now-STATE.lastLoginHint>10000){
   STATE.lastLoginHint=now
   if(window.LeafDy&&window.LeafDy.loginNeeded)window.LeafDy.loginNeeded()
  }
 }else if(!STATE.unlocked&&!STATE.readySent&&isAllowedUrl(location.href)){
  STATE.readySent=true
  if(window.LeafDy&&window.LeafDy.onReady)window.LeafDy.onReady()
 }

 syncCss()
 if(!focusActive())return

 // 1. Hide profile banner/avatar/bio block above #user-tabbar (without hardcoding hashed class names)
 const userInfo=document.querySelector('[data-e2e="user-info"]')
 const tabbar=document.getElementById('user-tabbar')
 if(userInfo&&tabbar){
  let blk=userInfo
  while(blk&&blk.parentElement&&!blk.parentElement.contains(tabbar))blk=blk.parentElement
  if(blk&&!blk.contains(tabbar))blk.classList.add('leaf-dy-hide')
 }

 // 2. Ensure primary 收藏 tab is active on /user/self
 if(tabbar){
  for(const t of tabbar.querySelectorAll('[role="tab"],.semi-tabs-tab')){
   if((t.textContent||'').trim().startsWith('收藏')){
    if(t.getAttribute('aria-selected')!=='true'&&!t.classList.contains('semi-tabs-tab-active')){
     t.click()
    }
    break
   }
  }
 }

 // 3. Hide desktop right-side "批量管理" / "搜索你收藏的作品" if pushed wide, and stack 收藏夹 master-detail
 for(const el of document.querySelectorAll('[data-e2e="user-detail"] div')){
  const txt=(el.textContent||'').trim()
  if(txt==='新建收藏夹'&&el.parentElement&&el.parentElement.parentElement){
   const parent=el.parentElement.parentElement
   if(parent.children.length>=2&&getComputedStyle(parent).display==='flex'){
    parent.classList.add('leaf-dy-folder-wrap')
   }
  }
 }

 // 4. Modal player & #videoSideCard bottom-sheet hygiene
 const modal=document.querySelector('[data-e2e="modal-video-container"],.modal-video-container')
 if(modal){
  // Shrink oversized 64x64 close button at top-left
  for(const el of modal.querySelectorAll('div,button')){
   const r=el.getBoundingClientRect()
   if(r.left>=10&&r.left<=60&&r.top>=10&&r.top<=60&&r.width>=52&&r.width<=76&&r.height>=52&&r.height<=76&&el.querySelector('svg')){
    el.classList.add('leaf-dy-close-btn')
    break
   }
  }
  // Hide "听抖音" / AI rail icon inside player
  for(const el of modal.querySelectorAll('div,button')){
   const t=(el.textContent||'').trim()
   if((t==='听抖音'||t==='AI')&&el.children.length<=3&&!el.closest('#videoSideCard')){
    el.classList.add('leaf-dy-hide')
   }
  }
  // Auto-close #videoSideCard once on fresh modal open if Douyin auto-opened it without user tapping comment icon
  const modalId=new URLSearchParams(location.search).get('modal_id')||'open'
  if(modalId!==STATE.lastModalId){
   STATE.lastModalId=modalId
   STATE.userOpenedSide=false
  }
  const side=document.querySelector('#videoSideCard,#relatedVideoCard')
  if(side&&visible(side)){
   // Hide distraction tabs inside #videoSideCard (AI / TA的作品 / 合集 / 相关推荐), keep 评论 & 收藏夹
   for(const tab of side.querySelectorAll('[role="tab"],.semi-tabs-tab')){
    const label=(tab.textContent||'').trim()
    if(/^(AI|TA的作品|合集|相关推荐)$/.test(label))tab.classList.add('leaf-dy-hide')
   }
   // Hide "大家都在搜" search bait inside comments panel
   for(const el of side.querySelectorAll('#merge-all-comment-container div,#merge-all-comment-container a')){
    const t=(el.textContent||'').trim()
    if(t.startsWith('大家都在搜')&&t.length<80&&el.children.length<=3){
     el.classList.add('leaf-dy-hide')
    }
   }
   if(!STATE.userOpenedSide){
    const closeBtn=findSideCloseBtn(side)
    if(closeBtn){
     STATE.userOpenedSide=true // only auto-dismiss once per modal_id
     closeBtn.click()
    }
   }
  }
 }else{
  STATE.lastModalId=''
  STATE.userOpenedSide=false
 }

 // 5. Strip target="_blank" on allowed links so cards never spawn popups
 for(const a of document.querySelectorAll('a[target="_blank"][href]')){
  if(isAllowedUrl(a.href))a.removeAttribute('target')
 }

 // 6. Enforce current URL inside allowlist
 if(!isAllowedUrl(location.href)&&!STATE.redirecting){
  STATE.redirecting=true
  notifyBlocked()
  location.replace(FAV_URL)
  setTimeout(()=>{STATE.redirecting=false},1500)
 }
}

function installGuards(){
 if(STATE.installed)return
 STATE.installed=true

 // Track when user explicitly taps comment icon so #videoSideCard stays open as bottom sheet
 document.addEventListener('click',e=>{
  if(!focusActive())return
  const el=e.target&&e.target.closest?e.target:null
  if(!el)return
  if(el.closest('[data-e2e="feed-comment-icon"]')){
   STATE.userOpenedSide=true
   setTimeout(cleanDom,60)
   setTimeout(cleanDom,300)
   return
  }
  const a=el.closest('a[href]')
  if(a){
   const raw=(a.getAttribute('href')||'').trim()
   if(!raw||raw==='#'||raw.startsWith('#')||/^javascript:/i.test(raw))return
   if(!isAllowedUrl(a.href)){
    e.preventDefault();e.stopPropagation();e.stopImmediatePropagation()
    notifyBlocked()
    return
   }
   if(a.target==='_blank')a.removeAttribute('target')
  }
 },true)

 // Keep window.open inside same tab if allowed, block otherwise
 const origOpen=window.open
 if(typeof origOpen==='function'){
  window.open=function(url){
   if(focusActive()){
    if(!url||!isAllowedUrl(String(url))){
     notifyBlocked()
     return null
    }
    location.href=new URL(String(url),location.href).href
    return window
   }
   return origOpen.apply(this,arguments)
  }
 }

 // Wrap SPA history navigation
 for(const fn of ['pushState','replaceState']){
  const orig=history[fn]
  if(typeof orig!=='function')continue
  history[fn]=function(state,title,url){
   if(focusActive()&&url!=null&&!isAllowedUrl(String(url))){
    notifyBlocked()
    return
   }
   const res=orig.apply(this,arguments)
   setTimeout(cleanDom,50)
   return res
  }
 }

 window.addEventListener('popstate',()=>setTimeout(cleanDom,60))

 const observer=new MutationObserver(()=>{
  if(STATE.timer)return
  STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},120)
 })
 observer.observe(document.documentElement,{childList:true,subtree:true})
}

window.__leafDyIsAllowed=isAllowedUrl
window.__leafDyBack=function(){
 // 1. Close comments bottom sheet first if open
 const side=document.querySelector('#videoSideCard,#relatedVideoCard')
 if(side&&visible(side)){
  const closeSide=findSideCloseBtn(side)
  if(closeSide){closeSide.click();return true}
 }
 // 2. Close video modal second if open
 const modal=document.querySelector('[data-e2e="modal-video-container"],.modal-video-container')
 if(modal&&visible(modal)){
  const closeModal=modal.querySelector('.leaf-dy-close-btn,[data-e2e="modal-close"]')
  if(closeModal&&visible(closeModal)){closeModal.click();return true}
  if(new URLSearchParams(location.search).has('modal_id')){history.back();return true}
 }
 return false
}
window.__leafDyApply=function(cfg){
 if(cfg&&typeof cfg.unlocked==='boolean')STATE.unlocked=cfg.unlocked
 STATE.redirecting=false
 installGuards()
 cleanDom()
}
})()
