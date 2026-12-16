;(()=>{
const root=document.getElementById('article')
if(!root||document.getElementById('chapter-ui'))return
const host=document.createElement('div')
host.id='chapter-ui'
document.body.appendChild(host)
const ui=host.attachShadow({mode:'open'})
ui.innerHTML=`<style>
:host{all:initial;font:15px Song,serif;color:#282924;--paper:#fff;--accent:#222}
button,input{background:none;color:inherit;border:none;font:inherit;cursor:pointer}
aside,section{background:var(--paper);position:fixed;z-index:2147483646;box-shadow:0 4px 28px #0002}
aside{bottom:12%;right:12px;border-radius:22px;border:1px solid #8884}
aside button{padding:11px 15px;font-size:14px}
section{top:0;right:0;width:84vw;max-width:410px;height:100vh;overflow:auto;text-align:left;animation:slide .18s ease-out;box-shadow:0 0 0 110vw #0003,0 0 18px #0002}
@keyframes slide{from{transform:translateX(100%)}to{transform:none}}
header{border-bottom:1px solid #8883}

header{display:flex;justify-content:space-between;padding:18px 20px;align-items:center}
header button{color:var(--accent)}
nav{overflow:auto;max-height:calc(100vh - 145px);overscroll-behavior:contain;padding:0 10px 18px}
nav button{display:block;text-align:left;width:100%;padding:12px;line-height:1.5;overflow-wrap:anywhere;border-bottom:1px solid #8882}
.current{color:var(--accent);background:#8882}
footer{padding:12px 20px;font-size:13px;border-top:1px solid #8883}
:host-context(.night){color:#eee;--paper:#272827;--accent:#88d7be}
@media print{aside,section{display:none}}
</style><aside hidden><button>☰　目录</button></aside><section hidden><header><b>文章目录</b><button>收起</button></header><nav></nav><footer><label><input type="checkbox" checked> 同时识别编号、字号和加粗的小标题</label></footer></section>`
const bar=ui.querySelector('aside'),panel=ui.querySelector('section'),nav=ui.querySelector('nav'),smart=ui.querySelector('input')
function close(){panel.hidden=true;bar.hidden=true}
function jump(el){
 close()
 el.scrollIntoView({block:"start"})
}
let prefs={items:{},smart:true},editing=false
const titles=()=>Array.from(root.querySelectorAll('h1,h2,h3,h4,h5,h6,[role=heading],p,div,section,li,article > strong,article > span')).filter(el=>!el.closest('mjx-container,.leaf-tool'))
function write(){if(window.LeafNotes&&LeafNotes.outline)LeafNotes.outline(JSON.stringify(prefs))}
function idFor(el){
 const key=(el.innerText||'').trim().slice(0,36)
 return el.dataset.tocId+'-'+key
}
function editor(el){
 const key=idFor(el)
 panel.hidden=false;nav.textContent=''
 const name=document.createElement('p');name.textContent=el.innerText.trim().slice(0,90);nav.appendChild(name)
 for(const level of [1,2,3,4,5,6,0,-1]){
    const b=document.createElement('button')
    b.textContent=level===0?'不列入目录':level<0?'恢复自动识别':'设为 '+level+' 级标题'
    b.onclick=()=>{if(level<0)delete prefs.items[key];else prefs.items[key]=level;write();show()}
    nav.appendChild(b)
 }
}
window.initOutline=raw=>{
 try{if(raw)prefs=JSON.parse(raw)}catch(e){}
 smart.checked=prefs.smart!==false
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
 for(const el of els){
    if(el.closest('table,pre,code,blockquote,nav,.footnotes,.formula,mjx-container')||!el.getClientRects().length)continue
    const native=el.matches('h1,h2,h3,h4,h5,h6,[role=heading]')
    const manual=prefs.items[idFor(el)]
    if(manual===0)continue
    if(!native&&!manual&&(!smart.checked||el.querySelector('p,div,section,h1,h2,h3,h4,h5,h6,ul,ol,li,table,img,pre')))continue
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
function show(){
 panel.hidden=false;bar.hidden=true;nav.textContent=''
 const items=collect(),arr=[{el:document.getElementById('headline')||root,title:'回到开头',level:0},...items]
 let current=0,skip=0
 arr.forEach((x,i)=>{if(x.el.getBoundingClientRect().top<innerHeight*.25)current=i})
 let active
 arr.forEach((x,i)=>{
    if(skip&&x.level>skip)return
    skip=0
    const row=document.createElement('div');row.style.display='flex';row.style.alignItems='center'
    const b=document.createElement('button');b.textContent=x.title
    const d=Math.max(0,x.level-1)
    b.style.paddingLeft=(12+d*16)+'px'
    if(!d)b.style.fontWeight=600
    b.onclick=()=>i&&editing?editor(x.el):jump(x.el)
    row.appendChild(b)
    if(i&&arr[i+1]&&arr[i+1].level>x.level){
       const fold=document.createElement('button');fold.style.width='42px'
       const key=idFor(x.el),collapsed=(prefs.fold||{})[key]
       fold.textContent=collapsed?'›':'⌄';fold.setAttribute('aria-label',collapsed?'展开章节':'折叠章节')
       if(collapsed)skip=x.level
       fold.onclick=()=>{prefs.fold=prefs.fold||{};prefs.fold[key]=!collapsed;write();show()}
       row.appendChild(fold)
    }
    if(current===i)active=b
    nav.appendChild(row)
 })
 if(!items.length)nav.append('选中文字后点「目录」，可手动添加标题。')
 if(active){active.className='current';nav.scrollTop=Math.max(0,active.offsetTop-nav.clientHeight/2)}
}
const change=document.createElement('button');change.textContent='编辑'
ui.querySelector('header').insertBefore(change,ui.querySelector('header button'))
change.onclick=()=>{editing=!editing;change.textContent=editing?'完成':'编辑';show()}
window.showOutline=()=>{editing=false;change.textContent="编辑";if(window.dismissNotes)window.dismissNotes();show()}
window.dismissOutline=()=>{const was=!panel.hidden;close();return was}
window.outlineOpen=()=>!panel.hidden
let x0=0
panel.addEventListener('touchstart',e=>x0=e.touches[0].clientX)
panel.addEventListener('touchend',e=>{if(e.changedTouches[0].clientX-x0>46)close()})
bar.onclick=show;smart.onchange=()=>{prefs.smart=smart.checked;write();show()};ui.querySelector('header button:last-child').onclick=close
for(const event of ['click','touchstart','touchmove','touchend','pointerdown','pointerup'])host.addEventListener(event,e=>e.stopPropagation())
document.addEventListener('click',e=>{if(e.target!==host&&!panel.hidden){e.stopImmediatePropagation();e.preventDefault();close()}},true)
close()
})()
