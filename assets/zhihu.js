(()=>{
// Only inspect rendered collection pages. Never read credentials or page storage.
const mode='read'
const root=location.pathname.replace(/\/+$/,'')
const index=/^\/collections(?:\/mine)?$/.test(root)
const folder=/^\/collection\/(\d+)$/.exec(root)
const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden'
const text=e=>(e&&(e.innerText||e.textContent)||'').trim()
const body=(document.body.innerText||document.body.textContent||'').slice(0,mode==='read'?undefined:700)
if(location.hostname!=='www.zhihu.com'||location.protocol!=='https:')return {blocked:'请在知乎官网完成登录'}
if(/^\/(signin|login|account|captcha|security|unhuman)/.test(root)||
 [...document.querySelectorAll('.SignFlow,.SignFlowHomepage,.Captcha,.Unhuman,.SignContainer,[class*=Captcha]')].some(visible)||
 /请完成安全验证|访问异常|操作过于频繁|访问受限|请先登录|当前请求存在异常/.test(body.slice(0,700)))return {blocked:'请登录知乎或完成验证'}
if(!index&&!folder)return {blocked:'请打开「我的收藏」'}
const skip='header,nav,aside,footer,.GlobalSideBar,.Recommendations,.Comments-container,.RichText,.ContentItem-meta,.AuthorInfo,.AppHeader,.CollectionPage-sideColumn,[class*="Recommend"],[class*="Sidebar"]'
const main=document.querySelector(index?'.Collections-mainColumn,.CollectionsPage-mainColumn,.Profile-mainColumn':'.Collection-mainColumn,.CollectionPage-mainColumn,.CollectionDetailPage-mainColumn')||document.querySelector('main')||document.body
const active=main.querySelector('[aria-selected=true],.Tabs-link.is-active')
if(index&&(root==='/collections'&&!/我创建的|我的收藏夹/.test(body)||/关注|推荐/.test(text(active))))return {blocked:'请选择我创建的收藏夹'}
if(mode==='scroll'){scrollTo(0,document.documentElement.scrollHeight);return true}
const pager=[...main.querySelectorAll('.Pagination,.pagination,[role=navigation],nav')].find(el=>visible(el)&&/下一页|上一页/.test(text(el)))
const next=[...(pager||main).querySelectorAll('button,a[rel=next],a.PaginationButton-next')].find(e=>visible(e)&&!e.disabled&&!e.matches('[aria-disabled=true],.is-disabled')&&(/^(下一页|加载更多|显示更多)$/.test(text(e))||e.matches('.PaginationButton-next,[rel=next]')))
if(mode==='next'){
 if(!next)return false
 if(next.tagName==='A'){
   const n=new URL(next.href,location.href)
   if(n.origin!==location.origin||n.pathname.replace(/\/+$/,'')!==root)return false
 }
 next.click();return true
}
// A calendar day alone cannot distinguish two additions on the same day.
let folderInfo=null
if(index)try{
 const script=document.getElementById('js-initialData')
 const state=script&&JSON.parse(script.textContent).initialState
 folderInfo=state&&state.entities&&(state.entities.favlists||state.entities.collections)
}catch(e){}
function folderRevision(url,box){
 const id=url.split('/').pop()
 const entry=folderInfo&&folderInfo[id]
 if(!entry||String(entry.id)!==id)return ''
 const count=entry.item_count==null?entry.itemCount:entry.item_count
 const stamp=entry.updated_time==null?entry.updatedTime:entry.updated_time
 if(!Number.isSafeInteger(count)||count<0||!Number.isSafeInteger(stamp))return ''
 const ms=collectionDate(stamp)[0]
 if(!ms||ms%86400000===0||ms>Date.now())return ''
 const shown=box&&text(box).match(/([0-9]+)\s*条内容/)
 if(shown&&Number(shown[1])!==count)return ''
 return ms+'-'+count
}
function link(a){
 try{
  const u=new URL(a.href,location.href)
  if(!/^https?:$/.test(u.protocol)||!['www.zhihu.com','m.zhihu.com','zhihu.com','zhuanlan.zhihu.com'].includes(u.hostname))return null
  const p=u.pathname.replace(/\/+$/,'')
  if(index)return /^\/collection\/\d+$/.test(p)?'https://www.zhihu.com'+p:null
  const art=p.match(/^\/(?:p|tardis\/zm\/art)\/(\d+)$/)
  if(art)return 'https://zhuanlan.zhihu.com/p/'+art[1]
  if(/^\/(question\/\d+(\/answer\/\d+)?|pin\/\d+)$/.test(p))return 'https://www.zhihu.com'+p
 }catch(e){}
 return null
}
// The collection must identify the date. A normal published/edited timestamp is unrelated.
function collectionDate(raw){
 const value=String(raw==null?'':raw).trim()
 const day=value.match(/^(\d{4})[-./年](\d{1,2})[-./月](\d{1,2})日?$/)
 const absolute=value.match(/^(\d{4})[-./年](\d{1,2})[-./月](\d{1,2})日?[T ](\d{1,2}):(\d{2})(?::(\d{2})(?:\.\d{1,3})?)?(Z|[+-]\d{2}:?\d{2})?$/i)
 let time=0
 if(/^\d{10}$/.test(value))time=Number(value)*1000
 if(/^\d{13}$/.test(value))time=Number(value)
 const parts=day||absolute
 if(parts){
   const [,year,month,date,hour='00',minute='00',second='00',zone='+08:00']=parts
   const pad=n=>n.padStart(2,'0')
   const local=new Date(Date.UTC(+year,+month-1,+date))
   if(local.getUTCMonth()+1!==+month||local.getUTCDate()!==+date)return [0,false]
   time=Date.parse(year+'-'+pad(month)+'-'+pad(date)+'T'+pad(hour)+':'+minute+':'+second+zone)
 }
 return time>=Date.UTC(2010,0,1)&&time<=Date.now()+86400000?[time,!!day]:[0,false]
}
const dateLabel=/^(?:收藏|添加)(?:于|\s*时间\s*[:：])\s*/
const dateCache=new Map()
function storedDate(card){
 if(!card)return [0,false]
 if(dateCache.has(card))return dateCache.get(card)
 const explicit='[data-collected-at],[data-collect-time],[data-favorited-at]'
 const elements=[card,...card.querySelectorAll(explicit+',time,[data-collection-date],.CollectionItem-time,.CollectionItem-date,.CollectionList-itemTime')]
 let stamp=[0,false]
 for(const el of elements){
   if(el!==card&&el.closest('blockquote,.RichText,.AuthorInfo,.Comments-container'))continue
   const dedicated=el.getAttribute('data-collected-at')||el.getAttribute('data-collect-time')||el.getAttribute('data-favorited-at')||el.getAttribute('data-collection-date')||''
   const label=[text(el),el.getAttribute('title')||'',el.getAttribute('aria-label')||'',text(el.parentElement)]
     .find(s=>s.length<75&&dateLabel.test(s))
   const raw=dedicated||(label&&(el.getAttribute('datetime')||label.replace(dateLabel,'')))||''
   const candidate=collectionDate(raw)
   if(candidate[0]>stamp[0])stamp=candidate
 }
 dateCache.set(card,stamp)
 return stamp
}
const initialDates=new Map()
const origDates=new Map()
const toYmd=ms=>{
 if(!ms||ms<Date.UTC(1995,0,1)||ms>Date.now()+86400000*2)return ''
 return new Date(ms+8*3600000).toISOString().slice(0,10)
}
const parseAnyMs=raw=>{
 if(raw==null||raw==='')return 0
 const v=String(raw).trim()
 if(/^\d{10}$/.test(v))return Number(v)*1000
 if(/^\d{13}$/.test(v))return Number(v)
 const d=collectionDate(v)
 if(d[0])return d[0]
 const m=v.match(/(\d{4})[-./年](\d{1,2})[-./月](\d{1,2})/)
 if(!m)return 0
 const y=+m[1],mo=+m[2],da=+m[3]
 if(y<1995||y>2099||mo<1||mo>12||da<1||da>31)return 0
 return Date.UTC(y,mo-1,da)
}
const putOrig=(k,ed,pub)=>{
 if(!k||(!ed&&!pub))return
 const cur=origDates.get(k)||['','']
 const ne=ed&&(!cur[0]||ed>cur[0])?ed:cur[0]
 const np=pub&&(!cur[1]||pub<cur[1])?pub:cur[1]
 origDates.set(k,[ne,np])
}
const recordEntityOrig=(obj,ent)=>{
 if(!obj||typeof obj!=='object')return
 const cMs=parseAnyMs(obj.created_time!=null?obj.created_time:obj.createdTime!=null?obj.createdTime:obj.created)
 const uMs=parseAnyMs(obj.updated_time!=null?obj.updated_time:obj.updatedTime!=null?obj.updatedTime:obj.updated)
 if(!cMs&&!uMs)return
 const pub=cMs?toYmd(cMs):''
 const ed=(uMs&&(!cMs||uMs>cMs+60000))?toYmd(uMs):''
 if(!ed&&!pub)return
 const keys=[]
 for(const f of [obj.url,obj.link,obj.href]){
  if(typeof f==='string'){
   const u=link({href:f})
   if(u){keys.push(u);break}
  }
 }
 const t=String(obj.type||obj.contentType||obj.targetType||'').toLowerCase()
 const id=String(obj.id!=null?obj.id:'')
 if(/^\d+$/.test(id)){
  if(t==='article')keys.push('https://zhuanlan.zhihu.com/p/'+id)
  else if(t==='pin')keys.push('https://www.zhihu.com/pin/'+id)
  else if(t==='question')keys.push('https://www.zhihu.com/question/'+id)
  else if(t==='answer'){
   const q=obj.question||(ent&&ent.answers&&ent.answers[id]&&ent.answers[id].question)
   const qid=String(q&&typeof q==='object'?q.id:q||obj.questionId||obj.question_id||'')
   if(/^\d+$/.test(qid))keys.push('https://www.zhihu.com/question/'+qid+'/answer/'+id)
   keys.push('/answer/'+id)
  }
 }
 for(const k of keys)putOrig(k,ed,pub)
}
if(!index&&window.__leafOrigDates&&typeof window.__leafOrigDates==='object'){
 for(const [k,v] of Object.entries(window.__leafOrigDates)){
  if(Array.isArray(v))putOrig(k,v[0]||'',v[1]||'')
 }
}
if(!index)try{
 const scriptEl=document.getElementById('js-initialData')
 const raw=scriptEl&&scriptEl.textContent
 if(raw){
   const parsed=JSON.parse(raw)
   const st=parsed&&parsed.initialState
   const ent=st&&st.entities
   const putInit=(k,t)=>{
     if(!k||!t)return
     const cur=initialDates.get(k)
     if(!cur||t>cur[0])initialDates.set(k,[t,false])
   }
   const pickTime=vals=>{
     for(const v of vals){
       if(typeof v!=='number'&&typeof v!=='string')continue
       const d=collectionDate(typeof v==='number'&&Number.isFinite(v)?String(Math.trunc(v)):v)
       if(d[0])return d[0]
     }
     return 0
   }
   const resolveTarget=obj=>{
     if(!obj||typeof obj!=='object')return []
     const keys=[]
     for(const f of [obj.url,obj.link,obj.href]){
       if(typeof f==='string'){
         const u=link({href:f})
         if(u){keys.push(u);break}
       }
     }
     const t=String(obj.type||obj.contentType||obj.targetType||'').toLowerCase()
     const idRaw=obj.id!=null?obj.id:obj.contentId!=null?obj.contentId:obj.targetId!=null?obj.targetId:(typeof obj.content==='string'||typeof obj.content==='number'?obj.content:'')
     const id=String(idRaw)
     if(/^\d+$/.test(id)){
       if(t==='article')keys.push('https://zhuanlan.zhihu.com/p/'+id)
       else if(t==='pin')keys.push('https://www.zhihu.com/pin/'+id)
       else if(t==='question')keys.push('https://www.zhihu.com/question/'+id)
       else if(t==='answer'){
         const q=obj.question||(ent&&ent.answers&&ent.answers[id]&&ent.answers[id].question)
         const qid=String(q&&typeof q==='object'?q.id:q||obj.questionId||obj.question_id||'')
         if(/^\d+$/.test(qid))keys.push('https://www.zhihu.com/question/'+qid+'/answer/'+id)
         keys.push('/answer/'+id)
       }
     }else if(!keys.length&&typeof obj.url==='string'){
       const am=obj.url.match(/\/articles\/(\d+)/),pm=obj.url.match(/\/pins\/(\d+)/),an=obj.url.match(/\/answers\/(\d+)/)
       if(am)keys.push('https://zhuanlan.zhihu.com/p/'+am[1])
       else if(pm)keys.push('https://www.zhihu.com/pin/'+pm[1])
       else if(an)keys.push('/answer/'+an[1])
     }
     return keys
   }
   const contentTypes=/^(answer|article|pin|question)$/i
   const seen=new WeakSet()
   const walk=(node,depth)=>{
     if(!node||typeof node!=='object'||depth>6||seen.has(node))return
     seen.add(node)
     if(Array.isArray(node)){for(const x of node)walk(x,depth+1);return}
     const inner=[node.content,node.target,node.item].find(v=>v&&typeof v==='object'&&!Array.isArray(v))
     const isWrap=!contentTypes.test(String(node.type||''))&&(!!inner||/^(favlist_item|collection_item)$/i.test(String(node.type||'')))
     if(isWrap){
       const ts=pickTime([node.collected_time,node.collectedAt,node.collect_time,node.favorited_time,node.favoritedAt,
         node.created,node.created_time,node.updated_time,inner&&inner.collected_time,inner&&inner.collectedAt])
       if(ts)for(const k of resolveTarget(inner||node))putInit(k,ts)
       if(inner)recordEntityOrig(inner,ent)
       return
     }
     if(contentTypes.test(String(node.type||'')))recordEntityOrig(node,ent)
     const explicit=pickTime([node.collected_time,node.collectedAt,node.collect_time,node.favorited_time,node.favoritedAt])
     if(explicit)for(const k of resolveTarget(node))putInit(k,explicit)
     for(const [k,v] of Object.entries(node)){
       if(!v||typeof v!=='object'||k==='author'||k==='creator'||k==='question')continue
       if((k==='items'||k==='favlists'||k==='collections')&&!Array.isArray(v)&&folder&&folder[1]&&Object.prototype.hasOwnProperty.call(v,folder[1])){
         walk(v[folder[1]],depth+1)
       }else walk(v,depth+1)
     }
   }
   const roots=[]
   const addRoot=(obj,byFolder)=>{
     if(!obj||typeof obj!=='object')return
     if(byFolder&&!Array.isArray(obj)&&folder&&folder[1]&&Object.prototype.hasOwnProperty.call(obj,folder[1]))roots.push(obj[folder[1]])
     else roots.push(obj)
   }
   if(ent){
     addRoot(ent.favlists,true);addRoot(ent.favlistItems,false);addRoot(ent.collections,true);addRoot(ent.favlist,true)
     for(const [bucket,kind] of [[ent.answers,'answer'],[ent.articles,'article'],[ent.pins,'pin'],[ent.questions,'question']]){
       if(bucket&&typeof bucket==='object'){
         for(const [eid,ev] of Object.entries(bucket)){
           if(ev&&typeof ev==='object')recordEntityOrig(Object.assign({type:kind,id:eid},ev),ent)
         }
       }
     }
   }
   if(st){addRoot(st.favlists,true);addRoot(st.favlistItems,false);addRoot(st.collections,true);addRoot(st.favlist,true)}
   for(const r of roots)walk(r,0)
 }
}catch(e){}
function initialDate(url){
 const direct=initialDates.get(url)
 if(direct)return direct
 const m=url.match(/(\/answer\/\d+)$/)
 return (m&&initialDates.get(m[1]))||[0,false]
}
const items=new Map()
const candidates=[...main.querySelectorAll('a[href]')].filter(a=>visible(a)&&!a.closest(skip))
for(const a of candidates){
 let url=link(a)
 if(!url)continue
 const card=a.closest('.CollectionDetailPageItem,.CollectionItem,.List-item,.ContentItem,.CollectionList-item,.AnswerItem,.ArticleItem,.PinItem,[data-zop],article')
 if(!card&&!a.closest('h1,h2,h3,.List,.Collections,.CollectionList,[class*="Collection"],[class*="Favlist"],[class*="FavList"],li,[role=listitem]')&&!(index&&a.closest('main')))continue
 if(!index&&/^https:\/\/www.zhihu.com\/question\/\d+$/.test(url)&&card){
   const detail=[...card.querySelectorAll('a[href],meta[itemprop=url]')].filter(el=>!el.closest('.RichText,blockquote,.Comments-container')).map(el=>link({href:el.href||el.content})).find(s=>s&&s.startsWith(url+'/answer/'))
   const data=card.closest('[data-zop]')||card.querySelector('[data-zop]')||card
   const id=(data.dataset.zop||'').match(/"itemId"\s*:\s*"?(\d+)/)
   const answerId=card.dataset.answerId||data.dataset.answerId||(/"type"\s*:\s*"answer"/.test(data.dataset.zop||'')&&id&&id[1])
   if(detail)url=detail
   else if(answerId&&/^\d+$/.test(answerId))url+='/answer/'+answerId
   else if(card.matches('.AnswerItem')||card.querySelector('.AnswerItem'))continue
 }
 const title=(text(a)||text(card&&card.querySelector('h2,h3'))||a.title||'').replace(/\s+/g,' ').slice(0,160)
 if(index){
   if(!items.get(url)){
     const box=a.closest('.SelfCollectionItem,.CollectionItem,.List-item,.Card,li,[role=listitem]')||card
     const upd=box&&text(box).match(/(\d{4}[-./年]\d{1,2}[-./月]\d{1,2}日?)\s*更新/)
     const fDate=upd?collectionDate(upd[1]+' 23:59:00')[0]:0
     items.set(url,[title,fDate,folderRevision(url,box)])
   }
 }else{
   const container=a.closest('.CollectionDetailPageItem,.CollectionItem,.CollectionList-item,.List-item,li,[role=listitem]')||card
   const domDate=storedDate(container)
   const initDate=initialDate(url)
   const date=initDate[0]>domDate[0]||(initDate[0]>0&&initDate[0]===domDate[0]&&domDate[1]&&!initDate[1])?initDate:domDate
   const current=items.get(url)
   if(!current)items.set(url,[title,date[0],date[1]])
   else{
     const bestTitle=current[0]||title
     const bestDate=date[0]>current[1]||(date[0]===current[1]&&current[2]&&!date[1])?date:[current[1],current[2]]
     if(bestTitle!==current[0]||bestDate[0]!==current[1]||bestDate[1]!==current[2])items.set(url,[bestTitle,bestDate[0],bestDate[1]])
   }
 }
}
const empty=!items.size&&/暂无收藏|还没有收藏|还没有创建|暂无内容|空空如也|暂无数据|尚未收藏|收藏夹为空|没有任何内容/.test(body)
const resolvedOrig={}
if(!index){
 const editRe=/(?:最后)?(?:编辑|修改|更新)(?:于|时间)?\s*[:：]?\s*(\d{4}[-./年]\d{1,2}[-./月]\d{1,2})/
 const pubRe=/(?:发布|发表|创建)(?:于|时间)?\s*[:：]?\s*(\d{4}[-./年]\d{1,2}[-./月]\d{1,2})/
 for(const a of candidates){
  const u=link(a);if(!u)continue
  const card=a.closest('.CollectionDetailPageItem,.CollectionItem,.List-item,.ContentItem,.CollectionList-item,.AnswerItem,.ArticleItem,.PinItem,[data-zop],article')
  if(!card)continue
  for(const el of card.querySelectorAll('.ContentItem-time,.ContentItem-time span,.ContentItem-time a,.Post-Time,time,[data-tooltip]')){
   if(el.closest('.Comments-container'))continue
   for(const s of [el.getAttribute('data-tooltip'),el.getAttribute('title'),text(el)]){
    if(!s||s.length>160)continue
    const em=s.match(editRe),pm=s.match(pubRe)
    if(em||pm)putOrig(u,em?toYmd(parseAnyMs(em[1])):'',pm?toYmd(parseAnyMs(pm[1])):'')
   }
  }
 }
 for(const url of items.keys()){
  const direct=origDates.get(url)
  const m=url.match(/(\/answer\/\d+)$/)
  const pair=direct||(m&&origDates.get(m[1]))
  if(pair&&(pair[0]||pair[1]))resolvedOrig[url]=pair
 }
}
return {index,folder:folder&&folder[1],empty,next:!!next,rows:[...items].map(([url,value])=>index?(value[2]?[url,...value]:value[1]?[url,value[0],value[1]]:[url,value[0]]):value[1]?[url,...value]:[url,value[0]]),origDates:resolvedOrig,title:text(main.querySelector('h1,.CollectionDetailPageHeader-title,.CollectionHeader-title'))}
})()
