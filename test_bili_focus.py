"""Regression test for assets/bili_focus.js (Bilibili mobile Watch Later reflow, touch & guard)."""
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

JS = Path("assets/bili_focus.js").read_text(encoding="utf-8")

LIST_HTML = """<!doctype html><html><head><meta charset="utf-8"><style>
body { margin: 0; }
.bili-header__bar { width: 1100px; min-width: 1100px; height: 64px; }
main.watchlater-list, .watchlater-list-slim { width: 1060px; }
.watchlater-list-grid { display: grid; grid-template-columns: repeat(4, 240px); gap: 16px; }
.video-card--grid { width: 240px; }
.list-header.normal { display: flex; width: 1060px; height: 74px; }
.list-header-options { display: flex; margin-left: 300px; }
footer.bili-footer { min-width: 999px; width: 999px; height: 492px; }
</style></head><body>
<div id="biliMainHeader"><div class="bili-header"><div class="bili-header__bar">
  <a id="nav-home" href="https://www.bilibili.com/">首页</a>
  <a id="nav-search" href="https://search.bilibili.com/all?keyword=test">搜索</a>
</div></div></div>
<div id="app" style="min-height: calc(100vh - 64px); min-width: 1060px;">
  <main class="watchlater-list">
    <div class="watchlater-list-title watchlater-list-slim">
      <div class="watchlater-list-title-left"><span class="watchlater-list-title__text">稍后再看</span><span class="watchlater-list-title__count">· 131</span></div>
      <div class="watchlater-list-title-right"><button class="vui_button order-btn">最近添加</button></div>
    </div>
    <div class="watchlater-list-nav">
      <div class="breadcrums-nav watchlater-list-slim">
        <div class="list-header normal"><div class="list-header-inner" style="display:flex;width:1060px">
          <div class="list-header-filter">
            <button class="list-header-filter__btn" id="btn-all">全部进度</button>
            <button class="list-header-filter__btn" id="btn-unwatched">未看完</button>
            <div class="list-header-filter__more"><button class="vui_button">更多筛选</button></div>
          </div>
          <div class="list-header-options">
            <label class="search-bar folded"><input id="wl-search" placeholder="搜索稍后再看"></label>
            <button class="vui_button action-btn" id="btn-clear">清除已看完</button>
            <button class="vui_button action-btn" id="btn-playall">播放全部</button>
          </div>
        </div></div>
      </div>
    </div>
    <div class="watchlater-list-container watchlater-list-grid watchlater-list-slim">
      <div class="video-card video-card--grid">
        <div class="video-card__left"><div class="bili-video-card"><div class="bili-video-card__wrap">
          <div class="bili-video-card__cover">
            <a class="bili-cover-card" id="card-1" target="_blank" href="//www.bilibili.com/list/watchlater/?bvid=BV1uTnP62Eu1&oid=117472841697065">
              <div class="bili-cover-card__thumbnail"><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7" width="240" height="150"></div>
            </a>
          </div>
          <div class="bili-video-card__details">
            <div class="bili-video-card__title"><a id="title-1" target="_blank" href="//www.bilibili.com/list/watchlater/?bvid=BV1uTnP62Eu1&oid=117472841697065">测试视频一</a></div>
            <div class="bili-video-card__subtitle"><a class="bili-video-card__author" id="author-1" target="_blank" href="//space.bilibili.com/12345">测试UP主</a></div>
          </div>
        </div></div></div>
      </div>
      <div class="video-card video-card--grid">
        <div class="video-card__left"><div class="bili-video-card"><div class="bili-video-card__wrap">
          <div class="bili-video-card__cover">
            <a class="bili-cover-card" id="card-2" target="_blank" href="//www.bilibili.com/list/watchlater/?bvid=BV1abc123456&oid=2">
              <div class="bili-cover-card__thumbnail"><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7" width="240" height="150"></div>
            </a>
          </div>
          <div class="bili-video-card__details">
            <div class="bili-video-card__title"><a id="title-2" target="_blank" href="//www.bilibili.com/list/watchlater/?bvid=BV1abc123456&oid=2">测试视频二</a></div>
          </div>
        </div></div></div>
      </div>
    </div>
    <div class="fixed-side-menu watchlater-list-slim"><a class="feed_back__link" href="//www.bilibili.com/blackboard/feedback">新版反馈</a></div>
  </main>
</div>
<footer class="bili-footer">页脚内容</footer>
</body></html>"""

