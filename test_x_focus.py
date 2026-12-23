"""Regression test for assets/x_focus.js (Portrait and landscape X Likes & Bookmarks focus mode without data-testid)."""
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

JS = Path("assets/x_focus.js").read_text(encoding="utf-8")

LIKES_HTML = """<!doctype html><html><head><meta charset="utf-8"><style>
body { margin: 0; font-family: sans-serif; }
.bottom-pill { position: fixed; bottom: 8px; left: 16px; width: 358px; height: 64px; background: #fff; }
.fab-chat { position: fixed; bottom: 86px; right: 16px; width: 52px; height: 52px; border-radius: 50%; background: #000; color: #fff; }
</style></head><body>
<main>
  <header style="position:sticky;top:0;background:#fff">
    <div id="hist-top-row"><button aria-label="返回">&lt;</button><span>历史</span></div>
    <div role="tablist" id="hist-tabs">
      <button role="tab" id="tab-bm" aria-selected="false">书签</button>
      <a role="tab" id="tab-likes" href="/i/history/likes" aria-selected="true">喜欢</a>
    </div>
  </header>
  <div id="feed">
    <article id="t-good">
      <a id="t-author" href="/Jack1114503">浮白</a>
      <a id="t-status" href="/Jack1114503/status/2134658326994788736">12月20日</a>
      <div lang="zh">这是一条真实的点赞推文内容</div>
      <a id="t-hash" href="/hashtag/AI">#AI</a>
    </article>
    <article id="t-ad">
      <a href="/GSKUS">GSK US</a>
      <span>广告</span>
      <div lang="en">Promoted ad tweet</div>
    </article>
  </div>
</main>
<div class="bottom-pill" id="bottom-pill">
  <nav aria-label="主要">
    <a id="nav-home" href="/home" aria-label="主页">主页</a>
    <a id="nav-explore" href="/explore" aria-label="探索">探索</a>
    <a id="nav-grok" href="/i/grok" aria-label="Grok">Grok</a>
  </nav>
</div>
<button class="fab-chat" id="fab-chat" aria-label="展开 Grok">G</button>
</body></html>"""

DETAIL_HTML = """<!doctype html><html><head><meta charset="utf-8"><style>
body { margin: 0; }
.cell { width: 390px; padding: 12px; box-sizing: border-box; }
.bottom-pill { position: fixed; bottom: 8px; left: 16px; width: 358px; height: 64px; background: #fff; }
</style></head><body>
<main>
  <div id="timeline">
    <div class="cell" id="cell-main">
      <article id="main-tweet">
        <a id="author-link" href="/Jack1114503">浮白</a>
        <button id="follow-btn" aria-label="关注 @Jack1114503">关注</button>
        <div lang="zh">主推文正文完整保留</div>
        <a id="photo-link" href="/Jack1114503/status/2134658326994788736/photo/1">查看图片</a>
      </article>
    </div>
    <div class="cell" id="cell-reply">
      <article id="reply-tweet"><div lang="zh">评论区回复必须完整保留可见！</div></article>
    </div>
    <div class="cell" id="cell-discover-hdr"><h2>发现更多</h2></div>
    <div class="cell" id="cell-discover-rec"><article id="rec-tweet"><div lang="zh">无关推荐推文必须隐藏</div></article></div>
  </div>
</main>
<div role="dialog" id="photo-modal" style="display:none">
  <button id="modal-close" aria-label="关闭" onclick="document.getElementById('photo-modal').style.display='none';window.__closedPhoto=true">X</button>
</div>
<div class="bottom-pill" id="detail-bottom-pill">
  <nav aria-label="Primary"><a href="/home">Home</a></nav>
</div>
</body></html>"""

LOGIN_HTML = """<!doctype html><html><head><meta charset="utf-8"></head><body>
<div id="login-box"><input autocomplete="username" placeholder="手机号码、邮件地址或用户名"></div>
</body></html>"""


