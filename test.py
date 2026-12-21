"""Offline synthetic DOM tests. Run with python test.py after installing playwright."""
from pathlib import Path
from playwright.sync_api import sync_playwright
import re,os
assets=Path('assets')
extract=(assets/'extract.js').read_text()
js=(assets/'outline.js').read_text()+'\n'+(assets/'notes.js').read_text()
def article(body):
    return (assets/'read.html').read_text().replace('{{KEY}}','abc12345').replace('{{INFO}}','拾页').replace('{{TITLE}}','示例').replace('{{HTML}}',body).replace('{{JS}}',js)
with sync_playwright() as pl:
    browser=pl.chromium.launch(executable_path=os.environ.get('CHROMIUM','/usr/bin/chromium'),args=['--no-sandbox'])
    p=browser.new_page(viewport={'width':380,'height':760},is_mobile=True)
    errors=[]
    p.set_default_timeout(15000)
    p.on('pageerror',lambda e:errors.append(e))
    def check(host,dom):
        p.unroute('**/*')
        p.route('**/*', lambda r: r.fulfill(status=200,content_type="text/html",body='<meta charset=utf-8>'+dom) if r.request.resource_type=='document' else r.fulfill(path=assets/r.request.url.split('/')[-1],content_type='application/javascript' if r.request.url.endswith('.js') else 'font/ttf') if r.request.url.split('/')[-1] in ['math.js','Regular.ttf','Bold.ttf'] else r.abort())
        p.goto('https://'+host+'/article')
        if host!='leaf.invalid':return p.evaluate(extract)
    wx=check('mp.weixin.qq.com','''<h1 id="activity-name">原文</h1><div id="js_content"><p><strong><span style="font-size:24px">一、阅读</span></strong></p>
    <p>（一）开始</p><p>1.2.3 子章节</p><img data-src="https://img.example/a.png" onerror="void(0)"><img data-src="https://img.example/a.png"><script>void(0)</script><footer>废弃内容</footer></div>''')
    assert wx['title']=='原文' and wx['images']==['https://img.example/a.png']
    assert all(k not in wx['html'] for k in ['废弃内容','onerror','script','https://'])
    zh=check('www.zhihu.com','<h1>题目</h1><div class="AnswerItem"><div class="RichText">第一个回答</div></div><div class="AnswerItem"><div class="RichText" style="height:900px">第二个回答</div></div>')
    assert zh['html']=='第二个回答',zh
    for host,name,selector in re.findall(r"\['([\w.-]+)','([^']+)','([^']+)'",extract.split('const rule=')[0]):
        sel=selector.split(',')[0]
        html='<h2>段落标题</h2><p>检查文章识别</p>'
        for part in reversed(sel.split()):
            tag=part.split('.')[0].split('#')[0] or 'div'
            attr='id="'+part[1:]+'"' if part.startswith('#') else 'class="'+' '.join(part.split('.')[1:])+'"'
            html=f'<{tag} {attr}>{html}</{tag}>'
        data=check(host,'<article>无关内容</article>'+html)
        assert data and data['source']==name and '检查文章识别' in data['html'] and '无关内容' not in data['html'],(host,data)
    generic=check('blog.example','<nav>导航</nav><div><p>测试非标准结构的通用博客文章识别</p></div><footer>尾巴</footer>')
    assert '通用博客' in generic['html'] and '尾巴' not in generic['html']
    check('manual.example','<article><h1>文章</h1><section><p>我的手动选区</p><p>扩大后一起保存</p></section><div>不保存的其他内容</div></article>')
    p.evaluate((assets/'pick.js').read_text())
    p.locator('p').first.click()
    a=p.evaluate(extract)
    assert '我的手动选区' in a['html'] and '扩大后' not in a['html']
    p.evaluate('window.__leafArticleSelection.enlarge()')
    a=p.evaluate(extract)
    assert '扩大后一起保存' in a['html'] and '其他内容' not in a['html']
    p.evaluate('window.__leafArticleSelection.clear()')
    assert '其他内容' in p.evaluate(extract)['html']
    def show(body):
        check('leaf.invalid',article(body))
        p.evaluate('window.showOutline()')
        return p.locator('nav div button:first-child').all_text_contents()
    assert show(wx['html'])==['回到开头','一、阅读','（一）开始','1.2.3 子章节']
    h=''.join(f'<h{i}>标题{i}</h{i}><p>'+('文字。'*120)+'</p>' for i in range(1,7))
    assert len(show(h))==7
    pads=p.locator('nav div button:first-child').evaluate_all('(xs)=>xs.slice(1).map(x=>parseInt(x.style.paddingLeft))')
    assert len(set(pads))==6
    p.get_by_text('标题4',exact=True).last.click()
    assert abs(p.locator('h4').first.bounding_box()['y'])<30
    a=show((assets/'sample.html').read_text())
    assert len(a)==9,a
    pads=p.locator('nav div button:first-child').evaluate_all('(xs)=>xs.map(x=>parseInt(x.style.paddingLeft))')
    assert pads[3]==pads[6]>pads[2],pads
    p.locator('input').uncheck()
    assert len(p.locator('nav div button:first-child').all_text_contents())==6
    p.evaluate('window.closePanel()')
    p.wait_for_selector('mjx-container svg',timeout=8000)
    assert p.locator('mjx-container svg').count()==2
    p.locator('#ref1').click()
    assert p.locator('#fn1').evaluate("el=>el.classList.contains('focusRef')")
    p.locator("aside button:visible").last.click()
    eq=check('zhuanlan.zhihu.com',r"""<div class="Post-RichText"><p>正文<strong>重点</strong><i>斜体</i><sup id="ref"><a href="#end">1</a></sup></p>
    <img class="ztext-math" data-tex="x^{2}+y^{2}" src="https://m.invalid/eq.png">
    <span class="katex-display"><annotation encoding="application/x-tex">\frac{1}{3}</annotation></span>
    <math><mfrac><mi>a</mi><mi>b</mi></mfrac></math><p>末段</p></div><footer><p id="end">文末注释<a href="#ref">↩</a></p></footer>""")
    assert not eq['images'] and '文末注释' in eq['html'] and 'font-weight: 700' in eq['html'],eq
    check('leaf.invalid',article(eq['html']))
    p.wait_for_selector('mjx-container svg',timeout=8000)
    assert p.locator('mjx-container svg').count()==3
    assert p.locator('mjx-merror').count()==0
    p.evaluate("window.initNotes('[{\"index\":0,\"text\":\"重点\"}]')")
    assert p.locator('mark').inner_text()=='重点'
    p.evaluate('window.showNotes()')
    p.get_by_text('编辑',exact=True).last.click()
    p.get_by_text('删除',exact=True).click()
    assert p.locator('mark').count()==1
    p.get_by_text('确认删除',exact=True).click()
    assert p.locator('mark').count()==0
    check('leaf.invalid',article('<p>价格从 $5 涨到 $10，预算 $1,000 到 $2,000，原价$50元现价$30元。</p>'))
    assert p.locator('script[src="math.js"]').count()==0 and p.evaluate('window.MathJax===undefined')
    check('leaf.invalid',article('<p>质能方程 $E=mc^2$，线性关系 $x + y = 1$，参数 $\\alpha_1$。</p>'))
    p.wait_for_selector('mjx-container svg',timeout=8000)
    assert p.locator('mjx-container svg').count()==3
    check('leaf.invalid',article('<p>单价 $5，公式 \\(x^2\\) 正常渲染。</p>'))
    p.wait_for_selector('mjx-container svg',timeout=8000)
    assert p.locator('mjx-container svg').count()==1
    print('PASS: MathJax, TeX, KaTeX, MathML, footnotes, annotations, currency filter')
    assert not errors,errors
    print('PASS: site selectors, fallback, sanitize, lazy images, headings, jump, strict mode')
    browser.close()