PLAYER_HTML = """<!doctype html><html><head><meta charset="utf-8"><style>
body { margin: 0; }
#biliMainHeader { width: 1080px; height: 64px; }
#app.playlist-app, #mirror-vdcon.playlist-container { width: 1080px; display: flex; }
.playlist-container--left { width: 668px; }
.playlist-container--right { width: 350px; margin-left: 30px; }
#playerWrap, #bilibili-player, .bpx-player-container { width: 668px; height: 422px; }
.bpx-player-container[data-screen="mini"] { position: fixed; right: 20px; bottom: 50px; width: 320px; height: 180px; z-index: 9999; }
.bpx-player-sending-bar { width: 668px; height: 46px; display: flex; }
.video-info-container { width: 668px; height: 104px; }
.video-title, .video-title-href { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
#playlistToolbar { width: 668px; height: 56px; display: flex; }
.video-desc-container { width: 668px; }
.video-tag-container { width: 668px; height: 42px; }
#commentapp { width: 668px; }
.recommend-list-container { width: 350px; height: 800px; }
</style></head><body>
<div id="biliMainHeader"><div class="bili-header__bar">顶栏</div></div>
<div id="app" class="playlist-app">
  <div id="mirror-vdcon" class="playlist-container">
    <div class="playlist-container--left">
      <div class="video-info-container win">
        <h1 class="video-title"><a class="video-title-href" id="title-link" href="//www.bilibili.com/video/BV1uTnP62Eu1">一个很长的测试视频标题测试在390px手机屏幕下能否正常换行</a></h1>
        <div class="video-info-meta">8.3万播放 · 2026-12-20</div>
      </div>
      <div id="playerWrap" class="player-wrap">
        <div id="bilibili-player">
          <div class="bpx-player-container" id="bpx" data-screen="normal">
            <div class="bpx-player-primary-area">
              <div class="bpx-player-video-area"><video id="vid" width="668" height="376"></video></div>
              <div class="bpx-player-sending-bar">
                <div class="bpx-player-video-info">123人正在看，已装填456条弹幕</div>
                <div class="bpx-player-dm-root"><input class="bpx-player-dm-input" placeholder="发个友善的弹幕见证当下"></div>
                <button class="bpx-player-ctrl-web" id="web-full-btn" onclick="document.getElementById('bpx').setAttribute('data-screen','normal');window.__exitedWeb=true">网页全屏</button>
              </div>
            </div>
          </div>
        </div>
      </div>
      <div id="playlistToolbar" class="video-toolbar-container">
        <div class="video-toolbar-left"><button>点赞</button><button>投币</button><button>收藏</button></div>
      </div>
      <div class="video-desc-container"><div class="basic-desc-info">这是视频简介文本。</div></div>
      <div class="video-tag-container"><a href="https://search.bilibili.com/all?keyword=tag">干扰标签</a></div>
      <div id="commentapp"><bili-comments id="bili-comments"></bili-comments></div>
    </div>
    <div class="playlist-container--right">
      <div class="up-panel-container">
        <a class="up-name" id="up-link" href="https://space.bilibili.com/438650801">某UP主</a>
        <button class="follow-btn" id="up-follow">+ 关注</button>
      </div>
      <div id="danmukuBox" class="danmaku-box">弹幕列表</div>
      <div class="action-list-container" id="wl-queue">
        <a id="next-wl" href="/list/watchlater/?bvid=BV1abc123456&oid=2">下一条稍后再看</a>
      </div>
      <div class="recommend-list-container" id="recs">
        <a id="rec-link" href="https://www.bilibili.com/video/BV999999">推荐视频不要看</a>
      </div>
    </div>
  </div>
</div>
<script>
// Build realistic nested open Shadow DOM inside <bili-comments> matching Bilibili Lit components
const host = document.getElementById('bili-comments');
const sr = host.attachShadow({mode: 'open'});
sr.innerHTML = `<div id="contents">
  <div id="feed">
    <bili-comment-thread-renderer id="t1"></bili-comment-thread-renderer>
  </div>
  <div id="sticky-composer" style="position:fixed;bottom:0;left:0;width:390px;height:68px;background:#fff">底部悬浮评论框</div>
</div>`;
const t1 = sr.getElementById('t1');
const t1sr = t1.attachShadow({mode: 'open'});
t1sr.innerHTML = `<style>#div{margin-left:80px;border-bottom:1px solid #eee}</style>
  <bili-comment-renderer id="c1"></bili-comment-renderer>
  <bili-comment-replies-renderer id="r1"></bili-comment-replies-renderer>
  <div id="div"></div>`;
const c1 = t1sr.getElementById('c1');
const c1sr = c1.attachShadow({mode: 'open'});
c1sr.innerHTML = `<style>#body{position:relative;padding-left:80px;padding-top:22px}#user-avatar{position:absolute;left:20px;top:22px;width:48px;height:48px}#main,#content{width:100%}</style>
  <div id="body"><div id="user-avatar"></div><div id="main">
    <div id="header"><a id="shadow-user" href="https://space.bilibili.com/9999">评论用户A</a></div>
    <div id="content"><a id="shadow-search" href="https://search.bilibili.com/all?keyword=hot">热搜词条</a><span id="shadow-text">这条 Shadow DOM 评论必须占满整行宽度且完整保留可见！</span></div>
    <div id="footer"><button id="shadow-expand" onclick="window.__shadowExpanded=true">展开回复</button></div>
  </div></div>`;
const r1 = t1sr.getElementById('r1');
const r1sr = r1.attachShadow({mode: 'open'});
r1sr.innerHTML = `<style>#expander{padding-left:80px}</style><div id="expander"><bili-comment-reply-renderer id="rr1"></bili-comment-reply-renderer></div>`;
const rr1 = r1sr.getElementById('rr1');
const rr1sr = rr1.attachShadow({mode: 'open'});
rr1sr.innerHTML = `<style>#body{position:relative;padding:8px 0 8px 34px}#user-avatar{position:absolute;left:0;width:24px;height:24px}#main{width:100%;overflow:hidden}</style>
  <div id="body"><div id="user-avatar"></div><div id="main">回复正文占满整行</div><div id="footer">2026-12-22</div></div>`;
</script>
</body></html>"""

