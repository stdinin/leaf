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
 print("PASS queue: incomplete, login, short, verification, then valid formatted article")
 b.close()
