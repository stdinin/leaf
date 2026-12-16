(()=>{
 const key='__leafArticleSelection'
 if(window[key]&&window[key].clear)window[key].clear()
 let current=null,old=''
 function clear(){
   if(current)current.style.outline=old
   window.removeEventListener('click',pick,true)
   delete window[key]
 }
 function mark(n){
   if(!n||n===document.documentElement)return
   if(current)current.style.outline=old
   old=n.style.outline
   n.style.outline='3px solid #2caa80'
   current=n
 }
 function pick(e){
   e.preventDefault()
   e.stopImmediatePropagation()
   const block=e.target.closest('article,main,div,section,p,ul,ol,table,pre,blockquote,body')
   if(block)mark(block)
 }
 window[key]={clear,get:()=>current,enlarge:()=>{if(current)mark(current.parentElement);return current?current.innerText.trim().length:-1}}
 window.addEventListener('click',pick,true)
})()
