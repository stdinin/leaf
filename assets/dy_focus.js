(()=>{
// Distraction-free Douyin Collections guard + mobile-width reflow for Leaf WebView.
// - Kills body inline min-width:1024px, hides left sidebar/header/profile-card/#user-tabbar/footer.
// - Reflows Collections grid into a responsive portrait/landscape grid and stacks 收藏夹 folder view cleanly.
// - Converts #videoSideCard (desktop 336px side column that crushes player to 54px) into a mobile bottom sheet
//   so the video plays full-width and comments remain spacious, readable & interactive.
const FAV_URL='https://www.douyin.com/user/self?showTab=favorite_collection'
const STYLE_ID='leaf-dy-focus-style'
const STATE=window.__leafDyState||(window.__leafDyState={unlocked:false,installed:false,lastBlock:0,lastLoginHint:0,redirecting:false,readySent:false,lastModalId:'',userOpenedSide:false})

// Android may inject while loading and again onPageFinished.
if(STATE.installed&&window.__leafDyApply)return
const MODAL='[data-e2e="modal-video-container"],.modal-video-container'
const SIDE='#videoSideCard,#relatedVideoCard'
const getVisible=selector=>Array.from(document.querySelectorAll(selector)).find(visible)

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
  vp.content='width=device-width, initial-scale=1.0, user-scalable=yes'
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
  '#root>[data-e2e="user-detail"],[data-e2e="user-detail"]{padding:4px 10px 24px!important}',
  '[data-e2e="user-post-list"],[data-e2e="scroll-list"]{padding-left:0!important;padding-right:0!important}',
  /* The native tabs remain actionable, and a long tab list can pan horizontally. */
  '[role="tablist"].semi-tabs-bar-button{width:100%!important;max-width:100%!important;min-width:0!important;display:flex!important;align-items:center!important;flex-wrap:nowrap!important;gap:6px!important;overflow-x:auto!important;overscroll-behavior-x:contain!important;padding:4px 0 10px!important;margin:0!important;box-sizing:border-box!important;height:auto!important;scrollbar-width:none}',
  '[role="tablist"].semi-tabs-bar-button::-webkit-scrollbar{display:none}',
  '.semi-tabs-tab-button{display:flex!important;align-items:center!important;justify-content:center!important;white-space:nowrap!important;font-size:15px!important;padding:0 10px!important;box-sizing:border-box!important;min-width:44px!important;min-height:44px!important;touch-action:manipulation!important;margin:0!important;flex:0 0 auto!important}',
  /* Limit grid rules to the gallery. Nested menu items and comment replies are not cards. */
  '[data-e2e="user-post-list"]>ul,[data-e2e="scroll-list"] ul{display:grid!important;grid-template-columns:repeat(2,minmax(0,1fr))!important;gap:14px 10px!important;width:100%!important;max-width:100%!important;min-width:0!important;margin:0!important;padding:0!important;box-sizing:border-box!important;list-style:none!important}',
  '@media (min-width:540px){[data-e2e="user-post-list"]>ul,[data-e2e="scroll-list"] ul{grid-template-columns:repeat(3,minmax(0,1fr))!important}}',
  '@media (min-width:760px){[data-e2e="user-post-list"]>ul,[data-e2e="scroll-list"] ul{grid-template-columns:repeat(auto-fill,minmax(174px,1fr))!important}}',
  '[data-e2e="user-post-list"]>ul>li,[data-e2e="scroll-list"] ul>li{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;margin:0!important;padding:0!important;box-sizing:border-box!important;overflow-wrap:anywhere!important}',
  '[data-e2e="user-post-list"] li a[href*="/video/"],[data-e2e="user-post-list"] li a[href*="/note/"],[data-e2e="scroll-list"] li a[href*="modal_id"],[data-e2e="scroll-list"] li>a{width:100%!important;max-width:100%!important;min-width:0!important;display:block!important;box-sizing:border-box!important;touch-action:manipulation!important;overflow-wrap:anywhere!important}',
  '[data-e2e="user-post-list"] li>a>div,[data-e2e="scroll-list"] li>a>div{max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '[data-e2e="user-post-list"] li img,[data-e2e="scroll-list"] li img{max-width:100%!important;object-fit:cover!important}',
  '[data-e2e="user-post-list"] li>a>img,[data-e2e="scroll-list"] li>a>img{display:block!important;width:100%!important;height:auto!important;aspect-ratio:3/4!important;margin-bottom:6px!important}',
  /* Allow long folder lists to scroll without burying the selected folder’s videos. */
  '.leaf-dy-folder-wrap{display:flex!important;flex-direction:column!important;width:100%!important;max-width:100%!important;min-width:0!important;gap:10px!important;box-sizing:border-box!important}',
  '.leaf-dy-folder-wrap>div{width:100%!important;max-width:100%!important;min-width:0!important;margin:0!important;box-sizing:border-box!important;overflow-wrap:anywhere!important}',
  '.leaf-dy-folder-wrap>.leaf-dy-folders{max-height:32vh!important;max-height:32dvh!important;overflow-y:auto!important;overflow-x:hidden!important}',
  '.leaf-dy-folders button,.leaf-dy-folders [role="button"]{min-height:44px!important;max-width:100%!important;touch-action:manipulation!important}',
  /* Keep the full player inside the WebView after rotation, including controls. */
  '[data-e2e="modal-video-container"],.modal-video-container,#slideMode,[data-e2e="feed-active-video"]{width:100vw!important;max-width:100vw!important;min-width:0!important;left:0!important;right:0!important;overflow:hidden!important;box-sizing:border-box!important}',
  '[data-e2e="modal-video-container"],.modal-video-container{height:100vh!important;height:100dvh!important;min-height:0!important;top:0!important;--leaf-dy-pane:44vw}',
  '[data-e2e="modal-video-container"] .xgplayer,.modal-video-container .xgplayer,#slideMode .xgplayer{width:100%!important;max-width:100%!important;min-width:0!important;max-height:100vh!important;max-height:100dvh!important;box-sizing:border-box!important}',
  '[data-e2e="modal-video-container"] video,#slideMode video{max-width:100%!important;max-height:100%!important;object-fit:contain!important}',
  '[data-e2e="feed-comment-icon"]{min-width:44px!important;min-height:44px!important;touch-action:manipulation!important}',
  /* One independently scrollable comment panel. Use the shorter side on landscape phones. */
  '#videoSideCard,#relatedVideoCard{--leaf-dy-height:62vh;position:fixed!important;left:0!important;right:0!important;bottom:0!important;top:auto!important;width:100%!important;max-width:100vw!important;min-width:0!important;height:var(--leaf-dy-height)!important;min-height:0!important;z-index:9999!important;border-radius:14px 14px 0 0!important;box-shadow:none!important;overflow:auto!important;overscroll-behavior:contain!important;box-sizing:border-box!important}',
  '#videoSideCard header,#relatedVideoCard header,#videoSideCard [role="tablist"],#relatedVideoCard [role="tablist"]{display:flex!important;align-items:center!important;min-width:0!important;max-width:100%!important;box-sizing:border-box!important;gap:8px!important}',
  '#videoSideCard [role="tablist"],#relatedVideoCard [role="tablist"]{padding-inline-start:10px!important}',
  '#videoSideCard .leaf-dy-side-close,#relatedVideoCard .leaf-dy-side-close{margin-inline-end:6px!important}',
  '#videoSideCard [role="tab"],#relatedVideoCard [role="tab"]{min-height:44px!important;min-width:44px!important;display:flex!important;align-items:center!important;justify-content:center!important;touch-action:manipulation!important}',
  '#videoSideCard .leaf-dy-hide,#relatedVideoCard .leaf-dy-hide{display:none!important}',
  '#videoSideCard #merge-all-comment-container,#relatedVideoCard #merge-all-comment-container{width:100%!important;max-width:100%!important;min-width:0!important;height:calc(var(--leaf-dy-height) - 48px)!important;min-height:0!important;overflow-y:auto!important;overscroll-behavior-y:contain!important;box-sizing:border-box!important;padding-inline:12px!important;padding-bottom:env(safe-area-inset-bottom)}',
  '#videoSideCard [data-e2e="comment-list"],#relatedVideoCard [data-e2e="comment-list"],#videoSideCard [data-e2e="comment-item"],#relatedVideoCard [data-e2e="comment-item"]{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important;overflow-wrap:anywhere!important}',
  '#merge-all-comment-container [data-e2e="comment-item"]>*{min-width:0!important;max-width:100%!important;box-sizing:border-box!important}',
  '[data-e2e="comment-item"] .comment-reply-expand-btn,[data-e2e="comment-item"] button{min-height:40px!important;touch-action:manipulation!important}',
  '[data-e2e="comment-item"] a[href*="/user/"],[data-e2e="comment-item"] a[href*="/search/"]{pointer-events:none!important}',
  '.leaf-dy-side-close,.leaf-dy-close-btn{min-width:44px!important;min-height:44px!important;flex-shrink:0!important;box-sizing:border-box!important;touch-action:manipulation!important}',
  '.leaf-dy-close-btn{top:6px!important;left:6px!important;width:44px!important;height:44px!important;z-index:99!important}',
  '@media (orientation:portrait),(max-width:599px){.leaf-dy-side-open #slideMode,.leaf-dy-side-open [data-e2e="feed-active-video"],.leaf-dy-side-open #slideMode .xgplayer{align-self:flex-start!important;height:38vh!important;max-height:38vh!important;height:38dvh!important;max-height:38dvh!important;min-height:0!important}}',
  '@supports(height:100dvh){#videoSideCard,#relatedVideoCard{--leaf-dy-height:62dvh}}',
  '@media (min-width:960px){[data-e2e="modal-video-container"],.modal-video-container{--leaf-dy-pane:420px}}',
  '@media (orientation:landscape) and (min-width:600px){#videoSideCard,#relatedVideoCard{--leaf-dy-height:100vh;left:auto!important;width:var(--leaf-dy-pane,44vw)!important;border-radius:0!important}.leaf-dy-side-open #slideMode,.leaf-dy-side-open [data-e2e="feed-active-video"]{width:calc(100vw - var(--leaf-dy-pane))!important;max-width:calc(100vw - var(--leaf-dy-pane))!important}@supports(height:100dvh){#videoSideCard,#relatedVideoCard{--leaf-dy-height:100dvh}}}'
 ].join('\n')
}

