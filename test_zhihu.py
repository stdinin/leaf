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
 folder_card='<main><div class="List-item"><a href="/collection/101">Inbox</a> 12 条内容</div></main>'
 info='<script id="js-initialData" type="application/json">{"initialState":{"entities":{"favlists":{"101":{"id":"101","item_count":12,"updated_time":1700000000}}}}}</script>'
 stamp=read('/collections/mine',folder_card+info)['rows'][0]
 assert stamp[3]=='1700000000000-12',stamp
 for bad in [info.replace('12,','11,'),info.replace('1700000000','null'),info.replace('"id":"101"','"id":"102"'),'{']:
  assert len(read('/collections/mine',folder_card+bad)['rows'][0])<4
 assert p.evaluate(js.replace("mode='read'","mode='scroll'"))
 print('PASS exact folder revisions, inconsistent count, missing update, mismatched ID, scroll')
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

 # #js-initialData parsing: collection timestamps only, ignore publish dates, preserve page order.
 initial_data='''{
  "initialState":{
   "entities":{
    "articles":{
     "201":{"id":201,"type":"article","url":"https://zhuanlan.zhihu.com/p/201","created":1705000000,"updated_time":1706000000}
    },
    "favlists":{
     "123":{
      "id":"123","created_time":1600000000,"updated_time":1709000000,
      "items":[
       {"type":"favlist_item","created":1701000000,"content":{"type":"article","id":201,"created_time":1610000000,"updated_time":1620000000}},
       {"type":"favlist_item","created":1701500000,"content":{"type":"article","id":209,"created_time":1610000000,"updated_time":1620000000}},
       {"content":{"type":"article","id":202,"created":1702000000,"updated_time":1702500000}},
       {"type":"favlist_item","created":946684800,"content":{"type":"article","id":206}}
      ]
     },
     "999":{
      "items":[{"type":"favlist_item","created":1719999999,"content":{"type":"article","id":202}}]
     }
    },
    "favlistItems":{
     "i1":{"updated_time":1702000000,"content":{"type":"answer","id":"42","url":"https://api.zhihu.com/answers/42","question":{"id":2},"created_time":1600000000,"updated_time":1605000000}},
     "i2":{"type":"article","id":203,"url":"https://zhuanlan.zhihu.com/p/203","created":1708000000,"updated_time":1708500000},
     "i3":{"type":"article","id":204,"url":"https://zhuanlan.zhihu.com/p/204","created":1600000000,"collected_time":1703000000},
     "i4":{"url":"https://zhuanlan.zhihu.com/p/205","collectedAt":"2023-12-01T10:00:00+08:00"},
     "i5":{"url":"https://zhuanlan.zhihu.com/p/207","collected_time":1700000000},
     "i6":{"url":"https://zhuanlan.zhihu.com/p/208","collected_time":4102444800}
    }
   }
  }
 }'''
 page.evaluate("html=>document.body.innerHTML=html", f"""
 <script id="js-initialData" type="text/json">{initial_data}</script>
 <main>
   <div class="CollectionItem"><a href="https://zhuanlan.zhihu.com/p/201">第一篇</a></div>
   <div class="CollectionItem"><a href="https://zhuanlan.zhihu.com/p/209">包装收藏时间</a></div>
   <div class="CollectionItem"><a href="/question/2/answer/42">第二篇回答</a></div>
   <div class="CollectionItem"><a href="https://zhuanlan.zhihu.com/p/202">包装无收藏时间</a></div>
   <div class="CollectionItem"><a href="https://zhuanlan.zhihu.com/p/203">仅文章发布时间</a></div>
   <div class="CollectionItem" data-collected-at="1690000000"><a href="https://zhuanlan.zhihu.com/p/204">初态更新优先</a></div>
   <div class="CollectionItem"><a href="https://zhuanlan.zhihu.com/p/205">ISO收藏时间</a></div>
   <div class="CollectionItem"><a href="https://zhuanlan.zhihu.com/p/206">早于2010</a></div>
   <div class="CollectionItem" data-collected-at="1705000000"><a href="https://zhuanlan.zhihu.com/p/207">DOM更新优先</a></div>
   <div class="CollectionItem"><a href="https://zhuanlan.zhihu.com/p/208">未来无效时间</a></div>
   <div class="CollectionItem" data-collected-at="1704000000"><a href="https://zhuanlan.zhihu.com/p/201">重复项不应改序</a></div>
 </main>
 """)
 init_res=page.evaluate(js)
 init_rows=init_res["rows"]
 orig_dates=init_res["origDates"]
 assert orig_dates["https://zhuanlan.zhihu.com/p/201"]==["2024-01-23","2021-01-07"],orig_dates
 assert orig_dates["https://www.zhihu.com/question/2/answer/42"]==["2020-11-10","2020-09-13"],orig_dates
 assert orig_dates["https://zhuanlan.zhihu.com/p/204"]==["","2020-09-13"],orig_dates
 expected_urls=[
  "https://zhuanlan.zhihu.com/p/201",
  "https://zhuanlan.zhihu.com/p/209",
  "https://www.zhihu.com/question/2/answer/42",
  "https://zhuanlan.zhihu.com/p/202",
  "https://zhuanlan.zhihu.com/p/203",
  "https://zhuanlan.zhihu.com/p/204",
  "https://zhuanlan.zhihu.com/p/205",
  "https://zhuanlan.zhihu.com/p/206",
  "https://zhuanlan.zhihu.com/p/207",
  "https://zhuanlan.zhihu.com/p/208",
 ]
 assert [r[0] for r in init_rows]==expected_urls,init_rows
 assert init_rows[0][1:]==["第一篇",1704000000000,False],init_rows[0]
 assert init_rows[1][2:]==[1701500000000,False],init_rows[1]
 assert init_rows[2][2:]==[1702000000000,False],init_rows[2]
 assert init_rows[3]==["https://zhuanlan.zhihu.com/p/202","包装无收藏时间"],init_rows[3]
 assert init_rows[4]==["https://zhuanlan.zhihu.com/p/203","仅文章发布时间"],init_rows[4]
 assert init_rows[5][2:]==[1703000000000,False],init_rows[5]
 assert init_rows[6][2:]==[1701396000000,False],init_rows[6]
 assert init_rows[7]==["https://zhuanlan.zhihu.com/p/206","早于2010"],init_rows[7]
 assert init_rows[8][2:]==[1705000000000,False],init_rows[8]
 assert init_rows[9]==["https://zhuanlan.zhihu.com/p/208","未来无效时间"],init_rows[9]

 # Malformed #js-initialData must never break DOM scanning.
 page.evaluate("html=>document.body.innerHTML=html", """
 <script id="js-initialData" type="text/json">{bad json</script>
 <main>
   <div class="CollectionItem" data-collected-at="1701000000"><a href="https://zhuanlan.zhihu.com/p/301">正常</a></div>
 </main>
 """)
 broken_rows=page.evaluate(js)["rows"]
 assert broken_rows==[["https://zhuanlan.zhihu.com/p/301","正常",1701000000000,False]],broken_rows
 print("PASS js-initialData collection dates, publish-date exclusion, malformed JSON safety and strict page order")
 browser.close()
