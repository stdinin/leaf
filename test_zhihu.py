"""Offline fixtures for collection discovery, pagination and exclusions."""
from pathlib import Path
from playwright.sync_api import sync_playwright
import os
js=Path("assets/zhihu.js").read_text()
with sync_playwright() as play:
 b=play.chromium.launch(executable_path=os.environ["CHROMIUM"],args=['--no-sandbox'])
 p=b.new_page()
 p.route("**/*",lambda r:r.fulfill(status=200,content_type="text/html",body="<meta charset=utf-8><body></body>"))
 p.goto('https://www.zhihu.com/collections/mine')
 def read(path,html):
  p.evaluate("a=>{history.replaceState(null,'',a[0]); document.body.innerHTML=a[1]}",[path,html])
  return p.evaluate(js)
 home=read('/collections/mine','''<main><h2><a href="/collection/101">第一</a></h2>
 <div class="List"><a href="/collection/101?x=1">第一</a><a href="/collection/205">第二</a>
 <a href="https://www.zhihu.com.invalid/collection/666">无关</a></div>
 <aside><h2><a href="/collection/3">推荐</a></h2></aside></main>''')
 assert len(home['rows'])==2,home
 f=read('/collection/101','''<div class="CollectionPage-mainColumn"><h1>标题</h1>
 <div class="ContentItem AnswerItem" data-zop='{"type":"answer","itemId":1987654321098765432}'><h2><a href="/question/1">回答</a></h2></div>
 <div class="List-item"><h2><a href="/question/1/answer/1987654321098765432?abc">回答</a></h2><div class="RichText"><a href="/pin/6">引用</a></div></div>
 <div class="List-item"><a href="/tardis/zm/art/233">文章</a><a href="https://zhuanlan.zhihu.com/p/233">文章</a></div>
 <div class="List-item"><a href="/pin/999">想法</a></div><div class="List-item"><a href="/question/633">问题</a></div>
 <div class="Pagination"><button onclick="this.disabled=true">下一页</button></div></div>''')
 assert f['next'] and [r[0] for r in f['rows']]==['https://www.zhihu.com/question/1/answer/1987654321098765432','https://zhuanlan.zhihu.com/p/233','https://www.zhihu.com/pin/999','https://www.zhihu.com/question/633'],f
 assert p.evaluate(js.replace("mode='read'","mode='next'"))
 assert not p.evaluate(js)['next']
 assert read('/collection/102','还没有收藏')['empty']
 for path,html in [('/signin',''),('/collection/5','<div class="SignFlow">登录</div>'),('/collections/mine','请完成安全验证'),('/collections/following','<a href="/collection/11">关注的收藏</a>'),('/explore','')]:
  assert read(path,html).get('blocked')
 print('PASS folders, canonical links, long IDs, pagination, duplicate links, exclusions, empty, auth walls')
 b.close()

# Only the timestamp attached to a collection entry can become its saved date.
with sync_playwright() as play:
 browser=play.chromium.launch(executable_path=os.environ["CHROMIUM"],args=['--no-sandbox'])
 page=browser.new_page()
 page.route("**/*",lambda r:r.fulfill(status=200,content_type="text/html",body="<meta charset=utf-8><body></body>"))
 page.goto("https://www.zhihu.com/collection/123")
 page.evaluate("html=>document.body.innerHTML=html", """
 <main>
   <div class="CollectionItem" data-collected-at="1690000000">
     <a href="/question/2/answer/42">回答</a>
     <time datetime="2021-09-08T09:00:00+08:00">发布于 2021-09-08</time>
   </div>
   <div class="CollectionItem">
     <a href="https://zhuanlan.zhihu.com/p/12">文章</a>
     <span>收藏于 <time datetime="2023-07-25T11:32:00+08:00">2023年7月25日</time></span>
   </div>
   <div class="CollectionItem">
     <a href="https://zhuanlan.zhihu.com/p/13">仅有发布日期</a>
     <time datetime="2024-02-05">发布于 2024-02-05</time>
     <div class="RichText"><time data-collected-at="1690000000">正文引用时间</time></div>
   </div>
   <div class="CollectionItem">
     <a href="https://zhuanlan.zhihu.com/p/14">只有收藏日期</a>
     <time class="CollectionItem-date">收藏于 2023年7月26日</time>
   </div>
   <div class="CollectionItem" data-collected-at="2023-02-31">
     <a href="https://zhuanlan.zhihu.com/p/15">无效日期</a>
   </div>
 </main>
 """)
 rows=page.evaluate(js)["rows"]
 assert rows[0][2:]==[1690000000000,False],rows
 assert rows[1][2:]==[1690255920000,False],rows
 assert rows[2]==["https://zhuanlan.zhihu.com/p/13","仅有发布日期"],rows
 assert rows[3][2:]==[1690300800000,True],rows
 assert rows[4]==["https://zhuanlan.zhihu.com/p/15","无效日期"],rows
 print("PASS collection time, China timezone, date precision, unrelated publication and malformed date")
 browser.close()