function syncCss(active){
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

function scheduleClean(){
 if(STATE.timer)return
 STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},60)
}

// Some modals are mounted once and then only toggle display. Don't observe
// every animation or style mutation on the player or gallery itself.
const observedOverlays=new WeakSet()
const overlayObserver=new MutationObserver(scheduleClean)
function watchOverlays(){
 for(const node of document.querySelectorAll(MODAL+','+SIDE)){
  if(observedOverlays.has(node))continue
  observedOverlays.add(node)
  overlayObserver.observe(node,{attributes:true,attributeFilter:['style','class','hidden','aria-hidden']})
 }
}

function findSideCloseBtn(side){
 if(!side)return null
 for(const el of side.querySelectorAll('.leaf-dy-side-close,[aria-label*="关闭"],[aria-label*="close" i],[class*="close" i],[title*="关闭"]')){
  if(el.closest('[data-e2e="comment-item"]')||!visible(el))continue
  return el.closest('button,[role="button"]')||el
 }
 // A hashed class name is common. Only consider the icon at top-right.
 const sr=side.getBoundingClientRect()
 for(const icon of side.querySelectorAll('svg')){
  if(icon.closest('[role="tab"],[data-e2e="comment-item"]'))continue
  const el=icon.closest('button,[role="button"],div,span')
  if(!el||el===side)continue
  const r=el.getBoundingClientRect()
  if(r.width>=16&&r.width<=48&&r.height>=16&&r.height<=48&&r.top>=sr.top-1&&r.top<=sr.top+56&&r.right>=sr.right-48&&visible(el))return el
 }
 return null
}