PASSPORT_HTML = """<!doctype html><html><head><meta charset="utf-8"></head><body>
<div id="passport-login" style="width:600px;height:400px">B站登录页（短信/扫码/极验）</div>
</body></html>"""


def exercise_touch(page):
    # Desktop-origin content with awkward names, changing WebView size while
    # preserving the document, as on phones with rotation or split-screen.
    page.goto("https://www.bilibili.com/watchlater/list")
    page.evaluate("""() => {
        const card = document.querySelector('.video-card')
        const root = card.parentNode
        for (let i = 0; i < 4; i++) {
            const copy = card.cloneNode(true)
            copy.querySelectorAll('[id]').forEach(e => e.removeAttribute('id'))
            root.appendChild(copy)
        }
        document.querySelector('#title-1').textContent = '片段编号' + 'BCN007'.repeat(12)
        document.querySelector('#author-1').textContent = 'VeryLongName'.repeat(8)
    }""")
    page.evaluate(JS + "\nwindow.__leafBiliApply({unlocked:false});")
    for w, h, cols in ((320, 640, 2), (360, 740, 2), (600, 380, 3), (844, 390, 4)):
        page.set_viewport_size({"width": w, "height": h})
        page.wait_for_function("w => innerWidth === w", arg=w)
        layout = page.evaluate("""() => {
            const boxes = Array.from(document.querySelectorAll('.video-card'), n=>n.getBoundingClientRect())
            const targets = Array.from(document.querySelectorAll('.list-header button,.search-bar,.order-btn'), n=>n.getBoundingClientRect())
            const author = document.querySelector('#author-1').getBoundingClientRect()
            return {
                cols:boxes.filter(r=>r.y===boxes[0].y).length,
                bounded:boxes.every(r=>r.left>=0 && r.right<=innerWidth+1) && author.right<=boxes[0].right+1,
                touch:targets.every(r=>r.height>=44 && r.left>=0 && r.right<=innerWidth+1),
                titleHeight:document.querySelector('.bili-video-card__title').clientHeight,
                styles:document.querySelectorAll('#leaf-bili-focus-style').length
            }
        }""")
        assert layout['cols'] == cols and layout['bounded'] and layout['touch'], (w, layout)
        assert 32 <= layout['titleHeight'] <= 64 and layout['styles'] == 1, (w, layout)

    page.set_viewport_size({"width": 320, "height": 640})
    page.evaluate("""() => {
        document.querySelector('.watchlater-list-grid').classList.remove('watchlater-list-grid')
        document.querySelector('.search-bar').classList.remove('folded')
    }""")
    search = page.locator('#wl-search')
    search.tap()
    search.fill('已收藏')
    assert page.evaluate('window.__leafBiliBack()')
    assert search.input_value() == '已收藏'
    assert not page.evaluate('window.__leafBiliBack()')
    assert page.evaluate("""() => {
        const cover = document.querySelector('#card-1').getBoundingClientRect()
        const title = document.querySelector('.bili-video-card__title').getBoundingClientRect()
        const search = document.querySelector('#wl-search').getBoundingClientRect()
        return cover.width>=90 && title.width>=130 && title.left>cover.right && title.right<=320
            && search.right<=320 && search.width>=280
    }""")

    page.goto("https://www.bilibili.com/list/watchlater/?bvid=BV1uTnP62Eu1")
    page.evaluate("""() => {
        document.getElementById('title-link').textContent = '视频主题' + 'LongToken'.repeat(10)
        document.querySelector('.basic-desc-info').textContent = 'https://example.com/' + 'about'.repeat(20)
        const buttons = document.querySelector('.video-toolbar-left')
        for(const name of ['点赞1.3万', '投币2365', '收藏意向', '分享此视频']){
            buttons.appendChild(Object.assign(document.createElement('button'), {innerText:name}))
        }
        document.querySelector('.bpx-player-sending-bar').insertAdjacentHTML('beforeend',
           '<button class="bpx-player-ctrl-full" id="full-button" onclick="window.exitedFull=true">全屏</button>')
    }""")
    # Repeated native injection must not duplicate styles or handlers.
    for _ in range(2):
        page.evaluate(JS + "\nwindow.__leafBiliApply({unlocked:false});")
    page.evaluate("""() => {
        const replies = document.querySelector('bili-comments').shadowRoot.getElementById('t1')
            .shadowRoot.getElementById('r1').shadowRoot.getElementById('expander')
        const reply = document.createElement('bili-comment-reply-renderer')
        reply.id = 'late-reply'
        reply.attachShadow({mode:'open'}).innerHTML =
          '<div id="body" style="width:720px;padding-left:100px"><div id="main">' +
          '长回复' + 'XYZ'.repeat(80) + '</div></div>'
        replies.appendChild(reply)
    }""")
    page.wait_for_function("""() => document.querySelector('bili-comments').shadowRoot.getElementById('t1')
        .shadowRoot.getElementById('r1').shadowRoot.getElementById('late-reply').shadowRoot.getElementById('leaf-bili-shadow-style')""")
    for w, h in ((320, 640), (412, 820), (844, 390)):
        page.set_viewport_size({"width": w, "height": h})
        page.wait_for_function("w => innerWidth === w", arg=w)
        info = page.evaluate("""() => {
            const video = document.querySelector('#vid').getBoundingClientRect()
            const r = document.querySelector('bili-comments').shadowRoot.getElementById('t1').shadowRoot.getElementById('r1').shadowRoot
            const late = r.getElementById('late-reply').shadowRoot.getElementById('body')
            const nodes = [late, ...document.querySelectorAll('.video-toolbar-left button,.bpx-player-sending-bar button,#title-link,.basic-desc-info')]
            return { video, expanderBorder:getComputedStyle(r.getElementById('expander')).borderLeftWidth,
                     inside:nodes.every(n=>n.getBoundingClientRect().left>=0 && n.getBoundingClientRect().right<=innerWidth+1 && n.scrollWidth<=n.clientWidth+1) }
        }""")
        assert info['inside'] and info['expanderBorder'] == '0px', (w, info)
        assert w-1 <= info['video']['width'] <= w+1, (w, info)
        assert abs(info['video']['height'] - min(w * 9 / 16, h - 46)) < 2, (w, info)
    page.locator('#shadow-expand').tap()
    assert page.evaluate('window.__shadowExpanded === true')
    page.evaluate("document.querySelector('#bpx').dataset.screen='full'")
    assert page.evaluate("window.__leafBiliBack() && window.exitedFull && !window.__exitedWeb")


