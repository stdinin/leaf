"""Synthetic fixture variants, not a live platform benchmark."""
from pathlib import Path
from playwright.sync_api import sync_playwright
import os
src=Path('assets/extract.js').read_text()
with sync_playwright() as pl:
 browser=pl.chromium.launch(executable_path=os.environ['CHROMIUM'],args=['--no-sandbox'])
 p=browser.new_page(viewport={'width':390,'height':750})
 p.route('**/*',lambda r:r.fulfill(status=200,content_type='text/html',body='<meta charset="utf-8">') if r.request.resource_type=='document' else r.abort())
 p.goto('https://mp.weixin.qq.com/s/a')
 def load(s,mode=0):
    p.evaluate('s=>document.body.innerHTML=s',s)
    return p.evaluate(src.replace('const method=0','const method='+str(mode)))
 d=load('<h1 id="activity-name">示例</h1><main id="js_content"><section><p style="text-indent:2em">文章正文<span style="color: #f23">红色文字</span>，测试完整加载。</p><img src="data:x" data-srcset="https://example.test/s.png 240w, https://example.test/l.png 768w"></section></main><button>展开全文</button>')
 assert '尚未展开' in d['warning'] and d['images']==['https://example.test/l.png'] and '--ink' in d['html'] and 'data-indent' in d['html'],d
 d=load('<article><p>请先登录，完成验证后继续阅读。</p></article>')
 assert '验证提示' in d['warning']
 d=load('<p>这是主要内容。</p><div id="js_content">仅站点规则选中的内容</div><p>这是其他有用的内容。</p>',2)
 assert '其他有用的内容' in d['html']
 d=load('<article><p>这是较长的真正文章正文，用于验证通用提取。</p></article><div id="js_content">忽略的短语</div>',1)
 assert '真正文章正文' in d['html']
 def load_at(url,s,auto_expand=False):
    p.goto(url)
    p.evaluate('s=>document.body.innerHTML=s',s)
    code=src.replace('const autoExpand=false','const autoExpand=true') if auto_expand else src
    return p.evaluate(code)
 # X / Twitter: X Articles (inside and alongside), Show more expand, same-author Thread, Quote Tweet
 xa=load_at('https://x.com/alice/status/101','''<article><a href="/alice/status/101">1h</a>
   <div data-testid="twitterArticleReadView"><h1 data-testid="twitter-article-title">长文标题</h1>
   <div data-testid="longformRichTextComponent"><p>这是 X Articles 长文正文段落。</p></div></div></article>''')
 assert xa['title']=='长文标题' and 'X Articles 长文正文' in xa['html'] and 'blocked' not in xa,xa
 xa2=load_at('https://twitter.com/alice/status/102','''<article><a href="/alice/status/102">1h</a></article>
   <section data-testid="longformRichTextComponent"><p>位于帖子容器外侧的长文正文。</p></section>''')
 assert '外侧的长文正文' in xa2['html'] and 'blocked' not in xa2,xa2
 # Show more expand
 p.goto('https://x.com/alice/status/103')
 p.evaluate('''()=>{
   document.body.innerHTML=`<article><div data-testid="User-Name"><a href="/alice">@alice</a></div>
     <a href="/alice/status/103">1h</a><div data-testid="tweetText">折叠的前半段…</div>
     <button data-testid="tweet-text-show-more-link">Show more</button></article>`
   document.querySelector('[data-testid="tweet-text-show-more-link"]').addEventListener('click',e=>{
     document.querySelector('[data-testid="tweetText"]').textContent='展开后的完整长推文正文内容。'
     e.currentTarget.remove()
   })
 }''')
 x_exp=src.replace('const autoExpand=false','const autoExpand=true')
 r1=p.evaluate(x_exp)
 assert r1.get('blocked')=='正文尚未展开',r1
 r2=p.evaluate(x_exp)
 assert '展开后的完整长推文' in r2['html'] and 'blocked' not in r2,r2
 # Same-author Thread + Quote Tweet + stop on different author
 x_thread=load_at('https://x.com/alice/status/201','''
   <article><div data-testid="User-Name"><a href="/alice">@alice</a></div><a href="/alice/status/201">1m</a>
     <div data-testid="tweetText">串推第一条正文。</div>
     <div role="link"><div data-testid="User-Name"><span>Bob @bob</span></div><div data-testid="tweetText">被引用的原推文内容。</div></div>
   </article>
   <article><div data-testid="User-Name"><a href="/alice">@alice</a></div><a href="/alice/status/202">1m</a>
     <div data-testid="tweetText">串推第二条正文。</div>
     <div data-testid="tweetPhoto"><img src="https://pbs.twimg.com/media/t2.jpg"></div>
   </article>
   <article><div data-testid="User-Name"><a href="/charlie">@charlie</a></div><a href="/charlie/status/203">1m</a>
     <div data-testid="tweetText">其他用户的回复不应进入串推。</div>
   </article>
   <article><div data-testid="User-Name"><a href="/alice">@alice</a></div><a href="/alice/status/204">1m</a>
     <div data-testid="tweetText">插队之后的同作者回复也应停止。</div>
   </article>''')
 assert '串推第一条' in x_thread['html'] and '串推第二条' in x_thread['html'],x_thread
 assert '<blockquote>' in x_thread['html'] and '被引用的原推文' in x_thread['html'],x_thread
 assert x_thread['images']==['https://pbs.twimg.com/media/t2.jpg'],x_thread
 assert '其他用户的回复' not in x_thread['html'] and '插队之后' not in x_thread['html'],x_thread
 # Thread stops at Discover more / 更多推荐 heading
 x_disc=load_at('https://x.com/alice/status/301','''
   <article><a href="/alice/status/301">1m</a><div data-testid="tweetText">主贴内容。</div></article>
   <article><a href="/alice/status/302">1m</a><div data-testid="tweetText">续贴内容。</div></article>
   <div><h2>更多推荐</h2></div>
   <article><a href="/alice/status/303">1m</a><div data-testid="tweetText">推荐流内容不应收录。</div></article>''')
 assert '主贴内容' in x_disc['html'] and '续贴内容' in x_disc['html'] and '推荐流内容' not in x_disc['html'],x_disc
 # Xiaohongshu: app-only / deleted walls
 for wall_msg in ['当前内容仅支持在小红书 APP 内查看','你访问的页面不见了','当前笔记暂时无法浏览','笔记不见了','打开 APP 查看']:
    xb=load_at('https://www.xiaohongshu.com/explore/abc123',f'<div class="error-page">{wall_msg}</div>')
    assert '仅支持在小红书 APP 查看或已删除' in xb.get('blocked',''),(wall_msg,xb)
 # Xiaohongshu: carousel deduped in DOM order + title + desc + hashtags
 xhs=load_at('https://www.xiaohongshu.com/discovery/item/note99','''
   <div class="media-container"><div class="swiper-wrapper">
     <div class="swiper-slide swiper-slide-duplicate"><img src="https://sns-webpic.xhscdn.com/3.jpg"></div>
     <div class="swiper-slide"><img src="https://sns-webpic.xhscdn.com/1.jpg"></div>
     <div class="swiper-slide"><img src="https://sns-webpic.xhscdn.com/2.jpg"></div>
     <div class="swiper-slide"><img src="https://sns-webpic.xhscdn.com/3.jpg"></div>
     <div class="swiper-slide swiper-slide-duplicate"><img src="https://sns-webpic.xhscdn.com/1.jpg"></div>
   </div></div>
   <h1 id="detail-title">小红书攻略标题</h1>
   <div id="detail-desc">这是一篇完整的图文笔记正文说明内容。</div>
   <div class="tags"><a id="hash-tag">#旅行</a><a class="tag">#美食</a></div>''')
 assert xhs['title']=='小红书攻略标题' and xhs['images']==['https://sns-webpic.xhscdn.com/1.jpg','https://sns-webpic.xhscdn.com/2.jpg','https://sns-webpic.xhscdn.com/3.jpg'],xhs
 assert '图文笔记正文' in xhs['html'] and '#旅行' in xhs['html'] and '#美食' in xhs['html'],xhs
 print('PASS fold detection, login warning, srcset, color, indentation, fallback, full-page, X Articles/expand/thread/quote, Xiaohongshu carousel/walls')
 browser.close()
