// A normalized text index independent of spans, layout, highlight wrappers and font size.
function indexArticle(body,blocks){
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
 function resolve(n){
   const key=n.quote||n.text.replace(/[\s\u200b\u00ad]/g,'')
   if(!key)return null
   const legacy=!n.quote
   let best=null,max=-1,tie=false
   const block=blocks[n.index]
   const first=legacy&&block&&nodes.find(t=>block.contains(t.node))
   const last=first&&nodes.slice().reverse().find(t=>block.contains(t.node))
   for(let start=all.indexOf(key);start>=0;start=all.indexOf(key,start+1)){
     const end=start+key.length
     let score=0
     if(legacy&&first&&start>=first.begin&&start<last.end)score=1
     if(!legacy){
       const a=n.prefix||'',b=n.suffix||''
       for(let i=1;i<=a.length&&a[a.length-i]===all[start-i];i++)score++
       for(let i=0;i<b.length&&b[i]===all[end+i];i++)score++
       if(start===n.start&&score===a.length+b.length)return anchor(start,end)
     }
     if(score>max){best=start;max=score;tie=false}
     else if(score===max)tie=true
   }
   return best===null||tie?null:anchor(best,best+key.length)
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
       const fill=group.filter(e=>!e.under).pop(),line=group.filter(e=>e.under).pop()
       mark.style.backgroundColor=fill?fill.color+'66':'transparent'
       if(line)mark.style.boxShadow='inset 0 -2px '+line.color
       if(group.some(e=>e.memo))mark.classList.add('annotated')
       frag.appendChild(mark);at=end
     }
     if(at){if(at<n.node.length)frag.appendChild(document.createTextNode(n.node.data.slice(at)));n.node.parentNode.replaceChild(frag,n.node)}
   }
 }
 return {capture,resolve,render}
}
