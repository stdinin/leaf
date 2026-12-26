;(()=>{
const body=document.getElementById('article'),head=document.getElementById('headline')
// An article that only holds imported excerpts is marked data-excerpt until its real body is saved.
const excerpts=body.hasAttribute('data-excerpt')
const doc=document.documentElement
const nonce=document.currentScript.nonce
let changed=false
for(const key of ['pointerdown','touchstart','wheel'])document.addEventListener(key,()=>changed=true,{passive:true})
window.restorePosition=(y,density)=>{
 const restore=()=>{if(!changed)scrollTo(0,y/density)}
 restore()
 document.fonts.ready.then(restore)
 if(window.MathJax&&MathJax.startup.promise)MathJax.startup.promise.then(restore)
}
window.readerChrome=shown=>{
 const clean=!shown
 if(doc.classList.contains('reader-clean')===clean)return
 const before=spot()
 doc.classList.toggle('reader-clean',clean)
 move(before)
}
let customFontUrl=''
window.layout=(night,color,size,line,margin,sans,tabletWidth,opts)=>{
 const before=spot(),was=doc.classList.contains('night')
 doc.classList.toggle('night',night)
 doc.style.backgroundColor=color
 doc.style.fontSize=size+'px'
 doc.style.lineHeight=line/100
 doc.style.setProperty('--gap',margin+'px')
 if(tabletWidth)doc.style.setProperty('--tablet-width',tabletWidth+'px')
 const o=opts&&typeof opts==='object'?opts:{}
 const font=typeof o.font==='number'?o.font:(sans?1:0)
 const cf=typeof o.customFont==='string'?o.customFont:''
 if(font===3&&cf){
  if(cf!==customFontUrl){
   customFontUrl=cf
   let st=document.getElementById('leaf-custom-font')
   if(!st){st=document.createElement('style');st.id='leaf-custom-font';document.head.appendChild(st)}
   st.textContent='@font-face{font-family:"LeafCustom";src:url("'+cf.replace(/"/g,'\\"')+'");font-display:swap}'
  }
  doc.style.fontFamily='"LeafCustom",Song,serif'
  if(document.fonts&&document.fonts.load)document.fonts.load('1em "LeafCustom"').then(()=>move(before)).catch(()=>{})
 }else{
  doc.style.fontFamily=font===1?'system-ui,-apple-system,sans-serif':font===2?'Georgia,"Noto Serif CJK SC",serif':'Song,serif'
 }
 const para=typeof o.para==='number'?o.para:11
 doc.style.setProperty('--para',(para/10).toFixed(1)+'em')
 const letter=typeof o.letter==='number'?o.letter:0
 doc.style.setProperty('--ls',(letter/100).toFixed(2)+'em')
 doc.style.setProperty('--align',o.align===1?'left':'justify')
 const weight=typeof o.weight==='number'?o.weight:400
 doc.style.setProperty('--weight',String(weight))
 if(typeof o.safeTop==='number')doc.style.setProperty('--safe-top',o.safeTop+'px')
 doc.classList.toggle('leaf-indent',!!o.indent)
 move(before)
 if(was!==!!night)paint()
}
let block=0
const ui=document.createElement('div')
document.body.appendChild(ui)
const shadow=ui.attachShadow({mode:'open'})
shadow.innerHTML=`<style>
:host{all:initial;color:#161616;--bg:#fff;font:15px Song,serif}
:host-context(.night){--bg:#252525;color:white}
button{border:0;background:transparent;color:inherit;font:inherit;padding:11px}
section,aside{position:fixed;z-index:2147483645;bottom:0;background:var(--bg);box-shadow:0 0 20px #0002}
aside{left:50%;transform:translateX(-50%);border-radius:20px;bottom:14px;white-space:nowrap;border:1px solid #8883}
section{right:0;left:0;border-radius:15px 15px 0 0;max-height:65vh;overflow:auto;padding:10px 16px 22px}
header,div{display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid #8883}
div button:first-child{text-align:left;flex:1;overflow-wrap:anywhere;line-height:1.6}
div button:last-child{font-size:13px;color:#a45c45}
aside{padding:3px 6px;max-width:94vw;user-select:none;-webkit-user-select:none;display:flex;align-items:center;justify-content:center;box-sizing:border-box}
aside[hidden],section[hidden]{display:none}
aside button{min-height:42px;padding:7px 8px;white-space:nowrap}
button.swatch{width:29px;padding:3px}aside{flex-wrap:wrap;width:max-content}aside button{padding:5px 6px}
.swatch span{display:block;width:21px;height:21px;border-radius:50%;border:1px solid #0001}
section{box-sizing:border-box;max-height:75vh;max-width:640px;margin:auto;font-family:system-ui;line-height:1.6}
header{position:sticky;top:0;background:var(--bg)}
section textarea{box-sizing:border-box;background:#8881;color:inherit;width:100%;font:inherit;padding:10px;border:1px solid #9995;border-radius:10px;margin:8px 0}
section small{display:block;opacity:.72;margin-top:5px}
section blockquote{background:#8881;padding:8px 12px;margin:10px 0;max-height:19vh;overflow:auto}
div button{font-family:system-ui}
div button:last-child{color:inherit}
div button:first-child{white-space:pre-line}
div button.danger{color:#c93b2b;font-weight:600}
:host-context(.night) div button.danger{color:#ff6b5e}
</style><section hidden><header><b>标注列表</b><button>关闭</button></header><main></main></section><aside hidden><button>标注</button></aside>`
// A normalized text index independent of spans, layout, highlight wrappers and font size.
function indexArticle(body,blocks,source){
 const nodes=[],walk=document.createTreeWalker(body,NodeFilter.SHOW_TEXT)
 let node,all=''
 while((node=walk.nextNode())){
   if(node.parentElement.closest('mjx-container,script,svg,style,.formula,.leaf-tool,math'))continue
   const raw=node.data
   if(!raw.trim())continue
   let begin=all.length,map=[]
   for(let i=0;i<raw.length;i++)if(!/[\s\u200b\u00ad]/.test(raw[i])){map.push(i);all+=raw[i]}
   if(map.length)nodes.push({node,begin,end:all.length,map})
 }
 function anchor(start,end){
   return {start,end,quote:all.slice(start,end),prefix:all.slice(Math.max(0,start-32),start),suffix:all.slice(end,end+32)}
 }
 // An excerpt copied by another reader is looked for again with compatibility forms folded and invisible marks removed.
 const INVISIBLE=/[\u00ad\u200b-\u200f\u2060-\u2064\ufeff\ufffe\uffff]/
 function fold(text){
  let out=''
  for(let i=0;i<text.length;i++){const part=text[i].normalize('NFKC');for(let j=0;j<part.length;j++)if(!INVISIBLE.test(part[j]))out+=part[j]}
  return out
 }
 let loose=null,origin=[]
 function relaxed(){
  if(loose!==null)return loose
  loose=''
  for(let i=0;i<all.length;i++){const part=fold(all[i]);for(let j=0;j<part.length;j++){origin.push(i);loose+=part[j]}}
  return loose
 }
 const spot=(start,end)=>anchor(origin[start],origin[end-1]+(all.charCodeAt(origin[end-1])>=0xd800&&all.charCodeAt(origin[end-1])<0xdc00?2:1))
 function places(text,part){
  const found=[]
  for(let at=text.indexOf(part);at>=0;at=text.indexOf(part,at+1)){found.push(at);if(found.length>=2000)break}
  return found
 }
 const exact=new Map()
 function starts(n,i){
  if(!exact.has(i)){
   const key=n.quote||n.text.replace(/[\s\u200b\u00ad]/g,'')
   exact.set(i,key?places(all,key):[])
  }
  return exact.get(i)
 }
 let way=null
 // Exported annotations are listed in one reading direction. It tells apart a sentence that repeats.
 function reading(){
  if(way===null){
   const at=(source||[]).map((n,j)=>n.manduId?starts(n,j):[]).filter(own=>own.length===1).map(own=>own[0])
   let up=0,down=0
   for(let j=1;j<at.length;j++)at[j]>=at[j-1]?up++:down++
   way=at.length<2?0:up>=.8*(up+down)?1:down>=.8*(up+down)?-1:0
  }
  return way
 }
 function pick(found,i,prior){
  if(found.length===1)return found[0]
  found=found.slice().sort((a,b)=>a.start-b.start)
  const direction=reading()
  if(!direction)return null
  // In reading order an annotation lies between the notes listed before and after it.
  const earlier=high=>{for(let j=high;j>=0;j--)if(prior&&prior[j]&&source[j]&&source[j].manduId)return prior[j].start;return null}
  const later=low=>{for(let j=low;j<source.length;j++)if(source[j]&&source[j].manduId){const own=starts(source[j],j);if(own.length===1)return own[0]}return null}
  const low=direction>0?earlier(i-1):later(i+1),high=direction>0?later(i+1):earlier(i-1)
  const inside=found.filter(p=>(low===null||p.start>=low)&&(high===null||p.start<=high))
  if(inside.length===1)return inside[0]
  if(inside.length)return direction>0?inside[0]:inside[inside.length-1]
  return null
 }
 // Same beginning and end, with a formula, footnote or another small difference tolerated between them.
 function ends(free,want){
  const length=want.length,found=[]
  for(const size of [16,10,6]){
   if(size*2>length)continue
   const slack=Math.max(4,length*.1)
   for(const a of places(free,want.slice(0,size)))for(const b of places(free,want.slice(length-size))){
    if(b<a+size||Math.abs(b+size-(a+length))>slack)continue
    const place=spot(a,b+size)
    if(!found.some(p=>p.start===place.start&&p.end===place.end))found.push(place)
   }
   if(found.length)break
  }
  return found
 }
 // Least change between the excerpt and any stretch of a window. The stretch may start anywhere.
 // Article text the excerpt lacks, such as a formula, is one gap whatever its length. Excerpt text the
 // article lacks costs per character, and a replaced character costs more than a missing one.
 const FAR=1<<29
 function stretch(text,want,from,to){
  const size=to-from
  let m=new Int32Array(size+1),x=new Int32Array(size+1),y=new Int32Array(size+1).fill(FAR)
  m.fill(FAR);m[0]=0
  for(let i=1;i<=want.length;i++){
   const mm=new Int32Array(size+1).fill(FAR),xx=new Int32Array(size+1).fill(FAR),yy=new Int32Array(size+1).fill(FAR)
   yy[0]=i*2
   for(let j=1;j<=size;j++){
    const matched=Math.min(m[j-1],x[j-1],y[j-1])
    mm[j]=matched+(want[i-1]===text[from+j-1]?0:3)
    xx[j]=Math.min(mm[j-1]+6,xx[j-1],yy[j-1]+6)
    yy[j]=Math.min(m[j],x[j],y[j])+2
   }
   m=mm;x=xx;y=yy
  }
  let cost=FAR,end=from
  for(let j=1;j<=size;j++){const best=Math.min(m[j],x[j]);if(best<cost){cost=best;end=from+j}}
  return {cost,end}
 }
 const reverse=text=>text.split('').reverse().join('')
 function align(free,want){
  const length=want.length,step=length<40?4:8,hits=[]
  let weight=0
  for(let offset=0;offset+step<=length;offset+=step){
   const found=places(free,want.slice(offset,offset+step))
   if(found.length){weight+=step;for(const at of found)hits.push([at-offset,offset,at])}
  }
  if(weight<length*.5)return []
  const votes=new Map()
  for(const [start] of hits){const bin=Math.floor(start/3);votes.set(bin,(votes.get(bin)||0)+1)}
  let bin=0,top=0
  for(const [k,count] of votes){const near=(votes.get(k-1)||0)+count+(votes.get(k+1)||0);if(near>top){top=near;bin=k}}
  const centre=bin*3,drift=Math.min(200,Math.max(24,length*.3))
  let first=null,last=null
  for(const hit of hits){
   if(Math.abs(hit[0]-centre)>12)continue
   if(!first||hit[1]<first[1])first=hit
   if(!last||hit[1]>last[1])last=hit
  }
  if(!first)return []
  // Text the article has and the excerpt lacks, such as a longer formula, shifts later chunks to the right.
  let to=last[2]+step
  for(const hit of hits)if(hit[0]>=first[0]-12&&hit[0]<=first[0]+drift)to=Math.max(to,hit[2]+step)
  const head=Math.max(0,first[2]-first[1])
  if(length>1500)return [spot(head,Math.min(free.length,to))]
  const from=Math.max(0,head-8)
  to=Math.min(free.length,to+8,from+length*1.6+drift+32)
  if(to-from<Math.min(length,4))return []
  // A formula or footnote may sit in the excerpt's way: longer excerpts forgive more missing words.
  const limit=length<8?5:length<12?12:Math.max(16,Math.min(80,length))
  const forward=stretch(free,want,from,to)
  if(forward.cost>limit)return []
  const start=forward.end-stretch(reverse(free.slice(from,forward.end)),reverse(want),0,forward.end-from).end
  return forward.end-start<=length*1.6+32?[spot(start,forward.end)]:[]
 }
 function search(n,i,prior){
  const free=relaxed(),want=fold(n.text.replace(/[\s\u200b\u00ad]/g,''))
  if(want.length<6||!free.length)return null
  const found=places(free,want).map(at=>spot(at,at+want.length))
  if(found.length)return pick(found,i,prior)
  const anchored=ends(free,want)
  if(anchored.length)return pick(anchored,i,prior)
  const fitted=align(free,want)
  return fitted.length?pick(fitted,i,prior):null
 }
 function capture(range){
   let start=-1,end=0
   for(const n of nodes){
     if(!range.intersectsNode(n.node))continue
     const lo=range.startContainer===n.node?range.startOffset:0
     const hi=range.endContainer===n.node?range.endOffset:n.node.length
     let a=0,b=n.map.length
     while(a<b&&n.map[a]<lo)a++
     while(b>a&&n.map[b-1]>=hi)b--
     if(b<=a)continue
     if(start<0)start=n.begin+a
     end=n.begin+b
   }
   return start<0?null:anchor(start,end)
 }
 function resolve(n,i,prior){
  const key=n.quote||n.text.replace(/[\s\u200b\u00ad]/g,'')
  if(!key)return null
  const legacy=!n.quote
  let best=null,max=-1,tie=false
  const block=blocks[n.index]
  const first=legacy&&block&&nodes.find(t=>block.contains(t.node))
  const last=first&&nodes.slice().reverse().find(t=>block.contains(t.node))
  for(const start of starts(n,i)){
   const end=start+key.length
   let score=0
   if(legacy&&first&&start>=first.begin&&start<last.end)score=1
   if(!legacy){
     const a=n.prefix||'',b=n.suffix||''
     for(let k=1;k<=a.length&&a[a.length-k]===all[start-k];k++)score++
     for(let k=0;k<b.length&&b[k]===all[end+k];k++)score++
     if(start===n.start&&score===a.length+b.length)return anchor(start,end)
   }
   if(score>max){best=start;max=score;tie=false}
   else if(score===max)tie=true
  }
  if(best!==null&&!tie)return anchor(best,best+key.length)
  if(!legacy)return null
  // An excerpt from 慢读: repeated words are told apart by reading order, small differences are tolerated.
  if(!n.manduId)return null
  if(tie)return pick(starts(n,i).map(start=>anchor(start,start+key.length)),i,prior)
  return search(n,i,prior)
 }
 function render(entries){
   const ordered=entries.filter(e=>e.loc).sort((a,b)=>a.loc.start-b.loc.start)
   let pointer=0,active=[]
   for(const n of nodes){
     active=active.filter(e=>e.loc.end>n.begin)
     while(pointer<ordered.length&&ordered[pointer].loc.start<n.end)active.push(ordered[pointer++])
     if(!active.length)continue
     const cuts=new Set([0,n.map.length])
     for(const {loc} of active){
       cuts.add(Math.max(0,loc.start-n.begin));cuts.add(Math.min(n.map.length,loc.end-n.begin))
     }
     const split=Array.from(cuts).sort((a,b)=>a-b)
     const frag=document.createDocumentFragment()
     let at=0
     for(let i=0;i<split.length-1;i++){
       const a=split[i],b=split[i+1]
       const group=active.filter(e=>e.loc.start<=a+n.begin&&e.loc.end>=b+n.begin)
       if(!group.length)continue
       const start=n.map[a],end=n.map[b-1]+1
       if(start>at)frag.appendChild(document.createTextNode(n.node.data.slice(at,start)))
       const mark=document.createElement('mark')
       mark.dataset.leaf=group.map(e=>e.id).join(' ')
       mark.textContent=n.node.data.slice(start,end)
       const fill=group.filter(e=>e.background).pop()
       const line=group.filter(e=>e.underline).pop()
       const ink=group.filter(e=>e.foreground).pop()
       mark.style.backgroundColor=fill?fill.background:'transparent'
       if(ink)mark.style.color=ink.foreground
       if(line&&line.legacy)mark.style.boxShadow='inset 0 -2px '+line.color
       else if(line){
         mark.style.textDecorationLine='underline'
         mark.style.textDecorationStyle=line.underline
         mark.style.textDecorationColor=line.color
         mark.style.textDecorationThickness='2px'
         mark.style.textUnderlineOffset='2px'
       }
       if(group.some(e=>e.memo))mark.classList.add('annotated')
       frag.appendChild(mark);at=end
     }
     if(at){if(at<n.node.length)frag.appendChild(document.createTextNode(n.node.data.slice(at)));n.node.parentNode.replaceChild(frag,n.node)}
   }
 }
 return {capture,resolve,render,at:offset=>{const rec=nodes.find(t=>t.end>offset);return rec&&rec.node.parentElement}}
}
const list=shadow.querySelector('main'),sheet=shadow.querySelector('section'),tool=shadow.querySelector('aside')
const blocks=Array.from(body.querySelectorAll('p,h1,h2,h3,h4,h5,h6,li,div,pre,section,blockquote,td'))
blocks.push(body)
blocks.forEach((el,i)=>el.dataset.leafIndex=i)
const palette=['#f7bc29','#5fce92','#6caafa','#fc8897','#f38d30','#36bac7']
let posTimer,lastSpot
function spot(){
 if(scrollY<8)return {top:true}
 const el=blocks.find(el=>el.getBoundingClientRect().bottom>5&&el.getBoundingClientRect().height>0&&!el.querySelector('p,section,div,li'))
 if(!el)return {ratio:scrollY/Math.max(1,document.documentElement.scrollHeight-innerHeight)}
 const rect=el.getBoundingClientRect()
 return {i:blocks.indexOf(el),fraction:-rect.top/rect.height,quote:el.textContent.trim().slice(0,32)}
}
function move(s){
 if(!s)return
 if(s.top){scrollTo(0,0);return}
 let el=blocks[s.i]
 if(s.quote&&(!el||!el.textContent.trim().startsWith(s.quote)))el=blocks.find(n=>n.textContent.trim().startsWith(s.quote))||el
 if(el){const r=el.getBoundingClientRect();scrollBy(0,r.top+r.height*s.fraction)}
 else if(s.ratio!=null)scrollTo(0,s.ratio*Math.max(1,document.documentElement.scrollHeight-innerHeight))
}
function storeSpot(){if(window.LeafNotes&&LeafNotes.position){lastSpot=spot();LeafNotes.position(JSON.stringify(lastSpot))}}
window.addEventListener('scroll',()=>{clearTimeout(posTimer);posTimer=setTimeout(storeSpot,190)},{passive:true})
window.addEventListener('resize',()=>{if(lastSpot&&!window.outlineOpen())move(lastSpot)})
window.addEventListener('visibilitychange',()=>{if(document.hidden&&changed)storeSpot()})
window.restoreSpot=raw=>{
 if(!raw)return
 const s=JSON.parse(raw)
 const restore=()=>{if(!changed)move(s)}
 restore();document.fonts.ready.then(restore)
 if(window.MathJax&&MathJax.startup.promise)MathJax.startup.promise.then(restore)
 body.querySelectorAll('img').forEach(im=>im.addEventListener('load',restore))
}
let notes=[],tombstones=[],positions=[],previous=null,sel=null,mode='',dirty=false,repair=-1,selTimer=0
function uid(){return 'n'+Date.now().toString(36)+Math.random().toString(36).slice(2,8)}
function touch(){block=Date.now()+500}
function dismiss(){
 clearTimeout(selTimer);selTimer=0
 const opened=!sheet.hidden||!tool.hidden
 tool.hidden=sheet.hidden=true;mode='';touch()
 return opened
}
window.dismissNotes=dismiss
window.closePanel=()=>window.dismissOutline()||dismiss()
window.canToggle=()=>!window.outlineOpen()&&sheet.hidden&&tool.hidden&&getSelection().isCollapsed&&Date.now()>block
// Assign each touch sequence to at most one drawer. Capture also sees the outline's shadow DOM.
let drawerSwipe=null
function cancelDrawerSwipe(){drawerSwipe=null}
function readerFree(){
 return sheet.hidden&&tool.hidden&&getSelection().isCollapsed
}
document.addEventListener('touchstart',e=>{
 cancelDrawerSwipe()
 if(e.touches.length!==1||!readerFree()||e.target===ui)return
 const t=e.touches[0],closing=window.outlineOpen()
 const edge=Math.min(120,innerWidth*.28)
 const direction=closing||t.clientX<=edge?1:t.clientX>=innerWidth-edge?-1:0
 if(!direction)return
 if(!closing){
  if(e.target.closest('a,button,input,textarea,select,img,video,mark,sup,[contenteditable=true]'))return
  const scroller=e.target.closest('pre,table,.formula,mjx-container')
  if(scroller&&scroller.scrollWidth>scroller.clientWidth+1)return
 }
 drawerSwipe={id:t.identifier,x:t.clientX,y:t.clientY,time:e.timeStamp,top:scrollY,maxY:0,direction,closing}
},{capture:true,passive:true})
function trackDrawer(e){
 const s=drawerSwipe
 if(!s)return
 const end=e.type==='touchend',t=end?e.changedTouches[0]:e.touches[0]
 if(!t||t.identifier!==s.id||e.touches.length!==(end?0:1)||e.timeStamp-s.time>650||
    !readerFree()||s.closing!==window.outlineOpen()||Math.abs(scrollY-s.top)>6){
  cancelDrawerSwipe();return
 }
 const distance=(t.clientX-s.x)*s.direction
 s.maxY=Math.max(s.maxY,Math.abs(t.clientY-s.y))
 if(distance< -12||(s.maxY>10&&s.maxY*1.5>Math.abs(distance))){
  cancelDrawerSwipe();return
 }
 if(distance>=16&&e.cancelable)e.preventDefault()
 if(!end)return
 cancelDrawerSwipe()
 if(distance<40)return
 touch()
 if(s.closing)window.dismissOutline()
 else if(s.direction<0)window.showOutline()
 else if(window.LeafNotes&&LeafNotes.openArticles)LeafNotes.openArticles()
}
document.addEventListener('touchmove',trackDrawer,{capture:true,passive:false})
document.addEventListener('touchend',trackDrawer,{capture:true,passive:false})
document.addEventListener('touchcancel',cancelDrawerSwipe,true)
document.addEventListener('selectionchange',()=>{if(!getSelection().isCollapsed)cancelDrawerSwipe()})
shadow.querySelector('header button').onclick=dismiss
function openSheet(title){
 window.dismissOutline();dismiss()
 shadow.querySelector('b').textContent=title
 sheet.hidden=false;list.textContent='';sheet.scrollTop=0
}
function make(parent,tag,text){
 const e=document.createElement(tag);if(text!=null)e.textContent=text;parent.appendChild(e);return e
}
function button(parent,label,fn){
 const b=make(parent,'button',label)
 b.onmousedown=e=>e.preventDefault()
 b.onclick=e=>{e.stopPropagation();touch();fn()}
 return b
}
function action(label,fn){
 clearTimeout(selTimer);selTimer=0
 tool.innerHTML='';mode='info';tool.hidden=false
 button(tool,label,()=>{dismiss();fn()})
}
function hex(value){return typeof value==='string'&&/^[0-9a-f]{6}([0-9a-f]{2})?$/i.test(value)?'#'+value:''}
function color(n){return hex(n.sourceColor)||hex(n.textColor)||palette[n.color]||palette[0]}
// 慢读 colours are chosen for white paper. At night they are lightened, as the swatches of the theme are.
function lift(tint){
 if(!/^#[0-9a-f]{6}([0-9a-f]{2})?$/i.test(tint))return tint
 const value=parseInt(tint.slice(1,7),16)
 const mix=channel=>Math.round(channel+(255-channel)*.6).toString(16).padStart(2,'0')
 return '#'+mix(value>>16&255)+mix(value>>8&255)+mix(value&255)+tint.slice(7)
}
function markStyle(n){
 const imported=!!n.manduId
 // A mark without colour, text colour or line is drawn as a dashed outline in 慢读.
 const bare=imported&&!n.sourceColor&&!n.bgColor&&!n.textColor&&!n.under
 const night=imported&&doc.classList.contains('night')
 const wash=hex(n.bgColor)
 const base=(n.sourceColor?color(n):wash||color(n)).slice(0,7)
 const tint=bare?'#8a8a8a':night?lift(base):color(n)
 const underline=n.under?(['wavy','dashed'].includes(n.underline)?n.underline:'solid'):bare?'dotted':''
 let foreground=imported&&n.textColor?hex(n.textColor):''
 if(foreground&&night)foreground=lift(foreground)
 // A mark that is washed in daylight keeps a lighter wash at night; an underlined mark keeps its line.
 const washed=wash||!n.under&&!foreground&&n.sourceColor
 const background=!imported?(n.under?'':tint+'66'):night?(washed?tint.slice(0,7)+'59':''):wash||(!n.under&&!foreground&&n.sourceColor?tint.slice(0,7)+'66':'')
 return {color:tint,foreground,background,underline,legacy:!imported}
}
function paint(){
 for(const m of body.querySelectorAll('mark[data-leaf]'))m.replaceWith(document.createTextNode(m.textContent))
 body.normalize()
 const idx=indexArticle(body,blocks,notes)
 positions=[]
 // Earlier positions feed the reading order that tells a repeated sentence apart.
 notes.forEach((n,i)=>{positions[i]=idx.resolve(n,i,positions)})
 idx.render(notes.map((n,i)=>({id:i,loc:n.bookmark?null:positions[i],memo:n.memo,...markStyle(n)})))
}
function applyManduStyle(item,keepColor){
 if(!item.manduId)return
 const rgb=(keepColor?color(item):palette[item.color]||palette[0]).slice(1,7)
 if(!keepColor){item.sourceColor=rgb;item.textColor=''}
 item.underline=item.under?(keepColor||!['wavy','dashed'].includes(item.underline)?'solid':item.underline):''
 item.bgColor=item.under?'':rgb+'66'
}
window.initNotes=raw=>{
 if(dirty)return
 notes=[];tombstones=[]
 try{
  const items=JSON.parse(raw||'[]')
  if(Array.isArray(items))for(const n of items){
   if(!n||typeof n!=='object')continue
   if(n.deleted===true){
    const id=n.id||(n.manduId?'m:'+n.manduId:'')
    if(id)tombstones.push(Object.assign({id,deleted:true,deletedAt:n.deletedAt||0},n.manduId?{manduId:n.manduId}:{}))
   }else if(typeof n.text==='string')notes.push(n)
  }
 }catch(e){notes=[];tombstones=[]}
 paint()
 if(window.refreshOutlineNotes)window.refreshOutlineNotes()
}
function persist(next,nextDead=tombstones){
 const json=JSON.stringify(next.concat(nextDead))
 const res=json.length>2000000?'limit':window.LeafNotes&&LeafNotes.save?LeafNotes.save(json):true
 if(res==='busy'||res==='limit'||res==='fail'||res===false){
   action(res==='busy'?'正在备份或同步，请稍后再试':res==='limit'?'单篇标注超过存储上限，请先清理部分标注':'保存失败，请检查剩余空间',()=>{})
   return false
 }
 notes=next;tombstones=nextDead;dirty=true;paint()
 if(window.refreshOutlineNotes)window.refreshOutlineNotes()
 return true
}
function save(item,id){
 const next=notes.slice()
 const entry=Object.assign({},item,{id:item.id||uid(),updatedAt:Date.now()})
 if(id<0)next.push(entry);else next[id]=entry
 if(persist(next)){repair=-1;sel=null;getSelection().removeAllRanges();dismiss()}
}
function deleteNote(i){
 const old=notes[i]
 let nextDead=tombstones
 if(old&&(old.id||old.manduId)){
  const tid=old.id||('m:'+old.manduId)
  const dead=Object.assign({id:tid,deleted:true,deletedAt:Date.now()},old.manduId?{manduId:old.manduId}:{})
  nextDead=tombstones.filter(t=>t.id!==tid)
  nextDead.push(dead)
  if(nextDead.length>2000){nextDead.sort((a,b)=>(a.deletedAt||0)-(b.deletedAt||0));nextDead=nextDead.slice(-2000)}
 }
 return persist(notes.filter((_,k)=>k!==i),nextDead)
}
function jumpNote(i){
 if(notes[i].bookmark&&positions[i]){
   const loc=positions[i],idx=indexArticle(body,blocks)
   const el=idx.at(loc.start)||blocks[notes[i].index]
   if(el){dismiss();el.scrollIntoView({block:'center'});flash(el);return}
 }
 const m=body.querySelector('mark[data-leaf~="'+i+'"]')
 if(!m){editNote(notes[i],i);return}
 dismiss();m.scrollIntoView({block:'center'})
 if(m.animate)m.animate([{outline:'2px solid #cc8c12'},{outline:'2px solid transparent'}],1300)
}
window.focusNote=i=>{
 if(!notes[i])return
 const move=()=>{if(!changed)jumpNote(i)}
 document.fonts.ready.then(move)
 if(window.MathJax&&MathJax.startup.promise)MathJax.startup.promise.then(move)
}
function renderList(ids){
 openSheet('标注列表 · '+ids.length)
 if(!ids.length)list.textContent='长按正文，拖动选区后选择高亮、划线或笔记。'
 ids.sort((a,b)=>(positions[a]?positions[a].start:Infinity)-(positions[b]?positions[b].start:Infinity))
 for(const i of ids){
   const n=notes[i],row=make(list,'div')
   const b=button(row,n.text,()=>jumpNote(i));const dot=make(row,'i','');dot.style.cssText='width:9px;height:9px;flex:0 0 9px;border-radius:50%;margin-right:8px;background:'+color(n);b.prepend(dot);dot.style.display='inline-block'
   if(n.memo)make(b,'small',n.memo)
   if(n.manduCreated)make(b,'small',n.manduCreated)
   if(!positions[i])make(b,'small',excerpts?'正文保存后自动定位':'位置待确认 · 点此重新定位')
   button(row,'编辑',()=>editNote(n,i))
 }
}
const barPalette=['#e3b920','#39ad6b','#4478f6','#e35d7b','#ea862c','#27a4b5']
function noteBarColor(n){
 if(n.bookmark)return '#9a9a9a'
 if(n.manduId){
  const c=n.sourceColor||n.bgColor||''
  if(c&&/^#?[0-9a-f]{6,8}$/i.test(c.trim())){const h=c.trim().replace(/^#/,'');return '#'+h.slice(0,6)}
 }
 return barPalette[Math.max(0,Math.min(5,n.color||0))]
}
function fmtNoteTime(n){
 if(n.manduCreated)return n.manduCreated
 const ts=n.time||n.updatedAt||0
 if(!ts)return ''
 const d=new Date(ts),p=x=>String(x).padStart(2,'0')
 return d.getFullYear()+'-'+p(d.getMonth()+1)+'-'+p(d.getDate())+' '+p(d.getHours())+':'+p(d.getMinutes())+':'+p(d.getSeconds())
}
window.leafNotesBridge={
 list:()=>{
  const ids=notes.map((_,i)=>i).sort((a,b)=>(positions[a]?positions[a].start:Infinity)-(positions[b]?positions[b].start:Infinity))
  return ids.map(i=>{
   const n=notes[i]
   return {index:i,text:n.text||'',memo:(n.memo||'').trim(),barColor:noteBarColor(n),timeText:fmtNoteTime(n),bookmark:!!n.bookmark,unlocated:!positions[i],excerpts}
  })
 },
 jump:i=>jumpNote(i),
 edit:i=>{if(notes[i])editNote(notes[i],i)}
}
window.showNotes=()=>renderList(notes.map((_,i)=>i))
function swatches(parent,fn){
 palette.forEach((c,i)=>{
   const b=button(parent,'',()=>fn(i));b.className='swatch'
   b.setAttribute('aria-label',['黄色高亮','绿色高亮','蓝色高亮','红色高亮','橙色高亮','青色高亮'][i])
   make(b,'span').style.background=c
 })
}
function editNote(n,i){
 openSheet(i<0?'添加笔记':'编辑标注')
 make(list,'blockquote',n.text)
 const value=Object.assign({},n)
 const memo=make(list,'textarea');memo.rows=3;memo.maxLength=8000;memo.placeholder='写下想法…';memo.value=n.memo||''
 const row=make(list,'div')
 swatches(row,c=>{value.color=c;applyManduStyle(value,false);showStyle()})
 const style=button(row,'',()=>{value.under=!value.under;applyManduStyle(value,true);showStyle()})
 function showStyle(){const tint=color(value).slice(0,7);style.textContent=value.under?'划线':'高亮';style.style.borderBottom='4px solid '+tint;list.querySelector('blockquote').style.borderColor=tint}
 showStyle()
 const actions=make(list,'div')
 if(i>=0){
   let armed=0
   const disarm=()=>{clearTimeout(armed);armed=0;del.textContent='删除';del.classList.remove('danger')}
   const del=button(actions,'删除',()=>{
     if(!armed){del.textContent='确认删除';del.classList.add('danger');armed=setTimeout(disarm,4000);return}
     disarm()
     if(deleteNote(i))window.showNotes()
   })
   // Until the body of an imported article is saved there is nothing to bind the excerpt to.
   if(!excerpts)button(actions,'重新定位',()=>{dismiss();repair=i;action('请重新选中文字 · 取消',()=>{repair=-1})})
 }
 button(actions,'保存',()=>{value.memo=memo.value.trim();save(value,i)})
}
const original=body.innerHTML
let paging=false
function leafSetting(k,value){
 try{if(value!==undefined)localStorage.setItem('leaf.'+k,value);return localStorage.getItem('leaf.'+k)}catch(e){return ''}
}
function setStyle(n){
 doc.dataset.style=n
 leafSetting('style',n)
}
setStyle(leafSetting('style')||'smart')
paging=leafSetting('pages')==='yes'
window.switchStyle=()=>{
 openSheet('排版模式')
 for(const [key,label] of [['smart','智能排版'],['source','保留原文重点颜色和缩进'],['plain','纯净阅读']]){
    button(list,(doc.dataset.style===key?'✓ ':'')+label,()=>{setStyle(key);dismiss()}).style.display='block'
 }
}
window.pageMode=()=>{
 paging=!paging;leafSetting('pages',paging?'yes':'no')
 action(paging?'点左右翻页，中间显示菜单':'已恢复滚动阅读',()=>{})
 setTimeout(()=>{if(mode==='info')dismiss()},2200)
}
window.addBookmark=()=>{
 const s=spot()
 const el=blocks[s.i]||blocks[0]
 const r=document.createRange();r.selectNodeContents(el)
 const loc=indexArticle(body,blocks).capture(r)
 if(!loc)return
 const item=Object.assign({text:'书签 · '+el.innerText.trim().slice(0,48),bookmark:true,index:blocks.indexOf(el),time:Date.now()},loc)
 if(!notes.some(n=>n.bookmark&&n.start===item.start))save(item,-1)
 action('已加入标注列表',()=>window.showNotes())
}
window.editArticle=()=>{
 const copy=document.createElement('template');copy.innerHTML=original
 const structure=copy.content
 openSheet('编辑正文')
 make(list,'small','选择段落修改文字。未编辑的段落保留原格式。')
 const choices=make(list,'main')
 const actions=make(list,'div')
 button(actions,'添加段落',()=>{const p=make(structure,'p','新段落');edit(p)})
 button(actions,'保存正文',()=>{if(window.LeafNotes)LeafNotes.editBody(copy.innerHTML)})
 function edit(el){
   choices.textContent='';actions.hidden=true;actions.style.display='none'
   make(choices,'small','修改此段后，该段会转为纯文本。')
   const area=make(choices,'textarea');area.rows=6;area.value=el.textContent
   const row=make(choices,'div')
   button(row,'移除此段',()=>{el.remove();showBlocks()})
   button(row,'取消',showBlocks)
   button(row,'应用',()=>{if(area.value!==el.textContent)el.textContent=area.value;showBlocks()})
 }
 function showBlocks(){
    actions.hidden=false;actions.style.display='flex';choices.textContent=''
    const els=Array.from(structure.querySelectorAll('p,h1,h2,h3,h4,h5,h6,li,div,section,blockquote,pre,td')).filter(el=>!el.querySelector('p,h1,h2,h3,h4,h5,h6,li,div,section,blockquote,pre,img,table'))
    for(const el of els)if(el.textContent.trim()){
        const b=button(choices,el.textContent.trim().slice(0,54),()=>edit(el))
        b.style.cssText='display:block;text-align:left;border-bottom:1px solid #8883;width:100%'
    }
    sheet.scrollTop=0
 }
 showBlocks()
}
const images=Array.from(body.querySelectorAll('img'))
function gallery(i){
 const image=images[i]
 if(!image)return
 openSheet((i+1)+' / '+images.length)
 const box=make(list,'main');box.style.cssText='overflow:auto;max-height:48vh;text-align:center'
 const pic=image.cloneNode(true);pic.style.cssText='display:block;width:100%;height:auto'
 pic.onclick=()=>{pic.style.width=pic.style.width==='100%'?'225%':'100%'}
 box.appendChild(pic)
 let x=0
 box.ontouchstart=e=>x=e.touches[0].clientX
 box.ontouchend=e=>{const dx=e.changedTouches[0].clientX-x;if(pic.style.width==='100%'&&Math.abs(dx)>60)gallery(i+(dx<0?1:-1))}
 const row=make(list,'div')
 if(i>0)button(row,'上一张',()=>gallery(i-1))
 button(row,'保存图片',()=>{if(window.LeafNotes)LeafNotes.saveImage(image.getAttribute('src'))})
 if(i<images.length-1)button(row,'下一张',()=>gallery(i+1))
}
function syntax(pre){
 if(pre.textContent.length>80000)return
 const walk=document.createTreeWalker(pre,NodeFilter.SHOW_TEXT),parts=[]
 let n
 while((n=walk.nextNode()))parts.push(n)
 const tokens=/(\/\/[^\n]*|#[^\n]*)|("[^\n"]*"|'[^\n']*')|\b(if|else|then|class|public|private|import|function|def|let|var|const|async|await|for|while|return|true|false|null|void|int|enum|switch|break|continue|from|with|as|try|catch|except|new|throw|static|interface|struct|use|fn|impl|self|yield|in|do|match|case|final|None|True|False)\b|\b([0-9]+(?:\.[0-9]+)?)\b/g
 for(const part of parts){
  const frag=document.createDocumentFragment()
  let last=0,m
  while((m=tokens.exec(part.data))){
   if(last<m.index)frag.appendChild(document.createTextNode(part.data.slice(last,m.index)))
   const s=make(frag,'span',m[0])
   s.className=m[1]?'comment':m[2]?'string':m[3]?'keyword':'number'
   last=tokens.lastIndex
  }
  if(last){frag.appendChild(document.createTextNode(part.data.slice(last)));part.parentElement.replaceChild(frag,part)}
 }
}

for(const pre of body.querySelectorAll('pre')){
 syntax(pre)
 const wrap=button(pre.parentElement,'换行',()=>{pre.style.whiteSpace=pre.style.whiteSpace==='pre-wrap'?'pre':'pre-wrap'});wrap.className='leaf-tool';pre.parentElement.insertBefore(wrap,pre)
 const b=button(pre.parentElement,'复制代码',()=>{if(window.LeafNotes)LeafNotes.copyText(pre.innerText)})
 b.className='leaf-tool';pre.parentElement.insertBefore(b,pre);wrap.style.float='left'
}
function viewTable(el){
 openSheet('表格')
 const t=el.cloneNode(true);t.style.cssText='border-collapse:collapse;width:max-content;min-width:100%'
 for(const cell of t.querySelectorAll('td,th'))cell.style.cssText='border:1px solid #8885;padding:9px;max-width:52vw'
 list.appendChild(t)
}

function flash(el){el.classList.add('focusRef');setTimeout(()=>el.classList.remove('focusRef'),1400)}
function capture(){
 const s=getSelection()
 if(!s||!s.rangeCount||s.isCollapsed||!body.contains(s.anchorNode)||!body.contains(s.focusNode))return null
 const r=s.getRangeAt(0),loc=indexArticle(body,blocks).capture(r)
 const text=s.toString().trim()
 if(!loc||!text)return null
 const p=(r.startContainer.nodeType===1?r.startContainer:r.startContainer.parentElement).closest('[data-leaf-index]')||body
 return Object.assign({index:Number(p.dataset.leafIndex),text},loc)
}
function choose(c,under,memo){
 const picked=capture()||sel
 if(!picked)return
 let id=repair>=0?repair:positions.findIndex(n=>n&&n.start===picked.start&&n.end===picked.end)
 let item=Object.assign({color:c,under,time:Date.now()},notes[id]||{},picked)
 if(repair<0&&!memo){item.color=c;item.under=under;applyManduStyle(item,false)}
 getSelection().removeAllRanges()
 if(memo)editNote(item,id);else save(item,id)
}
window.quickMark=kind=>choose(0,kind===1,kind===2)
function syncSelection(){
 selTimer=0
 if(!sheet.hidden)return
 const picked=capture()
 if(!picked){if(mode==='select'){tool.hidden=true;mode=''}return}
 sel=picked;mode='select';tool.hidden=false;tool.innerHTML=''
 if(repair>=0){button(tool,'绑定到此处',()=>choose(0,false,false));button(tool,'取消',()=>{repair=-1;dismiss()});return}
 swatches(tool,c=>choose(c,false,false))
 button(tool,'划线',()=>choose(0,true,false))
 button(tool,'笔记',()=>choose(0,false,true))
 button(tool,'目录',()=>{const el=blocks[picked.index];getSelection().removeAllRanges();dismiss();window.addHeading(el)})
}
document.addEventListener('selectionchange',()=>{
 clearTimeout(selTimer);selTimer=0
 if(!sheet.hidden)return
 const s=getSelection()
 if(!s||!s.rangeCount||s.isCollapsed||!body.contains(s.anchorNode)||!body.contains(s.focusNode)){
  if(mode==='select'){tool.hidden=true;mode=''}
  return
 }
 selTimer=setTimeout(syncSelection,80)
})
tool.addEventListener('touchstart',e=>{
 const b=e.target.closest('button')
 if(!b)return
 e.preventDefault();b.click()
},{passive:false})
document.addEventListener('click',e=>{
 if(e.target===ui)return
 if(!sheet.hidden){dismiss();return}
 if(e.target.closest('.leaf-tool'))return
 if(e.target.tagName==='IMG'){e.preventDefault();gallery(images.indexOf(e.target));return}
 if(e.target.closest('table')&&!e.target.closest('a,mark')){viewTable(e.target.closest('table'));return}
 const mark=e.target.closest('mark[data-leaf]')
 if(mark&&getSelection().isCollapsed){
  e.preventDefault();const ids=mark.dataset.leaf.split(' ').map(Number)
  if(ids.length>1)renderList(ids);else editNote(notes[ids[0]],ids[0])
  return
 }
 const a=e.target.closest('a[href],sup[data-note]')
 if(!a){
   if(!e.target.closest('a,button,input,textarea,select')&&window.canToggle()){
     if(paging&&(e.clientX<innerWidth*.32||e.clientX>innerWidth*.68))scrollBy(0,(innerHeight-32)*(e.clientX>innerWidth/2?1:-1))
     else if(window.LeafNotes)LeafNotes.toggle()
   }
   return
 }
 touch();e.preventDefault()
 if(a.dataset.note){shadow.querySelector('b').textContent='注释';sheet.hidden=false;list.textContent=a.dataset.note;return}
 const link=a.getAttribute('href')
 if(!link.startsWith('#')){
   if(/^https:\/\//.test(link))location.href=link
   return
 }
 const target=document.getElementById(link.slice(1))
 if(!target)return
 const y=scrollY
 target.scrollIntoView({block:'center'});flash(target)
 if(previous&&target.contains(previous)){tool.hidden=true;previous=null;return}
 previous=a
 action('返回正文',()=>{scrollTo(0,y);flash(a);previous=null})
})
function hasMath(text){
 if(/\\[(\[]|\$\$[\s\S]+?\$\$/.test(text))return true
 const re=/(^|[^\\$])\$([^\s$\n](?:[^$\n]*?[^\s$\n])?)\$(?![0-9$])/g
 let m
 while((m=re.exec(text))){
  if(!/^\d+(?:[.,]\d+)*(?:\s|[，。、；：！？（）【】《》,.!?;:()\/~—–…]|[\u4e00-\u9fff])/.test(m[2]))return true
  re.lastIndex=Math.max(m.index+1,re.lastIndex-2)
 }
 return false
}
if(body.querySelector('.formula')||hasMath(body.textContent)){
 window.MathJax={
    tex:{inlineMath:[['\\(','\\)'],['$','$']],displayMath:[['\\[','\\]'],['$$','$$']],processEscapes:true,maxBuffer:12000,packages:{'[-]':['autoload','require','html','configmacros']}},
    svg:{fontCache:'local'},options:{enableMenu:false,skipHtmlTags:['script','noscript','style','textarea','pre','code']},
    startup:{elements:[body],pageReady:()=>MathJax.startup.defaultPageReady().then(()=>paint())}
 }
 const lib=document.createElement('script');lib.nonce=nonce;lib.src='math.js';document.head.appendChild(lib)
}
})()