BOOKMARKS_HTML = """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<style>
body {font:15px sans-serif;margin:0}
#react-root {min-width:1200px;display:flex}
header[role=banner] {width:250px}
main {width:990px;min-width:990px;margin-left:240px}
header,#column,#feed,.row,article {min-width:600px;width:600px}
#column {border:1px solid silver}
article {padding:12px}
article [lang] {white-space:nowrap;min-width:550px}
[role=group] {display:flex;width:510px;min-width:510px;height:24px;justify-content:space-between}
[role=group] button {padding:4px}
[role=tablist] {width:600px;display:flex}
[role=tab] {min-width:300px}
</style></head><body>
<div id="react-root">
<header role="banner"><nav aria-label="Primary"><a href="/home">主页</a></nav></header>
<main>
  <div id="column">
    <header>
      <div>历史记录</div>
      <div role="tablist">
        <button role="tab" id="bookmarks" onclick="history.pushState({},'', '/i/history/bookmarks')">书签</button>
        <button role="tab" id="likes" onclick="history.pushState({},'', '/i/history/likes')">喜欢</button>
      </div>
    </header>
    <div id="feed">
      <div class="row">
        <article>
          <strong>林中拾页</strong> <span>昨天</span>
          <div lang="zh" id="post">一条包含长链接的帖子，点击下方的操作可查看回复。<a href="/who/status/123" id="long-link"></a></div>
          <img width="1024" height="450" alt="示例图" src="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='1024' height='450'%3E%3Crect width='1024' height='450' fill='silver'/%3E%3C/svg%3E">
          <div role="group" aria-label="帖子操作">
            <button id="comments" onclick="document.querySelector('#later').hidden=false">回复 156</button>
            <button>转发</button><button>赞 234</button>
            <button id="bookmark" onclick="this.textContent='已收藏'">收藏</button>
            <button>分享</button>
          </div>
        </article>
      </div>
    </div>
    <div id="later" hidden>回复已展开</div>
  </div>
</main>
</div>
<script>document.getElementById('long-link').textContent='https://x.com/'+'example'.repeat(14)</script>
</body></html>"""


def check_mobile_layout(browser, serve, errors):
    page = browser.new_page(viewport={"width": 320, "height": 640}, is_mobile=True, has_touch=True)
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.route("**/*", serve)
    page.goto("https://x.com/i/history/bookmarks")
    page.evaluate(JS + "\nwindow.__leafXApply({unlocked:false});")
    page.evaluate(JS + "\nwindow.__leafXApply({unlocked:false});")
    assert page.locator("#leaf-x-focus-style").count() == 1
    assert page.locator('[role="banner"]').is_hidden()
    assert page.locator("#likes").is_visible()
    sizes = [(320, 640), (360, 780), (412, 915), (844, 390)]

    def check_bounds(selector, min_height=0):
        rects = page.locator(selector).evaluate_all("""els => els.map(el => {
            const b=el.getBoundingClientRect()
            return [b.x,b.right,b.height,el.clientWidth,el.scrollWidth,el.outerHTML.slice(0,55)]
        })""")
        assert rects, selector
        for rect in rects:
            x, right, height, cw, sw, _ = rect
            assert x >= -1 and right <= w + 1 and height >= min_height, (w, selector, rect)
            assert sw <= cw + 1, (w, selector, rect)

    for w, h in sizes:
        page.set_viewport_size({"width": w, "height": h})
        page.wait_for_function("width => innerWidth === width", arg=w)
        check_bounds('main,#column,#feed,.row,article,#post,img,[role="group"]')
        check_bounds('[role="tab"],[role="group"] button', 44)
        assert page.locator("img").evaluate("el=>Math.abs(el.height-el.width*450/1024)<1")
        if w > 620:
            col = page.locator("#column").bounding_box()
            assert abs(col["x"] * 2 + col["width"] - w) < 1
        assert page.locator("#post").bounding_box()["width"] >= min(w, 600) - 26
        assert page.locator("#post").evaluate("el=>el.scrollHeight<=el.clientHeight+1")
        assert page.locator("#column").evaluate("el=>getComputedStyle(el).borderLeftWidth==='0px'")
        page.locator("#likes").tap()
        assert page.url.endswith("/i/history/likes")
        page.locator("#bookmarks").tap()
        assert page.url.endswith("/i/history/bookmarks")
        page.locator("#comments").tap()
        assert page.locator("#later").is_visible()
        page.locator("#bookmark").tap()
        assert page.locator("#bookmark").inner_text() == "已收藏"

    # A virtualized feed may add an entire new desktop-width row without navigation.
    page.set_viewport_size({"width": 320, "height": 640})
    w = 320
    page.evaluate("""() => {
        document.getElementById("feed").insertAdjacentHTML('beforeend',
          '<div id="new-row" class="row"><article><div lang="zh">加载更多</div></article></div>')
    }""")
    page.wait_for_function("document.querySelector('#new-row').offsetWidth<=320")
    check_bounds("#new-row,#new-row article")

    # A post saying "Discover more" is content, not a recommendation heading.
    page.goto("https://x.com/who/status/123")
    page.evaluate("""() => {
        document.querySelector('#main-tweet').insertAdjacentHTML('beforeend','<span>发现更多</span>')
        document.querySelector('#reply-tweet').insertAdjacentHTML('beforeend','<span>Discover more</span>')
        document.querySelector('#photo-modal').insertAdjacentHTML('beforebegin','<div role="dialog" hidden><button aria-label="Close"></button></div>')
    }""")
    page.evaluate(JS + "\nwindow.__leafXApply({unlocked:false});")
    for w, h in sizes:
        page.set_viewport_size({"width": w, "height": h})
        page.wait_for_function("width => innerWidth === width", arg=w)
        assert page.locator("#reply-tweet").is_visible()
        assert page.locator("#main-tweet").is_visible()
        assert page.locator("#cell-discover-rec").is_hidden()
        check_bounds("#cell-main,#cell-reply,#main-tweet,#reply-tweet")
    page.evaluate("document.getElementById('photo-modal').style.display='block'")
    assert page.evaluate("window.__leafXBack()") is True
    assert page.locator("#photo-modal").is_hidden()
    page.evaluate("document.querySelector('#cell-discover-hdr').textContent='新的回复'")
    page.wait_for_selector("#cell-discover-rec", state="visible")
    page.close()


