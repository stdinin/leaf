"""Offline route tests. Pass a UTF-8 URL list, optional previous JS and optional observations JSON. No live page requests."""
from urllib.parse import urlsplit,unquote
from pathlib import Path
from collections import Counter,defaultdict
from playwright.sync_api import sync_playwright
import os,sys,csv,json,re
addresses=Path(sys.argv[1]).read_text(encoding='utf-8-sig').splitlines()
source=Path('assets/extract.js').read_text()
old=Path(sys.argv[2]).read_text() if len(sys.argv)>2 else None
observed=json.loads(Path(sys.argv[3]).read_text()) if len(sys.argv)>3 else {}
domains=defaultdict(list)
for i,a in enumerate(addresses,1):
 u=urlsplit(a)
 assert u.scheme in ['https','http'] and u.hostname
 domains[u.hostname].append((i,u))
rules={
'mp.weixin.qq.com':('微信公众号','id="js_content"','保留链接参数，检查图片及代码，验证后再存'),
'www.36kr.com':('36氪','class="kr-rich-text"','检测安全提示，加载正文后再保存'),
'mofan212.github.io':('Mofan','class="post-body"','保留章节、代码及脚注'),
'blog.csdn.net':('CSDN','id="content_views"','加载全文并核对代码、图片与公式'),
'leetcode.cn':('力扣讨论','class="markdown-content"','动态页面，核对代码与题目链接'),
'caifuhao.eastmoney.com':('东方财富','id="ContentBody"','核对图表与正文'),
'matrix67.com':('Matrix67','class="entry"','旧站需检查 HTTPS 与外链图片'),
'www.cnblogs.com':('博客园','id="cnblogs_post_body"','代码、公式和脚注，留意外链图片'),
'csguide.cn':('编程指北','class="theme-default-content"','排除侧栏，保留多级章节'),
'sspai.com':('少数派','class="ss__article__content"','登录或付费内容需已有访问权限'),
'm.wufazhuce.com':('ONE·一个','class="question-content"','原 HTTP 地址尝试升级到 HTTPS，站点不支持时不可打开'),
'www.coolapk.com':('酷安','class="feed-message"','关注跳转应用及图片是否加载完毕'),
'www.douban.com':('豆瓣小组','class="topic-content"','仅保存主帖，可能需要登录'),
}
def fixture(host,p,i):
 content='<h2>一级章节</h2><p>正文标记<strong>加粗内容</strong>，需要保留的长文本。<sup data-text="注解">1</sup><span data-tex="a^2"></span></p>'
 bad='<article><p>'+'无关内容'*90+'</p></article>'
 id=p.rstrip('/').split('/')[-1]
 guard=''
 if host.endswith('zhihu.com'):
  if '/answer/' in p or '/pin/' in p:
   pin='/pin/' in p
   name,risk=('知乎想法','定位想法编号并提取正文') if pin else ('知乎回答','按回答编号定位，未找到时停止智能保存')
   cls='PinItem' if pin else 'AnswerItem'
   kind='pin' if pin else 'answer'
   def card(num,text):
    attr=[f'data-id="{num}"',"""data-zop='{"itemId":"""+num+"""}'""",f'data-{kind}-id="{num}"',''][i%4]
    return f'<div class="{cls}" {attr}><meta itemprop="url" content="https://{host}/{kind}/{num}"><div class="RichText ztext">{text}</div></div>'
   guard=card(id+'0','邻近错误内容'*130)
   dom=guard+card(id,content)
  elif '/question/' in p:
   name,risk='知乎问题','只有问题链接，默认取问题描述，回答需手动选区'
   dom='<div class="AnswerItem"><div class="RichText">邻近错误内容</div></div><div class="QuestionHeader-detail">'+content+'</div>'
  else:
   name,risk='知乎专栏' if '/p/' in p else '知乎旧版专栏','定位独立专栏，留意登录与折叠'
   dom='<div class="Post-RichText">'+content+'</div>'
 elif host=='www.xiaohongshu.com':
  name,risk='小红书','保留分享参数，滑动加载图集，核对图片数量'
  dom='<div class="swiper-slide"><img data-src="https://cdn.invalid/a"></div><div id="detail-desc">'+content+'</div>'
 elif host=='linux.do':
  name,risk='LINUX DO','精确定位回复楼层，缺失时停止智能保存'
  guard='<div id="post_1"><div class="cooked">邻近错误内容</div></div>'
  dom=guard+f'<div id="post_{id}"><div class="cooked">{content}</div></div>'
 elif host=='x.com':
  name,risk='X 帖子','按状态编号提取，可能需要登录'
  guard='<article><a href="/user/status/1"></a><div data-testid="tweetText">邻近错误内容</div></article>'
  dom=guard+f'<article><a href="{p}"></a><div data-testid="tweetText">{content}</div></article>'
 elif host=='github.com':
  if '/tree/' in p:
   name,risk='GitHub 目录','只保存目录链接，不递归下载'
   dom='<main><table aria-label="Files"><tr><td><a href="/folder/readme">文件</a>'+content+'</td></tr></table></main>'
  else:
   name,risk='GitHub 文档','保留 Markdown 排版与代码'
   dom='<article class="markdown-body">'+content+'</article>'
 else:
  name,attr,risk=rules[host]
  if host=='mp.weixin.qq.com':content+='<pre class="code-snippet__fix"><code>first</code><code>second</code></pre>'
  dom=f'<section {attr}>{content}</section>'
 return name,risk,bad+dom,guard
