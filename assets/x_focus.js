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
  vp.content='width=device-width, initial-scale=1.0, maximum-scale=2.0'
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
  style.textContent=[
   'html,body{max-width:100vw!important;overflow-x:hidden!important}',
   'nav[aria-label="主要"],nav[aria-label="Primary"],nav[aria-label="页脚"],nav[aria-label="Footer"],',
   'aside,[role="complementary"],',
   'a[href="/i/grok"],a[href="/i/premium_sign_up"],a[href="/compose/post"],a[href="/compose/tweet"],',
   'button[aria-label*="Grok" i],button[aria-label*="订阅"],button[aria-label^="Subscribe" i],',
   'button[aria-label^="关注 "],button[aria-label^="Follow "],',
   '.leaf-x-hide{display:none!important}',
   'main{padding-bottom:20px!important}'
  ].join('\n')
  ;(document.head||document.documentElement).appendChild(style)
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
 ensureViewport()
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

 syncCss()
 if(!focusActive())return

 // 1. Hide floating bottom pill nav wrapper around Primary nav
 for(const nav of document.querySelectorAll('nav[aria-label="主要"],nav[aria-label="Primary"]')){
  hideFixedAncestor(nav)
 }

 // 2. Hide bottom-right floating Grok/Chat/Compose FAB buttons (never touch top-left close/back buttons)
 for(const el of document.querySelectorAll('button,a')){
  if(el.classList.contains('leaf-x-hide'))continue
  const aria=(el.getAttribute('aria-label')||'').trim()
  if(/Grok|聊天|发帖|Post|Compose|Messages|Chat/i.test(aria)&&!el.closest('article')){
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

 // 4. On tweet detail page, hide "发现更多 / Discover more / 相关用户 / 推荐关注" blocks and anything after them
 if(/\/status\/[0-9]+/.test(p)){
  const headings=document.querySelectorAll('main h2,main [role="heading"],main span')
  for(const h of headings){
   const t=(h.textContent||'').trim()
   if(!/^(发现更多|Discover more|更多帖子|More posts|相关用户|Relevant people|推荐关注|Who to follow)$/.test(t))continue
   // Find the timeline cell ancestor inside the vertical feed list
   let cell=h
   while(cell&&cell.parentElement&&cell.parentElement.tagName!=='MAIN'){
    if(cell.parentElement.children.length>=3&&cell.getBoundingClientRect().width>=window.innerWidth*0.75){
     // Hide this recommendation heading cell and all following sibling cells (recommended tweets)
     let sib=cell
     let count=0
     while(sib&&count<40){
      sib.classList.add('leaf-x-hide')
      sib=sib.nextElementSibling
      count++
     }
     break
    }
    cell=cell.parentElement
   }
  }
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

function installGuards(){
 if(STATE.installed)return
 STATE.installed=true

 // Capture clicks on disallowed links (profiles, hashtags, search, explore, home, external ads)
 document.addEventListener('click',e=>{
  if(!focusActive())return
  const el=e.target&&e.target.closest?e.target:null
  if(!el)return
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

window.__leafXIsAllowed=isAllowedUrl
window.__leafXBack=function(){
 // Close media/image lightbox modal first if open
 const close=document.querySelector('[role="dialog"] button[aria-label="关闭"],[role="dialog"] button[aria-label="Close"]')
 if(close&&visible(close)){close.click();return true}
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
