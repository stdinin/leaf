(()=>{
// Distraction-free Xiaohongshu Collections guard for Leaf WebView.
// Keeps the user's 收藏 waterfall, sub-tabs (笔记/专辑/文件), note modal and comments (.comments-el),
// while hiding search/home/sidebar/bottom-nav/"猜你想搜" and blocking SPA navigation outside collections.
const FAV_URL=uid=>'https://www.xiaohongshu.com/user/profile/'+uid+'?tab=fav&subTab=note'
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

function syncCss(){
 const active=focusActive()
 const veil=active&&isExplorePath()
 let style=document.getElementById(STYLE_ID)
 if(!active){
  if(style)style.remove()
  return
 }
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
  '.comments-el a[href*="/user/profile/"]{pointer-events:none!important}'
 ].join('\n')
 if(!style){
  style=document.createElement('style')
  style.id=STYLE_ID
  ;(document.head||document.documentElement).appendChild(style)
 }
 if(style.textContent!==css)style.textContent=css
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
 if(!STATE.uid&&!hasLoginOrCaptcha()){
  const found=detectOwnUid()
  if(found){
   STATE.uid=found
   STATE.unlocked=false
   if(window.LeafXhs&&window.LeafXhs.onUid)window.LeafXhs.onUid(found)
  }
 }
 if(!STATE.uid&&hasLoginOrCaptcha()){
  const now=Date.now()
  if(now-STATE.lastLoginHint>10000){
   STATE.lastLoginHint=now
   if(window.LeafXhs&&window.LeafXhs.loginNeeded)window.LeafXhs.loginNeeded()
  }
 }
 syncCss()
 if(!focusActive())return

 // SPA bootstrap from /explore -> wait for Vue hydration before clicking own profile link (avoids SSR "risk pass" WAF)
 if(isExplorePath()){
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

 const path=location.pathname.replace(/\/+$/,'')
 if(path==='/user/profile/'+STATE.uid){
  STATE.bootstrap=false
  if(window.LeafXhs&&window.LeafXhs.onInFav)window.LeafXhs.onInFav()
  clickFavTab()
 }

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

 const observer=new MutationObserver(()=>{
  if(STATE.timer)return
  STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},120)
 })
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
