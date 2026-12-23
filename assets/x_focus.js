(()=>{
// Distraction-free X (Twitter) Likes & Bookmarks guard for Leaf WebView.
// Built on stable semantic attributes (role, aria-label, href, header/nav/article) because X strips data-testid in prod.
// Keeps Likes & Bookmarks timeline, tweet detail, replies/comments, photos/videos & X Articles,
// while hiding bottom nav pill, Grok/Chat FABs, follow/subscribe buttons, "Discover more" recs, and blocking escape navigation.
const LIKES_URL='https://x.com/i/history/likes'
const STYLE_ID='leaf-x-focus-style'
const STATE=window.__leafXState||(window.__leafXState={unlocked:false,installed:false,lastBlock:0,lastLoginHint:0,redirecting:false,readySent:false})

function ensureViewport(){
 let vp=document.querySelector('meta[name="viewport"]')
 if(!vp){
  vp=document.createElement('meta')
  vp.name='viewport'
  if(document.head)document.head.appendChild(vp)
 }
 if(vp&&!/width\s*=\s*device-width/i.test(vp.content||'')){
  vp.content='width=device-width, initial-scale=1.0'
 }
}

function visible(el){
 return !!(el&&el.getClientRects&&el.getClientRects().length>0&&getComputedStyle(el).visibility!=='hidden'&&getComputedStyle(el).display!=='none')
}

function isAuthPath(p,h){
 p=(p||'').replace(/\/+$/,'')
 h=(h||location.hostname||'').toLowerCase()
 if(h==='jf.x.com')return p==='/onboarding'||p.startsWith('/onboarding/')
 return p==='/login'||p==='/logout'||p.startsWith('/account/')||p==='/i/flow'||p.startsWith('/i/flow/')||p==='/i/jf/onboarding'||p.startsWith('/i/jf/onboarding/')||p.startsWith('/i/oauth')||p.startsWith('/i/sso')||p.startsWith('/i/arkose')||p.startsWith('/i/bounce')
}

function hasLoginOrCaptcha(){
 if(isAuthPath(location.pathname,location.hostname))return true
 if(document.querySelector('input[autocomplete*="username"],input[name="username_or_email"],input[name="password"],input[type="password"],[id^="jf-input-"],iframe[src*="arkoselabs"],iframe[src*="funcaptcha"],iframe[src*="turnstile"]'))return true
 return false
}

function isAllowedUrl(raw){
 if(!raw)return true
 let u
 try{u=new URL(raw,location.href)}catch(e){return false}
 if(u.protocol!=='https:')return false
 const h=u.hostname.toLowerCase()
 const p=u.pathname.replace(/\/+$/,'')
 if(h==='jf.x.com')return p==='/onboarding'||p.startsWith('/onboarding/')
 if(h!=='x.com'&&h!=='www.x.com'&&h!=='twitter.com'&&h!=='www.twitter.com')return false
 if(isAuthPath(p,h))return true
 if(p==='/i/history'||p==='/i/history/likes'||p==='/i/history/bookmarks')return true
 if(p==='/i/bookmarks'||p.startsWith('/i/bookmarks/'))return true
 if(/^\/[A-Za-z0-9_]{1,30}\/likes$/.test(p))return true
 if(/^\/[A-Za-z0-9_]{1,30}\/status\/[0-9]+(?:\/(?:photo|video)\/[0-9]+)?$/.test(p))return true
 if(/^\/i\/web\/status\/[0-9]+$/.test(p))return true
 if(/^\/[A-Za-z0-9_]{1,30}\/article\/[0-9]+$/.test(p))return true
 if(/^\/i\/articles\/[0-9]+$/.test(p))return true
 return false
}

function notifyBlocked(msg){
 const now=Date.now()
 if(now-STATE.lastBlock<1500)return
 STATE.lastBlock=now
 if(window.LeafX&&window.LeafX.blocked)window.LeafX.blocked(msg||'专注模式：仅限浏览推特点赞与书签')
}

function focusActive(){
 return !STATE.unlocked&&!hasLoginOrCaptcha()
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
  style.textContent=[
   'html,body,#react-root{margin:0!important;min-width:0!important;max-width:100vw!important;box-sizing:border-box!important}',
   'html,body{overflow-x:hidden!important}',
   'nav[aria-label="主要"],nav[aria-label="Primary"],nav[aria-label="页脚"],nav[aria-label="Footer"],',
   'aside,[role="complementary"],',
   'a[href="/i/grok"],a[href="/i/premium_sign_up"],a[href="/compose/post"],a[href="/compose/tweet"],',
   'button[aria-label*="Grok" i],button[aria-label*="订阅"],button[aria-label^="Subscribe" i],',
   'button[aria-label^="关注 "],button[aria-label^="Follow "],',
   '.leaf-x-hide,.leaf-x-recs,.leaf-x-recs~*{display:none!important}',
   /* Only constrain ancestors of the feed. Leave virtual cell transforms and photo lightboxes alone. */
   'main,.leaf-x-column,main article,main [role="tablist"],main [data-testid="primaryColumn"]{min-width:0!important;max-width:100%!important;box-sizing:border-box!important}',
   'main{width:100%!important;margin:0!important;padding:0 0 16px!important;padding-bottom:calc(16px + env(safe-area-inset-bottom))!important}',
   'main [data-testid="primaryColumn"],main article,.leaf-x-column{border-left-width:0!important;border-right-width:0!important}',
   'main [data-testid="primaryColumn"]{width:100%!important;margin:0 auto!important}',
   'main header [role="tablist"]{display:flex!important;align-items:center!important;justify-content:space-evenly!important;width:100%!important}',
   'main header [role="tablist"]>*{flex:1 1 0!important;min-width:0!important;text-align:center!important}',
   'main header [role="tab"]{min-width:0!important;max-width:100%!important;display:flex!important;align-items:center!important;justify-content:center!important;min-height:46px!important;box-sizing:border-box!important}',
   'main article{overflow-wrap:anywhere!important;word-break:break-word!important}',
   'main article [lang],main article [dir="auto"],main article [role="group"]{min-width:0!important;max-width:100%!important;box-sizing:border-box!important}',
   'main article div[lang]{font-size:max(16px,1rem)!important;line-height:1.55!important;overflow-wrap:anywhere!important;word-break:break-word!important;white-space:pre-wrap!important}',
   'main article [lang] a{white-space:normal!important;overflow-wrap:anywhere!important}',
   'main article img,main article video,main article iframe,main article figure{max-width:100%!important;box-sizing:border-box!important}',
   'main article img[width][height]{height:auto!important}',
   'main article pre,main article table{display:block!important;min-width:0!important;max-width:100%!important;overflow-x:auto!important;box-sizing:border-box!important}',
   'main article [role="group"][aria-label]{flex-wrap:wrap!important;height:auto!important}',
   'main article [role="group"][aria-label] button,main article [role="group"][aria-label] a,[role="dialog"] button[aria-label="关闭"],[role="dialog"] button[aria-label="Close"]{min-height:44px!important;min-width:44px!important;box-sizing:border-box!important}',
   '@media (min-width:620px){main>.leaf-x-column{margin-left:auto!important;margin-right:auto!important}}',
   '@media (min-width:760px){main [data-testid="primaryColumn"]{max-width:700px!important}}'
  ].join('\n')
  ;(document.head||document.documentElement).appendChild(style)
 }
}

// Desktop X serves different wrapper names across versions. Mark the column path
// instead of constraining every div (which would break video and avatar geometry).
function fitColumns(){
 for(const anchor of document.querySelectorAll('main article,main [role="tablist"]')){
  for(let node=anchor.parentElement;node&&node!==document.body;node=node.parentElement){
   if(node.classList.contains('leaf-x-column'))break
   node.classList.add('leaf-x-column')
  }
 }
}

function hideFixedAncestor(el){
 let cur=el
 for(let i=0;i<6&&cur&&cur!==document.body&&cur!==document.documentElement;i++){
  const cs=getComputedStyle(cur)
  if(cs.position==='fixed'){
   const r=cur.getBoundingClientRect()
   if(r.height>0&&r.height<140){
    cur.classList.add('leaf-x-hide')
    return true
   }
  }
  cur=cur.parentElement
 }
 return false
}

function cleanDom(){
 const loginNow=hasLoginOrCaptcha()
 if(loginNow){
  STATE.readySent=false
  const now=Date.now()
  if(now-STATE.lastLoginHint>10000){
   STATE.lastLoginHint=now
   if(window.LeafX&&window.LeafX.loginNeeded)window.LeafX.loginNeeded()
  }
 }else if(!STATE.unlocked&&!STATE.readySent&&isAllowedUrl(location.href)){
  STATE.readySent=true
  if(window.LeafX&&window.LeafX.onReady)window.LeafX.onReady()
 }

 const active=!STATE.unlocked&&!loginNow
 syncCss(active)
 if(!active)return
 ensureViewport()
 fitColumns()

 // 1. Hide floating bottom pill nav wrapper around Primary nav
 for(const nav of document.querySelectorAll('nav[aria-label="主要"],nav[aria-label="Primary"]')){
  const rail=nav.closest('header[role="banner"]')
  if(rail&&!rail.closest('main')&&!rail.contains(document.querySelector('main')))rail.classList.add('leaf-x-hide')
  else hideFixedAncestor(nav)
 }

 // 2. Hide bottom-right floating Grok/Chat/Compose FAB buttons (never touch top-left close/back buttons)
 for(const el of document.querySelectorAll('button,a[aria-label]')){
  if(el.classList.contains('leaf-x-hide')||el.closest('article,[role="dialog"],[role="tablist"]'))continue
  const aria=(el.getAttribute('aria-label')||'').trim()
  if(/Grok|聊天|发帖|Post|Compose|Messages|Chat/i.test(aria)){
   if(!hideFixedAncestor(el)){
    const r=el.getBoundingClientRect()
    if(r.width>0&&r.width<90&&r.height>0&&r.height<90&&r.top>window.innerHeight-200)el.classList.add('leaf-x-hide')
   }
   continue
  }
  const cs=getComputedStyle(el)
  if(cs.position==='fixed'){
   const r=el.getBoundingClientRect()
   if(r.width>=36&&r.width<=80&&r.height>=36&&r.height<=80&&r.bottom>=window.innerHeight-180&&r.right>=window.innerWidth-100){
    el.classList.add('leaf-x-hide')
   }
  }
 }

 // 3. On /i/history* list page, hide redundant top "< 历史 (i)" row above the "书签 | 喜欢" tablist
 const p=location.pathname.replace(/\/+$/,'')
 if(p==='/i/history'||p==='/i/history/likes'||p==='/i/history/bookmarks'){
  const header=document.querySelector('main header')
  const tablist=header&&header.querySelector('[role="tablist"]')
  if(header&&tablist){
   for(const child of header.children){
    if(!child.contains(tablist)&&child!==tablist)child.classList.add('leaf-x-hide')
   }
  }
 }

 // 4. A recycled timeline row may change from a recommendation to a reply.
 // Mark only the heading row and let CSS cover subsequent siblings, including newly loaded ones.
 const recommendations=new Set()
 if(/\/status\/[0-9]+/.test(p)){
  for(const h of document.querySelectorAll('main h2,main [role="heading"],main span')){
   if(h.tagName==='SPAN'&&h.childElementCount)continue
   if(!/^(发现更多|Discover more|更多帖子|More posts|相关用户|Relevant people|推荐关注|Who to follow)$/.test((h.textContent||'').trim()))continue
   if(h.closest('article,[lang],[role="dialog"]'))continue
   for(let cell=h;cell&&cell.parentElement;cell=cell.parentElement){
    const parent=cell.parentElement
    if(parent.children.length>=3&&!cell.querySelector('article')&&Array.from(parent.children).some(row=>row!==cell&&(row.matches('article')||row.querySelector('article')))){
     recommendations.add(cell)
     break
    }
    if(parent.tagName==='MAIN')break
   }
  }
 }
 for(const row of document.querySelectorAll('.leaf-x-recs')){
  if(!recommendations.has(row))row.classList.remove('leaf-x-recs')
 }
 for(const row of recommendations){
  if(!row.classList.contains('leaf-x-recs'))row.classList.add('leaf-x-recs')
 }

 // 5. Hide promoted / ad tweets
 for(const art of document.querySelectorAll('article')){
  if(art.classList.contains('leaf-x-hide'))continue
  for(const sp of art.querySelectorAll('span,a')){
   const tx=(sp.textContent||'').trim()
   if(tx==='广告'||tx==='Ad'||tx==='Promoted'){
    const r=sp.getBoundingClientRect()
    if(r.width>0&&r.width<80&&!sp.closest('[lang]')){
     art.classList.add('leaf-x-hide')
     break
    }
   }
  }
 }

 // 6. Strip target="_blank" on allowed links so they stay in-tab
 for(const a of document.querySelectorAll('a[target="_blank"][href]')){
  if(isAllowedUrl(a.href))a.removeAttribute('target')
 }

 // 7. Enforce URL allowlist (e.g. if SPA tried to route to /home)
 if(!isAllowedUrl(location.href)&&!STATE.redirecting){
  STATE.redirecting=true
  notifyBlocked()
  location.replace(LIKES_URL)
  setTimeout(()=>{STATE.redirecting=false},1500)
 }
}

// A route change and the DOM updates it triggers share one layout pass.
function scheduleClean(delay){
 if(STATE.unlocked||STATE.timer)return
 STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},delay)
}

