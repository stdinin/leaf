"""Offline touchscreen regression using Chromium's real touch dispatch."""
from pathlib import Path
import os
from playwright.sync_api import sync_playwright

html=Path('assets/read.html').read_text()
script='\n'.join(Path('assets',n).read_text() for n in ('outline.js','notes.js'))
body='<h2>第一章</h2><p>选择这段文字测试</p><pre>'+'code '*100+'</pre>'+'<p>正文</p>'*70
for key,value in {'KEY':'testreader','JS':script,'HTML':body,'TITLE':'标题','INFO':'来源'}.items():
    html=html.replace('{{'+key+'}}',value)
with sync_playwright() as pw:
    b=pw.chromium.launch(executable_path=os.environ['CHROMIUM'],args=['--no-sandbox'])
    p=b.new_page(viewport={'width':390,'height':780},is_mobile=True,has_touch=True)
    p.route('**/*',lambda r:r.fulfill(content_type='text/html',body=html) if r.request.resource_type=='document' else r.abort())
    p.add_init_script('window.leftCount=window.taps=0;window.LeafNotes={openArticles(){leftCount++},toggle(){taps++}}')
    p.goto('https://leaf.invalid/test')
    c=p.context.new_cdp_session(p)
    def send(kind,points):
        c.send('Input.dispatchTouchEvent',{'type':'touch'+kind,'touchPoints':[dict(x=x,y=y,id=i) for i,(x,y) in enumerate(points)]})
    def swipe(points,cancel=False):
        send('Start',points[:1])
        for pt in points[1:]:send('Move',[pt])
        send('Cancel' if cancel else 'End',[])
        p.wait_for_timeout(70)
    def state(left,opened=False):
        actual=p.evaluate('[leftCount,outlineOpen(),taps]')
        assert actual==[left,opened,0],actual
    swipe([(45,510),(68,510),(92,516)])
    state(1)
    swipe([(340,510),(315,510),(290,505)])
    state(1,True)
    p.wait_for_timeout(250)
    swipe([(290,450),(300,398),(345,370)])
    state(1,True)
    swipe([(105,450),(140,452),(202,454)])
    state(1)
    swipe([(160,510),(200,510),(270,510)])
    swipe([(45,510),(69,511)])
    swipe([(45,510),(90,510),(130,510)],True)
    send('Start',[(45,510)])
    send('Start',[(45,510),(85,515)])
    send('Move',[(112,510),(145,515)])
    send('End',[])
    state(1)
    rect=p.locator('pre').bounding_box()
    y=rect['y']+rect['height']/2
    swipe([(340,y),(300,y),(220,y)])
    state(1)
    assert p.locator('pre').evaluate('e=>e.scrollLeft')>0
    p.evaluate("getSelection().selectAllChildren(document.querySelector('#article p'))")
    swipe([(45,510),(95,510),(131,510)])
    state(1)
    p.evaluate('getSelection().removeAllRanges()')
    swipe([(45,530),(47,495),(122,500)])
    state(1)
    print('PASS both drawers, single close, vertical drift, center, short, cancel, multitouch, code scroll, selection')
    b.close()
