(()=>{
// Only inspect rendered collection pages. Never read credentials or page storage.
const mode='read'
const root=location.pathname.replace(/\/+$/,'')
const index=/^\/collections(?:\/mine)?$/.test(root)
const folder=/^\/collection\/(\d+)$/.exec(root)
const visible=e=>e&&e.getClientRects().length>0&&getComputedStyle(e).visibility!=='hidden'
const text=e=>(e&&(e.innerText||e.textContent)||'').trim()
const body=text(document.body)
if(location.hostname!=='www.zhihu.com'||location.protocol!=='https:')return {blocked:'请在知乎官网完成登录'}
if(/^\/(signin|login|account|captcha|security|unhuman)/.test(root)||
 [...document.querySelectorAll('.SignFlow,.SignFlowHomepage,.Captcha,.Unhuman,.SignContainer,[class*=Captcha]')].some(visible)||
 /请完成安全验证|访问异常|操作过于频繁|访问受限|请先登录|当前请求存在异常/.test(body.slice(0,700)))return {blocked:'请登录知乎或完成验证'}
if(!index&&!folder)return {blocked:'请打开「我的收藏」'}
const skip='header,nav,aside,footer,.GlobalSideBar,.Recommendations,.Comments-container,.RichText,.ContentItem-meta,.AuthorInfo,.AppHeader,.CollectionPage-sideColumn,[class*="Recommend"],[class*="Sidebar"]'
const main=document.querySelector(index?'.Collections-mainColumn,.CollectionsPage-mainColumn,.Profile-mainColumn':'.Collection-mainColumn,.CollectionPage-mainColumn,.CollectionDetailPage-mainColumn')||document.querySelector('main')||document.body
const active=main.querySelector('[aria-selected=true],.Tabs-link.is-active')
if(index&&(root==='/collections'&&!/我创建的|我的收藏夹/.test(body)||/关注|推荐/.test(text(active))))return {blocked:'请选择我创建的收藏夹'}
function link(a){
 try{
  const u=new URL(a.href,location.href)
  if(!/^https?:$/.test(u.protocol)||!['www.zhihu.com','zhihu.com','zhuanlan.zhihu.com'].includes(u.hostname))return null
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
 const value=raw.trim()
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
const items=new Map()
const candidates=[...main.querySelectorAll('a[href]')].filter(a=>visible(a)&&!a.closest(skip))
for(const a of candidates){
 let url=link(a)
 if(!url)continue
 const card=a.closest('.CollectionItem,.List-item,.ContentItem,.CollectionList-item,.AnswerItem,.ArticleItem,.PinItem,[data-zop],article')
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
   if(!items.get(url))items.set(url,title)
 }else{
   const container=a.closest('.CollectionItem,.CollectionList-item,.List-item,li,[role=listitem]')||card
   const date=storedDate(container)
   const current=items.get(url)
   if(!current||date[0]>current[1]||!current[0])items.set(url,[title||(current&&current[0])||'',date[0],date[1]])
 }
}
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
if(mode==='scroll'){scrollTo(0,document.documentElement.scrollHeight);return true}
const empty=!items.size&&/暂无收藏|还没有收藏|还没有创建|暂无内容|空空如也|暂无数据|尚未收藏|收藏夹为空|没有任何内容/.test(body)
return {index,folder:folder&&folder[1],empty,next:!!next,rows:[...items].map(([url,value])=>index?[url,value]:value[1]?[url,...value]:[url,value[0]]),title:text(main.querySelector('h1,.CollectionDetailPageHeader-title,.CollectionHeader-title'))}
})()