def main():
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.environ["CHROMIUM"], args=["--no-sandbox"])
        page = browser.new_page(viewport={"width": 390, "height": 844})
        errors = []
        page.on("pageerror", lambda e: errors.append(str(e)))

        def serve(route):
            u = route.request.url
            if "passport.bilibili.com" in u:
                route.fulfill(status=200, content_type="text/html", body=PASSPORT_HTML)
            elif "/list/watchlater" in u:
                route.fulfill(status=200, content_type="text/html", body=PLAYER_HTML)
            elif route.request.resource_type == "document":
                route.fulfill(status=200, content_type="text/html", body=LIST_HTML)
            else:
                route.abort()

        page.route("**/*", serve)

        # 1. Watch Later list page (/watchlater/list) at 390x844: verify reflow kills 1060px overflow
        page.goto("https://www.bilibili.com/watchlater/list")
        assert page.evaluate("document.documentElement.scrollWidth") > 900, "Fixture should overflow before reflow"
        page.evaluate("()=>{window.__events=[];window.LeafBili={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafBiliApply({unlocked:false});")

        sw = page.evaluate("document.documentElement.scrollWidth")
        iw = page.evaluate("window.innerWidth")
        assert sw <= iw + 1, f"List page still overflows horizontally: scrollWidth={sw} > innerWidth={iw}"
        assert page.locator("#biliMainHeader").is_hidden()
        assert page.locator("footer.bili-footer").is_hidden()
        assert page.locator(".fixed-side-menu").is_hidden()
        assert page.locator("#btn-unwatched").is_visible()
        assert page.locator("#wl-search").is_visible()
        assert page.locator("#btn-playall").is_visible()
        # Filter row and action row must stack vertically inside 390px (never pushed past right edge)
        fb = page.locator("#btn-all").bounding_box()
        pb = page.locator("#btn-playall").bounding_box()
        assert fb and pb and pb["y"] > fb["y"] and pb["x"] + pb["width"] <= 391, (fb, pb)
        # Both cards fit side-by-side inside 390px (2-col grid) and target="_blank" stripped
        b1 = page.locator("#card-1").bounding_box()
        b2 = page.locator("#card-2").bounding_box()
        assert b1 and b2 and b1["x"] + b1["width"] <= 391 and b2["x"] + b2["width"] <= 391, (b1, b2)
        assert abs(b1["y"] - b2["y"]) < 5 and b2["x"] > b1["x"], f"Expected 2-col row: {b1}, {b2}"
        assert page.locator("#card-1").get_attribute("target") is None
        assert ["ready"] in page.evaluate("window.__events")

        # 2. URL allowlist checks
        checks = page.evaluate("""() => ({
            wlList: __leafBiliIsAllowed('https://www.bilibili.com/watchlater/list'),
            wlRoot: __leafBiliIsAllowed('https://www.bilibili.com/watchlater/'),
            wlPlayer: __leafBiliIsAllowed('https://www.bilibili.com/list/watchlater/?bvid=BV1uTnP62Eu1&oid=123'),
            wlMedia: __leafBiliIsAllowed('https://www.bilibili.com/medialist/play/watchlater/p1'),
            bangumi: __leafBiliIsAllowed('https://www.bilibili.com/bangumi/play/ep12345'),
            passport: __leafBiliIsAllowed('https://passport.bilibili.com/login?gourl=https%3A%2F%2Fwww.bilibili.com%2Fwatchlater%2Flist'),
            homeBlocked: __leafBiliIsAllowed('https://www.bilibili.com/'),
            videoBlocked: __leafBiliIsAllowed('https://www.bilibili.com/video/BV1uTnP62Eu1'),
            searchBlocked: __leafBiliIsAllowed('https://search.bilibili.com/all?keyword=ai'),
            spaceBlocked: __leafBiliIsAllowed('https://space.bilibili.com/438650801'),
            dynamicBlocked: __leafBiliIsAllowed('https://t.bilibili.com/'),
            liveBlocked: __leafBiliIsAllowed('https://live.bilibili.com/123'),
            mobileBlocked: __leafBiliIsAllowed('https://m.bilibili.com/watchlater'),
            appSchemeBlocked: __leafBiliIsAllowed('bilibili://video/BV1uTnP62Eu1'),
            externalBlocked: __leafBiliIsAllowed('https://evil.example/watchlater/list')
        })""")
        assert checks["wlList"] and checks["wlRoot"] and checks["wlPlayer"] and checks["wlMedia"] and checks["bangumi"] and checks["passport"], checks
        assert not any(checks[k] for k in ("homeBlocked","videoBlocked","searchBlocked","spaceBlocked","dynamicBlocked","liveBlocked","mobileBlocked","appSchemeBlocked","externalBlocked")), checks

        # 3. Watch Later player page (/list/watchlater/) at 390x844
        page.goto("https://www.bilibili.com/list/watchlater/?bvid=BV1uTnP62Eu1&oid=117472841697065")
        assert page.evaluate("document.documentElement.scrollWidth") > 900, "Player fixture should overflow before reflow"
        page.evaluate("()=>{window.__events=[];window.LeafBili={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafBiliApply({unlocked:false});")

        sw2 = page.evaluate("document.documentElement.scrollWidth")
        iw2 = page.evaluate("window.innerWidth")
        assert sw2 <= iw2 + 1, f"Player page still overflows horizontally: scrollWidth={sw2} > innerWidth={iw2}"
        assert page.locator("#biliMainHeader").is_hidden()
        assert page.locator("#recs").is_hidden(), "Recommendations must be hidden"
        assert page.locator(".video-tag-container").is_hidden(), "Tags must be hidden"
        assert page.locator("#danmukuBox").is_hidden(), "Danmaku sidebar box must be hidden"
        assert page.locator("#up-follow").is_hidden(), "Follow button must be hidden"
        # Video player sits at the top ABOVE title, full width <= 390px
        pbox = page.locator("#playerWrap").bounding_box()
        tbox = page.locator(".video-info-container").bounding_box()
        assert pbox and tbox and pbox["y"] < tbox["y"], f"Player should sit above title: player={pbox}, title={tbox}"
        assert pbox["width"] <= 391 and pbox["width"] >= 370, pbox
        # Watch Later queue panel stays visible and within 390px
        qbox = page.locator("#wl-queue").bounding_box()
        assert qbox and qbox["x"] + qbox["width"] <= 391, qbox

        # 4. Shadow DOM <bili-comments> kept visible, interactive, sticky bottom composer hidden, and links inside Shadow DOM blocked
        assert page.locator("#bili-comments").is_visible()
        shadow_style = page.evaluate("!!document.getElementById('bili-comments').shadowRoot.getElementById('leaf-bili-shadow-style')")
        assert shadow_style, "Shadow DOM style should be injected into <bili-comments>"
        sticky_disp = page.evaluate("getComputedStyle(document.getElementById('bili-comments').shadowRoot.getElementById('sticky-composer')).display")
        assert sticky_disp == "none", f"Bottom sticky comment composer must be hidden, got display={sticky_disp}"
        # Floating mini-player (data-screen="mini") must stay docked (not position:fixed) while comments stay uncovered
        page.evaluate("document.getElementById('bpx').setAttribute('data-screen','mini')")
        mini_pos = page.evaluate("getComputedStyle(document.getElementById('bpx')).position")
        assert mini_pos == "relative", f"Mini-player must not become fixed overlay, got position={mini_pos}"
        page.evaluate("document.getElementById('bpx').setAttribute('data-screen','normal')")
        # Long video title must wrap instead of clipping on 390px phone
        title_ws = page.evaluate("getComputedStyle(document.getElementById('title-link')).whiteSpace")
        assert title_ws == "normal", f"Video title must wrap, got white-space={title_ws}"
        # Full-width comment layout: 80px desktop left gutters removed on thread, comment body, replies, and reply item
        layout = page.evaluate("""() => {
            const t1 = document.getElementById('bili-comments').shadowRoot.getElementById('t1').shadowRoot;
            const c1 = t1.getElementById('c1').shadowRoot;
            const r1 = t1.getElementById('r1').shadowRoot;
            const rr1 = r1.getElementById('rr1').shadowRoot;
            return {
                divMl: getComputedStyle(t1.getElementById('div')).marginLeft,
                bodyPl: getComputedStyle(c1.getElementById('body')).paddingLeft,
                headerPl: getComputedStyle(c1.getElementById('header')).paddingLeft,
                contentWidth: c1.getElementById('content').getBoundingClientRect().width,
                repliesPl: getComputedStyle(r1.getElementById('expander')).paddingLeft,
                replyBodyPl: getComputedStyle(rr1.getElementById('body')).paddingLeft,
            };
        }""")
        assert layout["divMl"] == "0px" and layout["bodyPl"] == "0px" and layout["headerPl"] == "38px", layout
        assert layout["contentWidth"] >= 350, f"Comment content should span full phone width, got {layout}"
        assert layout["repliesPl"] == "12px" and layout["replyBodyPl"] == "0px", layout
        page.evaluate("document.getElementById('bili-comments').shadowRoot.getElementById('t1').shadowRoot.getElementById('c1').shadowRoot.getElementById('shadow-expand').click()")
        assert page.evaluate("window.__shadowExpanded === true")
        cur_url = page.evaluate("location.href")
        # Clicking disallowed search link inside nested Shadow DOM must be intercepted by composedPath() guard
        page.evaluate("document.getElementById('bili-comments').shadowRoot.getElementById('t1').shadowRoot.getElementById('c1').shadowRoot.getElementById('shadow-search').click()")
        assert page.evaluate("location.href") == cur_url, "Shadow DOM search link should be blocked"
        assert any(ev[0] == "blocked" for ev in page.evaluate("window.__events"))

        # 5. SPA pushState & window.open guards
        page.evaluate("history.pushState({}, '', '/video/BV1uTnP62Eu1')")
        assert page.evaluate("location.href") == cur_url, "/video/ pushState must be blocked"
        assert page.evaluate("window.open('https://www.bilibili.com/')") is None
        page.evaluate("history.pushState({}, '', '/list/watchlater/?bvid=BV1abc123456&oid=2')")
        assert "BV1abc123456" in page.evaluate("location.href"), "Switching video inside watchlater must work"

        # 6. Web fullscreen back helper
        assert page.evaluate("window.__leafBiliBack()") is False
        page.evaluate("document.getElementById('bpx').setAttribute('data-screen','web')")
        assert page.evaluate("window.__leafBiliBack()") is True
        assert page.evaluate("window.__exitedWeb === true")

        # 7. Passport login page untouched (no focus CSS injected, loginNeeded signaled)
        page.goto("https://passport.bilibili.com/login?gourl=https%3A%2F%2Fwww.bilibili.com%2Fwatchlater%2Flist")
        page.evaluate("()=>{window.__events=[];window.LeafBili={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafBiliApply({unlocked:false});")
        assert page.locator("#passport-login").is_visible()
        assert page.evaluate("!document.getElementById('leaf-bili-focus-style')"), "Passport page must not receive focus CSS"
        assert ["login"] in page.evaluate("window.__events")

        touch = browser.new_page(viewport={"width": 320, "height": 640}, is_mobile=True, has_touch=True, device_scale_factor=2)
        touch.route("**/*", serve)
        touch.on("pageerror", lambda e: errors.append(str(e)))
        exercise_touch(touch)
        assert not errors, errors
        print("PASS Bilibili Watch Later focus mode: 320–844px touch, responsive list & player, dynamic replies, player-first layout, Shadow DOM comments kept, recs/tags/header hidden, SPA/window.open/Back/login guards")
        browser.close()


if __name__ == "__main__":
    main()
