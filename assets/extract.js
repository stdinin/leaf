(()=>{
const q=s=>document.querySelector(s)
const host=location.hostname
const rules=[
 ['mp.weixin.qq.com','微信公众号','#js_content,.rich_media_content','#activity-name'],
 ['zhihu.com','知乎','.Post-RichTextContainer .RichText,.Post-RichText,.RichText.ztext,.AnswerItem .RichContent-inner .RichText,.RichContent-inner','.Post-Title,.QuestionHeader-title,h1'],
 ['csdn.net','CSDN','#content_views,#article_content','#articleContentId'],
 ['juejin.cn','掘金','#article-root,.article-content,.markdown-body','.article-title'],
 ['cnblogs.com','博客园','#cnblogs_post_body','#cb_post_title_url'],
 ['jianshu.com','简书','article,.show-content','h1'],
 ['sspai.com','少数派','.article-body,.article-content,.content.wangEditor-txt,.article-detail .content,.ss__article__content','h1'],
 ['bilibili.com','哔哩哔哩','#read-article-holder,.article-content,.opus-module-content','.title-container h1,.opus-module-title,h1'],
 ['toutiao.com','今日头条','article,.article-content','h1'],
 ['douban.com','豆瓣','.review-content,#link-report .note,.topic-content .topic-richtext,.topic-content,.note','h1'],
 ['weibo.com','微博','.WB_editor_iframe,.f-art,.weibo-text,.weibo-main','h1'],
 ['xiaohongshu.com','小红书','#detail-desc,.note-content,.desc','#detail-title,.title'],
 ['163.com','网易','.post_body,#endText,.article-body','h1'],
 ['thepaper.cn','澎湃新闻','.news_txt,[class*="index_cententWrap"],[class*="articleContent"]','h1'],
 ['qq.com','腾讯新闻','.rich_media_content,.content-article,.article-content','h1'],
 ['36kr.com','36氪','.articleDetailContent,.common-width.content,.article-content,.kr-rich-text,.articleDetail-content','h1'],
 ['sina.com.cn','新浪','#artibody,.article','h1'],
 ['github.com','GitHub','article.markdown-body,.markdown-body','article h1'],
 ['wikipedia.org','维基百科','#mw-content-text .mw-parser-output','#firstHeading'],
 ['medium.com','Medium','article','h1'],
 ['substack.com','Substack','.available-content,.body.markup','h1'],
 ['notion.site','Notion','.notion-page-content','.notion-page-block'],
 ['yuque.com','语雀','.lake-content,.ne-doc-major','h1'],
 ['developer.mozilla.org','MDN','#content,main article','h1'],
 ['linux.do','LINUX DO','.topic-post .cooked,.cooked','#topic-title h1,h1'],
 ['x.com','X','.tweet-text,[data-testid=tweetText]','h1'],
 ['coolapk.com','酷安','.feed-message,.feed-content,.feed-detail,.message,.feed-main','h1,.feed-title'],
 ['caifuhao.eastmoney.com','东方财富·财富号','#ContentBody,.article-body,.article-content,.newsContent,.article-body-content','h1,.article-title'],
 ['leetcode.cn','力扣','.markdown-body,.markdown-content,[class*="markdown-container"],[class*="markdown-body"],[data-track-load=description_content],article','h1'],
 ['matrix67.com','Matrix67','.entry,.entry-content,.post-content','.post h2,h1'],
 ['mofan212.github.io','Mofan','.post-content,.post-body,.content,.article-content,article','h1'],
 ['csguide.cn','编程指北','.theme-default-content,.vp-doc,.page-content,article','h1'],
 ['wufazhuce.com','ONE·一个','.question-content,.one-content,.text-content,.one-question,.article-content,.content','h1,.question-title'],
 ['stackoverflow.com','Stack Overflow','#answers .s-prose,#question .s-prose','#question-header h1']
]
const rule=rules.find(r=>host===r[0]||host.endsWith('.'+r[0]))
const matches=s=>Array.from(document.querySelectorAll(s)).filter(el=>el.getClientRects().length)
const nearest=xs=>xs.reduce((best,x)=>{
 const r=x.getBoundingClientRect(),mid=innerHeight*.45
 const distance=Math.max(0,r.top-mid,mid-r.bottom)
 return !best||distance<best.distance?{distance,el:x}:best
},null)
const autoExpand=false
const method=0
const manual=method===0&&window.__leafArticleSelection
let strategy=manual?'手动选区':'站点规则'
let target=manual&&manual.get?manual.get():null
if(manual&&!target)return null
if(method===2){target=document.body;strategy='整页正文'}
const requested=null
const path=location.pathname
const wanted=requested||path
const site=rule?rule[0]:''
if(!target&&method===0&&/^\/(signin|login|account\/login|captcha|security\/verify)(\/|$)/i.test(path))return {blocked:'请先登录并返回文章页'}
const galleries=[]
const blocked=message=>({blocked:message+'。请等待加载、登录或使用「选区」指定正文'})
const byId=(el,id,type)=>{
 const data=el.getAttribute('data-zop')||''
 const zop=data.match(/"itemId"\s*:\s*"?(\d+)/)
 const explicit=el.dataset.answerId||el.dataset.pinId||(zop&&zop[1])||el.dataset.id
 if(explicit)return explicit===id
 const links=el.querySelectorAll('meta[itemprop=url],link[itemprop=url],a[href]')
 for(const a of links){
   if(a.closest('.RichText,.ztext,blockquote,[data-testid=tweetText]'))continue
   const owner=a.closest('.AnswerItem,.AnswerCard,[data-answer-id],.PinItem,article[data-testid=tweet]')
   if(owner&&owner!==el&&el.contains(owner))continue
   const href=a.content||a.href||''
   if(new RegExp('/'+type+'/'+id+'(?:[/?#]|$)').test(href))return true
 }
 return false
}
let locked=false
const repairCheck=false
let zhStrong=false,zhBios=[]
const zhAuthor='.AuthorInfo,[class*="AuthorInfo-"],.UserLink,.Post-Author,.Post-Header,.ContentItem-meta,[itemprop="author"],.ProfileHeader,.AuthorCard,.UserInfo'
const zhNoise=zhAuthor+',.ContentItem-actions,.QuestionHeader,.Comments-container,.CommentList,[class*="CommentItem"],.Recommendations,.RelatedReadings,.RichContent-actions,.RichText-LinkCard,aside,header,footer,nav,[hidden],[aria-hidden="true"]'
// A selector union returns DOM order. A bio often has the same RichText class as the article.
function zhBody(root,kind,id){
 const isPost=kind==='post'
 const wrappers='.AnswerItem,.AnswerCard,[data-answer-id],.PinItem,[data-pin-id]'
 const primary=isPost?['.Post-RichText','.Post-RichTextContainer','[itemprop="articleBody"]','.Post-content .ztext']:
   kind==='pin'?['.PinItem-content','.RichContent-inner']:['.RichContent-inner','[itemprop="articleBody"]','.AnswerContent .ztext']
 function eligible(el){
    if(!el.getClientRects().length||getComputedStyle(el).visibility==='hidden'||el.closest(zhNoise))return false
    const owner=el.closest(wrappers)
    if(isPost&&owner)return false
    if(!isPost&&owner&&owner!==root&&root.contains(owner)&&!byId(owner,id,kind)){
      // Allow an inner layout wrapper when only its parent supplies the ID.
      if(owner.matches('[data-id],[data-answer-id],[data-pin-id],[data-zop]')||root.matches('.AnswerItem,.PinItem'))return false
    }
    return true
 }
 if(repairCheck){
   zhBios=Array.from(root.querySelectorAll(zhAuthor+',.RichText,.ztext')).filter(el=>el.getClientRects().length&&el.closest(zhAuthor))
     .map(el=>el.innerText.trim()).filter(t=>t&&t.length<=500).slice(0,40)
 }
 for(const sel of primary.concat(['.RichText.ztext','.RichText','.ztext'])){
    const strong=primary.includes(sel)
    const choices=Array.from(root.querySelectorAll(sel)).filter(eligible)
    if(!choices.length)continue
    const available=choices.filter(el=>{
      const text=el.innerText.trim()
      if(/^(?:正在)?(?:加载中?|加载失败|内容已删除|该内容已删除|该回答已删除|该文章已删除|暂无内容|请稍候|点击重试|打开知乎查看|展开全文|阅读全文|Loading)[.。…！!\s]*$/i.test(text))return false
      return text||el.querySelector('img,math,[data-tex]')
    })
    if(!available.length){if(strong)return null;continue}
    const selected=available.sort((a,b)=>b.innerText.length-a.innerText.length)[0]
    if(!strong&&kind==='answer'&&selected.parentElement!==root&&!selected.closest('.RichContent,.AnswerItem-content')&&!selected.querySelector('p,pre,figure,table,blockquote'))continue
    if(!strong&&selected.innerText.trim().length<100&&!selected.querySelector('p,pre,figure,img,math,table,blockquote,ul,ol,[data-tex]')&&
       (isPost||/知势榜|上榜答主|优秀回答者|领域创作者|一个热爱.*行业/.test(selected.innerText)))continue
    zhStrong=strong
    return selected
 }
 return null
}
if(!target&&method===0&&document.body.innerText.length<900&&/正在进行安全检测|当前环境异常|当前访问环境异常|安全验证后|访问过于频繁|请完成安全验证|访问存在异常|人机验证|该内容已被发布者删除|内容已被删除/.test(document.body.innerText))return blocked('当前页面是验证或失效提示')
if(!target&&method===0&&site==='mp.weixin.qq.com'&&!q('#js_content,.rich_media_content')&&/访问异常|环境异常|操作频繁|已停止访问|内容已删除/.test(document.body.innerText))return blocked('微信没有返回文章正文')
if(!target&&rule&&method===0){
 if(site==='zhihu.com'){
   const id=wanted.match(/\/(answer|pin)\/(\d+)(?:\/|$)/)||path.match(/\/(answer|pin)\/(\d+)(?:\/|$)/)
   const answer='.AnswerItem,.AnswerCard,.QuestionAnswer-content,[data-answer-id]'
   if(id){
     const sel=id[1]==='answer'?answer:'.PinItem,.PinItem-contentWrapper,[data-pin-id]'
     const found=matches(sel).find(el=>byId(el,id[2],id[1]))
     if(!found)return blocked(id[1]==='answer'?'未找到链接指定的回答':'未找到指定想法')
     target=zhBody(found,id[1],id[2])
     if(!target)return blocked('指定内容尚未展开')
     locked=true;strategy=id[1]==='answer'?'已核对回答编号':'已核对想法编号'
     if(id[1]==='pin')galleries.push(...found.querySelectorAll('.PinItem-image img,.PinItem-images img'))
   }else if(/^\/question\/\d+\/?$/.test(path)){
     target=q('.QuestionRichText .RichText,.QuestionHeader-detail .RichText,.QuestionRichText,.QuestionHeader-detail')
     if(!target)return blocked('这是问题页，没有指定回答')
     strategy='问题描述（不含回答）';locked=true
   }else if(/^\/(p\/|tardis\/zm\/art\/)/.test(path)){
     target=zhBody(document,'post')
     if(!target||target.closest('.AnswerItem,.AnswerCard'))return blocked('未找到专栏正文')
     strategy='知乎专栏';locked=true
   }else{
     const selected=nearest(matches(answer))
     target=selected?zhBody(selected.el,'answer'):zhBody(document,'post')
     if(!target)return blocked('未找到知乎正文')
     locked=true
   }
 }else if(site==='linux.do'&&/\/t\//.test(path)){
   const post=wanted.match(/\/t\/[^/]+\/\d+\/(\d+)/)||path.match(/\/t\/[^/]+\/\d+\/(\d+)/)
   if(post){
     target=q('#post_'+post[1]+' .cooked,[data-post-number="'+post[1]+'"] .cooked')
     if(!target)return blocked('未加载第 '+post[1]+' 楼')
     strategy='指定楼层';locked=true
   }
 }else if(site==='x.com'&&/\/status\//.test(wanted)){
   const id=wanted.match(/\/status\/(\d+)/)
   const post=id&&matches('article').find(el=>byId(el,id[1],'status'))
   if(!post)return blocked('未找到该条帖子')
   target=post.querySelector('[data-testid=tweetText],.tweet-text')
   galleries.push(...post.querySelectorAll('[data-testid=tweetPhoto] img'))
   if(!target)target=post.querySelector('[data-testid=tweetPhoto]')
   if(!target)return blocked('帖子尚未加载')
   strategy='指定帖子';locked=true
 }else if(site==='xiaohongshu.com'&&/\/(discovery\/item|explore)\//.test(path)){
   target=q('#detail-desc,.note-content .desc,.note-content,.note-detail .desc')
   galleries.push(...document.querySelectorAll('.note-slider-img,.swiper-slide img,.media-container img,.note-slider img'))
   if(!target&&galleries.length)target=q('.media-container,.swiper-wrapper')
   if(!target)return blocked('未找到笔记正文')
   strategy='笔记与已加载图集';locked=true
 }else if(site==='github.com'&&path.includes('/tree/')){
   target=q('table[aria-labelledby*="folders"],table[aria-label*="Files"],.react-directory-row')||q('main table')
   if(!target)return blocked('尚未加载文件目录')
   target=target.closest('table')||target;strategy='文件目录（仅链接）';locked=true
 }
 if(!target)for(const s of rule[2].split(',')){
    const best=nearest(matches(s))
    if(best){target=best.el;break}
 }
}
if(locked&&!target.innerText.trim()&&!target.querySelector('img,math')&&!galleries.length)return blocked('正文仍为空')
if(!locked&&(!target||(!manual&&target.innerText.trim().length<10&&!target.querySelector('img,math')))){
 strategy='通用提取'
 const candidates=new Set(matches('article,main,[role=main],[itemprop=articleBody],.article-body,.entry-content,.post-content,.markdown-body,.prose,#content,.content'))
 const score=new Map()
 for(const p of matches('p,pre,h2,h3').slice(0,4000)){
    if(p.closest('aside,nav,footer,form,header'))continue
    let n=p.parentElement
    const points=Math.min((p.textContent||'').trim().length,500)
    for(let i=0;n&&i<4;i++,n=n.parentElement){
      candidates.add(n);score.set(n,(score.get(n)||0)+points/(1+i*.14))
    }
 }
 let best=0
 for(const el of candidates){
    if(el===document.documentElement||el.closest('aside,nav,footer,form'))continue
    const n=(score.get(el)||Math.min(el.textContent.length,100))* (el.matches('article,[itemprop=articleBody],.entry-content,.post-content,.markdown-body')?1.6:1)
    if(n>best){target=el;best=n}
 }
 if(!target&&document.body.innerText.trim().length>50)target=document.body
}
if(!target)return null
const titleNode=(rule&&q(rule[3]))||q('h1')
const title=((titleNode&&titleNode.textContent)||document.title||host).trim().slice(0,300)
const source=rule?rule[1]:host
const warnings=[]
if(site==='github.com'&&path.includes('/tree/'))warnings.push('只保存当前目录，文件需单独打开')
if(site==='xiaohongshu.com')warnings.push('请核对图集，未滑到的图片可能未加载')
if(site==='wufazhuce.com')warnings.push('请核对问题及回答是否完整')
if(!manual&&document.readyState!=='complete')warnings.push('页面仍在加载')
const answerScope=site==='zhihu.com'&&locked&&target.closest('.AnswerItem,.AnswerCard,.QuestionAnswer-content,[data-answer-id]')
if(autoExpand&&site==='zhihu.com'&&locked){
 const container=answerScope||target.closest('article,.Post-Main,.PinItem,.QuestionHeader')||target.parentElement
 const expand=container&&[...container.querySelectorAll('button,.ContentItem-more,[role=button]')].find(e=>e.getClientRects().length&&!e.closest('.Comments-container,.CommentItem')&&/^(展开全文|阅读全文|展开全部|显示全部|查看全文|展开剩余.*)$/.test(e.innerText.trim()))
 if(expand){
    if(!expand.hasAttribute('data-leaf-requested')){
      expand.setAttribute('data-leaf-requested','1')
      expand.click()
    }
    return {blocked:'正文尚未展开'}
 }
 if(target.closest('.RichContent.is-collapsed,.RichContent-inner.is-collapsed'))return {blocked:'正文尚未展开'}
}
if(!manual&&matches('button,a,[role=button],.RichContent-inner+.ContentItem-actions').some(el=>(!answerScope||answerScope.contains(el))&&/^(展开全文|阅读全文|展开剩余.*|展开全部|继续阅读|查看全文)$/.test(el.innerText.trim())))warnings.push('网页可能尚未展开')
if(!manual&&target.innerText.trim().length<300&&/安全验证|登录后查看|请先登录|操作频繁|访问异常|环境异常|完成验证/.test(document.body.innerText))warnings.push('可能只提取到登录或验证提示')
const paragraphColor=getComputedStyle(target.querySelector('p')||target).color
const images=[]
const allowed='a mark s cite small kbd p h1 h2 h3 h4 h5 h6 div section pre code ol ul li table caption tbody thead tr td th blockquote strong b em i sub sup br hr figure figcaption span del u'.split(' ')
const anchors=new Map()
function anchor(s){
 if(!anchors.has(s))anchors.set(s,'ref-'+(anchors.size+1))
 return anchors.get(s)
}
const extra=new Set()
function mathML(node){
 const cs=Array.from(node.children).map(mathML),v=node.localName
 if(!cs.length)return node.textContent.trim().replace(/−/g,'-').replace(/∞/g,'\\infty ').replace(/π/g,'\\pi ').replace(/∑/g,'\\sum ').replace(/∫/g,'\\int ')
 const [x,y,z]=cs
 if(v==='mfrac')return '\\frac{'+x+'}{'+y+'}'
 if(v==='msqrt')return '\\sqrt{'+cs.join(' ')+'}'
 if(v==='mroot')return '\\sqrt['+y+']{'+x+'}'
 if(v==='msup'||v==='mover')return '{'+x+'}^{'+y+'}'
 if(v==='msub'||v==='munder')return '{'+x+'}_{'+y+'}'
 if(v==='msubsup'||v==='munderover')return '{'+x+'}_{'+y+'}^{'+z+'}'
 if(v==='semantics')return x
 return cs.join(' ')
}
function equation(n,parent){
 const t=n.localName
 const script=t==='script'&&/^math\/tex/.test(n.type)
 const katex=n.matches('.katex,.katex-display,.MathJax_Display,.math-display,.math-inline,.MathJax,mjx-container,math,scholar-math')
 if(!script&&!katex&&!n.matches('[data-tex],[data-latex],mp-math,[data-math],[data-formula],img.eeimg,img.ztext-math,img[data-eeimg],img[alt][src*="equation"],.math[data-formula],.math[data-s]'))return false
 const annotation=n.querySelector('annotation[encoding*="tex"]')
 const m=t==='math'?n:n.querySelector('math')
 if(n.matches('.MathJax,.MathJax_Display')&&n.nextElementSibling&&n.nextElementSibling.matches('script[type^="math/tex"]'))return true
 const tex=(n.dataset.tex||n.dataset.latex||n.dataset.formula||n.dataset.math||n.dataset.s||(annotation&&annotation.textContent)||(script&&n.textContent)||(m&&mathML(m))||n.alt||n.getAttribute('aria-label')||(t==='mp-math'&&n.textContent)||'').trim()
 if(!tex)return false
 const block=n.matches('.katex-display,.math-display,[display="block"],[display="true"],[data-display="block"]')||(script&&n.type.includes('display'))||getComputedStyle(n).display==='block'&&t!=='img'
 const el=document.createElement(block?'div':'span')
 if(block)el.className='formula'
 el.textContent=(block?'\\[':'\\(')+tex.replace(/^\${1,2}|\${1,2}$/g,'')+(block?'\\]':'\\)')
 parent.appendChild(el);return true
}

function clean(n,parent){
 if(n.nodeType===3){parent.appendChild(document.createTextNode(n.data));return}
 if(n.nodeType!==1)return
 const t=n.localName
 if(site==='zhihu.com'&&locked&&n!==target&&n.matches(zhNoise)&&!n.matches('.UserLink'))return
 if(equation(n,parent))return
 if(['footer','aside'].includes(t)&&!n.matches('.footnotes,.footnote,[role=doc-endnotes],.references')&&!n.querySelector('.footnotes,.footnote,[role=doc-endnotes],.references'))return
 if(['script','style','noscript','form','button','iframe','video','audio','svg','canvas','input','header','nav','template','select','textarea','object','embed','link','meta'].includes(t)||n.matches('[hidden],.comments,.comment-list,.ads,.share-buttons,.mw-editsection,.toc,.ContentItem-actions,.RichContent-actions,.Reward,.Post-Author,.RichText-LinkCard,.advertisement'))return
 if(n.matches('.code-snippet__fix')&&n.querySelector('code')){
    const pre=document.createElement('pre'),code=document.createElement('code')
    code.textContent=Array.from(n.querySelectorAll('code')).map(c=>c.textContent).join('\n')
    pre.appendChild(code);parent.appendChild(pre);return
 }
 if(n.tagName==='IMG'){
 const candidates=(n.dataset.srcset||n.srcset||'').split(',').map(s=>s.trim().split(/\s+/)).sort((a,b)=>parseFloat(b[1])-parseFloat(a[1]))
 const src=[n.dataset.original,n.dataset.actualsrc,n.dataset.actualSrc,n.dataset.highResSrc,n.dataset.src,n.dataset.originalSrc,n.dataset.lazySrc,n.dataset.lazy,n.dataset.url,n.dataset.realSrc,n.dataset.backupSrc,candidates[0][0],n.currentSrc,n.src].find(x=>x&&!/^(?:blob:|data:|javascript:|about:)/i.test(x))
 if(!src)return
 try{
 const url=new URL(src,location.href)
 if(url.protocol!=='https:')return
 const a=document.createElement('img')
 let index=images.indexOf(url.href)
 if(index<0){index=images.length;images.push(url.href)}
 a.setAttribute('src','i'+index)
 a.alt=n.alt||'图片未保存'
 parent.appendChild(a)
 }catch(e){}
 return
 }
 const css=getComputedStyle(n)
 if((css.display==='none'||css.visibility==='hidden')&&!n.closest('.footnotes,.footnote,[role=doc-endnotes],.references'))return
 const a=document.createElement(allowed.includes(t)?t:'span')
 if(css.color!==paragraphColor&&/^rgb/.test(css.color)){a.dataset.colored='';a.style.setProperty('--ink',css.color)}
 if(css.backgroundColor!=='rgba(0, 0, 0, 0)'&&/^rgb/.test(css.backgroundColor)){a.dataset.colored='';a.style.setProperty('--wash',css.backgroundColor)}
 if(parseFloat(css.textIndent)>=20)a.dataset.indent=''
 if(t==='ol'&&n.hasAttribute('start'))a.start=n.start
 if(t==='li'&&n.hasAttribute('value'))a.value=n.value
 if(n.id)a.id=anchor(n.id);else if(t==='a'&&n.name)a.id=anchor(n.name)
 if(t==='a'){
    const link=n.getAttribute('href')||''
    try{
      const u=new URL(link,location.href)
      if(u.hash&&(link.startsWith('#')||(u.origin===location.origin&&u.pathname===location.pathname))){
         const key=decodeURIComponent(u.hash.slice(1)),dest=document.getElementById(key)
         a.setAttribute('href','#'+anchor(key));a.className='note-link'
         if(dest&&!target.contains(dest)&&!dest.contains(target)&&extra.size<100)extra.add(dest)
      }else if(u.protocol==='https:'&&link)a.setAttribute('href',u.href)
    }catch(e){}
 }
 if(n.matches('sup[data-draft-node],sup[data-reference]')){
    try{
        const obj=JSON.parse(n.dataset.draftNode||n.dataset.reference)
        const info=obj.data||obj
        const val=[info.title,info.text,info.content,info.url].filter(v=>typeof v==='string').join(' ')
        if(val)a.dataset.note=val
    }catch(e){}
 }
 if(n.matches('sup[data-text],sup[data-tooltip],sup[data-url]')){
    const value=n.dataset.text||n.dataset.tooltip||n.dataset.url
    a.dataset.note=value
 }
 if(n.matches('.footnotes,[role=doc-endnotes],.references,.reference-link,.footnote'))a.className='footnotes'
 if(css.fontStyle==='italic'||css.fontStyle==='oblique')a.style.fontStyle='italic'
 if(/underline|line-through/.test(css.textDecorationLine))a.style.textDecoration=css.textDecorationLine

 for(const k of ['rowspan','colspan'])if(/^\d+$/.test(n.getAttribute(k)))a.setAttribute(k,n.getAttribute(k))
 if(n.getAttribute('role')==='heading'){a.setAttribute('role','heading');a.setAttribute('aria-level',Number(n.getAttribute('aria-level'))||2)}
 if(!/^h[1-6]$/.test(t)){
 if(parseInt(css.fontWeight)>=600)a.style.fontWeight='700'
 const size=parseFloat(css.fontSize)
 if(size>=14)a.dataset.pt=size
 if(['center','right'].includes(css.textAlign))a.style.textAlign=css.textAlign
 }
 for(const child of n.childNodes)clean(child,a)
 parent.appendChild(a)
}
const out=document.createElement('article')
for(const img of galleries){
 if(img.tagName!=='IMG'||target.contains(img))continue
 const count=images.length,box=document.createElement('figure')
 clean(img,box);if(images.length>count)out.appendChild(box)
}
if(target.matches('table')||manual&&target.matches('p,pre,table,blockquote,ul,ol'))clean(target,out)
else for(const n of target.childNodes)clean(n,out)
for(const dest of extra){
 if(out.querySelector('#'+anchor(dest.id)))continue
 const box=document.createElement('section');box.className='footnotes';clean(dest,box);out.appendChild(box)
}
for(const sup of out.querySelectorAll('sup[data-note]')){
    if(!sup.textContent.trim())sup.textContent='[注]'
}
const first=out.querySelector('h1')
if(first&&first.textContent.trim()===title)first.remove()
const sizes=[...target.querySelectorAll('p')].filter(p=>p.textContent.length>30).map(p=>parseFloat(getComputedStyle(p).fontSize)).sort((a,b)=>a-b)
const base=sizes[Math.floor(sizes.length/2)]||16
for(const a of out.querySelectorAll('[data-pt]')){
 const ratio=Number(a.dataset.pt)/base
 if(ratio>1.08)a.style.fontSize=Math.min(1.8,ratio)+'rem'
 a.removeAttribute('data-pt')
}
const warning=warnings.length?'⚠ '+warnings.join('，')+'。请核对后再保存。\n':''
const meta={}
if(site==='zhihu.com'&&locked){
 if(!out.textContent.trim()&&!images.length)return blocked('正文仍为空')
 meta.zhBodyVersion=2
 meta.zhStrong=zhStrong
 if(repairCheck)meta.zhBios=zhBios
}
return Object.assign(meta,{title,source,strategy,warning,preview:out.textContent.trim().replace(/\s+/g,' ').slice(0,120),html:out.innerHTML,images,length:out.textContent.trim().length})
})()
