(()=>{
// Distraction-free Bilibili Watch Later guard + mobile-width reflow for Leaf WebView.
// Converts desktop www.bilibili.com (1060px / 1080px fixed widths) into a clean phone layout:
// - /watchlater/list: hides global header/footer/feedback, wraps filter/actions, 2-col card grid.
// - /list/watchlater/: hides header/recs/tags/ads, puts 16:9 player first, keeps comments (Shadow DOM) & playlist.
// - Blocks navigation outside watchlater/login and leaves passport.bilibili.com / captchas untouched.
const WATCHLATER_URL='https://www.bilibili.com/watchlater/list'
const STYLE_ID='leaf-bili-focus-style'
const SHADOW_STYLE_ID='leaf-bili-shadow-style'
const STATE=window.__leafBiliState||(window.__leafBiliState={unlocked:false,installed:false,lastBlock:0,lastLoginHint:0,redirecting:false,resizedFor:'',readySent:false})

function isAuthHost(h){
 h=(h||'').toLowerCase()
 return h==='passport.bilibili.com'||h==='account.bilibili.com'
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
 if([...document.querySelectorAll('.bili-mini-login-wrapper,.bili-mini-mask,.login-panel-popover,.login-scan-box,.geetest_panel,.geetest_widget,.bili-captcha,[class*="geetest" i],iframe[src*="passport.bilibili.com"]')].some(visible))return true
 if(/^\/watchlater/.test(location.pathname)&&!document.querySelector('.video-card')){
  const loginNodes=document.querySelectorAll('.login-btn,.not-login,.no-login,main button,main a')
  for(const n of loginNodes){
   if(visible(n)&&/(立即登录|请先登录|登录查看)/.test((n.textContent||'').trim()))return true
  }
 }
 return false
}

function isAllowedUrl(raw){
 if(!raw)return true
 let u
 try{u=new URL(raw,location.href)}catch(e){return false}
 if(u.protocol!=='https:')return false
 const h=u.hostname.toLowerCase()
 if(h==='passport.bilibili.com')return true
 const p=u.pathname.replace(/\/+$/,'')
 if(h==='account.bilibili.com')return p.startsWith('/account/security')||p.startsWith('/login')||p.startsWith('/h5')
 if(h!=='www.bilibili.com'&&h!=='bilibili.com')return false
 if(p==='/watchlater'||p==='/watchlater/list'||p==='/watchlater/index.html')return true
 if(p==='/list/watchlater')return true
 if(p==='/medialist/play/watchlater'||p.startsWith('/medialist/play/watchlater/'))return true
 if(/^\/bangumi\/play\/(?:ep|ss)[0-9]+$/.test(p))return true
 return false
}

function notifyBlocked(msg){
 const now=Date.now()
 if(now-STATE.lastBlock<1500)return
 STATE.lastBlock=now
 if(window.LeafBili&&window.LeafBili.blocked)window.LeafBili.blocked(msg||'专注模式：仅限浏览 B 站稍后再看')
}

function focusActive(){
 return !STATE.unlocked&&!hasLoginOrCaptcha()
}

function buildCss(){
 return [
  'html,body{width:100%!important;max-width:100vw!important;min-width:0!important;overflow-x:hidden!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  '#biliMainHeader,.bili-header,.bili-header__bar,footer.bili-footer,.bili-footer,.fixed-side-menu,.fixed-sidenav-storage,.video-note-sidebar-panel,.palette-button-wrap,.ad-report,.ad-floor-exp,.slide-ad-exp,.pop-live-small-mode,.video-page-special-card-small,.recommend-list-container,.recommend-list-v1,#reco_list,.reco_list,.video-tag-container,#danmukuBox,.danmaku-box,.leaf-bili-hide{display:none!important}',
  '#app,#app.playlist-app{width:100%!important;max-width:100vw!important;min-width:0!important;min-height:100vh!important;margin:0!important;padding:0!important;overflow-x:hidden!important;box-sizing:border-box!important}',
  /* Watch Later list page (/watchlater/list) */
  'main.watchlater-list,.watchlater-list-slim,.watchlater-list-nav,.breadcrums-nav{position:static!important;top:auto!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;margin-left:0!important;margin-right:0!important;overflow:visible!important;box-sizing:border-box!important}',
  'main.watchlater-list{padding:8px 10px 24px!important}',
  '.watchlater-list-slim{padding-left:0!important;padding-right:0!important}',
  '.watchlater-list-title{height:auto!important;min-height:36px!important;margin:0 0 8px 0!important;display:flex!important;flex-wrap:wrap!important;align-items:center!important;justify-content:space-between!important;gap:8px!important}',
  '.watchlater-list-title-left,.watchlater-list-title-right{display:flex!important;align-items:center!important;gap:6px!important;min-width:0!important;flex-wrap:wrap!important}',
  '.watchlater-list-title__text{font-size:18px!important}',
  '.list-header,.list-header.normal,.leaf-wl-toolbar{position:static!important;top:auto!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;min-height:0!important;padding:4px 0 10px!important;display:flex!important;flex-direction:column!important;align-items:stretch!important;justify-content:flex-start!important;gap:8px!important;overflow:visible!important;box-sizing:border-box!important}',
  '.list-header-filter,.list-header-options{display:flex!important;flex-direction:row!important;flex-wrap:wrap!important;align-items:center!important;justify-content:flex-start!important;gap:6px!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;flex:0 0 auto!important;margin:0!important;padding:0!important}',
  '.list-header-filter__divider,.list-header-filter .divider{display:none!important}',
  '.list-header-filter__btn,.list-header-filter__more,.list-header-filter__more button,.list-header-options .vui_button,.list-header-options .action-btn{width:auto!important;min-width:0!important;padding:0 10px!important;height:32px!important;line-height:32px!important;font-size:13px!important;margin:0!important;flex:0 0 auto!important}',
  '.list-header-filter__more{padding:0!important}',
  '.list-header-options .search-bar{position:relative!important;top:auto!important;right:auto!important;left:auto!important;min-width:0!important;height:32px!important;margin:0!important;display:inline-flex!important;align-items:center!important;box-sizing:border-box!important}',
  '.list-header-options .search-bar.folded{width:34px!important;max-width:34px!important;flex:0 0 34px!important;justify-content:center!important;overflow:hidden!important;padding:0!important}',
  '.list-header-options .search-bar:not(.folded){width:100%!important;max-width:100%!important;flex:1 1 100%!important}',
  '.list-header-options .search-bar input{width:100%!important;min-width:0!important}',
  '.watchlater-list-container.watchlater-list-grid{display:grid!important;grid-template-columns:repeat(2,minmax(0,1fr))!important;gap:10px!important;margin:0 0 10px 0!important;padding:0!important}',
  '.watchlater-list-container.watchlater-list-grid .video-card,.watchlater-list-container.watchlater-list-grid .video-card--grid{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  '.watchlater-list-container:not(.watchlater-list-grid) .video-card{width:100%!important;max-width:100%!important;min-width:0!important;margin:0 0 10px 0!important;box-sizing:border-box!important}',
  '.watchlater-list-container .video-card__left,.watchlater-list-container .bili-video-card,.watchlater-list-container .bili-video-card__wrap,.watchlater-list-container .bili-video-card__cover,.watchlater-list-container .bili-cover-card,.watchlater-list-container .bili-cover-card__thumbnail,.watchlater-list-container .bili-video-card__details{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '.watchlater-list-container.watchlater-list-grid .bili-video-card__cover,.watchlater-list-container.watchlater-list-grid .bili-cover-card,.watchlater-list-container.watchlater-list-grid .bili-cover-card__thumbnail{height:auto!important;aspect-ratio:16/10!important}',
  '.watchlater-list-container.watchlater-list-grid .bili-cover-card__thumbnail img{width:100%!important;height:100%!important;object-fit:cover!important;display:block!important}',
  '.watchlater-list-container .bili-video-card__title{font-size:13px!important;line-height:1.35!important;margin-top:6px!important;height:auto!important}',
  '.watchlater-list-container .bili-video-card__author{pointer-events:none!important}',
  '.watchlater-list-container:not(.watchlater-list-grid) .bili-video-card__wrap{display:flex!important;gap:10px!important;align-items:flex-start!important}',
  '.watchlater-list-container:not(.watchlater-list-grid) .bili-video-card__cover{width:136px!important;flex:0 0 136px!important;aspect-ratio:16/10!important;height:auto!important}',
  '.watchlater-list-container:not(.watchlater-list-grid) .bili-video-card__details{flex:1 1 0!important}',
  /* Watch Later playlist player (/list/watchlater/) */
  '#mirror-vdcon,.playlist-container,.video-container-v1{display:flex!important;flex-direction:column!important;width:100%!important;max-width:100vw!important;min-width:0!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  '.playlist-container--left,.left-container{display:flex!important;flex-direction:column!important;width:100%!important;max-width:100%!important;min-width:0!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  '.playlist-container--right,.right-container{width:100%!important;max-width:100%!important;min-width:0!important;margin:12px 0 24px 0!important;padding:0 12px!important;box-sizing:border-box!important;position:static!important}',
  '#playerWrap,.player-wrap{order:-2!important;position:relative!important;top:auto!important;right:auto!important;bottom:auto!important;left:auto!important;transform:none!important;z-index:1!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;margin:0!important;padding:0!important}',
  '#bilibili-player{position:relative!important;top:auto!important;right:auto!important;bottom:auto!important;left:auto!important;transform:none!important;z-index:1!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important}',
  /* Keep player docked in flow on scroll (disable floating mini-player) while leaving fullscreen intact */
  '.bpx-player-container:not([data-screen="full"]):not([data-screen="web"]){position:relative!important;inset:auto!important;top:auto!important;right:auto!important;bottom:auto!important;left:auto!important;transform:none!important;z-index:1!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;box-shadow:none!important;border-radius:0!important}',
  '.bpx-player-container:not([data-screen="full"]):not([data-screen="web"]) .bpx-player-primary-area,.bpx-player-container:not([data-screen="full"]):not([data-screen="web"]) .bpx-player-video-perch{position:relative!important;inset:auto!important;top:auto!important;right:auto!important;bottom:auto!important;left:auto!important;transform:none!important;width:100%!important;max-width:100%!important;min-width:0!important}',
  '.bpx-player-container:not([data-screen="full"]):not([data-screen="web"]) .bpx-player-video-area{position:relative!important;inset:auto!important;top:auto!important;right:auto!important;bottom:auto!important;left:auto!important;transform:none!important;width:100%!important;height:auto!important;aspect-ratio:16/9!important}',
  '.bpx-player-container:not([data-screen="full"]):not([data-screen="web"]) video{width:100%!important;height:100%!important;max-width:100%!important}',
  '.bpx-player-container[data-screen="mini"] .bpx-player-sending-bar{display:flex!important}',
  '.bpx-player-mini-warp,.bpx-player-mini-mode-close,.bpx-player-mini-progress{display:none!important}',
  '.bpx-player-sending-bar{width:100%!important;max-width:100%!important;min-width:0!important;padding:0 8px!important;box-sizing:border-box!important;overflow:hidden!important}',
  '.bpx-player-video-info,.bpx-player-dm-hint,.bpx-player-ctrl-wide,.bpx-player-ctrl-pip{display:none!important}',
  '.bpx-player-dm-root{width:100%!important;max-width:100%!important;min-width:0!important;flex:1 1 auto!important}',
  '.bpx-player-dm-inputwrap,.bpx-player-dm-input{min-width:0!important}',
  '.bpx-player-control-bottom{padding:0 6px!important;min-width:0!important}',
  '.bpx-player-control-bottom-left,.bpx-player-control-bottom-right{min-width:0!important;gap:2px!important}',
  '.video-info-container,#viewbox_report{order:-1!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;padding:10px 12px 6px!important;margin:0!important;box-sizing:border-box!important}',
  '.video-info-title,.video-info-title-inner,.video-info-container .video-title,.video-info-container h1,.video-info-container .video-title-href{display:block!important;height:auto!important;max-height:none!important;font-size:16px!important;line-height:1.4!important;white-space:normal!important;word-break:break-word!important;overflow:visible!important;text-overflow:clip!important;-webkit-line-clamp:unset!important}',
  '.video-title-href{pointer-events:none!important}',
  '.video-info-meta,.video-info-detail-list{flex-wrap:wrap!important;height:auto!important;gap:6px!important}',
  '#playlistToolbar,.video-toolbar-container,#arc_toolbar_report{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;padding:8px 12px!important;margin:0!important;box-sizing:border-box!important;display:flex!important;flex-wrap:nowrap!important;align-items:center!important;justify-content:space-between!important;gap:4px!important}',
  '.video-toolbar-left{display:flex!important;flex-wrap:nowrap!important;align-items:center!important;gap:12px!important;min-width:0!important;flex:1 1 auto!important}',
  '.video-toolbar-right{display:flex!important;flex-wrap:nowrap!important;align-items:center!important;gap:6px!important;min-width:0!important;flex:0 0 auto!important}',
  '.video-toolbar-left-item,.video-toolbar-left-main,.video-toolbar-item{width:auto!important;min-width:0!important;margin-right:0!important;padding:0!important}',
  '.video-desc-container,#v_desc{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;padding:8px 12px!important;margin:0!important;box-sizing:border-box!important}',
  '.video-desc-container .basic-desc-info,.video-desc-container .desc-info,.video-desc-container .desc-info-text{white-space:pre-wrap!important;word-break:break-word!important;font-size:14px!important;line-height:25px!important}',
  '#commentapp{width:100%!important;max-width:100%!important;min-width:0!important;padding:0 12px 16px!important;margin:8px 0 0 0!important;box-sizing:border-box!important;display:block!important}',
  'bili-comments{width:100%!important;max-width:100%!important;min-width:0!important;padding:0!important;margin:0!important;box-sizing:border-box!important;display:block!important}',
  '.up-panel-container,.action-list-container{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '.up-panel-container a[href*="space.bilibili.com"],.up-panel-container .up-avatar,.up-panel-container .up-name{pointer-events:none!important}',
  '.up-panel-container .follow-btn,.up-panel-container .charge-btn,.up-panel-container .default-btn{display:none!important}'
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

const SHADOW_TAG_CSS={
 'bili-comments':'#limit-mask-tip{margin-left:0!important;width:100%!important}',
 'bili-comment-box':'#user-avatar{width:38px!important;height:38px!important;margin-right:8px!important}#user-avatar img{width:32px!important;height:32px!important}#comment-area{width:calc(100% - 46px)!important;flex:1 1 0!important}#editor{padding:6px 0!important}',
 'bili-comment-thread-renderer':'#div{margin-left:0!important;padding-bottom:12px!important}',
 'bili-comment-renderer':'#body{padding-left:0!important;padding-top:14px!important}#user-avatar{left:0!important;top:12px!important;transform-origin:left top!important;transform:scale(0.625)!important}#header{padding-left:38px!important;min-height:30px!important;display:flex!important;align-items:center!important;margin-bottom:6px!important}#ornament{display:none!important}#content,#footer{padding-left:0!important;width:100%!important}',
 'bili-comment-replies-renderer':'#expander{padding-left:12px!important;margin-top:6px!important;border-left:2px solid rgba(128,128,128,0.18)!important}',
 'bili-comment-reply-renderer':'#body{padding:6px 0!important}#user-avatar{position:relative!important;float:left!important;left:auto!important;top:2px!important;margin:0 6px 0 0!important}#main{width:auto!important;display:block!important;overflow:visible!important}#footer{padding-right:0!important;clear:both!important}',
 'bili-comment-action-buttons-renderer':':host{flex-wrap:wrap!important;row-gap:4px!important}:host>*:not(:first-child){margin-left:14px!important}#more{margin-right:0!important}'
}

function patchShadowTree(root,depth){
 if(!root||depth>5)return
 const sr=root.shadowRoot
 if(sr){
  const tag=(root.tagName||'').toLowerCase()
  let st=sr.getElementById(SHADOW_STYLE_ID)
  if(!st){
   st=document.createElement('style')
   st.id=SHADOW_STYLE_ID
   st.textContent=[
    ':host{max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
    '#contents,#body,#main,#header,#feed,#comment,#replies,.reply-box,.comment-container,#comment-area,.comment-area,.box-normal,.textarea-wrap{max-width:100%!important;min-width:0!important;box-sizing:border-box!important;word-break:break-word!important}',
    '#comment-area,.comment-area,.box-normal,.textarea-wrap{height:auto!important}',
    'input,textarea,#editor,.textarea,.input{max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
    'input::placeholder,textarea::placeholder{white-space:nowrap!important;overflow:hidden!important;text-overflow:ellipsis!important}',
    '#footer,#pubdate,#like,#dislike,#reply,#more,button,#count,.count{white-space:nowrap!important;word-break:keep-all!important}',
    '#footer{display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:4px 12px!important}',
    '#pubdate,#like,#dislike,#reply{margin-right:0!important;flex:0 0 auto!important}',
    'a[href*="space.bilibili.com"],a[href*="search.bilibili.com"]{pointer-events:none!important}',
    '.notice,.ad-wrap,[class*="notice-banner"],.fixed-reply-box,#fixed-commentbox,.leaf-bili-hide{display:none!important}',
    SHADOW_TAG_CSS[tag]||''
   ].join('\n')
   sr.appendChild(st)
  }
  if((tag==='bili-comments'||tag==='bili-comment-replies-renderer')&&!sr.__leafObs){
   sr.__leafObs=new MutationObserver(()=>{
    if(STATE.shadowTimer)return
    STATE.shadowTimer=setTimeout(()=>{
     STATE.shadowTimer=0
     const c=document.querySelector('bili-comments')
     if(c&&focusActive())patchShadowTree(c,0)
    },100)
   })
   sr.__leafObs.observe(sr,{childList:true,subtree:true})
  }
  const all=sr.querySelectorAll('*')
  for(const node of all){
   if(node.shadowRoot)patchShadowTree(node,depth+1)
   if(depth<=2&&!node.classList.contains('leaf-bili-hide')){
    const cs=getComputedStyle(node)
    if(cs.position==='fixed'){
     const r=node.getBoundingClientRect()
     // Hide sticky bottom comment composer bar without touching full-screen image viewers
     if(r.height>0&&r.height<160&&r.bottom>=window.innerHeight-30){
      node.classList.add('leaf-bili-hide')
     }
    }
   }
  }
 }
}

function cleanDom(){
 ensureViewport()
 const loginNow=hasLoginOrCaptcha()
 if(loginNow){
  STATE.readySent=false
  const now=Date.now()
  if(now-STATE.lastLoginHint>10000){
   STATE.lastLoginHint=now
   if(window.LeafBili&&window.LeafBili.loginNeeded)window.LeafBili.loginNeeded()
  }
 }else if(!STATE.unlocked&&!STATE.readySent&&isAllowedUrl(location.href)){
  STATE.readySent=true
  if(window.LeafBili&&window.LeafBili.onReady)window.LeafBili.onReady()
 }

 syncCss()
 if(!focusActive())return

 // Tag the real flex parent of watchlater filter + options rows regardless of wrapper class name
 const wlFilter=document.querySelector('.list-header-filter')
 const wlOpts=document.querySelector('.list-header-options')
 if(wlFilter&&wlOpts&&wlFilter.parentElement){
  wlFilter.parentElement.classList.add('leaf-wl-toolbar')
 }

 // Open allowed watchlater links in the same WebView tab instead of target="_blank"
 for(const a of document.querySelectorAll('a[target="_blank"][href]')){
  if(isAllowedUrl(a.href))a.removeAttribute('target')
 }

 // Keep comments (<bili-comments> open Shadow DOM) mobile-fitted & free of profile/search escapes
 const comments=document.querySelector('bili-comments')
 if(comments)patchShadowTree(comments,0)

 // Ask bpx-player to re-measure controls & canvas once per video view after reflow
 if(document.querySelector('#bilibili-player')&&STATE.resizedFor!==location.href){
  STATE.resizedFor=location.href
  try{window.dispatchEvent(new Event('resize'))}catch(e){}
  setTimeout(()=>{try{window.dispatchEvent(new Event('resize'))}catch(e){}},400)
 }

 // Enforce current URL inside allowlist
 if(!isAllowedUrl(location.href)&&!STATE.redirecting){
  STATE.redirecting=true
  notifyBlocked()
  location.replace(WATCHLATER_URL)
  setTimeout(()=>{STATE.redirecting=false},1500)
 }
}

function findAnchorInEvent(e){
 const path=typeof e.composedPath==='function'?e.composedPath():[]
 for(const node of path){
  if(node&&node.tagName==='A'&&typeof node.getAttribute==='function'&&node.hasAttribute('href'))return node
 }
 const el=e.target&&e.target.closest?e.target:null
 return el?el.closest('a[href]'):null
}

function installGuards(){
 if(STATE.installed)return
 STATE.installed=true

 // Capture clicks across both light DOM and <bili-comments> open Shadow DOM
 document.addEventListener('click',e=>{
  if(!focusActive())return
  const a=findAnchorInEvent(e)
  if(!a)return
  const raw=(a.getAttribute('href')||'').trim()
  if(!raw||raw==='#'||raw.startsWith('#')||/^javascript:/i.test(raw))return
  if(!isAllowedUrl(a.href)){
   e.preventDefault();e.stopPropagation();e.stopImmediatePropagation()
   notifyBlocked()
   return
  }
  if(a.target==='_blank')a.removeAttribute('target')
 },true)

 // Keep window.open inside the same tab when allowed, block otherwise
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
 window.addEventListener('scroll',()=>{
  if(!focusActive()||STATE.scrollTimer)return
  STATE.scrollTimer=setTimeout(()=>{
   STATE.scrollTimer=0
   const c=document.querySelector('bili-comments')
   if(c)patchShadowTree(c,0)
  },180)
 },{passive:true})

 const observer=new MutationObserver(()=>{
  if(STATE.timer)return
  STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},120)
 })
 observer.observe(document.documentElement,{childList:true,subtree:true})
}

window.__leafBiliIsAllowed=isAllowedUrl
window.__leafBiliBack=function(){
 const player=document.querySelector('.bpx-player-container[data-screen="web"],.bpx-player-container[data-screen="full"]')
 if(player){
  const btn=player.querySelector('.bpx-player-ctrl-web,.bpx-player-ctrl-full')
  if(btn&&visible(btn)){btn.click();return true}
 }
 return false
}
window.__leafBiliApply=function(cfg){
 if(cfg&&typeof cfg.unlocked==='boolean')STATE.unlocked=cfg.unlocked
 STATE.redirecting=false
 installGuards()
 cleanDom()
}
})()