function findModalCloseBtn(modal){
 for(const el of modal.querySelectorAll('.leaf-dy-close-btn,[data-e2e="modal-close"],[aria-label="关闭"],[aria-label="关闭视频"]')){
  if(!el.closest(SIDE)&&visible(el))return el
 }
 for(const icon of modal.querySelectorAll('svg')){
  if(icon.closest(SIDE))continue
  const el=icon.closest('div,button,[role="button"]')
  if(!el||el===modal)continue
  const r=el.getBoundingClientRect()
  if(r.left>=0&&r.left<=60&&r.top>=0&&r.top<=60&&r.width>=36&&r.width<=76&&r.height>=36&&r.height<=76&&visible(el))return el
 }
 return null
}

function fitFolders(){
 const root=document.querySelector('[data-e2e="user-detail"]')
 if(!root||root.querySelector('.leaf-dy-folder-wrap .leaf-dy-folders'))return
 // Skip the entire video list, even when it contains thousands of cards.
 const walker=document.createTreeWalker(root,NodeFilter.SHOW_TEXT|NodeFilter.SHOW_ELEMENT,{
  acceptNode:n=>n.nodeType===3?NodeFilter.FILTER_ACCEPT:
   n.matches('[data-e2e="scroll-list"],script,style')?NodeFilter.FILTER_REJECT:NodeFilter.FILTER_SKIP
 })
 while(walker.nextNode()){
  if(walker.currentNode.nodeValue.trim()!=='新建收藏夹')continue
  let folders=walker.currentNode.parentElement.parentElement
  while(folders&&root.contains(folders)&&folders!==root&&folders.parentElement!==root){
   const parent=folders.parentElement
   if(parent.children.length>=2&&getComputedStyle(parent).display==='flex'){
    folders.classList.add('leaf-dy-folders')
    parent.classList.add('leaf-dy-folder-wrap')
    return
   }
   folders=parent
  }
 }
}

