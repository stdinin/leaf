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
 ['bilibili.com','哔哩哔哩','.opus-module-content,.bili-rich-text,.article-content,#read-article-holder','.title-container h1,.opus-module-title,h1'],
 ['toutiao.com','今日头条','article,.article-content','h1'],
 ['douban.com','豆瓣','.review-content,#link-report .note,.topic-content .topic-richtext,.topic-content,.note','h1'],
 ['weibo.com','微博','.WB_editor_iframe,.f-art,.weibo-text,.weibo-main','h1'],
 ['xiaohongshu.com','小红书','#detail-desc,.note-content,.desc','#detail-title,.title'],
 ['163.com','网易','.post_body,#endText,.article-body','h1'],
 ['thepaper.cn','澎湃新闻','.news_txt,[class*="index_cententWrap"],[class*="articleContent"]','h1'],
 ['qq.com','腾讯新闻','.rich_media_content,.content-article,.article-content','h1'],
 ['36kr.com','36氪','.articleDetailContent,.common-width.content,.article-content,.kr-rich-text,.articleDetail-content','h1'],
 ['sina.com.cn','新浪','#artibody,.article','h1'],
 ['github.com','GitHub','#readme .markdown-body,article.markdown-body,.comment-body.markdown-body,.markdown-body,.react-code-lines,.blob-wrapper','.gh-header-title,.markdown-title,article h1'],
 ['wikipedia.org','维基百科','#mw-content-text .mw-parser-output','#firstHeading'],
 ['medium.com','Medium','article','h1'],
 ['substack.com','Substack','.available-content,.body.markup','h1'],
 ['notion.site','Notion','.notion-page-content','.notion-page-block'],
 ['yuque.com','语雀','.lake-content,.ne-doc-major','h1'],
 ['developer.mozilla.org','MDN','#content,main article','h1'],
 ['linux.do','LINUX DO','.topic-post .cooked,.cooked','#topic-title h1,h1'],
 ['x.com','X','.tweet-text,[data-testid=tweetText],[data-testid=twitterArticleReadView],[data-testid=longformRichTextComponent]','[data-testid="twitter-article-title"],h1'],
 ['twitter.com','X','.tweet-text,[data-testid=tweetText],[data-testid=twitterArticleReadView],[data-testid=longformRichTextComponent]','[data-testid="twitter-article-title"],h1'],
 ['feishu.cn','飞书','.docx-wrapper,.page-block-children,main','h1'],
 ['larkoffice.com','飞书','.docx-wrapper,.page-block-children,main','h1'],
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
let xPosts=null,xhsTags=[]
const xQuoteOf=art=>Array.from(art.querySelectorAll('[role="link"],[data-testid="quoteTweet"]')).find(el=>{
 if(el.matches('a,[data-testid="tweet-text-show-more-link"]')||el.closest('[data-testid="User-Name"],[data-testid="card.wrapper"],[data-testid="tweetPhoto"],[data-testid="videoComponent"],[data-testid="tweetText"],[role="group"]'))return false
 if(el.querySelector('[data-testid="card.wrapper"]'))return false
 return !!(el.querySelector('[data-testid="tweetText"],.tweet-text')||el.innerText.trim())
})
const xTextOf=(art,qNode)=>Array.from(art.querySelectorAll('[data-testid="tweetText"],.tweet-text')).find(el=>!qNode||!qNode.contains(el))
const xPhotosOf=(art,qNode)=>Array.from(art.querySelectorAll('[data-testid="tweetPhoto"] img')).filter(img=>!qNode||!qNode.contains(img))
const xAuthorOf=(art,qNode)=>{
 const bad=/^(?:i|home|explore|search|notifications|messages|settings|compose|intent|hashtag)$/i
 for(const a of art.querySelectorAll('[data-testid="User-Name"] a[href^="/"]')){
  if(qNode&&qNode.contains(a))continue
  const m=(a.getAttribute('href')||'').match(/^\/([A-Za-z0-9_]+)(?:[/?#]|$)/)
  if(m&&!bad.test(m[1]))return m[1].toLowerCase()
 }
 for(const a of art.querySelectorAll('a[href*="/status/"]')){
  if((qNode&&qNode.contains(a))||a.closest('[data-testid="tweetText"],blockquote'))continue
  const m=(a.getAttribute('href')||'').match(/^(?:https?:\/\/[^/]+)?\/([A-Za-z0-9_]+)\/status\//)
  if(m&&!bad.test(m[1]))return m[1].toLowerCase()
 }
 return ''
}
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
 }else if((site==='x.com'||site==='twitter.com')&&/\/status\//.test(wanted)){
   const id=wanted.match(/\/status\/(\d+)/)
   const post=id&&matches('article').find(el=>byId(el,id[1],'status'))
   const findVis=(root,sel)=>Array.from(root.querySelectorAll(sel)).find(el=>el.getClientRects().length)
   const longform=(post&&(findVis(post,'[data-testid="twitterArticleReadView"]')||findVis(post,'[data-testid="longformRichTextComponent"]')))||
     matches('[data-testid="twitterArticleReadView"]')[0]||matches('[data-testid="longformRichTextComponent"]')[0]
   if(longform){
     target=longform;strategy='X 文章';locked=true
   }else{
     if(!post)return blocked('未找到该条帖子')
     const qNode=xQuoteOf(post)
     if(autoExpand){
       const more=Array.from(post.querySelectorAll('[data-testid="tweet-text-show-more-link"],button,[role=button],span')).find(e=>
         e.getClientRects().length&&(!qNode||!qNode.contains(e))&&
         (e.matches('[data-testid="tweet-text-show-more-link"]')||/^(Show more|显示更多)$/i.test(e.textContent.trim()))
       )
       if(more){
         if(!more.hasAttribute('data-leaf-requested')){
           more.setAttribute('data-leaf-requested','1')
           more.click()
         }
         return {blocked:'正文尚未展开'}
       }
     }
     const mainText=xTextOf(post,qNode),mainPhotos=xPhotosOf(post,qNode)
     if(!mainText&&!mainPhotos.length&&!qNode)return blocked('帖子尚未加载')
     target=mainText||post.querySelector('[data-testid="tweetPhoto"]')||qNode||post
     xPosts=[post]
     const author=xAuthorOf(post,qNode)||((wanted.match(/^\/([A-Za-z0-9_]+)\/status\//)||[])[1]||'').toLowerCase()
     if(author){
       const stopHeading=Array.from(document.querySelectorAll('h1,h2,h3,h4,[role=heading],span,div')).find(el=>
         el.getClientRects().length&&!post.contains(el)&&!el.closest('article')&&
         (post.compareDocumentPosition(el)&Node.DOCUMENT_POSITION_FOLLOWING)&&
         /^(?:Discover more|更多推荐)$/i.test((el.textContent||'').trim())
       )
       const arts=matches('article'),start=arts.indexOf(post)
       for(let i=start+1;start>=0&&i<arts.length&&xPosts.length<30;i++){
         const art=arts[i]
         if(stopHeading&&(stopHeading.compareDocumentPosition(art)&Node.DOCUMENT_POSITION_FOLLOWING))break
         const aq=xQuoteOf(art),ah=xAuthorOf(art,aq)
         if(!ah||ah!==author)break
         xPosts.push(art)
       }
     }
     strategy='指定帖子';locked=true
   }
 }else if(site==='xiaohongshu.com'){
   const desc=q('#detail-desc,.note-content .desc,.note-content,.note-detail .desc')
   const hasDesc=!!(desc&&desc.innerText.trim())
   const bodyText=document.body.innerText||''
   const deadWall=/当前内容仅支持在小红书\s*APP\s*内查看|你访问的页面不见了|当前笔记暂时无法浏览|笔记不见了/i.test(bodyText)
   const appWall=/打开\s*APP\s*查看/i.test(bodyText)
   if((deadWall&&(!hasDesc||desc.innerText.trim().length<80))||(appWall&&!q('#detail-desc,.note-content'))){
     return blocked('仅支持在小红书 APP 查看或已删除')
   }
   if(/\/(discovery\/item|explore)\//.test(path)){
     target=desc
     const xhsImgs=Array.from(document.querySelectorAll('.swiper-slide:not(.swiper-slide-duplicate) img,.note-slider-img,.media-container img,.note-slider img')).filter(img=>!img.closest('.swiper-slide-duplicate'))
     galleries.push(...xhsImgs)
     xhsTags=Array.from(document.querySelectorAll('.tag,#hash-tag')).filter(el=>el.getClientRects().length&&(!target||!target.contains(el))&&el.textContent.trim())
     if(!target&&galleries.length)target=q('.media-container,.swiper-wrapper')
     if(!target)return blocked('未找到笔记正文')
     strategy='笔记与已加载图集';locked=true
   }
 }else if(site==='mp.weixin.qq.com'){
   galleries.push(...document.querySelectorAll('#img_list img,.swiper_item img'))
   if(!q('#js_content,.rich_media_content')&&galleries.length){
     target=q('#js_image_desc,.share_notice,#img_list,.swiper_item')
     if(target){strategy='微信图文';locked=true}
   }
 }else if(site==='bilibili.com'){
   galleries.push(...document.querySelectorAll('.opus-module-album img'))
   if(!q('.opus-module-content,.bili-rich-text,.article-content,#read-article-holder')&&galleries.length){
     target=q('.opus-module-album')
     if(target){strategy='B站动态';locked=true}
   }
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
const genericNoise='#comments,.comments,.comment-list,.related-posts,.related,.recommend,.share,.social-share,.breadcrumb,.toc,.table-of-contents,.sidebar,[role="complementary"]'
if(!locked&&(!target||(!manual&&target.innerText.trim().length<10&&!target.querySelector('img,math')))){
 strategy='通用提取'
 const candidates=new Set(matches('.vp-doc,.theme-default-content,.markdown-section,.post-body,.article-content,.rich-content,.docusaurus-content,article,main,[role=main],[itemprop=articleBody],.article-body,.entry-content,.post-content,.markdown-body,.prose,#content,.content'))
 const score=new Map()
 for(const p of matches('p,pre,h2,h3').slice(0,4000)){
    if(p.closest('aside,nav,footer,form,header,'+genericNoise))continue
    let n=p.parentElement
    const points=Math.min((p.textContent||'').trim().length,500)
    for(let i=0;n&&i<4;i++,n=n.parentElement){
      candidates.add(n);score.set(n,(score.get(n)||0)+points/(1+i*.14))
    }
 }
 let best=0
 for(const el of candidates){
    if(el===document.documentElement||el.closest('aside,nav,footer,form,'+genericNoise))continue
    const n=(score.get(el)||Math.min(el.textContent.length,100))*(el.matches('.vp-doc,.theme-default-content,.markdown-section,.post-body,.article-content,.rich-content,.docusaurus-content,article,[itemprop=articleBody],.article-body,.entry-content,.post-content,.markdown-body,.prose')?1.6:1)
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

const badImg=u=>!u||/^(?:blob:|data:|javascript:|about:)/i.test(u)||/\/50\/null_|(?:^|[/_-])null_(?:720w|r|b|hd|l|s|xs|m|xl)\b|\/null\.(?:jpg|jpeg|png|webp|gif)(?:[?#]|$)/i.test(u)
const bestSrcset=n=>((n.dataset&&n.dataset.srcset)||n.getAttribute('srcset')||'').split(',').map(s=>s.trim().split(/\s+/)).filter(p=>p[0]&&!badImg(p[0])).sort((a,b)=>(parseFloat(b[1])||0)-(parseFloat(a[1])||0)).map(p=>p[0])[0]
function addImg(n,parent,onlyNew){
 if((n.naturalWidth===1&&n.naturalHeight===1)||(n.width===1&&n.height===1)||(n.getAttribute('width')==='1'&&n.getAttribute('height')==='1'))return
 const d=n.dataset||{}
 const src=[d.original,d.actualsrc,d.actualSrc,d.highResSrc,d.src,d.originalSrc,d.lazySrc,d.lazy,d.url,d.realSrc,d.backupSrc,bestSrcset(n),n.currentSrc,n.getAttribute('src'),n.src].find(x=>!badImg(x))
 if(!src)return
 try{
  const url=new URL(src,location.href)
  if(url.protocol!=='https:'||badImg(url.href))return
  let index=images.indexOf(url.href)
  if(index>=0&&onlyNew)return
  if(index<0){index=images.length;images.push(url.href)}
  const a=document.createElement('img')
  a.setAttribute('src','i'+index)
  a.alt=n.alt||'图片未保存'
  parent.appendChild(a)
 }catch(e){}
}

function clean(n,parent){
 if(n.nodeType===3){parent.appendChild(document.createTextNode(n.data));return}
 if(n.nodeType!==1)return
 const t=n.localName
 if(site==='zhihu.com'&&locked&&n!==target&&n.matches(zhNoise)&&!n.matches('.UserLink'))return
 if(strategy==='通用提取'&&n!==target&&n.matches(genericNoise))return
 if(site==='xiaohongshu.com'&&n.matches('.swiper-slide-duplicate'))return
 if(equation(n,parent))return
 if(t==='noscript'){
  const raw=n.textContent||''
  if(/<img\b/i.test(raw)){
   const doc=new DOMParser().parseFromString(raw,'text/html')
   for(const img of doc.querySelectorAll('img'))addImg(img,parent,true)
  }
  return
 }
 if(['footer','aside'].includes(t)&&!n.matches('.footnotes,.footnote,[role=doc-endnotes],.references')&&!n.querySelector('.footnotes,.footnote,[role=doc-endnotes],.references'))return
 if(['script','style','form','button','iframe','video','audio','svg','canvas','input','header','nav','template','select','textarea','object','embed','link','meta'].includes(t)||n.matches('[hidden],.comments,.comment-list,.ads,.share-buttons,.mw-editsection,.toc,.ContentItem-actions,.RichContent-actions,.Reward,.Post-Author,.RichText-LinkCard,.advertisement'))return
 if(n.matches('.code-snippet__fix')&&n.querySelector('code')){
    const pre=document.createElement('pre'),code=document.createElement('code')
    code.textContent=Array.from(n.querySelectorAll('code')).map(c=>c.textContent).join('\n')
    pre.appendChild(code);parent.appendChild(pre);return
 }
 if(n.tagName==='IMG'){addImg(n,parent,false);return}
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
if(xPosts){
 for(let i=0;i<xPosts.length;i++){
  const art=xPosts[i]
  if(i>0)out.appendChild(document.createElement('hr'))
  const qNode=xQuoteOf(art),txt=xTextOf(art,qNode),photos=xPhotosOf(art,qNode)
  if(txt){
   const wrap=document.createElement(txt.querySelector('p,div,ul,ol,pre,blockquote')?'div':'p')
   for(const c of txt.childNodes)clean(c,wrap)
   if(wrap.childNodes.length)out.appendChild(wrap)
  }
  for(const img of photos){
   if(txt&&txt.contains(img))continue
   const count=images.length,box=document.createElement('figure')
   clean(img,box);if(images.length>count)out.appendChild(box)
  }
  if(qNode){
   const bq=document.createElement('blockquote')
   const qTxt=qNode.querySelector('[data-testid="tweetText"],.tweet-text')
   if(qTxt){
    const qUser=qNode.querySelector('[data-testid="User-Name"]')
    if(qUser&&qUser.innerText.trim()){
     const h=document.createElement('p'),b=document.createElement('strong')
     b.textContent=qUser.innerText.trim().replace(/\s+/g,' ')
     h.appendChild(b);bq.appendChild(h)
    }
    const qp=document.createElement('p')
    for(const c of qTxt.childNodes)clean(c,qp)
    if(qp.childNodes.length)bq.appendChild(qp)
    for(const img of qNode.querySelectorAll('[data-testid="tweetPhoto"] img')){
     if(qTxt.contains(img))continue
     const count=images.length,box=document.createElement('figure')
     clean(img,box);if(images.length>count)bq.appendChild(box)
    }
   }else{
    for(const c of qNode.childNodes)clean(c,bq)
   }
   if(bq.textContent.trim()||bq.querySelector('img'))out.appendChild(bq)
  }
 }
}else{
 for(const img of galleries){
  if(img.tagName!=='IMG'||target.contains(img))continue
  const count=images.length,box=document.createElement('figure')
  clean(img,box);if(images.length>count)out.appendChild(box)
 }
 if(target.matches('table')||manual&&target.matches('p,pre,table,blockquote,ul,ol'))clean(target,out)
 else for(const n of target.childNodes)clean(n,out)
 if(xhsTags.length){
  const tags=[...new Set(xhsTags.map(e=>e.textContent.trim()))]
  const p=document.createElement('p');p.textContent=tags.join(' ');out.appendChild(p)
 }
}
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
const pad2=n=>String(n).padStart(2,'0')
function fmtDate(raw){
 if(raw==null)return ''
 const s=String(raw).trim()
 if(!s)return ''
 if(/^\d{10}$/.test(s)||/^\d{13}$/.test(s)){
  const ms=/^\d{10}$/.test(s)?Number(s)*1000:Number(s)
  if(ms>=Date.UTC(1995,0,1)&&ms<=Date.now()+86400000*2)return new Date(ms+8*3600000).toISOString().slice(0,10)
  return ''
 }
 const iso=s.match(/^(\d{4})-(\d{2})-(\d{2})T\d{2}:\d{2}(?::\d{2})?(?:\.\d+)?(?:Z|[+-]\d{2}:?\d{2})$/)
 if(iso){
  const ms=Date.parse(s)
  if(!Number.isNaN(ms)&&ms>=Date.UTC(1995,0,1)&&ms<=Date.now()+86400000*2)return new Date(ms+8*3600000).toISOString().slice(0,10)
 }
 const m=s.match(/(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?/)
 if(!m)return ''
 const y=+m[1],mo=+m[2],da=+m[3]
 if(y<1995||y>2099||mo<1||mo>12||da<1||da>31)return ''
 const check=new Date(Date.UTC(y,mo-1,da))
 if(check.getUTCFullYear()!==y||check.getUTCMonth()+1!==mo||check.getUTCDate()!==da)return ''
 return y+'-'+pad2(mo)+'-'+pad2(da)
}
function extractOrigDate(){
 let edited='',published=''
 const dateRoot=(site==='zhihu.com'&&locked&&(answerScope||target.closest('.AnswerItem,.AnswerCard,.QuestionAnswer-content,[data-answer-id],.PinItem,.Post-Main,.Post-content,article')))
  ||(xPosts&&xPosts[0])||target.closest('article,main')||document
 const multiZh=site==='zhihu.com'&&!!answerScope
 const skipSel='.Comments-container,.CommentList,[class*="CommentItem"],#comments,.comments,.related,.Recommendations,.RelatedReadings,aside,nav'
 const editRe=/(?:最后)?(?:编辑|修改|更新)(?:于|时间)?\s*[:：]?\s*(\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?)/
 const pubRe=/(?:发布|发表|创建|写|创作)(?:于|时间)?\s*[:：]?\s*(\d{4}[-/.年]\d{1,2}[-/.月]\d{1,2}日?)/
 const scanNode=el=>{
  if(!el||el.closest(skipSel))return
  const texts=[el.getAttribute('data-tooltip'),el.getAttribute('title'),el.getAttribute('content'),el.getAttribute('datetime'),el.textContent].filter(Boolean)
  for(const t of texts){
   if(t.length>240)continue
   if(!edited){const em=t.match(editRe);if(em)edited=fmtDate(em[1])}
   if(!published){const pm=t.match(pubRe);if(pm)published=fmtDate(pm[1])}
  }
 }
 for(const el of dateRoot.querySelectorAll('.ContentItem-time,.ContentItem-time span,.ContentItem-time a,.Post-Time,time,relative-time,[data-tooltip],[class*="time"],[class*="date"],.edit-time,.update-time,meta[itemprop]')){
  scanNode(el)
  if(!edited&&el.matches('meta[itemprop="dateModified"]'))edited=fmtDate(el.content)
  if(!published&&el.matches('meta[itemprop="datePublished"],meta[itemprop="dateCreated"]'))published=fmtDate(el.content)
  if(!published&&el.matches('time[datetime],relative-time[datetime]')&&!el.closest(skipSel))published=fmtDate(el.getAttribute('datetime'))
  if(edited&&published)break
 }
 if(!published&&site==='mp.weixin.qq.com'){
  const pt=q('#publish_time');if(pt)published=fmtDate(pt.textContent)
  if(!published){
   for(const sc of document.querySelectorAll('script:not([src])')){
    const m=(sc.textContent||'').match(/\bvar\s+ct\s*=\s*["']?(\d{10})["']?/)
    if(m){published=fmtDate(m[1]);break}
   }
  }
 }
 if(!published&&site==='xiaohongshu.com'){
  const dn=q('.bottom-container .date,.note-content .date,.date')
  if(dn){scanNode(dn);if(!published&&!edited)published=fmtDate(dn.textContent)}
 }
 if(!published&&site==='bilibili.com'){
  const bn=q('.opus-module-author__pub__text,.publish-text,.article-read-info')
  if(bn)published=fmtDate(bn.textContent)
 }
 if(!published&&site==='36kr.com'){
  const kr=q('.item-time,.article-time,.kr-article-time')
  if(kr)published=fmtDate(kr.textContent)
 }
 if(!published&&site==='douban.com'){
  const db=q('.create-time,.pubtime')
  if(db)published=fmtDate(db.textContent)
 }
 if(!multiZh){
  let rawMod='',rawPub=''
  if(!edited){
   for(const sel of ['meta[property="article:modified_time"]','meta[property="og:updated_time"]','meta[name="lastmod"]','meta[itemprop="dateModified"]']){
    const m=q(sel);if(m&&m.content){rawMod=m.content.trim();edited=fmtDate(rawMod);if(edited)break}
   }
  }
  if(!published&&site!=='36kr.com'){
   for(const sel of ['meta[property="article:published_time"]','meta[name="publishdate"]','meta[name="pubdate"]','meta[itemprop="datePublished"]','meta[name="DC.date.issued"]','meta[name="parsely-pub-date"]']){
    const m=q(sel);if(m&&m.content){rawPub=m.content.trim();published=fmtDate(rawPub);if(published)break}
   }
  }
  if(rawMod&&rawPub&&rawMod===rawPub)edited=''
  if(!edited||!published){
   for(const sc of document.querySelectorAll('script[type="application/ld+json"]')){
    try{
     const walk=node=>{
      if(!node||typeof node!=='object')return
      if(Array.isArray(node)){node.forEach(walk);return}
      const dm=node.dateModified?String(node.dateModified).trim():''
      const dp=(node.datePublished||node.dateCreated)?String(node.datePublished||node.dateCreated).trim():''
      if(!published&&dp)published=fmtDate(dp)
      if(!edited&&dm&&dm!==dp)edited=fmtDate(dm)
      if(node['@graph'])walk(node['@graph'])
     }
     walk(JSON.parse(sc.textContent||''))
    }catch(e){}
    if(edited&&published)break
   }
  }
  if(!published){
   for(const sel of ['#post-date','.post-date','.publish-time','.article-time','.item-time','.create-time','.bar-content .time','time[datetime]']){
    const el=q(sel)
    if(el&&!el.closest(skipSel)){published=fmtDate(el.getAttribute('datetime')||el.textContent);if(published)break}
   }
  }
 }
 return {edited,published}
}
const origDate=extractOrigDate()
const meta={}
if(origDate.edited)meta.edited=origDate.edited
if(origDate.published)meta.published=origDate.published
if(site==='zhihu.com'&&locked){
 if(!out.textContent.trim()&&!images.length)return blocked('正文仍为空')
 meta.zhBodyVersion=2
 meta.zhStrong=zhStrong
 if(repairCheck)meta.zhBios=zhBios
}
return Object.assign(meta,{title,source,strategy,warning,preview:out.textContent.trim().replace(/\s+/g,' ').slice(0,120),html:out.innerHTML,images,length:out.textContent.trim().length})
})()
