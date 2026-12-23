from pathlib import Path
from playwright.sync_api import sync_playwright
import json,os
def asset(n):return Path("assets",n).read_text()
js=asset('outline.js')+'\n'+asset('notes.js')
def render(content):
 return asset('read.html').replace('{{KEY}}','abc123').replace('{{TITLE}}','测试').replace('{{INFO}}','拾页').replace('{{HTML}}',content).replace('{{JS}}',js)
with sync_playwright() as pl:
 browser=pl.chromium.launch(executable_path=os.environ['CHROMIUM'],args=['--no-sandbox'])
 p=browser.new_page(viewport={'width':390,'height':740},has_touch=True)
 p.set_default_timeout(15000)
 errors=[]
 p.on('pageerror',lambda err:errors.append(str(err)))
 content='<h2>标题一</h2><p><strong>注意安全</strong></p><p>1. 先读文章</p><p>2. 再做笔记</p><h3>小节</h3><p>手动标题</p><h2>标题二</h2>'+''.join('<p>第%d段，字号变化后，应该回到这段附近。%s</p>'%(i,'内容'*25) for i in range(15))
 p.route('**/*',lambda r:r.fulfill(status=200,content_type='text/html',body=render(content)) if r.request.resource_type=='document' else r.abort())
 def load():
    p.goto('https://leaf.invalid/')
    p.evaluate("""()=>{window.LeafNotes={outline:s=>window.outline=s,position:s=>window.pos=s,save:s=>window.stored=s,editBody:s=>window.edited=s};initNotes('[]')}""")
 load();p.evaluate('showOutline()')
 titles=p.locator('nav div button:first-child')
 assert titles.all_text_contents()==['回到开头','标题一','小节','标题二']
 # Verify minimalist TOC: no Edit/Close header buttons, no bottom smart checkbox, no horizontal borders
 assert p.locator('#chapter-ui').evaluate('el=>!el.shadowRoot.querySelector("footer")')
 assert p.locator('#chapter-ui').evaluate('el=>[...el.shadowRoot.querySelectorAll("header button")].map(b=>b.textContent)')==['目录','标注']
 assert p.locator('#chapter-ui').evaluate('el=>getComputedStyle(el.shadowRoot.querySelector("nav .toc-row button")).borderBottomStyle')=='none'
 p.get_by_label('折叠章节').first.click()
 assert '小节' not in titles.all_text_contents()
 p.get_by_label('展开章节').first.click()
 # Verify Notes tab right beside TOC
 p.evaluate("""()=>initNotes(JSON.stringify([{id:'n1',text:'标题一',memo:'测试想法',color:2,time:1713672335000}]))""")
 p.locator('#chapter-ui').evaluate('el=>el.shadowRoot.querySelector("button[data-tab=notes]").click()')
 assert p.locator('#chapter-ui').evaluate('el=>el.shadowRoot.querySelector("button[data-tab=notes]").textContent')=='标注 · 1'
 assert p.locator('#chapter-ui').evaluate('el=>el.shadowRoot.querySelector(".note-quote").textContent')=='标题一'
 assert p.locator('#chapter-ui').evaluate('el=>el.shadowRoot.querySelector(".note-memo").textContent')=='测试想法'
 assert p.locator('#chapter-ui').evaluate('el=>el.shadowRoot.querySelector(".note-time").textContent.startsWith("2024-")')
 p.locator('#chapter-ui').evaluate('el=>el.shadowRoot.querySelector("button[data-tab=toc]").click()')
 p.evaluate('addHeading(document.querySelectorAll("article p")[3])')
 p.get_by_text('设为 3 级标题').click()
 raw=p.evaluate('window.outline')
 load();p.evaluate('s=>{initOutline(s);showOutline()}',raw)
 assert '手动标题' in titles.all_text_contents()
 p.evaluate('closePanel()')
 p.evaluate('document.querySelectorAll("article p")[9].scrollIntoView()')
 p.wait_for_timeout(350);pos=p.evaluate('window.pos')
 assert pos
 p.evaluate("layout(true,'#111',29,182,22,false)")
 assert abs(p.locator('article p').nth(9).bounding_box()['y'])<8
 load();p.evaluate('s=>restoreSpot(s)',pos)
 assert abs(p.locator('article p').nth(9).bounding_box()['y'])<8
 p.evaluate('addBookmark()')
 assert json.loads(p.evaluate('stored'))[0]['bookmark']
 p.evaluate('editArticle()');p.locator('section:visible').last.get_by_text('手动标题',exact=True).click()
 p.locator('textarea').fill('更新后的标题');p.get_by_text('应用',exact=True).click();p.get_by_text('保存正文',exact=True).click()
 assert '更新后的标题' in p.evaluate('edited') and '<strong>注意安全</strong>' in p.evaluate('edited')
 assert not errors,errors
 print('PASS false positives, folding, custom heading persistence, font reflow, location restore, bookmark, editor')
 browser.close()
