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
 print('PASS fold detection, login warning, srcset, color, indentation, fallback, full-page extraction')
 browser.close()