def passes(n,name):
 if not n or not n.get('html'):return False
 h=n['html']
 return all(x in h for x in ['正文标记','<strong','data-note','a^2']) and all(x not in h for x in ['邻近错误内容','无关内容']) and (name!='小红书' or n['images']==['https://cdn.invalid/a']) and (name!='微信公众号' or 'first\nsecond' in h) and (name!='GitHub 目录' or '<table' in h and 'href=' in h)
seen={};results=[];negative=0
with sync_playwright() as pl:
 browser=pl.chromium.launch(executable_path=os.environ['CHROMIUM'],args=['--no-sandbox'])
 page=browser.new_page(viewport={'width':390,'height':790},service_workers='block')
 page.route('**/*',lambda r:r.fulfill(status=200,content_type='text/html',body='<meta charset="utf-8"><body></body>') if r.request.resource_type=='document' else r.abort())
 for host,items in domains.items():
  # New document for each group of 70 (Chromium history limit).
  for j,(i,u) in enumerate(items):
   if j%70==0:page.goto('https://'+host+'/')
   name,risk,dom,guard=fixture(host,u.path,i)
   page.evaluate('v=>{history.replaceState(null,"",v[0]);document.body.innerHTML=v[1]}',[addresses[i-1].replace('http://','https://'),dom])
   now=page.evaluate(source)
   assert passes(now,name),(i,name,str(now)[:180])
   previous=passes(page.evaluate(old),name) if old else None
   if guard:
    page.evaluate('s=>document.body.innerHTML=s',guard)
    assert page.evaluate(source).get('blocked'),i
    negative+=1
   clean=host+u.path
   dup=''
   if clean in seen:dup=('合并至第' if host.endswith('zhihu.com') else '保留独立参数，路径同第')+str(seen[clean])+'行'
   else:seen[clean]=i
   if name=='知乎回答':
    longer=[str(k+1) for k,x in enumerate(addresses) if urlsplit(x).path.startswith(u.path) and len(urlsplit(x).path)>len(u.path) and urlsplit(x).path[len(u.path)].isdigit()]
    if longer:risk='疑似截断，请与第'+'、'.join(longer)+'行核对。保留原始地址'
   obs=observed.get(clean,'未抽查')
   if obs!='未抽查' and (u.scheme=='http' or u.query):obs+='（HTTPS 无参数）'
   results.append([i,name,host,unquote(u.path),dup,{None:'未比较',True:'通过',False:'未通过'}[previous],'通过','拦截成功' if guard else '不适用',obs,risk])
 page.evaluate("document.body.innerText='正在进行安全检测，请稍等'")
 assert page.evaluate(source)['blocked']
 browser.close()
with open('Link-review.csv','w',encoding='utf-8-sig',newline='') as f:
 w=csv.writer(f);w.writerow(['原始行号','类型','域名','路径（省略所有查询参数）','同路径处理','0.3 构造页','0.4 构造页','目标缺失测试','公开网页抽查（不代表保存成功）','适配及复核提示']);w.writerows(sorted(results))
print(len(results),'rows',len(domains),'hosts',negative,'negative cases',Counter(r[1] for r in results))
print(Counter(r[5] for r in results),Counter(r[8] for r in results))
