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
    # Generic extractor: vp-doc semantic container, noise stripping, noscript/lazy images, invalid image filtering
    vp=check('docs.example','''<div class="sidebar"><p>侧边栏目录导航条目内容很多很多</p></div>
    <main><div class="breadcrumb">首页 / 文档</div><div class="vp-doc"><h1>文档标题</h1>
    <div class="table-of-contents"><p>目录占位</p></div>
    <p>这是 VitePress 文档正文内容，需要完整提取出来。</p>
    <img src="https://pic1.zhimg.com/50/null_r.jpg">
    <img data-original="https://pic2.zhimg.com/v2-abc_null_720w.jpg">
    <img width="1" height="1" src="https://track.example/pixel.gif">
    <img src="data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg'></svg>">
    <img data-lazy-src="https://img.example/lazy.png">
    <img data-actualsrc="https://img.example/actual.png">
    <noscript><img src="https://img.example/noscript-only.png"></noscript>
    <noscript><img src="https://img.example/lazy.png"></noscript>
    <div class="share"><p>分享按钮</p></div><div class="related-posts"><p>相关推荐文章</p></div>
    <div id="comments"><p>评论区留言</p></div><div role="complementary"><p>补充推广</p></div>
    </div></main>''')
    assert vp['strategy']=='通用提取' and 'VitePress 文档正文' in vp['html'],vp
    assert all(noise not in vp['html'] for noise in ['侧边栏','首页 / 文档','目录占位','分享按钮','相关推荐','评论区留言','补充推广']),vp
    assert vp['images']==['https://img.example/lazy.png','https://img.example/actual.png','https://img.example/noscript-only.png'],vp
    assert vp['html'].count('src="i0"')==1,vp
    # High-frequency platforms: Bilibili opus, GitHub README / Issue, WeChat picture-message, Feishu
    bili=check('www.bilibili.com','<h1 class="opus-module-title">动态标题</h1><div class="opus-module-album"><img src="https://i0.hdslb.com/a.jpg"></div><div class="opus-module-content"><p>这是一条B站图文动态内容。</p></div>')
    assert bili['source']=='哔哩哔哩' and '图文动态' in bili['html'] and bili['images']==['https://i0.hdslb.com/a.jpg'],bili
    gh_readme=check('github.com','<div id="readme"><article class="markdown-body"><h1>Leaf</h1><p>仓库自述文件正文说明。</p></article></div>')
    assert gh_readme['source']=='GitHub' and '仓库自述文件' in gh_readme['html'],gh_readme
    gh_issue=check('github.com','<h1 class="gh-header-title">Issue 标题</h1><div class="comment-body markdown-body"><p>这是问题讨论的正文描述。</p></div>')
    assert gh_issue['title']=='Issue 标题' and '问题讨论' in gh_issue['html'],gh_issue
    wx_pic=check('mp.weixin.qq.com','<h1 id="activity-name">微信图集</h1><div id="img_list"><img data-src="https://mmbiz.qpic.cn/1.jpg"><img data-src="https://mmbiz.qpic.cn/2.jpg"></div><div id="js_content"><p>配文说明内容。</p></div>')
    assert wx_pic['images']==['https://mmbiz.qpic.cn/1.jpg','https://mmbiz.qpic.cn/2.jpg'] and '配文说明' in wx_pic['html'],wx_pic
    feishu=check('my.feishu.cn','<h1>飞书文档</h1><div class="docx-wrapper"><p>飞书在线文档正文内容。</p></div>')
    assert feishu['source']=='飞书' and '飞书在线文档' in feishu['html'],feishu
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
    # Strict mode is restored from saved outline settings, no longer a checkbox.
    p.evaluate("window.initOutline(JSON.stringify({items:{},smart:false}));window.showOutline()")
    strict=p.locator('#chapter-ui nav .toc-row button:first-child').all_text_contents()
    assert len(strict)==6 and strict==['回到开头']+p.locator('#article :is(h1,h2,h3,h4,h5,h6)').all_text_contents(),strict
    assert p.evaluate('window.closePanel()') and not p.evaluate('window.outlineOpen()')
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
    check('leaf.invalid',article('<p>单价 $5，公式 \\(x^2\\) 正常渲染。</p><img class="leaf-svg" src="i0">'))
    p.wait_for_selector('mjx-container svg',timeout=8000)
    assert p.locator('mjx-container svg').count()==1
    p.evaluate("document.documentElement.classList.add('night')")
    svg_style=p.locator('img.leaf-svg').evaluate("el=>{const s=getComputedStyle(el);return {bg:s.backgroundColor,op:s.opacity}}")
    assert svg_style['bg']=='rgb(245, 245, 242)' and svg_style['op']=='1',svg_style
    print('PASS: MathJax, TeX, KaTeX, MathML, footnotes, annotations, currency filter, night SVG')
    assert not errors,errors
    print('PASS: site selectors, fallback, sanitize, lazy images, headings, jump, strict mode')
    browser.close()
