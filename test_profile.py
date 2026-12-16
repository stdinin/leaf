"""Regression fixtures for Zhihu author blurbs, delayed bodies and unrelated posts."""
from pathlib import Path
import os,sys
from playwright.sync_api import sync_playwright
js=Path(sys.argv[1] if len(sys.argv)>1 else 'assets/extract.js').read_text().replace('const autoExpand=false','const autoExpand=true')
b1='知势榜艺术领域影响力榜上榜答主'
b2='随笔作者 在海边记录沿途的日常生活'
u1='https://www.zhihu.com/question/7/answer/1987654321098765432'
u2='https://zhuanlan.zhihu.com/p/809'
with sync_playwright() as play:
 browser=play.chromium.launch(executable_path=os.environ['CHROMIUM'],args=['--no-sandbox'])
 p=browser.new_page()
 p.route('**/*',lambda r:r.fulfill(status=200,content_type='text/html',body='<meta charset="utf-8"><body></body>') if r.request.resource_type=='document' else r.abort())
 def render(url,body):
  p.goto(url)
  p.evaluate('s=>document.body.innerHTML=s',body)
  return p.evaluate(js)
 def bio(s):return f'<div class="AuthorInfo"><div class="AuthorInfo-badge"><span class="RichText ztext">{s}</span></div></div>'
 def answer(body):return f'<div class="AnswerItem" data-id="1987654321098765432">{body}</div>'
 prose='<p>文章的第一段，应该完整保留下来。</p><p>第二段有<strong>粗体</strong>、<i>斜体</i>、<span data-tex="E=mc^2"></span>和脚注<sup data-text="注">1</sup>。</p>'
 detail='<div class="RichContent-inner"><span class="RichText ztext">'+prose+'</span></div>'
 post='<div class="Post-RichTextContainer"><div class="RichText ztext Post-RichText">'+prose+'</div></div>'
 other='<div class="AnswerItem" data-id="89"><div class="RichContent-inner"><span class="RichText ztext">'+'其他回答'*150+'</span></div></div>'
 first=render(u1,answer(bio(b1)+detail)+other)
 second=render(u2,'<article>'+bio(b2)+post+'</article>')
 print('Answer:',first.get('preview','blocked')[:28],'\nPost:',second.get('preview','blocked')[:28])
 for d in [first,second]:
  assert all(v in d['html'] for v in ('第一段','第二段','<strong','E=mc^2','data-note')) and not any(v in d['html'] for v in (b1,b2,'其他回答')),d
 for url,dom in [(u1,answer(bio(b1))+other),(u2,'<article>'+bio(b2)+'</article>'),(u1,answer(bio(b1)+other)),(u2,bio(b1)+'<div class="Comments-container">'+post+'</div>')]:
  assert render(url,dom).get('blocked')
 for fragment in ['<div class="RichContent-inner">正在加载中…</div>','<div class="profile"><span class="RichText ztext">我是写随笔的旅人，记录各地生活</span></div>']:
  assert render(u1,answer(fragment)).get("blocked")
 assert 'zhBios' not in first
 p.evaluate('s=>document.body.innerHTML=s',answer(bio(b1)+detail))
 assert b1 in p.evaluate(js.replace("const repairCheck=false","const repairCheck=true"))['zhBios']
 delayed=render(u2,'<div class="Post-Author">'+bio(b1)+'</div><div class="Post-RichText"></div>')
 assert delayed.get('blocked')
 p.evaluate("s=>document.querySelector('.Post-RichText').innerHTML=s",prose)
 assert '第一段' in p.evaluate(js)['html']
 for url,dom in [
  (u2,'<article><div class="RichText ztext">'+b1+'</div>'+post+'</article>'),
  (u2,'<article>'+bio(b2)+'<div itemprop="articleBody">'+prose+'</div></article>'),
  (u1,answer('<div class="RichText ztext">'+b1+'</div>'+detail)),
  (u1,answer('<div class="RichContent-inner">'+bio(b1)+prose+'</div>')),
  (u2,'<article><div class="Post-RichText" style="display:none">隐藏的正文副本</div>'+post+'</article>')]:
  d=render(url,dom)
  assert '第一段' in d['html'] and b1 not in d['html'] and b2 not in d['html'],d
 short=render(u1,answer(bio(b1)+'<div class="RichContent-inner"><span class="RichText">答案很短。</span></div>'))
 assert short['preview']=='答案很短。'
 print('PASS author exclusion, delayed content, priority, formatting, hidden nodes, nested answers and real short answer')
 browser.close()
