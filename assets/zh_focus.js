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
  vp.content='width=device-width, initial-scale=1.0'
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
  '.CollectionsHeader,.CollectionsHeader-mainContent,.CollectionsHeader-tabs{height:auto!important;max-height:none!important;min-width:0!important;max-width:100%!important;box-sizing:border-box!important}',
  '.CollectionsHeader-mainContent,.CollectionsHeader-tabs{display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:0 12px!important}',
  '.CollectionsHeader-mainContent{padding:4px 14px!important}',
  '.CollectionsHeader-tabs{flex:1 1 auto!important;justify-content:space-between!important}',
  '.CollectionsHeader-tabsLink,.CollectionsHeader-addFavlistButton{display:inline-flex!important;align-items:center!important;justify-content:center!important;min-height:44px!important;height:auto!important;line-height:1.4!important;margin:0!important;box-sizing:border-box!important}',
  '.CollectionsHeader-tabsLink{padding:8px 0!important;font-size:15px!important}',
  '.CollectionsHeader-addFavlistButton{position:static!important;margin-left:auto!important;padding:6px 10px!important;font-size:13px!important}',
  '@media (max-width:359px){.CollectionsHeader-mainContent{padding:4px 10px!important}.CollectionsHeader-mainContent,.CollectionsHeader-tabs{gap:0 8px!important}.CollectionsHeader-tabsLink{font-size:14px!important}.CollectionsHeader-addFavlistButton{padding:6px 4px!important}}',
  /* Keep one gutter for nested list items and answer cards. */
  '.Collections-mainColumn .Card,.CollectionDetailPage-mainColumn .Card,.AnswerCard,.SelfCollectionItem,.CollectionDetailPageItem{box-shadow:none!important;border-radius:0!important;border-left:0!important;border-right:0!important}',
  '.SelfCollectionItem,.CollectionDetailPage-header,.CollectionDetailPageItem,.List-item,.AnswerCard,.QuestionAnswer-content,.PinItem,.QuestionHeader-content{padding:12px 16px!important;height:auto!important;overflow-wrap:anywhere!important}',
  '.SelfCollectionItem{padding-top:8px!important}',
  '.List-item .SelfCollectionItem,.List-item .CollectionDetailPageItem,.List-item .AnswerCard,.List-item .PinItem,.CollectionDetailPageItem .List-item,.CollectionDetailPageItem .AnswerCard,.CollectionDetailPageItem .PinItem,.AnswerCard .QuestionAnswer-content{padding:0!important}',
  '.SelfCollectionItem-title,.SelfCollectionItem-title a{font-size:17px!important;line-height:1.45!important;word-break:break-word!important}',
  'a.SelfCollectionItem-title,.SelfCollectionItem-title a{display:block!important;min-height:44px!important;padding:10px 0!important;box-sizing:border-box!important}',
  '.SelfCollectionItem-footer,.SelfCollectionItem-innerContainer{display:flex!important;align-items:center!important;flex-wrap:wrap!important;gap:4px 10px!important;width:100%!important;box-sizing:border-box!important}',
  '.SelfCollectionItem-footer{font-size:13px!important;line-height:1.55!important}',
  '.SelfCollectionItem-footer,.SelfCollectionItem-innerContainer,.SelfCollectionItem-innerContainer>*,.SelfCollectionItem-title,.SelfCollectionItem-title a,.SelfCollectionItem-description,.CollectionDetailPage-description,.QuestionHeader-title,.CollectionDetailPage-title,.ContentItem-title,.ContentItem-title a,.Post-Title{min-width:0!important;max-width:100%!important;height:auto!important;max-height:none!important;white-space:normal!important;overflow-wrap:anywhere!important}',
  '.QuestionHeader-title,.CollectionDetailPage-title,.ContentItem-title{margin:0 0 6px!important;font-size:18px!important;line-height:1.45!important;word-break:break-word!important}',
  '.QuestionHeader-content,.CollectionDetailPage-header{padding-bottom:6px!important}',
  '.Post-Header,.Post-RichTextContainer,.Post-Author,.Post-NormalSub{width:100%!important;max-width:100%!important;min-width:0!important;margin:0!important;padding:12px 14px!important;box-sizing:border-box!important}',
  '.Post-Title{font-size:20px!important;line-height:1.4!important;word-break:break-word!important}',
  /* Action bars & pagination */
  '.ContentItem-actions{position:static!important;width:100%!important;max-width:100%!important;min-width:0!important;height:auto!important;display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:6px 10px!important;padding:8px 0 2px!important;margin:0!important;box-sizing:border-box!important}',
  '.ContentItem-actions .ContentItem-action,.ContentItem-actions button,.RichContent .ContentItem-more{margin-left:0!important;min-height:44px!important;max-width:100%!important;box-sizing:border-box!important}',
  '.Pagination button,.Pagination a{min-width:44px!important;min-height:44px!important;padding:4px 8px!important;margin:0!important;box-sizing:border-box!important}',
  '.Pagination{min-width:0!important;display:flex!important;flex-wrap:wrap!important;justify-content:center!important;gap:4px!important;width:100%!important;max-width:100%!important;padding:12px 8px!important;box-sizing:border-box!important}',
  /* Rich text, images, code blocks, tables */
  '.RichText,.ztext,.Post-RichText{width:100%!important;max-width:100%!important;min-width:0!important;font-size:16px!important;line-height:1.7!important;word-break:break-word!important;overflow-wrap:anywhere!important;box-sizing:border-box!important}',
  '.RichText img,.RichText figure,.RichText video,.ztext img,.ztext figure,.ztext video,.Post-RichText img,.Post-RichText figure,.Post-RichText video{max-width:100%!important;height:auto!important;margin-left:0!important;margin-right:0!important;box-sizing:border-box!important}',
  '.RichText iframe,.ztext iframe,.Post-RichText iframe,.LinkCard,.RichText .highlight,.Post-RichText .highlight{min-width:0!important;max-width:100%!important;box-sizing:border-box!important}',
  '.RichText pre,.RichText table,.ztext pre,.ztext table,.Post-RichText pre,.Post-RichText table{min-width:0!important;max-width:100%!important;overflow-x:auto!important;display:block!important;box-sizing:border-box!important}',
  /* Comments (inline & modal) kept 100% readable & full width */
  '.Comments-container,.CommentsV2-withPagination,.CommentListV2,.CommentItemV2,.CommentItemV2-content,.CommentRichText,.Modal-inner,.Modal-content{width:100%!important;max-width:100%!important;min-width:0!important;box-sizing:border-box!important;overflow-wrap:anywhere!important}',
  '.Comments-container,.CommentListV2,.CommentItemV2{padding-left:0!important;padding-right:0!important;border-left:0!important;border-right:0!important}',
  '.CommentItemV2-content,.CommentRichText{height:auto!important;max-height:none!important;white-space:pre-wrap!important;line-height:1.6!important;word-break:break-word!important;width:auto!important}',
  '.CommentItemV2-footer{display:flex!important;flex-wrap:wrap!important;align-items:center!important;gap:0 8px!important}',
  '.CommentItemV2-footer button,.CommentItemV2-replyButton{min-height:44px!important;margin-left:0!important}',
  /* Desktop close buttons sit outside the dialog. Keep the target inside even in landscape. */
  '.Modal-wrapper .Modal{width:calc(100vw - 16px)!important;max-width:680px!important;min-width:0!important;margin:0 auto!important;position:relative!important;box-sizing:border-box!important;max-height:calc(100vh - 16px)!important;max-height:calc(100dvh - 16px)!important}',
  '.Modal-wrapper .Modal-inner{max-height:inherit!important;overflow-y:auto!important;overscroll-behavior:contain}',
  '.Modal-wrapper .Modal-content{padding-left:14px!important;padding-right:14px!important}',
  '.Modal-wrapper .Modal-title,.Modal-wrapper .CommentsV2-topbar,.Modal-wrapper .Topbar{padding-right:48px!important;box-sizing:border-box!important}',
  '.Modal-wrapper .Modal-closeButton{position:absolute!important;right:0!important;top:0!important;z-index:2!important;min-height:44px!important;min-width:44px!important;color:inherit!important;transform:none!important}',
  '@media (min-width:760px){.Collections-container,.CollectionDetailPage,.CollectionPage,.Question-main,.QuestionHeader-content,.Post-Main{max-width:740px!important;margin-left:auto!important;margin-right:auto!important}}',
  /* Disable escaping via author profile, topic, or search links */
  'a[href*="/people/"],a[href*="/org/"],a[href*="/topic/"],a[href*="/search"]{pointer-events:none!important}'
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

