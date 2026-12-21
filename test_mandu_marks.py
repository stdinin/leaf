"""Imported 慢读 annotations: locating excerpts in the saved article, reading order, night colours.

Run with python test_mandu_marks.py after installing playwright, with CHROMIUM set to a Chromium executable.
"""
from pathlib import Path
from playwright.sync_api import sync_playwright
import json,os
def file(n):return Path('assets',n).read_text()
script=file('outline.js')+'\n'+file('notes.js')
def render(content,excerpt=False):
 article='<article id="article" data-excerpt>' if excerpt else '<article id="article">'
 return file("read.html").replace('{{KEY}}','abc123').replace('{{TITLE}}','慢读标注').replace('{{INFO}}','拾页') \
  .replace('<article id="article">',article).replace('{{HTML}}',content).replace('{{JS}}',script)
# Saved the way Leaf saves a Zhihu answer: inline TeX, a footnote marker and an invisible joiner from the page.
paragraphs=[
 '<p>这是开头的一段话，用来确定阅读顺序。</p>',
 '<p>重要的话说三遍。第一处出现。</p>',
 '<p>增长率达到 95'+chr(0x2060)+'%，远超预期。</p>',
 '<p>这是一个重要的结论<sup data-note="来源：论文">1</sup>，需要牢记。</p>',
 '<p>根据相对论，<span>\\(E=mc^2\\)</span>是著名的质能方程，它表明质量就是能量的一种形式。</p>',
 '<p>深度学习模型的训练需要大量标注数据，而标注成本往往很高。</p>',
 '<p>中间一段文字，没有任何标注。</p>',
 '<p>重要的话说三遍。第二处出现。</p>',
 '<p>结尾一句，用来确定上限。</p>']
def note(text,**style):
 return dict({'text':text,'memo':'','time':1722668638000,'manduId':text,'manduUrl':'https://www.zhihu.com/question/1/answer/2'},**style)
export=[
 note('这是开头的一段话，用来确定阅读顺序。',sourceColor='f7bc29'),
 note('重要的话说三遍。',sourceColor='fc8897'),
 note('增长率达到 95％，远超预期。',sourceColor='5fce92'),
 note('这是一个重要的结论，需要牢记。',under=True,underline='wavy'),
 note('根据相对论，是著名的质能方程，它表明质量就是能量的一种形式'),
 note('深度学习模型的训练需要大量标记数据，而标注成本往往很高',bgColor='6caafa40'),
 note('中间一段文字，没有任何标注。',sourceColor='f38d30'),
 note('重要的话说三遍。',sourceColor='6caafa'),
 note('结尾一句，用来确定上限。',sourceColor='36bac7'),
 note('这句话在正文里并不存在，只是用来验证找不到时保持待确认。')]
