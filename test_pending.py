"""Offline fixtures for the exact foreground queue extraction expression."""
from pathlib import Path
from playwright.sync_api import sync_playwright
import os
extract=Path("assets/extract.js").read_text()
policy=Path("assets/pending.js").read_text()
with sync_playwright() as pw:
 b=pw.chromium.launch(executable_path=os.environ["CHROMIUM"],args=["--no-sandbox"])
 p=b.new_page()
 p.route("**/*",lambda r:r.fulfill(status=200,content_type="text/html",body="<meta charset=utf-8><body></body>"))
 p.goto("https://mp.weixin.qq.com/s/example")
 def read(body):
  p.set_content('<h1 id="activity-name">文档测试</h1><div id="js_content">'+body+'</div>')
  return p.evaluate(policy+"("+extract+")")
 assert 'blocked' in read("请先登录")
 assert 'blocked' in read("这里只是作者简介")
 assert 'blocked' in read("请完成安全验证"+"尝试查看正文"*10)
 ok=read('<h2>第一节</h2><p><strong>加粗</strong>'+'此处是应当保存的正文。'*15+'</p>')
 assert '<strong' in ok["html"] and 'blocked' not in ok,ok
 assert 'blocked' in p.evaluate(policy,dict(title="test",warning="页面仍在加载",length=500,images=[],html="x"))
 # Soft warnings on a complete >=200-char article should succeed instead of failing.
 long_body='<p>'+'这是一段完整且值得离线保存的正文内容。'*15+'</p>'
 p.set_content('<h1 id="activity-name">完整文章</h1><div id="js_content">'+long_body+'</div><button>展开全文</button>')
 soft_dom=p.evaluate(policy+"("+extract+")")
 assert 'blocked' not in soft_dom and '网页可能尚未展开' in soft_dom.get('warning',''),soft_dom
 soft_load=p.evaluate(policy,dict(title="完整文章",warning="⚠ 页面仍在加载。请核对后再保存。\n",length=260,images=[],html=long_body,preview="这是一段完整且值得离线保存的正文内容。",strategy="站点规则"))
 assert 'blocked' not in soft_load,soft_load
 # Soft warnings on short/incomplete articles and hard login warnings must still block.
 assert 'blocked' in p.evaluate(policy,dict(title="短文",warning="⚠ 网页可能尚未展开。请核对后再保存。\n",length=120,images=[],html="<p>"+"短正文内容"*24+"</p>",preview="短正文内容",strategy="站点规则"))
 assert 'blocked' in p.evaluate(policy,dict(title="完整文章",warning="⚠ 可能只提取到登录或验证提示。请核对后再保存。\n",length=260,images=[],html=long_body,preview="这是一段完整且值得离线保存的正文内容。",strategy="站点规则"))
 # English Cloudflare / anti-bot / login walls must be blocked.
 assert 'blocked' in p.evaluate(policy,dict(title="Just a moment...",warning="",length=240,images=[],html="<p>Checking if the site connection is secure. "+"Please wait "*20+"</p>",preview="Checking if the site connection is secure.",strategy="站点规则"))
 assert 'blocked' in p.evaluate(policy,dict(title="Access Denied",warning="",length=220,images=[],html="<p>You don't have permission to access this page on this server. "+"denied "*25+"</p>",preview="You don't have permission to access this page.",strategy="站点规则"))
 assert 'blocked' in read("Sign in to continue reading this member-only story. "+"Please log in. "*10)
 # Short/empty body thresholds: <40 without images, <20 even with images.
 assert 'blocked' in p.evaluate(policy,dict(title="短文",warning="",length=35,images=[],html="<p>"+"正文内容测试"*6+"</p>",preview="正文内容测试",strategy="站点规则"))
 assert 'blocked' in p.evaluate(policy,dict(title="短图",warning="",length=15,images=["https://example.com/a.png"],html="<p>这是一段很短的图注内容。</p><img src='i0'>",preview="这是一段很短的图注内容。",strategy="站点规则"))
 ok_img=p.evaluate(policy,dict(title="图文",warning="",length=25,images=["https://example.com/a.png"],html="<p>这是一段超过二十个字的完整图文说明内容。</p><img src='i0'>",preview="这是一段超过二十个字的完整图文说明内容。",strategy="站点规则"))
 assert 'blocked' not in ok_img,ok_img
 print("PASS queue: incomplete, login, short, verification, soft warnings, English walls, then valid formatted article")
 b.close()
