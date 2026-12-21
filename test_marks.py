from pathlib import Path
from playwright.sync_api import sync_playwright
import json,os
def file(n):return Path("assets",n).read_text()
script=file('outline.js')+'\n'+file('notes.js')
def render(content):
 return file("read.html").replace('{{KEY}}','abc123').replace('{{TITLE}}','划线测试').replace('{{INFO}}','拾页').replace('{{HTML}}',content).replace('{{JS}}',script)
content='<p>读书，读书，读书。</p><p>跨越<strong>加粗</strong>与<em>斜体</em>选区</p><p>第二段还有文字。</p><p>末段标注。</p>'
with sync_playwright() as pl:
 browser=pl.chromium.launch(executable_path=os.environ['CHROMIUM'],args=['--no-sandbox'])
 p=browser.new_page(viewport={'width':390,'height':820},has_touch=True)
 p.set_default_timeout(15000)
 errors=[]
 p.on('pageerror',lambda err:errors.append(str(err)))
 p.route('**/*',lambda r:r.fulfill(status=200,content_type='text/html',body=render(content)) if r.request.resource_type=='document' else r.abort())
 def load(raw=''):
    p.goto('https://leaf.invalid/')
    p.evaluate("""raw=>{window.stored=raw;window.LeafNotes={save:s=>{window.stored=s;return true},toggle:()=>{}};initNotes(raw)}""",raw)
 def select(a,b):
    p.evaluate("""([a,b])=>{let w=document.createTreeWalker(document.querySelector('article'),4),l=0,n,s=getSelection();s.removeAllRanges();let r=document.createRange()
      while(n=w.nextNode()){let h=l+n.length;if(a>=l&&a<h)r.setStart(n,a-l);if(b>l&&b<=h){r.setEnd(n,b-l);break}l=h}
      s.addRange(r)}""",[a,b])
    p.locator('aside:visible').wait_for()
 def marked():return ''.join(p.locator('mark').all_text_contents())
 def stored():return p.evaluate('stored')
 load();select(3,5);p.get_by_label('绿色高亮').tap()
 assert p.locator('p').first.inner_html().startswith('读书，<mark')
 print('PASS selected second occurrence')
 select(9,20);p.get_by_text('划线',exact=True).tap()
 assert p.locator('strong mark').inner_text()=='加粗'
 assert p.locator('em mark').inner_text()=='斜体'
 assert p.locator('p').nth(2).locator('mark').count()==1
 assert p.locator('mark').last.evaluate("el=>el.style.boxShadow.includes('inset')")
 assert len(json.loads(stored()))==2
 print('PASS across strong/em and two paragraphs')
 raw=stored();before=marked();load(raw)
 p.evaluate("""layout(true,'#111111',28,210,35,true)""")
 p.set_viewport_size({'width':765,'height':450})
 assert before==marked()
 print('PASS reload with different font and orientation')
 select(11,16);p.get_by_text('笔记',exact=True).tap()
 p.locator('textarea').fill('另一条批注');p.get_by_text('保存',exact=True).click()
 saved=json.loads(stored())
 assert len(saved)==3 and all(n.get('id') and isinstance(n.get('updatedAt'),int) for n in saved),saved
 first_id,first_updated=saved[2]['id'],saved[2]['updatedAt']
 p.evaluate('showNotes()');p.get_by_text('编辑',exact=True).last.click()
 p.locator('textarea').fill('更新后的批注');p.get_by_text('保存',exact=True).click()
 edited=json.loads(stored())
 assert edited[2]['id']==first_id and edited[2]['updatedAt']>=first_updated and edited[2]['memo']=='更新后的批注'
 assert p.locator('mark[data-leaf~="2"]').count()>=2
 p.evaluate('showNotes()');p.get_by_text('编辑',exact=True).last.click();p.get_by_text('删除',exact=True).click()
 assert p.get_by_text('确认删除',exact=True).count()==1 and len(json.loads(stored()))==3
 p.get_by_text('确认删除',exact=True).click()
 assert marked()==before
 after_delete=json.loads(stored())
 dead=[n for n in after_delete if n.get('deleted') is True]
 active=[n for n in after_delete if not n.get('deleted')]
 assert len(active)==2 and len(dead)==1 and dead[0]['id']==first_id and isinstance(dead[0].get('deletedAt'),int),after_delete
 load(stored())
 assert marked()==before
 p.evaluate('showNotes()');assert p.get_by_text('标注列表 · 2',exact=True).count()==1
 p.get_by_text('关闭',exact=True).click()
 select(0,2);p.get_by_label('黄色高亮').tap()
 reloaded_saved=json.loads(stored())
 assert any(n.get('deleted') is True and n.get('id')==first_id for n in reloaded_saved),reloaded_saved
 print('PASS overlapping note, stable id/updatedAt, two-tap delete, tombstone hide')
 content='<p>新增前文</p>'+content
 load(raw)
 assert p.locator('p').nth(1).inner_html().startswith('读书，<mark') and '加粗' in marked()
 print('PASS relocate after article edit')
 load(json.dumps([{'index':1,'text':'读书'},{'index':2,'text':'跨越加粗与斜体'}]))
 assert marked()=='跨越加粗与斜体',marked()
 p.evaluate('showNotes()');assert p.get_by_text('位置待确认',exact=False).count()==1
 p.get_by_text('位置待确认',exact=False).click();p.get_by_text('重新定位',exact=True).click()
 select(10,12);p.get_by_text('绑定到此处').click()
 assert p.locator('p').nth(1).inner_html().startswith('读书，读书，<mark')
 print('PASS legacy unique, ambiguous and manual repair')
 raw=json.dumps([
  {'text':'跨越加粗与斜体','memo':'第一行\n第二行','manduId':'imported','bgColor':'ff992210','textColor':'335577aa','underline':'wavy','under':True},
  {'text':'读书','memo':'待定位','manduId':'ambiguous'},
 ])
 load(raw)
 assert marked()=='跨越加粗与斜体',marked()
 style=p.locator('strong mark').evaluate("el=>[el.style.backgroundColor,el.style.color,el.style.textDecorationStyle]")
 assert style==['rgba(255, 153, 34, 0.063)', 'rgba(51, 85, 119, 0.667)', 'wavy'],style
 p.evaluate('showNotes()')
 assert p.get_by_text('位置待确认',exact=False).count()==1
 assert p.get_by_text('第一行 第二行',exact=True).count()==1
 print('PASS imported RGBA, underline style, multiline memo, ambiguous quote')
 for code,msg in [('busy','正在备份或同步，请稍后再试'),('limit','单篇标注超过存储上限，请先清理部分标注'),('fail','保存失败，请检查剩余空间'),(False,'保存失败，请检查剩余空间')]:
  load()
  p.evaluate("code=>{window.LeafNotes={save:()=>code,toggle:()=>{}}}",code)
  select(0,2);p.get_by_label('黄色高亮').tap()
  assert p.get_by_text(msg,exact=True).is_visible(),(code,msg)
  assert p.locator('mark').count()==0
 load()
 p.evaluate("()=>{window.LeafNotes={save:s=>{window.stored=s;return 'ok'},toggle:()=>{}}}")
 select(0,2);p.get_by_label('黄色高亮').tap()
 assert p.locator('mark').count()==1
 print('PASS LeafNotes.save busy/limit/fail/ok feedback')
 assert not errors,errors
 browser.close()