with sync_playwright() as pl:
 browser=pl.chromium.launch(executable_path=os.environ['CHROMIUM'],args=['--no-sandbox'])
 p=browser.new_page(viewport={'width':390,'height':820},has_touch=True)
 p.set_default_timeout(15000)
 errors=[]
 p.on('pageerror',lambda err:errors.append(str(err)))
 p.route('**/*',lambda r:r.fulfill(status=200,content_type='text/html',body=render(''.join(paragraphs))) if r.request.resource_type=='document' else r.abort())
 def load(raw,excerpt=False,content=None):
  if content or excerpt:
   html=render(content or ''.join(paragraphs),excerpt)
   p.unroute('**/*')
   p.route('**/*',lambda r:r.fulfill(status=200,content_type='text/html',body=html) if r.request.resource_type=='document' else r.abort())
  p.goto('https://leaf.invalid/')
  p.evaluate("""raw=>{window.stored=raw;window.LeafNotes={save:s=>{window.stored=s;return true},toggle:()=>{}};initNotes(raw)}""",raw)
 def text(i):return ''.join(p.locator('mark[data-leaf~="%d"]'%i).all_text_contents())
 def mark(i,props):
  """Inline colours of the first mark of note i, as (red, green, blue, alpha) where they are colours."""
  def rgba(value):
   # Chrome prints #rrggbbaa as rgb() or rgba(); the alpha is rounded the way the browser rounds it.
   if value=='transparent':return (0,0,0,0)
   if value.startswith('rgb'):parts=[float(v) for v in value[value.index('(')+1:-1].split(',')]
   else:parts=[int(value[j:j+2],16) for j in (1,3,5)]+[(int(value[7:9],16)/255 if len(value)==9 else 1)]
   if len(parts)==3:parts.append(1)
   return tuple(int(v) for v in parts[:3])+(round(parts[3],2),)
  values=p.locator('mark[data-leaf~="%d"]'%i).first.evaluate("(el,props)=>props.map(k=>el.style[k])",props)
  return [v if v in ('','wavy','dotted','solid','dashed') else rgba(v) for v in values]
 def located(i):return p.locator('mark[data-leaf~="%d"]'%i).count()>0
 load(json.dumps(export))
 assert text(0)=='这是开头的一段话，用来确定阅读顺序。'
 print('PASS exact excerpt')
 first,second=p.locator('p').nth(1),p.locator('p').nth(7)
 assert first.locator('mark[data-leaf~="1"]').count()==1 and p.locator('mark[data-leaf~="1"]').count()==1
 assert second.locator('mark[data-leaf~="7"]').count()==1 and p.locator('mark[data-leaf~="7"]').count()==1
 print('PASS repeated sentence: reading order picks the first, then the second')
 assert text(2)=='增长率达到 95'+chr(0x2060)+'%，远超预期。'
 print('PASS full-width and invisible characters')
 assert text(3)=='这是一个重要的结论1，需要牢记。'
 print('PASS footnote marker inside the excerpt')
 assert text(4)=='根据相对论，\\(E=mc^2\\)是著名的质能方程，它表明质量就是能量的一种形式'
 print('PASS inline formula between the excerpt\'s words')
 assert text(5)=='深度学习模型的训练需要大量标注数据，而标注成本往往很高'
 print('PASS one differing word')
 assert text(6)=='中间一段文字，没有任何标注。' and text(8)=='结尾一句，用来确定上限。'
 assert not located(9)
 p.evaluate('showNotes()')
 assert p.get_by_text('位置待确认',exact=False).count()==1
 print('PASS missing text stays unlocated')
 assert mark(3,['textDecorationStyle','backgroundColor'])==['wavy',(0,0,0,0)]
 assert mark(5,['backgroundColor','textDecorationLine'])==[(108,170,250,0.25),'']
 print('PASS imported underline and translucent background')

 load(json.dumps(list(reversed(export))))
 assert p.locator('p').nth(1).locator('mark[data-leaf~="8"]').count()==1 and p.locator('p').nth(7).locator('mark[data-leaf~="2"]').count()==1
 assert p.locator('mark[data-leaf~="8"]').count()==1 and p.locator('mark[data-leaf~="2"]').count()==1
 assert p.locator('mark[data-leaf~="1"]').count()>0 and not located(0)
 print('PASS reversed export order')
 load(json.dumps([export[1]]))
 assert not located(0)
 p.evaluate('showNotes()');assert p.get_by_text('位置待确认',exact=False).count()==1
 print('PASS a repeated sentence without neighbours stays unlocated')
 load(json.dumps([export[3]]))
 assert p.locator('mark[data-leaf~="0"]').first.evaluate("el=>el.style.textDecorationStyle")=='wavy'
 assert text(0)=='这是一个重要的结论1，需要牢记。'
 print('PASS single excerpt located without neighbours')

 # Colours picked for white paper are lightened at night; a mark without any style is a dotted line.
 load(json.dumps([note('重要的话说三遍。第一处出现。',sourceColor='ff9922',textColor='333333ff',under=True,underline='wavy'),
                  note('结尾一句，用来确定上限。'),note('中间一段文字，没有任何标注。',bgColor='ffff00ff',textColor='333333ff')]))
 assert mark(0,['color','textDecorationColor','backgroundColor'])==[(51,51,51,1),(255,153,34,1),(0,0,0,0)]
 assert mark(1,['textDecorationStyle','textDecorationColor'])==['dotted',(138,138,138,1)]
 assert mark(2,['backgroundColor','color'])==[(255,255,0,1),(51,51,51,1)]
 p.evaluate("layout(true,'#111111',28,210,35,true)")
 assert mark(0,['color','textDecorationColor','backgroundColor'])==[(173,173,173,1),(255,214,167,1),(0,0,0,0)]
 assert mark(1,['textDecorationStyle'])==['dotted']
 assert mark(2,['backgroundColor','color'])==[(255,255,153,round(89/255,2)),(173,173,173,1)]
 p.evaluate("layout(false,'#ffffff',28,210,35,true)")
 assert mark(2,['backgroundColor','color'])==[(255,255,0,1),(51,51,51,1)]
 print('PASS light and night colours, unstyled mark, theme switch repaints')
 load(json.dumps([export[0],export[1]]),excerpt=True,content='<p>已导入此文章的慢读标注。</p>')
 p.evaluate('showNotes()')
 assert p.get_by_text('正文保存后自动定位',exact=False).count()==2 and p.get_by_text('位置待确认',exact=False).count()==0
 p.get_by_text('正文保存后自动定位',exact=False).first.click()
 p.get_by_text('删除',exact=True).wait_for()
 assert p.get_by_text('重新定位',exact=True).count()==0
 print('PASS article without a body explains what happens next and offers nothing to rebind')
 # NFKC multi-char expansion (ellipsis U+2026 -> '...') must not shift origin offsets; 8-digit sourceColor stays valid CSS.
 load(json.dumps([note('此处省略…后面这段含全角数字１２３依然要准确高亮。',sourceColor='ff9922cc')]),
      content='<p>先来一段带省略号…的导语。</p><p>此处省略…后面这段含全角数字123依然要准确高亮。</p>')
 assert text(0)=='此处省略…后面这段含全角数字123依然要准确高亮。'
 assert mark(0,['backgroundColor'])==[(255,153,34,round(0x66/255,2))]
 p.evaluate("layout(true,'#111111',28,210,35,true)")
 assert mark(0,['backgroundColor'])==[(255,214,167,round(0x59/255,2))]
 print('PASS NFKC multi-char expansion (ellipsis) and 8-digit sourceColor')
 # Quick-selection bar and editNote color/underline changes on imported 慢读 marks, plus 8-digit toggle and tombstone delete.
 def select_p(idx):
  p.evaluate("idx=>{const s=getSelection(),r=document.createRange();s.removeAllRanges();r.selectNodeContents(document.querySelectorAll('article p')[idx]);s.addRange(r)}",idx)
  p.locator('aside:visible').wait_for()
 sample_html='<p>先来一段带省略号…的导语。</p><p>此处省略…后面这段含全角数字123依然要准确高亮。</p>'
 load(json.dumps([note('此处省略…后面这段含全角数字１２３依然要准确高亮。',sourceColor='ff9922cc',bgColor='ff992210',textColor='335577aa',under=True,underline='wavy')]),
      content=sample_html)
 # editNote toggle from underline to highlight must slice 8-digit sourceColor to 6 digits before appending 66.
 p.locator('mark[data-leaf~="0"]').first.click()
 p.get_by_text('划线',exact=True).click();p.get_by_text('保存',exact=True).click()
 saved=json.loads(p.evaluate('stored'))
 assert saved[0]['bgColor']=='ff992266' and saved[0]['underline']=='' and saved[0]['id'] and saved[0]['updatedAt'],saved
 assert mark(0,['backgroundColor'])==[(255,153,34,round(0x66/255,2))]
 # Quick-selection bar color swatch on imported 慢读 mark updates sourceColor/bgColor/textColor/underline consistently.
 select_p(1)
 p.locator('aside').get_by_label('绿色高亮').tap()
 saved=json.loads(p.evaluate('stored'))
 assert len(saved)==1 and saved[0]['sourceColor']=='5fce92' and saved[0]['bgColor']=='5fce9266' and saved[0]['textColor']=='' and not saved[0]['under'],saved
 assert mark(0,['backgroundColor'])==[(95,206,146,round(0x66/255,2))]
 # Quick-selection bar underline clears bgColor and sets underline cleanly.
 select_p(1)
 p.locator('aside').get_by_text('划线',exact=True).tap()
 saved=json.loads(p.evaluate('stored'))
 assert len(saved)==1 and saved[0]['under'] is True and saved[0]['underline']=='solid' and saved[0]['bgColor']=='',saved
 assert mark(0,['textDecorationStyle','backgroundColor'])==['solid',(0,0,0,0)]
 # Deleting an imported 慢读 mark requires two taps and emits a tombstone with manduId.
 p.locator('mark[data-leaf~="0"]').first.click()
 p.get_by_text('删除',exact=True).click();assert p.get_by_text('确认删除',exact=True).count()==1
 p.get_by_text('确认删除',exact=True).click()
 dead=json.loads(p.evaluate('stored'))
 assert len(dead)==1 and dead[0]['deleted'] is True and dead[0]['manduId']==saved[0]['manduId'] and dead[0]['id']==saved[0]['id'],dead
 load(p.evaluate('stored'),content=sample_html)
 assert not located(0)
 # Deleting an unedited 慢读 mark (no id yet) falls back to 'm:' + manduId in the tombstone.
 load(json.dumps([note('先来一段带省略号…的导语。',sourceColor='f7bc29')]),content=sample_html)
 p.locator('mark[data-leaf~="0"]').first.click()
 p.get_by_text('删除',exact=True).click();p.get_by_text('确认删除',exact=True).click()
 raw_dead=json.loads(p.evaluate('stored'))
 assert len(raw_dead)==1 and raw_dead[0]['deleted'] is True and raw_dead[0]['id']=='m:先来一段带省略号…的导语。' and raw_dead[0]['manduId']=='先来一段带省略号…的导语。',raw_dead
 print('PASS quick-bar mandu color/underline, 8-digit toggle, mandu tombstone delete')
 assert not errors,errors
 browser.close()