def main():
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.environ["CHROMIUM"], args=["--no-sandbox"])
        page = browser.new_page(viewport={"width": 390, "height": 844})
        errors = []
        page.on("pageerror", lambda e: errors.append(str(e)))

        def serve(route):
            u = route.request.url
            if "/i/flow/login" in u or "/i/jf/onboarding" in u:
                route.fulfill(status=200, content_type="text/html", body=LOGIN_HTML)
            elif "/i/history/bookmarks" in u:
                route.fulfill(status=200, content_type="text/html", body=BOOKMARKS_HTML)
            elif "/status/" in u:
                route.fulfill(status=200, content_type="text/html", body=DETAIL_HTML)
            elif route.request.resource_type == "document":
                route.fulfill(status=200, content_type="text/html", body=LIKES_HTML)
            else:
                route.abort()

        page.route("**/*", serve)

        # 1. Likes page (/i/history/likes): redundant top row, bottom pill, FAB & ads hidden; tabs & tweets kept
        page.goto("https://x.com/i/history/likes")
        page.evaluate("()=>{window.__events=[];window.LeafX={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafXApply({unlocked:false});")

        assert page.locator("#hist-top-row").is_hidden(), "Redundant < 历史 row should be hidden"
        assert page.locator("#tab-bm").is_visible() and page.locator("#tab-likes").is_visible()
        assert page.locator("#t-good").is_visible()
        assert page.locator("#t-ad").is_hidden(), "Promoted ad tweet must be hidden"
        assert page.locator("#bottom-pill").is_hidden(), "Floating bottom nav pill must be hidden"
        assert page.locator("#fab-chat").is_hidden(), "Floating Grok/Chat FAB must be hidden"
        assert ["ready"] in page.evaluate("window.__events")

        # Clicking author profile or hashtag must be blocked
        cur = page.evaluate("location.href")
        page.locator("#t-author").click()
        assert page.evaluate("location.href") == cur
        page.locator("#t-hash").click()
        assert page.evaluate("location.href") == cur
        assert any(ev[0] == "blocked" for ev in page.evaluate("window.__events"))

        # 2. URL allowlist checks
        checks = page.evaluate("""() => ({
            histLikes: __leafXIsAllowed('https://x.com/i/history/likes'),
            histBm: __leafXIsAllowed('https://x.com/i/history/bookmarks'),
            bm: __leafXIsAllowed('https://x.com/i/bookmarks'),
            legacyLikes: __leafXIsAllowed('https://x.com/MIKER16839888/likes'),
            status: __leafXIsAllowed('https://x.com/Jack1114503/status/2134658326994788736'),
            statusPhoto: __leafXIsAllowed('https://x.com/Jack1114503/status/2134658326994788736/photo/1'),
            article: __leafXIsAllowed('https://x.com/Jack1114503/article/123456'),
            loginFlow: __leafXIsAllowed('https://x.com/i/flow/login?redirect_after_login=%2Fi%2Fhistory%2Flikes'),
            jfOnboard: __leafXIsAllowed('https://x.com/i/jf/onboarding/web?redirect_after_login=%2Fi%2Fhistory%2Flikes&mode=login#/s/password/abc'),
            jfHost: __leafXIsAllowed('https://jf.x.com/onboarding/web?mode=login'),
            homeBlocked: __leafXIsAllowed('https://x.com/home'),
            rootBlocked: __leafXIsAllowed('https://x.com/'),
            exploreBlocked: __leafXIsAllowed('https://x.com/explore'),
            searchBlocked: __leafXIsAllowed('https://x.com/search?q=ai'),
            grokBlocked: __leafXIsAllowed('https://x.com/i/grok'),
            profileBlocked: __leafXIsAllowed('https://x.com/Jack1114503'),
            appSchemeBlocked: __leafXIsAllowed('twitter://timeline'),
            externalBlocked: __leafXIsAllowed('https://evil.example/i/history/likes')
        })""")
        assert all(checks[k] for k in ("histLikes","histBm","bm","legacyLikes","status","statusPhoto","article","loginFlow","jfOnboard","jfHost")), checks
        assert not any(checks[k] for k in ("homeBlocked","rootBlocked","exploreBlocked","searchBlocked","grokBlocked","profileBlocked","appSchemeBlocked","externalBlocked")), checks

        # 3. Tweet detail page: replies kept, follow/bottom-pill/"发现更多" recs hidden, SPA & window.open blocked
        page.goto("https://x.com/Jack1114503/status/2134658326994788736")
        page.evaluate("()=>{window.__events=[];window.LeafX={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafXApply({unlocked:false});")

        assert page.locator("#main-tweet").is_visible()
        assert page.locator("#reply-tweet").is_visible(), "Replies/comments must stay visible"
        assert page.locator("#follow-btn").is_hidden(), "Follow button must be hidden"
        assert page.locator("#detail-bottom-pill").is_hidden(), "Bottom nav pill must be hidden"
        assert page.locator("#cell-discover-hdr").is_hidden(), "发现更多 heading must be hidden"
        assert page.locator("#cell-discover-rec").is_hidden(), "Discover more recommended tweet must be hidden"

        cur_detail = page.evaluate("location.href")
        page.evaluate("history.pushState({}, '', '/home')")
        assert page.evaluate("location.href") == cur_detail, "/home pushState must be blocked"
        assert page.evaluate("window.open('https://x.com/explore')") is None
        page.evaluate("history.pushState({}, '', '/Jack1114503/status/2134658326994788736/photo/1')")
        assert "/photo/1" in page.evaluate("location.href"), "Photo lightbox pushState must be allowed"

        # 4. Back helper closes photo modal first
        page.evaluate("document.getElementById('photo-modal').style.display='block'")
        assert page.evaluate("window.__leafXBack()") is True
        assert page.evaluate("window.__closedPhoto === true")

        # 5. New /i/jf/onboarding/web login flow untouched across pushState hash steps (no focus CSS, loginNeeded signaled)
        page.goto("https://x.com/i/jf/onboarding/web?redirect_after_login=%2Fi%2Fhistory%2Flikes&mode=login")
        page.evaluate("()=>{window.__events=[];window.LeafX={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafXApply({unlocked:false});")
        assert page.locator("#login-box").is_visible()
        assert page.evaluate("!document.getElementById('leaf-x-focus-style')")
        page.evaluate("history.pushState({}, '', '/i/jf/onboarding/web?redirect_after_login=%2Fi%2Fhistory%2Flikes&mode=login#/s/password/step2')")
        assert "#/s/password/step2" in page.evaluate("location.href"), "Onboarding step pushState must not be blocked"
        assert ["login"] in page.evaluate("window.__events")

        check_mobile_layout(browser, serve, errors)
        assert not errors, errors
        print("PASS X Likes & Bookmarks focus mode: 320/360/390/412/844px, tap targets, dynamic feed, semantic selectors, chrome/FAB/ads/Discover-more hidden, replies kept, SPA/click/window.open/Back/login guards")
        browser.close()


if __name__ == "__main__":
    main()
