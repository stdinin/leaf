(()=>{
// Distraction-free Xiaohongshu Collections guard for Leaf WebView.
// Keeps the user's 收藏 waterfall, sub-tabs (笔记/专辑/文件), note modal and comments (.comments-el),
// while hiding search/home/sidebar/bottom-nav/"猜你想搜" and blocking SPA navigation outside collections.
const STYLE_ID='leaf-xhs-focus-style'
const STATE=window.__leafXhsState||(window.__leafXhsState={uid:'',unlocked:false,bootstrap:false,jumpedProfile:false,installed:false,lastBlock:0,lastLoginHint:0,redirecting:false})

function ensureViewport(){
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
 if(/^\/(?:website-login|captcha|security|verify|login)(?:\/|$)/.test(location.pathname))return true
 if([...document.querySelectorAll('.login-container,.login-modal,.login-box,.qrcode-img,[class*="captcha" i]')].some(visible))return true
 // Reading innerText forces layout of the whole waterfall. Only a short
 // standalone message, without a feed or note, needs this fallback.
 if(document.querySelector('#userPageContainer,#noteContainer,section.note-item'))return false
 const txt=(document.body&&document.body.innerText||'').trim()
 if(txt.length>0&&txt.length<80&&/(risk pass|安全验证|滑块验证)/i.test(txt))return true
 return false
}

function detectOwnUid(){
 const m=location.pathname.match(/^\/user\/profile\/([0-9a-fA-F]{16,32})\/?$/)
 if(m&&document.querySelector('.xhs-user-page-primary-tabs .lock-icon'))return m[1]
 if(m){
  const tabs=[...document.querySelectorAll('.xhs-user-page-primary-tabs .reds-tab-item')].map(t=>(t.textContent||'').trim())
  if(tabs.some(t=>t.includes('浏览记录')))return m[1]
 }
 const links=document.querySelectorAll('.bottom-menu-ai a[href*="/user/profile/"],.side-bar a[href*="/user/profile/"]')
 for(const a of links){
  const hit=(a.getAttribute('href')||'').match(/\/user\/profile\/([0-9a-fA-F]{16,32})(?:[/?#]|$)/)
  if(hit)return hit[1]
 }
 return ''
}

function isAllowedUrl(raw,uid){
 if(!raw)return true
 let u
 try{u=new URL(raw,location.href)}catch(e){return false}
 if(u.protocol!=='https:')return false
 const h=u.hostname.toLowerCase()
 if(h!=='www.xiaohongshu.com'&&h!=='xiaohongshu.com')return false
 const p=u.pathname.replace(/\/+$/,'')
 if(/^\/(?:website-login|captcha|security|verify)(?:\/|$)/.test(p))return true
 if(!uid)return false
 if(p==='/user/profile/'+uid){
  const tab=u.searchParams.get('tab')
  return !tab||tab==='fav'
 }
 if(p.startsWith('/user/profile/'+uid+'/')){
  const rest=p.slice(('/user/profile/'+uid+'/').length)
  return /^[0-9a-zA-Z_-]+$/.test(rest)
 }
 if(/^\/explore\/[0-9a-zA-Z_-]+$/.test(p))return true
 if(/^\/discovery\/item\/[0-9a-zA-Z_-]+$/.test(p))return true
 if(/^\/board\/[0-9a-zA-Z_-]+$/.test(p))return true
 return false
}

function notifyBlocked(msg){
 const now=Date.now()
 if(now-STATE.lastBlock<1500)return
 STATE.lastBlock=now
 if(window.LeafXhs&&window.LeafXhs.blocked)window.LeafXhs.blocked(msg||'专注收藏模式：仅限浏览小红书收藏')
}

function focusActive(){
 return !STATE.unlocked&&!!STATE.uid&&!hasLoginOrCaptcha()
}

function findProfileLink(){
 const links=document.querySelectorAll('.bottom-menu-ai a[href*="/user/profile/"],.side-bar a[href*="/user/profile/"],a[href*="/user/profile/"]')
 for(const a of links){
  const href=a.getAttribute('href')||''
  if(STATE.uid&&href.includes('/user/profile/'+STATE.uid))return a
 }
 for(const a of document.querySelectorAll('.bottom-menu-ai a[href*="/user/profile/"],.side-bar a[href*="/user/profile/"]')){
  if(/\/user\/profile\/[0-9a-fA-F]{16,32}(?:[/?#]|$)/.test(a.getAttribute('href')||''))return a
 }
 return null
}

function isExplorePath(){
 const p=location.pathname.replace(/\/+$/,'')
 return p===''||p==='/explore'
}

// Keep the site's images, theme, controls and Vue listeners. Do not rebuild
// cards or change the transforms of a working, virtualized waterfall.
const MOBILE_CSS=`
@media (max-width:1024px){
 html,body,#global,.main-container,#userPageContainer,#userPageContainer .feeds-tab-container,
 #userPageContainer .tab-content-item,.board-container,.feeds-container{
   box-sizing:border-box!important;width:100%!important;min-width:0!important;max-width:100%!important;
   margin-left:0!important;margin-right:0!important;padding-left:0!important;padding-right:0!important
 }
 html,body{margin:0!important;padding:0!important}
 .main-container{left:0!important}
 #userPageContainer .feeds-tab-container .sub-tab-list:not(.reds-tab-item){
   box-sizing:border-box!important;display:flex;align-items:center;
   justify-content:flex-start!important;justify-content:safe center!important;
   width:100%!important;min-width:0!important;max-width:100%!important;overflow-x:auto!important;
   padding:0 6px!important;white-space:nowrap;scrollbar-width:none;
   position:sticky;top:0;z-index:2;background-color:var(--color-background,Canvas)
 }
 #userPageContainer .feeds-tab-container .sub-tab-list .reds-tab-item{
   box-sizing:border-box;display:flex;align-items:center;justify-content:center;
   flex:0 0 auto!important;min-height:44px!important;min-width:64px;
   padding:0 10px!important;touch-action:manipulation
 }
 .feeds-container.leaf-xhs-grid{
   display:grid;grid-template-columns:repeat(2,minmax(0,1fr))!important;gap:14px 10px!important;
   grid-auto-rows:auto!important;align-items:start!important;
   height:auto!important;padding:6px 10px 16px!important;box-sizing:border-box!important
 }
 .leaf-xhs-grid>section.note-item,.leaf-xhs-grid>.board-item{
   position:relative!important;transform:none!important;top:auto!important;left:auto!important;
   width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;
   margin:0!important;box-sizing:border-box!important
 }
 .leaf-xhs-grid>.board-item{min-height:44px;touch-action:manipulation}
 .leaf-xhs-grid>:not(section.note-item):not(.board-item){grid-column:1/-1}
 .leaf-xhs-grid>section.note-item>div,.leaf-xhs-grid .cover,.leaf-xhs-grid .footer,.leaf-xhs-grid .cover img,
 .leaf-xhs-grid .board-item img{
   box-sizing:border-box!important;min-width:0!important;max-width:100%!important
 }
 .leaf-xhs-grid .cover{display:block;width:100%!important;height:auto!important}
 .leaf-xhs-grid .cover img{
   display:block;position:static!important;width:100%!important;height:auto!important;
   aspect-ratio:auto 3/4;object-fit:cover
 }
 .feeds-container .footer .title,.feeds-container .board-item{
   overflow-wrap:anywhere;word-break:break-word;white-space:normal!important;line-height:1.45
 }
 .leaf-xhs-grid .footer .title{
   display:-webkit-box;overflow:hidden;-webkit-box-orient:vertical;-webkit-line-clamp:3
 }
 .feeds-container .footer .author-wrapper,.feeds-container .footer .author-link{
   min-width:0;max-width:100%;overflow:hidden;white-space:nowrap;text-overflow:ellipsis
 }
 .feeds-container .note-item .cover,.feeds-container .note-item .title{touch-action:manipulation}

 /* Only one scroll surface in portrait. Keep carousel tracks, per-slide
    translations and player controls intact, including vertical videos. */
 :where(.note-detail-mask){z-index:3}
 .note-detail-mask{
   position:fixed!important;left:0!important;top:0!important;right:0!important;bottom:0!important;
   width:100%!important;height:100%!important;min-width:0!important;min-height:0!important;
   padding:0!important;margin:0!important;box-sizing:border-box!important;overscroll-behavior:contain
 }
 #noteContainer,#noteContainer .media-container,#noteContainer .interaction-container,
 #noteContainer .note-scroller,#noteContainer .note-content,#noteContainer .comments-el,
 #noteContainer .comments-container,#noteContainer .interact-container,#noteContainer .author-container{
   min-width:0!important;max-width:100%!important;width:100%!important;box-sizing:border-box!important
 }
 #noteContainer{
   display:block;flex-direction:column!important;position:relative!important;top:auto!important;left:auto!important;
   transform:none!important;margin:0!important;border-radius:0!important;
   min-height:0!important;height:100%!important;max-height:100%!important;
   overflow-x:hidden!important;overflow-y:auto!important;overscroll-behavior:contain;
   --leaf-xhs-media-height:60vh;--leaf-xhs-media-width:100vw
 }
 #noteContainer .interaction-container,#noteContainer .note-scroller{
   flex:none!important;height:auto!important;min-height:0!important;max-height:none!important;overflow:visible!important
 }
 #noteContainer .note-scroller{margin-top:0!important;padding-top:0!important}
 #noteContainer .media-container,#noteContainer .xhs-slider-container,#noteContainer .media-container .swiper,
 #noteContainer .media-container .swiper-container,#noteContainer .media-container .xgplayer{
   width:100%!important;min-width:0!important;max-width:100%!important;
   min-height:0!important;max-height:var(--leaf-xhs-media-height)!important;overflow:hidden!important
 }
 #noteContainer .media-container{flex:none!important;height:auto!important}
 #noteContainer .media-container img:not(.emoji),#noteContainer .media-container video{
   max-width:100%!important;max-width:min(100%,var(--leaf-xhs-media-width))!important;
   max-height:var(--leaf-xhs-media-height)!important;object-fit:contain!important
 }
 #noteContainer .media-container video,#noteContainer .xhs-slider-container>img{
   display:block;width:100%!important;height:auto!important
 }
 #noteContainer .media-container .xgplayer video{height:100%!important}
 #noteContainer .note-content,#noteContainer .comments-container{
   padding:12px 16px!important;overflow-wrap:anywhere;word-break:break-word
 }
 #noteContainer #detail-desc,#noteContainer #detail-title,#noteContainer .comment-item .content{
   font-size:16px;line-height:1.6;white-space:pre-wrap!important;overflow-wrap:anywhere;word-break:break-word
 }
 #noteContainer #detail-title{font-size:18px;line-height:1.45}
 #noteContainer .comment-item,#noteContainer .parent-comment,#noteContainer .comment-item .right,
 #noteContainer .comments-container .list-container,#noteContainer .comments-container img{
   box-sizing:border-box!important;min-width:0!important;max-width:100%!important
 }
 #noteContainer .comments-el .show-more,#noteContainer .comments-el .show-more-replies{
   display:flex;align-items:center;min-height:44px!important;touch-action:manipulation
 }
 #noteContainer .interact-container{
   position:sticky!important;bottom:0!important;padding-bottom:env(safe-area-inset-bottom,0px)
 }
 .note-detail-mask .close-box,#noteContainer .close-box{
   position:fixed!important;right:6px!important;top:6px!important;left:auto!important;transform:none!important;
   width:44px!important;height:44px!important;box-sizing:border-box!important;z-index:10!important;
   display:flex;align-items:center;justify-content:center;touch-action:manipulation;font-size:24px
 }
 #noteContainer>.author,#noteContainer .interaction-container>.author-container{
   position:sticky!important;top:0!important;z-index:2;box-sizing:border-box;
   min-height:56px;padding:12px 56px 8px 16px!important;background-color:var(--color-background,Canvas)
 }
}
@media (min-width:570px) and (max-width:1024px){
 .feeds-container.leaf-xhs-grid{grid-template-columns:repeat(3,minmax(0,1fr))!important}
}
@media (min-width:800px) and (max-width:1024px){
 .feeds-container.leaf-xhs-grid{grid-template-columns:repeat(4,minmax(0,1fr))!important}
}
@media (orientation:landscape) and (min-width:570px) and (max-width:1024px){
 /* If there is no photo/video, leave the whole width to the note. */
 #noteContainer.leaf-xhs-split{
   display:grid;grid-template-columns:minmax(0,48%) minmax(0,1fr);
   grid-template-rows:auto minmax(0,1fr);--leaf-xhs-media-height:100vh;--leaf-xhs-media-width:48vw
 }
 #noteContainer.leaf-xhs-split>.media-container{grid-row:1/-1;grid-column:1;align-self:center}
 #noteContainer.leaf-xhs-split>.author{grid-row:1;grid-column:2}
 #noteContainer.leaf-xhs-split>.interaction-container{
   grid-row:2;grid-column:2;min-height:0!important;overflow-y:auto!important;overscroll-behavior:contain
 }
}
`

function adaptLayout(){
 const note=document.getElementById('noteContainer')
 if(note){
  const split=!!(note.querySelector(':scope > .media-container')&&note.querySelector(':scope > .interaction-container'))
  note.classList.toggle('leaf-xhs-split',split)
 }
 // On mobile WebView innerWidth can reflect overflowing desktop content.
 if(!matchMedia('(max-width:1024px)').matches)return
 for(const list of document.querySelectorAll('.feeds-container:not(.leaf-xhs-grid)')){
  const first=list.querySelector(':scope > section.note-item,:scope > .board-item')
  if(!first||!first.getClientRects().length)continue
  const bounds=list.getBoundingClientRect()
  const style=getComputedStyle(first)
  const parent=getComputedStyle(list)
  const placed=style.position==='absolute'||style.transform!=='none'||parent.display==='grid'||
       (parent.display==='flex'&&parent.flexWrap==='wrap')||Number(parent.columnCount)>1
  // Check only the first row(s), even if the user has thousands of notes.
  for(let i=0;i<Math.min(list.children.length,6);i++){
   const card=list.children[i]
   if(!card.matches('section.note-item,.board-item'))continue
   const r=card.getBoundingClientRect()
   if(!placed||r.width>bounds.width*.67||r.right>bounds.right+1||r.left<bounds.left-1){
    list.classList.add('leaf-xhs-grid')
    break
   }
  }
 }
}

function syncCss(active){
 const veil=active&&isExplorePath()
 let style=document.getElementById(STYLE_ID)
 if(!active){
  if(style)style.remove()
  return
 }
 // Most calls come from lazy image loads and newly appended comments.
 // Keep the existing style sheet rather than serializing it each time.
 const mode=veil?'bootstrap':'focused'
 if(style&&style.dataset.mode===mode&&style.firstChild)return
 const css=veil?[
  // During /explore SPA bootstrap, keep nav links mounted (opacity:0, not display:none) so Vue Router click works cleanly
  '#global,.header-dual,.header-container,.side-bar,.bottom-menu-ai,.floating-btn-sets,.main-container{opacity:0!important;pointer-events:none!important}'
 ].join('\n'):[
  '.header-dual,.header-container,.side-bar,.bottom-menu-ai,.floating-btn-sets,',
  '[class*="open-app"],[class*="OpenApp"],.download-app{display:none!important}',
  '.main-container{padding-top:0!important;padding-bottom:14px!important}',
  '#userPageContainer .user,.user-page-sticky,.xhs-user-page-primary-tabs{display:none!important;height:0!important}',
  '#userPageContainer .feeds-tab-container{margin-top:0!important;padding-top:4px!important}',
  '#noteContainer .follow-button,#noteContainer .note-detail-follow-btn,',
  '.note-detail-mask .tooltip-wrapper,.leaf-xhs-hide{display:none!important}',
  'section.note-item .footer a[href*="/user/profile/"]:not(.cover):not(.title),',
  '#noteContainer .author a[href*="/user/profile/"],',
  '.comments-el a[href*="/user/profile/"]{pointer-events:none!important}',
  MOBILE_CSS
 ].join('\n')
 if(!style){
  style=document.createElement('style')
  style.id=STYLE_ID
  ;(document.head||document.documentElement).appendChild(style)
 }
 style.dataset.mode=mode
 style.textContent=css
}

function clickFavTab(){
 const tabs=document.querySelectorAll('.xhs-user-page-primary-tabs .reds-tab-item')
 for(const tab of tabs){
  const label=(tab.textContent||'').trim()
  if(label.includes('收藏')){
   tab.classList.add('leaf-keep-tab')
   if(!tab.classList.contains('active')){
    tab.click()
   }
   return true
  }
 }
 return false
}

function cleanDom(){
 ensureViewport()
 const login=hasLoginOrCaptcha()
 if(!STATE.uid&&!login){
  const found=detectOwnUid()
  if(found){
   STATE.uid=found
   STATE.unlocked=false
   if(window.LeafXhs&&window.LeafXhs.onUid)window.LeafXhs.onUid(found)
  }
 }
 if(!STATE.uid&&login){
  const now=Date.now()
  if(now-STATE.lastLoginHint>10000){
   STATE.lastLoginHint=now
   if(window.LeafXhs&&window.LeafXhs.loginNeeded)window.LeafXhs.loginNeeded()
  }
 }
 const active=!STATE.unlocked&&!!STATE.uid&&!login
 syncCss(active)
 if(!active){STATE.inFav='';return}

 // SPA bootstrap from /explore -> wait for Vue hydration before clicking own profile link (avoids SSR "risk pass" WAF)
 if(isExplorePath()){
  STATE.inFav=''
  const profLink=findProfileLink()
  const hydrated=document.readyState==='complete'&&!!document.querySelector('section.note-item')
  if(profLink&&hydrated&&!STATE.jumpedProfile){
   STATE.jumpedProfile=true
   setTimeout(()=>{
    if(!focusActive()||!isExplorePath()){STATE.jumpedProfile=false;return}
    const link=findProfileLink()
    if(link){
     link.removeAttribute('target')
     link.click()
    }
    setTimeout(()=>{STATE.jumpedProfile=false},3000)
   },500)
  }
  return
 }

 adaptLayout()
 const path=location.pathname.replace(/\/+$/,'')
 if(path==='/user/profile/'+STATE.uid){
  STATE.bootstrap=false
  if(STATE.inFav!==STATE.uid&&window.LeafXhs&&window.LeafXhs.onInFav)window.LeafXhs.onInFav()
  STATE.inFav=STATE.uid
  clickFavTab()
 }else STATE.inFav=''

 // Hide "猜你想搜" search chips inside note modal without touching #detail-desc or .comments-el
 const content=document.querySelector('#noteContainer .note-content')
 if(content){
  for(const child of content.children){
   if(child.id==='detail-title'||child.id==='detail-desc'||child.classList.contains('bottom-container'))continue
   if((child.textContent||'').includes('猜你想搜'))child.classList.add('leaf-xhs-hide')
  }
 }

 // Hide follow buttons inside note modal header
 for(const btn of document.querySelectorAll('#noteContainer .author button')){
  if(/^(关注|已关注|\+\s*关注)$/.test((btn.textContent||'').trim()))btn.classList.add('leaf-xhs-hide')
 }

 // Enforce current URL inside allowlist (prefer SPA jump back to profile instead of cold reload)
 if(!isAllowedUrl(location.href,STATE.uid)&&!STATE.redirecting){
  STATE.redirecting=true
  notifyBlocked()
  const profLink=findProfileLink()
  if(profLink){profLink.click()}
  else{location.replace('https://www.xiaohongshu.com/explore')}
  setTimeout(()=>{STATE.redirecting=false},1500)
 }
}

function installGuards(){
 if(STATE.installed)return
 STATE.installed=true

 // Intercept clicks on disallowed links, hashtags, search chips, and other users' profiles
 document.addEventListener('click',e=>{
  if(!focusActive())return
  const el=e.target&&e.target.closest?e.target:null
  if(!el)return
  const a=el.closest('a[href]')
  if(a){
   const href=a.getAttribute('href')||''
   if(a.id==='hash-tag'||a.classList.contains('tag')||href.includes('/search_result')||!isAllowedUrl(a.href,STATE.uid)){
    e.preventDefault();e.stopPropagation();e.stopImmediatePropagation()
    notifyBlocked()
    return
   }
  }
  const hidden=el.closest('.leaf-xhs-hide')
  if(hidden){e.preventDefault();e.stopPropagation();e.stopImmediatePropagation();return}
  const tab=el.closest('.xhs-user-page-primary-tabs .reds-tab-item')
  if(tab&&!tab.classList.contains('leaf-keep-tab')){
   e.preventDefault();e.stopPropagation();e.stopImmediatePropagation()
   notifyBlocked()
  }
 },true)

 // Wrap SPA history navigation
 for(const fn of ['pushState','replaceState']){
  const orig=history[fn]
  if(typeof orig!=='function')continue
  history[fn]=function(state,title,url){
   if(focusActive()&&url!=null&&!isAllowedUrl(String(url),STATE.uid)){
    notifyBlocked()
    return
   }
   const res=orig.apply(this,arguments)
   setTimeout(cleanDom,50)
   return res
  }
 }

 window.addEventListener('popstate',()=>setTimeout(cleanDom,60))

 const scheduleClean=()=>{
  if(STATE.timer)return
  STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},120)
 }
 window.addEventListener('resize',scheduleClean)
 const observer=new MutationObserver(scheduleClean)
 observer.observe(document.documentElement,{childList:true,subtree:true})
}

window.__leafXhsIsAllowed=isAllowedUrl
window.__leafXhsBack=function(){
 const close=document.querySelector('.note-detail-mask .close-box,#noteContainer .close-box')
 if(close&&visible(close)){close.click();return true}
 if(document.querySelector('.note-detail-mask')&&visible(document.querySelector('.note-detail-mask'))){
  history.back();return true
 }
 return false
}
window.__leafXhsGoFav=function(){
 if(hasLoginOrCaptcha())return false
 const close=document.querySelector('.note-detail-mask .close-box,#noteContainer .close-box')
 if(close&&visible(close))close.click()
 const p=location.pathname.replace(/\/+$/,'')
 if(STATE.uid&&p==='/user/profile/'+STATE.uid){
  return clickFavTab()
 }
 const profLink=findProfileLink()
 if(profLink){
  STATE.jumpedProfile=true
  profLink.removeAttribute('target')
  profLink.click()
  setTimeout(()=>{STATE.jumpedProfile=false},2000)
  return true
 }
 return false
}
window.__leafXhsApply=function(cfg){
 if(cfg&&typeof cfg.uid==='string')STATE.uid=cfg.uid
 if(cfg&&typeof cfg.unlocked==='boolean')STATE.unlocked=cfg.unlocked
 if(cfg&&typeof cfg.bootstrap==='boolean')STATE.bootstrap=cfg.bootstrap
 STATE.redirecting=false
 installGuards()
 cleanDom()
}
})()
