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
 # Soft warnings on >=120-char articles or >=20-char image posts should auto-pass; shorter ones and hard warnings must still block.
 soft_120=p.evaluate(policy,dict(title="中短文",warning="⚠ 网页可能尚未展开。请核对后再保存。\n",length=120,images=[],html="<p>"+"正文内容测"*24+"</p>",preview="正文内容测",strategy="站点规则"))
 assert 'blocked' not in soft_120,soft_120
 soft_xhs_img=p.evaluate(policy,dict(title="图集笔记",warning="⚠ 请核对图集，未滑到的图片可能未加载。请核对后再保存。\n",length=25,images=["https://example.com/1.jpg"],html="<figure><img src='i0'></figure><p>这是一段超过二十字的图集说明文字内容。</p>",preview="这是一段超过二十字的图集说明文字内容。",strategy="笔记与已加载图集"))
 assert 'blocked' not in soft_xhs_img,soft_xhs_img
 assert 'blocked' in p.evaluate(policy,dict(title="太短文",warning="⚠ 网页可能尚未展开。请核对后再保存。\n",length=80,images=[],html="<p>"+"短正文内容"*16+"</p>",preview="短正文内容",strategy="站点规则"))
 assert 'blocked' in p.evaluate(policy,dict(title="完整文章",warning="⚠ 可能只提取到登录或验证提示。请核对后再保存。\n",length=260,images=[],html=long_body,preview="这是一段完整且值得离线保存的正文内容。",strategy="站点规则"))
 for hw in ["仅支持在小红书 APP 查看","内容不存在","页面不见了","请先登录","需要完成安全验证"]:
  assert 'blocked' in p.evaluate(policy,dict(title="硬拦截",warning="⚠ "+hw+"。",length=300,images=["https://example.com/a.jpg"],html=long_body,preview="正常正文预览",strategy="站点规则")),hw
 # Generic extraction thresholds: >=120 text-only, or >=30 with images.
 assert 'blocked' not in p.evaluate(policy,dict(title="通用正文",warning="",length=120,images=[],html="<p>"+"通用正文内容"*20+"</p>",preview="通用正文内容",strategy="通用提取"))
 assert 'blocked' in p.evaluate(policy,dict(title="通用偏短",warning="",length=110,images=[],html="<p>"+"通用正文内容"*19+"</p>",preview="通用正文内容",strategy="通用提取"))
 assert 'blocked' not in p.evaluate(policy,dict(title="通用图文",warning="",length=30,images=["https://example.com/g.png"],html="<p>这是一段三十字的通用提取图文说明内容测试文本。</p><img src='i0'>",preview="这是一段三十字的通用提取图文说明内容测试文本。",strategy="通用提取"))
 assert 'blocked' in p.evaluate(policy,dict(title="通用图过短",warning="",length=25,images=["https://example.com/g.png"],html="<p>这是一段二十五字的通用提取图文测试。</p><img src='i0'>",preview="这是一段二十五字的通用提取图文测试。",strategy="通用提取"))
 # End-to-end Xiaohongshu carousel auto-pass and app-only block through pending.js(extract.js)
 p.goto("https://www.xiaohongshu.com/explore/item1")
 p.set_content('<div class="media-container"><div class="swiper-slide"><img src="https://sns-webpic.xhscdn.com/a.jpg"></div></div><h1 id="detail-title">好物分享</h1><div id="detail-desc">这是一段超过二十个字的完整小红书图文笔记正文内容。</div>')
 xhs_ok=p.evaluate(policy+"("+extract+")")
 assert 'blocked' not in xhs_ok and xhs_ok['images']==['https://sns-webpic.xhscdn.com/a.jpg'],xhs_ok
 p.set_content('<div class="tip">当前内容仅支持在小红书 APP 内查看</div>')
 xhs_bad=p.evaluate(policy+"("+extract+")")
 assert '仅支持在小红书 APP 查看或已删除' in xhs_bad.get('blocked',''),xhs_bad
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