function installGuards(){
 if(STATE.installed)return
 STATE.installed=true

 // Capture clicks on disallowed links (profiles, hashtags, search, explore, home, external ads)
 document.addEventListener('click',e=>{
  const a=e.target&&e.target.closest&&e.target.closest('a[href]')
  if(a&&focusActive()){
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
   scheduleClean(50)
   return res
  }
 }

 window.addEventListener('popstate',()=>scheduleClean(60))

 const observer=new MutationObserver(()=>scheduleClean(120))
 observer.observe(document.documentElement,{childList:true,subtree:true})
}

window.__leafXIsAllowed=isAllowedUrl
window.__leafXBack=function(){
 // Close media/image lightbox modal first if open
 const buttons=document.querySelectorAll('[role="dialog"] button[aria-label="关闭"],[role="dialog"] button[aria-label="Close"]')
 for(let i=buttons.length-1;i>=0;i--){
  if(visible(buttons[i])){buttons[i].click();return true}
 }
 if(/\/status\/[0-9]+\/(?:photo|video)\/[0-9]+/.test(location.pathname)){
  history.back();return true
 }
 return false
}
window.__leafXApply=function(cfg){
 if(cfg&&typeof cfg.unlocked==='boolean')STATE.unlocked=cfg.unlocked
 STATE.redirecting=false
 installGuards()
 cleanDom()
}
})()
