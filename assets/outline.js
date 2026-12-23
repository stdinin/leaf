;(()=>{
const root=document.getElementById('article')
if(!root||document.getElementById('chapter-ui'))return
const host=document.createElement('div')
host.id='chapter-ui'
document.body.appendChild(host)
const ui=host.attachShadow({mode:'open'})
ui.innerHTML=`<style>
:host{all:initial;font:15px Song,serif;color:#282924;--paper:#fff;--accent:#111;--muted:#888;--tint:#8882}
button{background:none;color:inherit;border:none;font:inherit;cursor:pointer}
section{background:var(--paper);position:fixed;top:0;right:0;width:84vw;max-width:380px;height:100vh;z-index:2147483646;display:flex;flex-direction:column;text-align:left;border-radius:18px 0 0 18px;animation:slide .22s cubic-bezier(.2,.8,.25,1);box-shadow:0 0 0 110vw #0003,0 18px 36px #0002}
section[hidden]{display:none}
@keyframes slide{from{transform:translateX(100%)}to{transform:none}}
header{display:flex;align-items:center;gap:24px;padding:18px 20px 12px;flex:0 0 auto;border-bottom:1px solid var(--tint)}
header button{padding:4px 0;font-size:15px;color:var(--muted);position:relative}
header button.active{color:var(--accent);font-weight:700}
header button.active::after{content:"";position:absolute;left:0;right:0;bottom:-4px;height:2px;border-radius:2px;background:var(--accent)}
nav{flex:1 1 auto;overflow:auto;overscroll-behavior:contain;padding:4px 12px 24px}
nav .toc-row{display:flex;align-items:center}
nav .toc-row button:first-child{flex:1 1 auto;display:block;text-align:left;padding:11px 12px;line-height:1.5;overflow-wrap:anywhere;border-radius:10px}
nav .toc-row button:active,nav .edit-item:active{background:var(--tint)}
nav .toc-row .fold{flex:0 0 38px;height:38px;color:var(--muted);font-size:16px;border-radius:10px}
nav .current{color:var(--accent);background:var(--tint);box-shadow:inset 3px 0 0 var(--accent);font-weight:600}
.note-list{display:flex;flex-direction:column;gap:10px;padding:12px 4px 24px}
.note-card{display:flex;flex-direction:column;gap:8px;background:var(--tint);border-radius:12px;padding:12px 14px}
.note-top{display:flex;align-items:flex-start;gap:10px}
.note-main{flex:1 1 auto;display:flex;align-items:stretch;gap:12px;text-align:left;padding:0;min-width:0}
.note-bar{width:3px;border-radius:2px;flex:0 0 3px}
.note-body{flex:1 1 auto;min-width:0;display:flex;flex-direction:column;gap:6px}
.note-quote{font-size:14.5px;line-height:1.62;overflow-wrap:anywhere;color:inherit}
.note-memo{font-size:13px;line-height:1.55;color:var(--muted);overflow-wrap:anywhere}
.note-warn{font-size:12px;color:#b87614}
.note-edit{flex:0 0 auto;font-size:12.5px;color:var(--muted);padding:4px 10px;border-radius:999px;background:var(--paper);font-family:system-ui,-apple-system,sans-serif}
.note-time{font-size:12px;color:var(--muted);font-family:system-ui,-apple-system,sans-serif;padding-left:15px}
.empty{padding:48px 16px;text-align:center;color:var(--muted);font-size:14px;line-height:1.6}
.edit-item{display:block;width:100%;text-align:left;padding:12px;border-radius:10px}
.edit-title{padding:8px 12px;color:var(--muted);font-size:14px;line-height:1.5;margin:0}
:host-context(.night){color:#e4e4e4;--paper:#1e1e1e;--accent:#f2f2f2;--muted:#999;--tint:#ffffff18}
@media print{section{display:none}}
</style><section hidden><header><button data-tab="toc" class="active">目录</button><button data-tab="notes">标注</button></header><nav></nav></section>`
const panel=ui.querySelector('section'),nav=ui.querySelector('nav')
const tabToc=ui.querySelector('button[data-tab="toc"]'),tabNotes=ui.querySelector('button[data-tab="notes"]')
let activeTab='toc'
function close(){panel.hidden=true}
function jump(el){
 close()
 el.scrollIntoView({block:'start'})
}
let prefs={items:{},smart:true}
const titles=()=>Array.from(root.querySelectorAll('h1,h2,h3,h4,h5,h6,[role=heading],p,div,section,li,article > strong,article > span')).filter(el=>!el.closest('mjx-container,.leaf-tool'))
function write(){if(window.LeafNotes&&LeafNotes.outline)LeafNotes.outline(JSON.stringify(prefs))}
function idFor(el){
 const key=(el.innerText||'').trim().slice(0,36)
 return el.dataset.tocId+'-'+key
}
function updateTabLabels(){
 const count=window.leafNotesBridge?window.leafNotesBridge.list().length:0
 tabNotes.textContent=count?'标注 · '+count:'标注'
 tabToc.className=activeTab==='toc'?'active':''
 tabNotes.className=activeTab==='notes'?'active':''
}
function editor(el){
 const key=idFor(el)
 activeTab='toc';updateTabLabels()
 panel.hidden=false;nav.textContent=''
 const name=document.createElement('p');name.className='edit-title';name.textContent=el.innerText.trim().slice(0,90);nav.appendChild(name)
 for(const level of [1,2,3,4,5,6,0,-1]){
    const b=document.createElement('button');b.className='edit-item'
    b.textContent=level===0?'不列入目录':level<0?'恢复自动识别':'设为 '+level+' 级标题'
    b.onclick=()=>{if(level<0)delete prefs.items[key];else prefs.items[key]=level;write();show()}
    nav.appendChild(b)
 }
}
window.initOutline=raw=>{
 try{if(raw)prefs=JSON.parse(raw)}catch(e){}
}
window.addHeading=el=>{
 const line=el.closest('p,h1,h2,h3,h4,h5,h6,li,section,div')
 if(!line||!root.contains(line)){show();return}
 collect();editor(line)
}
function collect(){
 const items=[],sizes=[]
 const base=parseFloat(getComputedStyle(root).fontSize)
 const els=titles()
 els.forEach((el,i)=>el.dataset.tocId=i)
 const smartOn=prefs.smart!==false
 for(const el of els){
    if(el.closest('table,pre,code,blockquote,nav,.footnotes,.formula,mjx-container')||!el.getClientRects().length)continue
    const native=el.matches('h1,h2,h3,h4,h5,h6,[role=heading]')
    const manual=prefs.items[idFor(el)]
    if(manual===0)continue
    if(!native&&!manual&&(!smartOn||el.querySelector('p,div,section,h1,h2,h3,h4,h5,h6,ul,ol,li,table,img,pre')))continue
    const title=el.innerText.trim().replace(/\s+/g,' ')
    if(!title)continue
    if(manual){items.push({el,title,level:manual,manual:true});continue}
    if(native){items.push({el,title,level:Number(el.tagName.slice(1))||Number(el.getAttribute('aria-level'))||2,native:true});continue}
    if(title.length>55||/[。；，,！]$/.test(title)||el.closest('ul,ol,li'))continue
    const first=Array.from(el.querySelectorAll('strong,b,span,font')).reverse().find(e=>e.textContent.trim()===el.textContent.trim())
    const css=getComputedStyle(first||el),size=parseFloat(css.fontSize),bold=Number(css.fontWeight)>=600
    const num=title.match(/^(\d{1,2}(?:\.\d{1,2}){1,5})(?:[、.．\s]|[\u4e00-\u9fff])/)
    let level
    if(/^第[一二三四五六七八九十百零〇\d]+[章篇部]/.test(title))level=1
    else if(/^第[一二三四五六七八九十百零〇\d]+节/.test(title))level=2
    else if(/^[一二三四五六七八九十]+[、.．]/.test(title))level=1
    else if(/^[（(][一二三四五六七八九十]+[）)]/.test(title))level=2
    else if(num)level=num[1].split('.').length
    else if(/^\d{1,2}(?:[、．]|\.\s|\s+\S)/.test(title)){
      if(!bold&&size<base*1.12)continue
      level=1
    }
    else if((bold&&title.length<=32&&(css.textAlign==='center'||title.length>=6||/[:：「」]/.test(title)))||size>base*1.12){
       sizes.push(size);items.push({el,title,size});continue
    }else continue
    items.push({el,title,level})
 }
 const ranks=[...new Set(sizes)].sort((a,b)=>b-a)
 const minNative=items.reduce((n,x)=>x.native?Math.min(n,x.level):n,Infinity)
 for(const x of items)if(!x.manual)x.level=Math.min(6,x.native?x.level-minNative+1:x.level||1+ranks.indexOf(x.size))
 return items
}
function renderToc(){
 nav.textContent=''
 const items=collect(),arr=[{el:document.getElementById('headline')||root,title:'回到开头',level:0},...items]
 let current=0,skip=0
 arr.forEach((x,i)=>{if(x.el.getBoundingClientRect().top<innerHeight*.25)current=i})
 let active
 arr.forEach((x,i)=>{
    if(skip&&x.level>skip)return
    skip=0
    const row=document.createElement('div');row.className='toc-row'
    const b=document.createElement('button');b.textContent=x.title
    const d=Math.max(0,x.level-1)
    b.style.paddingLeft=(12+d*16)+'px'
    if(!d)b.style.fontWeight=600
    b.onclick=()=>jump(x.el)
    row.appendChild(b)
    if(i&&arr[i+1]&&arr[i+1].level>x.level){
       const fold=document.createElement('button');fold.className='fold'
       const key=idFor(x.el),collapsed=(prefs.fold||{})[key]
       fold.textContent=collapsed?'›':'⌄';fold.setAttribute('aria-label',collapsed?'展开章节':'折叠章节')
       if(collapsed)skip=x.level
       fold.onclick=()=>{prefs.fold=prefs.fold||{};prefs.fold[key]=!collapsed;write();show()}
       row.appendChild(fold)
    }
    if(current===i)active=b
    nav.appendChild(row)
 })
 if(!items.length){
    const hint=document.createElement('div');hint.className='empty';hint.textContent='本文暂无章节标题；选中文字后点「目录」可手动添加。'
    nav.appendChild(hint)
 }
 if(active){active.className='current';nav.scrollTop=Math.max(0,active.offsetTop-nav.clientHeight/2)}
}
function renderNotes(){
 nav.textContent=''
 const list=window.leafNotesBridge?window.leafNotesBridge.list():[]
 if(!list.length){
    const hint=document.createElement('div');hint.className='empty';hint.textContent='暂无标注。长按正文选中文字，即可添加高亮、划线或笔记。'
    nav.appendChild(hint)
    return
 }
 const wrap=document.createElement('div');wrap.className='note-list'
 for(const item of list){
    const card=document.createElement('div');card.className='note-card'
    const top=document.createElement('div');top.className='note-top'
    const main=document.createElement('button');main.className='note-main'
    const bar=document.createElement('span');bar.className='note-bar';bar.style.background=item.barColor
    const body=document.createElement('div');body.className='note-body'
    const q=document.createElement('div');q.className='note-quote';q.textContent=item.text
    body.appendChild(q)
    if(item.memo){const m=document.createElement('div');m.className='note-memo';m.textContent=item.memo;body.appendChild(m)}
    if(item.unlocated){const w=document.createElement('div');w.className='note-warn';w.textContent=item.excerpts?'正文保存后自动定位':'位置待确认 · 点此重新定位';body.appendChild(w)}
    main.appendChild(bar);main.appendChild(body)
    main.onclick=()=>{close();if(window.leafNotesBridge)window.leafNotesBridge.jump(item.index)}
    const editBtn=document.createElement('button');editBtn.className='note-edit';editBtn.textContent='编辑'
    editBtn.onclick=()=>{close();if(window.leafNotesBridge)window.leafNotesBridge.edit(item.index)}
    top.appendChild(main);top.appendChild(editBtn)
    card.appendChild(top)
    if(item.timeText){const tm=document.createElement('div');tm.className='note-time';tm.textContent=item.timeText;card.appendChild(tm)}
    wrap.appendChild(card)
 }
 nav.appendChild(wrap)
}
function show(){
 panel.hidden=false
 updateTabLabels()
 if(activeTab==='notes')renderNotes();else renderToc()
}
tabToc.onclick=()=>{activeTab='toc';show()}
tabNotes.onclick=()=>{activeTab='notes';show()}
window.showOutline=()=>{activeTab='toc';if(window.dismissNotes)window.dismissNotes();show()}
window.showOutlineNotes=()=>{activeTab='notes';if(window.dismissNotes)window.dismissNotes();show()}
window.refreshOutlineNotes=()=>{if(!panel.hidden){updateTabLabels();if(activeTab==='notes')renderNotes()}}
window.dismissOutline=()=>{const was=!panel.hidden;close();return was}
window.outlineOpen=()=>!panel.hidden
let x0=0
panel.addEventListener('touchstart',e=>x0=e.touches[0].clientX)
panel.addEventListener('touchend',e=>{if(e.changedTouches[0].clientX-x0>46)close()})
for(const event of ['click','touchstart','touchmove','touchend','pointerdown','pointerup'])host.addEventListener(event,e=>e.stopPropagation())
document.addEventListener('click',e=>{if(e.target!==host&&!panel.hidden){e.stopImmediatePropagation();e.preventDefault();close()}},true)
close()
})()
