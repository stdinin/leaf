(()=>{
// Distraction-free Bilibili Watch Later guard + mobile-width reflow for Leaf WebView.
// Converts desktop www.bilibili.com (1060px / 1080px fixed widths) into a clean phone layout:
// - /watchlater/list: hides global header/footer/feedback, wraps filter/actions, responsive grid.
// - /list/watchlater/: hides header/recs/tags/ads, puts 16:9 player first, keeps comments (Shadow DOM) & playlist.
// - Blocks navigation outside watchlater/login and leaves passport.bilibili.com / captchas untouched.
const WATCHLATER_URL='https://www.bilibili.com/watchlater/list'
const STYLE_ID='leaf-bili-focus-style'
const SHADOW_STYLE_ID='leaf-bili-shadow-style'
const STATE=window.__leafBiliState||(window.__leafBiliState={unlocked:false,installed:false,lastBlock:0,lastLoginHint:0,redirecting:false,resizedFor:'',readySent:false})

// WebView may inject once during progress and once again after load.
if(STATE.installed && window.__leafBiliApply)return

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
  vp.content='width=device-width, initial-scale=1.0, user-scalable=yes'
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
  '.watchlater-list-title{height:auto!important;min-height:36px!important;margin:0 0 4px 0!important;display:flex!important;flex-wrap:wrap!important;align-items:center!important;justify-content:space-between!important;gap:8px!important}',
  '.watchlater-list-title-left,.watchlater-list-title-right{display:flex!important;align-items:center!important;gap:6px!important;min-width:0!important;flex-wrap:wrap!important}',
  '.watchlater-list-title__text{font-size:18px!important}',
  '.list-header,.list-header.normal,.leaf-wl-toolbar{position:static!important;top:auto!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;min-height:0!important;padding:4px 0 10px!important;display:flex!important;flex-direction:column!important;align-items:stretch!important;justify-content:flex-start!important;gap:8px!important;overflow:visible!important;box-sizing:border-box!important}',
  '.list-header-filter,.list-header-options{display:flex!important;flex-direction:row!important;flex-wrap:wrap!important;align-items:center!important;justify-content:flex-start!important;gap:6px!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;flex:0 0 auto!important;margin:0!important;padding:0!important}',
  '.list-header-filter__divider,.list-header-filter .divider{display:none!important}',
  '.watchlater-list-title-right button,.list-header-filter__btn,.list-header-filter__more,.list-header-filter__more button,.list-header-options .vui_button,.list-header-options .action-btn{width:auto!important;min-width:0!important;max-width:100%!important;padding:0 10px!important;min-height:44px!important;height:auto!important;line-height:1.35!important;font-size:14px!important;margin:0!important;flex:0 0 auto!important;box-sizing:border-box!important;touch-action:manipulation!important}',
  '.list-header-filter__more{padding:0!important}',
  '@media (max-width:350px){.list-header-filter__btn,.list-header-filter__more button,.list-header-options .vui_button,.list-header-options .action-btn{padding:0 7px!important}}',
  '.list-header-options .search-bar{position:relative!important;top:auto!important;right:auto!important;left:auto!important;min-width:0!important;height:44px!important;margin:0!important;display:inline-flex!important;align-items:center!important;box-sizing:border-box!important}',
  '.list-header-options .search-bar.folded{width:44px!important;max-width:44px!important;flex:0 0 44px!important;justify-content:center!important;overflow:hidden!important;padding:0!important}',
  '.list-header-options .search-bar:not(.folded),.list-header-options .search-bar.folded:focus-within{width:100%!important;max-width:100%!important;flex:1 1 100%!important}',
  '.list-header-options .search-bar.folded:has(>input:only-child){max-width:100%!important;flex:1 1 110px!important}',
  '.list-header-options .search-bar input{width:100%!important;max-width:100%!important;min-width:0!important;height:100%!important;box-sizing:border-box!important;font-size:16px!important}',
  '.watchlater-list-container{max-width:100%!important;width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '.watchlater-list-container.watchlater-list-grid{display:grid!important;grid-template-columns:repeat(2,minmax(0,1fr))!important;gap:16px 12px!important;margin:0 0 10px 0!important;padding:0!important}',
  '@media (min-width:540px){.watchlater-list-container.watchlater-list-grid{grid-template-columns:repeat(3,minmax(0,1fr))!important}}',
  '@media (min-width:760px){.watchlater-list-container.watchlater-list-grid{grid-template-columns:repeat(auto-fill,minmax(174px,1fr))!important}}',
  '.watchlater-list-container.watchlater-list-grid .video-card,.watchlater-list-container.watchlater-list-grid .video-card--grid{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  '.watchlater-list-container:not(.watchlater-list-grid) .video-card{width:100%!important;max-width:100%!important;min-width:0!important;margin:0 0 10px 0!important;box-sizing:border-box!important}',
  '.watchlater-list-container .video-card__left,.watchlater-list-container .bili-video-card,.watchlater-list-container .bili-video-card__wrap,.watchlater-list-container .bili-video-card__cover,.watchlater-list-container .bili-cover-card,.watchlater-list-container .bili-cover-card__thumbnail,.watchlater-list-container .bili-video-card__details{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '.watchlater-list-container .bili-cover-card,.watchlater-list-container .bili-cover-card__thumbnail{display:block!important;height:auto!important;aspect-ratio:16/10!important}',
  '.watchlater-list-container .bili-cover-card__thumbnail img{width:100%!important;height:100%!important;object-fit:cover!important;display:block!important}',
  '.watchlater-list-container .bili-video-card__title,.watchlater-list-container .bili-video-card__subtitle,.watchlater-list-container .bili-video-card__title a,.watchlater-list-container .bili-video-card__author{min-width:0!important;max-width:100%!important;box-sizing:border-box!important;overflow-wrap:anywhere!important}',
  '.watchlater-list-container .bili-video-card__title,.watchlater-list-container .bili-video-card__title a{font-size:14px!important;line-height:1.45!important;height:auto!important;max-height:none!important;white-space:normal!important}',
  '.watchlater-list-container .bili-video-card__title{display:-webkit-box!important;-webkit-line-clamp:3!important;-webkit-box-orient:vertical!important;overflow:hidden!important;margin-top:6px!important}',
  '.watchlater-list-container .bili-video-card__author{display:inline-block!important;white-space:nowrap!important;overflow:hidden!important;text-overflow:ellipsis!important;pointer-events:none!important}',
  '.watchlater-list-container:not(.watchlater-list-grid) .bili-video-card__wrap{display:flex!important;gap:10px!important;align-items:flex-start!important}',
  '.watchlater-list-container:not(.watchlater-list-grid) .bili-video-card__cover{width:42%!important;max-width:164px!important;flex:0 0 42%!important;aspect-ratio:16/10!important;height:auto!important}',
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
  '@media (orientation:landscape) and (max-height:540px){.bpx-player-container:not([data-screen="full"]):not([data-screen="web"]) .bpx-player-video-area{max-height:calc(100vh - 46px)!important;max-height:calc(100dvh - 46px)!important;background:#000!important}.bpx-player-container:not([data-screen="full"]):not([data-screen="web"]) video{object-fit:contain!important}}',
  '.bpx-player-container[data-screen="mini"] .bpx-player-sending-bar{display:flex!important}',
  '.bpx-player-mini-warp,.bpx-player-mini-mode-close,.bpx-player-mini-progress{display:none!important}',
  '.bpx-player-sending-bar{width:100%!important;max-width:100%!important;min-width:0!important;padding:0 8px!important;box-sizing:border-box!important;overflow:hidden!important;align-items:center!important;gap:6px!important}',
  '.bpx-player-video-info,.bpx-player-dm-hint,.bpx-player-ctrl-wide,.bpx-player-ctrl-pip{display:none!important}',
  '.bpx-player-dm-root{width:100%!important;max-width:100%!important;min-width:0!important;flex:1 1 auto!important}',
  '.bpx-player-dm-inputwrap,.bpx-player-dm-input{min-width:0!important;max-width:100%!important;box-sizing:border-box!important}',
  '.bpx-player-dm-root input.bpx-player-dm-input{padding-inline:8px!important;min-height:36px!important;width:100%!important}',
  '.bpx-player-sending-bar button,.bpx-player-sending-bar .bpx-player-ctrl-web,.bpx-player-sending-bar .bpx-player-ctrl-full{flex-shrink:0!important;min-height:40px!important;white-space:nowrap!important}',
  '.bpx-player-control-bottom{padding:0 6px!important;min-width:0!important}',
  '.bpx-player-control-bottom-left,.bpx-player-control-bottom-right{min-width:0!important;gap:2px!important}',
  '.video-info-container,#viewbox_report{order:-1!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;padding:10px 12px 6px!important;margin:0!important;box-sizing:border-box!important}',
  '.video-info-title,.video-info-title-inner,.video-info-container .video-title,.video-info-container h1,.video-info-container .video-title-href{display:block!important;height:auto!important;max-height:none!important;min-width:0!important;max-width:100%!important;font-size:16px!important;line-height:1.4!important;white-space:normal!important;word-break:break-word!important;overflow:visible!important;text-overflow:clip!important;-webkit-line-clamp:unset!important}',
  '.video-title-href{pointer-events:none!important}',
  '.video-info-meta,.video-info-detail-list{flex-wrap:wrap!important;height:auto!important;gap:6px!important}',
  '#playlistToolbar,.video-toolbar-container,#arc_toolbar_report{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;padding:8px 12px!important;margin:0!important;box-sizing:border-box!important;display:flex!important;flex-wrap:wrap!important;align-items:center!important;justify-content:space-between!important;gap:4px!important}',
  '.video-toolbar-left{display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:4px 10px!important;min-width:0!important;max-width:100%!important;flex:1 1 auto!important}',
  '.video-toolbar-right{display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:4px 6px!important;min-width:0!important;max-width:100%!important;flex:0 1 auto!important}',
  '.video-toolbar-left-item,.video-toolbar-left-main,.video-toolbar-item{width:auto!important;min-width:0!important;margin-right:0!important;padding:0!important}',
  '.video-toolbar-left button,.video-toolbar-right button,.video-toolbar-item,.action-list-container a[href*="watchlater"]{min-height:40px!important;min-width:40px!important;max-width:100%!important;overflow-wrap:anywhere!important;box-sizing:border-box!important;touch-action:manipulation!important}',
  '.action-list-container a[href*="watchlater"]{display:flex!important;align-items:center!important}',
  '.video-desc-container,#v_desc{width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;padding:8px 12px!important;margin:0!important;box-sizing:border-box!important}',
  '.video-desc-container .basic-desc-info,.video-desc-container .desc-info,.video-desc-container .desc-info-text{white-space:pre-wrap!important;word-break:break-word!important;max-width:100%!important;min-width:0!important;font-size:14px!important;line-height:23px!important}',
  '#commentapp{width:100%!important;max-width:100%!important;min-width:0!important;padding:0 12px 16px!important;margin:8px 0 0 0!important;box-sizing:border-box!important;display:block!important}',
  'bili-comments{width:100%!important;max-width:100%!important;min-width:0!important;padding:0!important;margin:0!important;box-sizing:border-box!important;display:block!important}',
  '.up-panel-container,.action-list-container{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '.up-panel-container a[href*="space.bilibili.com"],.up-panel-container .up-avatar,.up-panel-container .up-name{pointer-events:none!important}',
  '.up-panel-container .follow-btn,.up-panel-container .charge-btn,.up-panel-container .default-btn{display:none!important}'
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

const SHADOW_TAG_CSS={
 'bili-comments':'#limit-mask-tip{margin-left:0!important;width:100%!important}',
 'bili-comment-box':'#user-avatar{width:38px!important;height:38px!important;margin-right:8px!important}#user-avatar img{width:32px!important;height:32px!important}#comment-area{width:calc(100% - 46px)!important;flex:1 1 0!important}#editor{padding:6px 0!important}',
 'bili-comment-thread-renderer':'#div{margin-left:0!important;padding-bottom:12px!important}',
 'bili-comment-renderer':'#body{padding-left:0!important;padding-top:14px!important}#user-avatar{left:0!important;top:12px!important;transform-origin:left top!important;transform:scale(0.625)!important}#header{padding-left:38px!important;min-height:30px!important;display:flex!important;align-items:center!important;margin-bottom:6px!important}#ornament{display:none!important}#content,#footer{padding-left:0!important;width:100%!important}',
 'bili-comment-replies-renderer':'#expander{padding-left:12px!important;margin-top:6px!important;border-left:0!important;max-width:100%!important;box-sizing:border-box!important}',
 'bili-comment-reply-renderer':'#body{padding:6px 0!important}#user-avatar{position:relative!important;float:left!important;left:auto!important;top:2px!important;margin:0 6px 0 0!important}#main{width:auto!important;display:block!important;overflow:visible!important}#footer{padding-right:0!important;clear:both!important}',
 'bili-comment-action-buttons-renderer':':host{flex-wrap:wrap!important;row-gap:4px!important}:host>*:not(:first-child){margin-left:14px!important}#more{margin-right:0!important}'
}

// Comments can be hundreds of open shadow roots. Visit each root once and
// patch only newly inserted branches. Scrolling or a playback tick should
// never enumerate every existing comment or force a style read per node.
const shadowDepth=new WeakMap()
const shadowObserver=new MutationObserver(records=>{
 if(!document.getElementById(STYLE_ID))return
 for(const rec of records){
  const sr=rec.target.getRootNode()
  if(!shadowDepth.has(sr)||!sr.host.isConnected)continue
  const depth=shadowDepth.get(sr)
  if(!sr.getElementById(SHADOW_STYLE_ID)){
   patchShadowTree(sr.host,depth)
   continue
  }
  for(const el of rec.addedNodes){
   if(el.nodeType!==1||el.id===SHADOW_STYLE_ID||!el.isConnected)continue
   fitCommentNode(el,depth)
   for(const child of el.querySelectorAll('*'))fitCommentNode(child,depth)
  }
 }
})

const lateHosts=new Map()
function fitCommentNode(node,depth){
 if(node.shadowRoot)patchShadowTree(node,depth+1)
 else if(node.localName.startsWith('bili-comment')){
  // Lit can upgrade sibling components after this insertion. Retry just
  // those hosts once, in one batch, without retaining them across scrolls.
  if(!lateHosts.size)setTimeout(()=>{
   if(document.getElementById(STYLE_ID)){
    for(const [host,d] of lateHosts)if(host.isConnected)patchShadowTree(host,d)
   }
   lateHosts.clear()
  },300)
  lateHosts.set(node,depth+1)
 }
 // Leave full-screen image viewers and in-flow reply controls alone.
 if(depth>2||node.classList.contains('leaf-bili-hide')||getComputedStyle(node).position!=='fixed')return
 const r=node.getBoundingClientRect()
 if(r.height>0&&r.height<160&&r.bottom>=innerHeight-30)node.classList.add('leaf-bili-hide')
}

function patchShadowTree(root,depth){
 const sr=root.shadowRoot
 if(!sr||depth>6||sr.getElementById(SHADOW_STYLE_ID))return
 const tag=root.localName
 const st=document.createElement('style')
 st.id=SHADOW_STYLE_ID
 st.textContent=[
  ':host{max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  '#contents,#content,#body,#main,#header,#feed,#comment,#replies,.reply-box,.comment-container,#comment-area,.comment-area,.box-normal,.textarea-wrap{max-width:100%!important;min-width:0!important;box-sizing:border-box!important;word-break:break-word!important}',
  '#comment-area,.comment-area,.box-normal,.textarea-wrap{height:auto!important}',
  'input,textarea,#editor,.textarea,.input{max-width:100%!important;min-width:0!important;box-sizing:border-box!important}',
  'input::placeholder,textarea::placeholder{white-space:nowrap!important;overflow:hidden!important;text-overflow:ellipsis!important}',
  '#footer,#pubdate,#like,#dislike,#reply,#more,button,#count,.count{white-space:nowrap!important;word-break:keep-all!important}',
  '#content,#main,#header{overflow-wrap:anywhere!important}#content img,#content video,#main img{max-width:100%!important;object-fit:contain!important}',
  '#footer button,#footer #reply,#footer #more,#expander button{min-height:40px!important;min-width:40px!important;touch-action:manipulation!important}',
  '#footer{display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:4px 12px!important}',
  '#pubdate,#like,#dislike,#reply{margin-right:0!important;flex:0 0 auto!important}',
  'a[href*="space.bilibili.com"],a[href*="search.bilibili.com"]{pointer-events:none!important}',
  '.notice,.ad-wrap,[class*="notice-banner"],.fixed-reply-box,#fixed-commentbox,.leaf-bili-hide{display:none!important}',
  SHADOW_TAG_CSS[tag]||''
 ].join('\n')
 sr.appendChild(st)
 if(!shadowDepth.has(sr)){
  shadowDepth.set(sr,depth)
  shadowObserver.observe(sr,{childList:true,subtree:true})
 }
 for(const el of sr.querySelectorAll('*'))fitCommentNode(el,depth)
}

function cleanDom(){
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

 const active=!STATE.unlocked&&!loginNow
 if(active)ensureViewport()
 syncCss(active)
 if(!active)return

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
 // Some Lit components attach a root after the host was first inserted.
 // Recheck only the top level on scroll, never the already-styled subtree.
 window.addEventListener('scroll',()=>{
  if(STATE.scrollTimer||!document.getElementById(STYLE_ID))return
  STATE.scrollTimer=setTimeout(()=>{
   STATE.scrollTimer=0
   const c=document.querySelector('bili-comments')
   if(c&&document.getElementById(STYLE_ID))patchShadowTree(c,0)
  },240)
 },{passive:true})

 const observer=new MutationObserver(records=>{
  if(STATE.timer||records.every(r=>r.target.closest('.bpx-player-video-area,.bpx-player-control-bottom')))return
  STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},120)
 })
 observer.observe(document.documentElement,{childList:true,subtree:true})
}

window.__leafBiliIsAllowed=isAllowedUrl
window.__leafBiliBack=function(){
 if(!focusActive())return false
 const player=document.querySelector('.bpx-player-container[data-screen="web"],.bpx-player-container[data-screen="full"]')
 if(player){
  const selector=player.dataset.screen==='full'?'.bpx-player-ctrl-full':'.bpx-player-ctrl-web'
  const btn=Array.from(player.querySelectorAll(selector)).find(visible)
  if(btn){btn.click();return true}
  if(document.fullscreenElement&&document.exitFullscreen){document.exitFullscreen();return true}
 }
 const input=document.activeElement
 if(input&&input.matches('.list-header-options .search-bar input')){
  input.blur()
  return true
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