function modalKey(){
 return new URLSearchParams(location.search).get('modal_id')||location.pathname
}

function fitOverlay(modal){
 watchOverlays()
 const side=getVisible(SIDE)
 if(!modal){
  STATE.lastModalId=''
  STATE.userOpenedSide=false
 }else{
  const id=modalKey()
  if(id!==STATE.lastModalId){
   STATE.lastModalId=id
   STATE.userOpenedSide=false
  }
  modal.classList.toggle('leaf-dy-side-open',!!side)
  const btn=findModalCloseBtn(modal)
  if(btn)btn.classList.add('leaf-dy-close-btn')
  // The rail is a sibling of the comment button. Never hide matching words
  // inside a real comment, video caption or folder title.
  const comment=modal.querySelector('[data-e2e="feed-comment-icon"]')
  const rail=comment&&comment.parentElement
  if(rail){
   for(const el of rail.querySelectorAll('div,button')){
    if(el.children.length<=3&&!el.closest(SIDE)&&/^(听抖音|AI)$/.test(el.textContent.trim()))el.classList.add('leaf-dy-hide')
   }
  }
 }
 if(!side)return
 const close=findSideCloseBtn(side)
 if(close)close.classList.add('leaf-dy-side-close')
 for(const tab of side.querySelectorAll('[role="tab"],.semi-tabs-tab')){
  tab.classList.toggle('leaf-dy-hide',/^(AI|TA的作品|合集|相关推荐)$/.test(tab.textContent.trim()))
 }
 // Hide just the search suggestion, never an ancestor containing the feed.
 const comments=side.querySelector('#merge-all-comment-container')
 if(comments){
  for(const el of comments.querySelectorAll(':scope>div,:scope>a,:scope>div>a,:scope>div>div')){
   if(el.closest('[data-e2e="comment-item"],[data-e2e="comment-list"]')||el.querySelector('[data-e2e="comment-item"],[data-e2e="comment-list"]'))continue
   const t=el.textContent.trim()
   if(t.startsWith('大家都在搜')&&t.length<80)el.classList.add('leaf-dy-hide')
  }
 }
 if(modal&&!STATE.userOpenedSide&&close){
  STATE.userOpenedSide=true
  close.click()
 }
}

