(()=>{
// Distraction-free online Zhihu Collections guard + mobile-width reflow for Leaf WebView.
// Reflows desktop www.zhihu.com (1032px / 694px + 296px sidebar) & zhuanlan.zhihu.com into clean phone layout:
// - /collections/mine & /collections: hides header/296px sidebar, full-width folder list.
// - /collection/<id>: full-width collected items, inline expand, comments & wrapped pagination.
// - /question/<qid>/answer/<aid>, /pin/<id>, zhuanlan /p/<id>: full-width body & comments, hides "more answers" & recs.
const MINE_URL='https://www.zhihu.com/collections/mine'
const STYLE_ID='leaf-zh-focus-style'
const STATE=window.__leafZhState||(window.__leafZhState={unlocked:false,installed:false,lastBlock:0,lastLoginHint:0,redirecting:false,readySent:false})

function isAuthHost(h){
 h=(h||'').toLowerCase()
 return h==='account.zhihu.com'||h==='passport.zhihu.com'||h==='captcha.zhihu.com'
}

function isAuthPath(p){
 p=(p||'').replace(/\/+$/,'')
 return p==='/signin'||p==='/login'||p.startsWith('/account/')||p.startsWith('/captcha')||p.startsWith('/security')||p.startsWith('/unhuman')
}

function ensureViewport(){
 if(isAuthHost(location.hostname)||isAuthPath(location.pathname))return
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
 if(isAuthHost(location.hostname)||isAuthPath(location.pathname))return true
 if([...document.querySelectorAll('.SignFlow,.SignFlowHomepage,.SignContainer,.Captcha,.Unhuman,[class*="Captcha"],.Login-content')].some(visible))return true
 const headText=(document.body&&document.body.innerText||'').slice(0,300)
 if(/(请完成安全验证|当前请求存在异常|系统监测到您的网络环境存在异常)/.test(headText))return true
 return false
}

function isAllowedUrl(raw){
 if(!raw)return true
 let u
 try{u=new URL(raw,location.href)}catch(e){return false}
 if(u.protocol!=='https:')return false
 const h=u.hostname.toLowerCase()
 if(isAuthHost(h))return true
 const p=u.pathname.replace(/\/+$/,'')
 if(h==='zhuanlan.zhihu.com')return /^\/p\/[0-9]+$/.test(p)
 if(h!=='www.zhihu.com'&&h!=='zhihu.com')return false
 if(isAuthPath(p))return true
 if(p==='/collections'||p==='/collections/mine')return true
 if(/^\/collection\/[0-9]+$/.test(p))return true
 if(/^\/question\/[0-9]+(?:\/answer\/[0-9]+)?$/.test(p))return true
 if(/^\/(?:pin|zvideo|p)\/[0-9]+$/.test(p))return true
 if(/^\/tardis\/zm\/art\/[0-9]+$/.test(p))return true
 return false
}

function notifyBlocked(msg){
 const now=Date.now()
 if(now-STATE.lastBlock<1500)return
 STATE.lastBlock=now
 if(window.LeafZh&&window.LeafZh.blocked)window.LeafZh.blocked(msg||'专注模式：仅限浏览知乎收藏')
}

function focusActive(){
 return !STATE.unlocked&&!hasLoginOrCaptcha()
}

function buildCss(){
 return [
  'html,body,#root,.App-main{width:100%!important;max-width:100vw!important;min-width:0!important;overflow-x:hidden!important;margin:0!important;padding:0!important;box-sizing:border-box!important}',
  /* Global top nav, right sidebars, corner buttons, ads, app banners, recommendations */
  'header.AppHeader,.AppHeader,.ColumnPageHeader-Wrapper,.ColumnPageHeader,.PageHeader,.GlobalSideBar,.Collections-sideColumn,.CollectionDetailPage-sideColumn,.CollectionPage-sideColumn,.Question-sideColumn,.Post-SideActions,.CornerButtons,.Footer,.AdblockBanner,.Pc-card,.Pc-word,.TopstoryItem--advertCard,.RelatedCommodities,.SimilarQuestions,.Recommendations-Main,.Post-Related,.MoreAnswers,.QuestionAnswers-answerAdd,.Question-mainColumnLogin,.OpenInAppButton,.MobileAppHeader,.QuestionHeader-side,.QuestionHeader-footer,.FollowButton,.leaf-zh-hide{display:none!important}',
  /* Collections index (/collections/mine, /collections) & folder (/collection/<id>) */
  '.Collections-container,.Collections-mainColumn,.CollectionsPage-mainColumn,.CollectionDetailPage,.CollectionDetailPage-mainColumn,.CollectionPage,.CollectionPage-mainColumn,.CollectionDetailPage-header,.CollectionDetailPage-list,.Question-main,.Question-mainColumn,.QuestionHeader,.QuestionHeader-content,.QuestionHeader-main,.Post-Main,.Post-NormalMain{display:block!important;width:100%!important;max-width:100vw!important;min-width:0!important;margin-left:0!important;margin-right:0!important;padding-left:0!important;padding-right:0!important;box-sizing:border-box!important}',
  '.Collections-container,.CollectionDetailPage,.Question-main{margin-top:0!important;padding-top:0!important}',
  '.Card,.CollectionsHeader,.CollectionsHeader-mainContent,.SelfCollectionItem,.CollectionDetailPageItem,.List-item,.AnswerCard,.AnswerItem,.QuestionAnswer-content,.PinItem,.ContentItem,.RichContent,.RichContent-inner{width:100%!important;max-width:100%!important;min-width:0!important;margin-left:0!important;margin-right:0!important;box-sizing:border-box!important}',
  '.CollectionsHeader-mainContent{display:flex!important;flex-wrap:wrap!important;align-items:center!important;justify-content:space-between!important;height:auto!important;padding:0 12px!important;gap:8px!important}',
  '.CollectionsHeader-tabsLink{margin:0 14px 0 0!important;padding:12px 0!important;height:auto!important;line-height:1.4!important;font-size:15px!important}',
  '.CollectionsHeader-addFavlistButton{position:static!important;margin:0!important;font-size:13px!important}',
  '.SelfCollectionItem{padding:12px 14px!important;height:auto!important}',
  '.SelfCollectionItem-title{font-size:16px!important;line-height:1.4!important;word-break:break-word!important}',
  '.SelfCollectionItem-footer,.SelfCollectionItem-innerContainer{display:flex!important;flex-wrap:wrap!important;gap:6px!important;width:100%!important;max-width:100%!important;min-width:0!important}',
  '.CollectionDetailPage-header,.CollectionDetailPageItem,.List-item,.AnswerCard,.QuestionAnswer-content,.PinItem,.QuestionHeader-content{padding:12px 14px!important}',
  '.QuestionHeader-title,.CollectionDetailPage-title,.ContentItem-title{font-size:18px!important;line-height:1.4!important;white-space:normal!important;word-break:break-word!important}',
  '.Post-Header,.Post-RichTextContainer,.Post-Author,.Post-NormalSub{width:100%!important;max-width:100%!important;min-width:0!important;margin:0!important;padding:12px 14px!important;box-sizing:border-box!important}',
  '.Post-Title{font-size:20px!important;line-height:1.4!important;word-break:break-word!important}',
  /* Action bars & pagination */
  '.ContentItem-actions{position:static!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:6px 10px!important;padding:8px 0 2px!important;margin:0!important;box-sizing:border-box!important}',
  '.ContentItem-actions .ContentItem-action{margin-left:0!important}',
  '.Pagination{display:flex!important;flex-wrap:wrap!important;justify-content:center!important;gap:4px!important;width:100%!important;max-width:100%!important;padding:12px 8px!important;box-sizing:border-box!important}',
  /* Rich text, images, code blocks, tables */
  '.RichText,.ztext,.Post-RichText{width:100%!important;max-width:100%!important;min-width:0!important;font-size:16px!important;line-height:1.7!important;word-break:break-word!important;overflow-wrap:anywhere!important;box-sizing:border-box!important}',
  '.RichText img,.RichText figure,.RichText video,.ztext img,.ztext figure,.Post-RichText img{max-width:100%!important;height:auto!important;margin-left:0!important;margin-right:0!important;box-sizing:border-box!important}',
  '.RichText pre,.RichText table,.ztext pre,.ztext table{max-width:100%!important;overflow-x:auto!important;display:block!important;box-sizing:border-box!important}',
  /* Comments (inline & modal) kept 100% readable & full width */
  '.Comments-container,.CommentsV2-withPagination,.CommentListV2,.Modal-inner,.Modal-content{width:100%!important;max-width:100vw!important;min-width:0!important;box-sizing:border-box!important}',
  '.Modal-wrapper .Modal{width:calc(100vw - 16px)!important;max-width:calc(100vw - 16px)!important;margin:0 auto!important;box-sizing:border-box!important}',
  /* Disable escaping via author profile, topic, or search links */
  'a[href*="/people/"],a[href*="/org/"],a[href*="/topic/"],a[href*="/search"]{pointer-events:none!important}'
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

function cleanDom(){
 ensureViewport()
 const loginNow=hasLoginOrCaptcha()
 if(loginNow){
  STATE.readySent=false
  const now=Date.now()
  if(now-STATE.lastLoginHint>10000){
   STATE.lastLoginHint=now
   if(window.LeafZh&&window.LeafZh.loginNeeded)window.LeafZh.loginNeeded()
  }
 }else if(!STATE.unlocked&&!STATE.readySent&&isAllowedUrl(location.href)){
  STATE.readySent=true
  if(window.LeafZh&&window.LeafZh.onReady)window.LeafZh.onReady()
 }

 syncCss()
 if(!focusActive())return

 // 1. Hide unnamed hashed 296px right-sidebar siblings next to *-mainColumn
 for(const cont of document.querySelectorAll('.Collections-container,.CollectionDetailPage,.CollectionPage,.Question-main')){
  const mainCol=cont.querySelector(':scope > [class*="mainColumn"]')
  if(!mainCol)continue
  for(const sib of cont.children){
   if(sib!==mainCol&&!sib.contains(mainCol))sib.classList.add('leaf-zh-hide')
  }
 }

 // 2. On single collected answer page (/question/<qid>/answer/<aid>), hide "查看全部 N 个回答" & other answers
 if(/^\/question\/[0-9]+\/answer\/[0-9]+/.test(location.pathname)){
  for(const el of document.querySelectorAll('.ViewAll,.QuestionMainAction,.QuestionAnswers-answers')){
   el.classList.add('leaf-zh-hide')
  }
 }

 // 3. On zhuanlan article page, hide recommendation sections while keeping comments
 if(location.hostname.toLowerCase()==='zhuanlan.zhihu.com'){
  for(const sec of document.querySelectorAll('.Post-NormalSub > div')){
   if(sec.querySelector('.Comments-container,.CommentListV2,[class*="Comment"]'))continue
   if(/(推荐阅读|相关推荐|专栏收录)/.test(sec.textContent||''))sec.classList.add('leaf-zh-hide')
  }
 }

 // 4. Strip target="_blank" on allowed links so collected items open cleanly in the same WebView
 for(const a of document.querySelectorAll('a[target="_blank"][href]')){
  if(isAllowedUrl(a.href))a.removeAttribute('target')
 }

 // 5. Enforce current URL inside allowlist
 if(!isAllowedUrl(location.href)&&!STATE.redirecting){
  STATE.redirecting=true
  notifyBlocked()
  location.replace(MINE_URL)
  setTimeout(()=>{STATE.redirecting=false},1500)
 }
}

function installGuards(){
 if(STATE.installed)return
 STATE.installed=true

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

window.__leafZhIsAllowed=isAllowedUrl
window.__leafZhBack=function(){
 const close=document.querySelector('.Modal-closeButton,[aria-label="关闭"]')
 if(close&&visible(close)){close.click();return true}
 return false
}
window.__leafZhApply=function(cfg){
 if(cfg&&typeof cfg.unlocked==='boolean')STATE.unlocked=cfg.unlocked
 STATE.redirecting=false
 installGuards()
 cleanDom()
}
})()