function cleanDom(){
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

 const active=!STATE.unlocked&&!loginNow
 syncCss(active)
 if(!active)return
 ensureViewport()

 // 1. Hide unnamed hashed 296px right-sidebar siblings next to *-mainColumn
 for(const cont of document.querySelectorAll('.Collections-container,.CollectionDetailPage,.CollectionPage,.Question-main')){
  const mainCol=cont.querySelector(':scope > [class*="mainColumn"]')
  if(!mainCol)continue
  for(const sib of cont.children){
   if(sib===mainCol)continue
   const keep='.Comments-container,.Pagination,.Modal,.Modal-wrapper,.CollectionDetailPage-header'
   const sidebar=sib.matches('aside,[role="complementary"],[class*="sideColumn"]')||
     (sib.matches('[class^="css-"]')&&!sib.matches(keep)&&!sib.querySelector(keep))
   sib.classList.toggle('leaf-zh-hide',sidebar)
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

// A route change and the DOM updates it triggers share one layout pass.
function scheduleClean(delay){
 if(STATE.unlocked||STATE.timer)return
 STATE.timer=setTimeout(()=>{STATE.timer=0;cleanDom()},delay)
}

function installGuards(){
 if(STATE.installed)return
 STATE.installed=true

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
   scheduleClean(50)
   return res
  }
 }

 window.addEventListener('popstate',()=>scheduleClean(60))

 const observer=new MutationObserver(()=>scheduleClean(120))
 observer.observe(document.documentElement,{childList:true,subtree:true})
}

window.__leafZhIsAllowed=isAllowedUrl
window.__leafZhBack=function(){
 const buttons=document.querySelectorAll('.Modal-closeButton,.Modal-wrapper [aria-label="关闭"],[role="dialog"] [aria-label="关闭"]')
 for(let i=buttons.length-1;i>=0;i--){
  if(visible(buttons[i])){buttons[i].click();return true}
 }
 // Some fullscreen image viewers are mounted directly on body.
 const imageClose=Array.from(document.querySelectorAll('[aria-label="关闭"]')).find(visible)
 if(imageClose){imageClose.click();return true}
 return false
}
window.__leafZhApply=function(cfg){
 if(cfg&&typeof cfg.unlocked==='boolean')STATE.unlocked=cfg.unlocked
 STATE.redirecting=false
 installGuards()
 cleanDom()
}
})()