function cleanDom(){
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

 const active=!STATE.unlocked&&!loginNow
 if(active)ensureViewport()
 syncCss(active)
 if(!active)return

 // Hide profile banner/avatar/bio block above #user-tabbar (without hardcoding hashed class names)
 const userInfo=document.querySelector('[data-e2e="user-info"]')
 const tabbar=document.getElementById('user-tabbar')
 if(userInfo&&tabbar){
  let blk=userInfo
  while(blk&&blk.parentElement&&!blk.parentElement.contains(tabbar))blk=blk.parentElement
  if(blk&&!blk.contains(tabbar))blk.classList.add('leaf-dy-hide')
 }

 // Ensure primary 收藏 tab is active on /user/self
 if(tabbar){
  for(const t of tabbar.querySelectorAll('[role="tab"],.semi-tabs-tab')){
   if((t.textContent||'').trim().startsWith('收藏')){
    if(t.getAttribute('aria-selected')!=='true'&&!t.classList.contains('semi-tabs-tab-active')){
     // Avoid repeated SPA clicks while a slow tab change is in flight.
     if(Date.now()-(STATE.lastTabClick||0)>1500){
      STATE.lastTabClick=Date.now()
      t.click()
     }
    }else STATE.lastTabClick=0
    break
   }
  }
 }

 // Fit the folder selector and the active player/comment panel.
 const modal=getVisible(MODAL)
 if(!modal)fitFolders()
 fitOverlay(modal)

 // Strip target="_blank" on allowed links so cards never spawn popups
 for(const a of document.querySelectorAll('a[target="_blank"][href]')){
  if(isAllowedUrl(a.href))a.removeAttribute('target')
 }

 // Enforce current URL inside allowlist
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
   // A quick tap can arrive before the SPA mutation for modal_id.
   STATE.lastModalId=modalKey()
   STATE.userOpenedSide=true
   scheduleClean()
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
   scheduleClean()
   return res
  }
 }

 window.addEventListener('popstate',scheduleClean)
 const observer=new MutationObserver(records=>{
  if(STATE.timer||records.every(r=>r.target.closest('.xgplayer-progress,.xgplayer-time,.xgplayer-danmu')))return
  scheduleClean()
 })
 observer.observe(document.documentElement,{childList:true,subtree:true})
}

window.__leafDyIsAllowed=isAllowedUrl
window.__leafDyBack=function(){
 if(!focusActive())return false
 // Dismiss a focused editor before closing its containing sheet.
 const side=getVisible(SIDE)
 if(side){
  const editor=document.activeElement
  if(editor&&side.contains(editor)&&(editor.isContentEditable||editor.matches('input,textarea'))){
   editor.blur()
   return true
  }
  const closeSide=findSideCloseBtn(side)
  if(closeSide){closeSide.click();return true}
 }
 // Close video modal second if open
 const modal=getVisible(MODAL)
 if(modal){
  const closeModal=findModalCloseBtn(modal)
  if(closeModal){closeModal.click();return true}
  if(new URLSearchParams(location.search).has('modal_id')){
   if(history.length>1)history.back()
   else location.replace(FAV_URL)
   return true
  }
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
