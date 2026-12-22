"""Regression test for assets/x_focus.js (390x844 X Likes & Bookmarks focus mode without data-testid)."""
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

        assert not errors, errors
        print("PASS X Likes & Bookmarks focus mode: semantic selectors, chrome/FAB/ads/Discover-more hidden, replies kept, SPA/click/window.open/Back/login guards")
        browser.close()


if __name__ == "__main__":
    main()
