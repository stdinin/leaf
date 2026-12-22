"""Regression test for assets/xhs_focus.js (390x844 Xiaohongshu collections-only focus mode)."""
import json
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

JS = Path("assets/xhs_focus.js").read_text(encoding="utf-8")
OWN_UID = "629e0933000000001000c274"
OTHER_UID = "5a1b2c3d0000000001009999"

PROFILE_HTML = f"""<!doctype html><html><head><meta charset="utf-8"></head><body>
<div id="global" class="layout ai-layout limit">
  <div class="header-dual header-dual-narrow">
    <div class="header-container">
      <header class="mask-paper">
        <a id="link-guide" href="/explore">小红书</a>
        <button class="reds-button-new min-width-search-icon">搜</button>
      </header>
    </div>
  </div>
  <div class="side-bar">
    <a href="/explore">发现</a>
    <a href="/user/profile/{OWN_UID}">我</a>
  </div>
  <div class="main-container" style="padding-top:72px">
    <div id="userPageContainer" class="user-page ai-mode">
      <div class="user"><div class="user-info">个人简介区域</div></div>
      <div class="reds-sticky-box user-page-sticky">
        <div class="tertiary center reds-tabs-list xhs-user-page-primary-tabs">
          <div class="reds-tab-item sub-tab-list" id="tab-note">笔记</div>
          <div class="reds-tab-item sub-tab-list active" id="tab-fav"><span class="lock-icon">🔒</span>收藏</div>
          <div class="reds-tab-item sub-tab-list" id="tab-like">点赞</div>
          <div class="reds-tab-item sub-tab-list" id="tab-hist">浏览记录</div>
          <div class="active-tag"></div>
        </div>
      </div>
      <div class="feeds-tab-container">
        <div class="tab-content-item">
          <div class="sub-tab-list">
            <div class="reds-tab-item active">笔记・12</div>
            <div class="reds-tab-item" id="sub-board">专辑・3</div>
            <div class="reds-tab-item">文件・1</div>
          </div>
          <div class="feeds-container">
            <section class="note-item">
              <a class="cover mask ld" id="card-cover" href="/user/profile/{OWN_UID}/686c7c6f000000000d0258be?xsec_token=TOK123&xsec_source=pc_user">封面</a>
              <div class="footer">
                <a class="title" id="card-title" href="/user/profile/{OWN_UID}/686c7c6f000000000d0258be?xsec_token=TOK123&xsec_source=pc_user">健身的好处</a>
                <a class="author-link" id="card-author" href="/user/profile/{OTHER_UID}?xsec_token=ABC">暴富小王</a>
              </div>
            </section>
          </div>
        </div>
      </div>
    </div>
  </div>
  <div class="bottom-menu-ai">
    <div class="channel-list">
      <a class="bottom-channel" id="nav-explore" href="/explore">发现</a>
      <a class="bottom-channel" id="nav-ai" href="/ai_chat">点点</a>
      <a class="bottom-channel" id="nav-me" href="/user/profile/{OWN_UID}">我</a>
    </div>
  </div>
  <div class="floating-btn-sets"><button>回顶部</button></div>
</div>
<div class="note-detail-mask" id="modal" style="display:none">
  <div class="close-box" id="modal-close" style="width:40px;height:40px" onclick="document.getElementById('modal').style.display='none';window.__closedModal=true">X</div>
  <div id="noteContainer" class="note-container">
    <div class="author">
      <div class="author-wrapper">
        <a id="modal-author" href="/user/profile/{OTHER_UID}">作者主页</a>
        <button class="follow-button" id="modal-follow">关注</button>
      </div>
    </div>
    <div class="media-container"><div class="xhs-slider-container"><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7" width="390" height="234"></div></div>
    <div class="interaction-container">
      <div class="note-scroller">
        <div class="note-content">
          <h1 id="detail-title" class="title">健身的好处那么多为什么还有很多人不健身？</h1>
          <div id="detail-desc" class="desc">正文内容保留 <a id="hash-tag" class="tag" href="/search_result?keyword=健身">#健身</a></div>
          <div id="guess-box"><div>猜你想搜</div><a href="/search_result?keyword=减肥">减肥</a></div>
          <div class="bottom-container">2026-12-20 上海</div>
        </div>
        <div class="comments-el" id="comments">
          <div class="comments-container">
            <div class="total">共 18 条评论</div>
            <div class="list-container">
              <div class="parent-comment">
                <div class="comment-item">
                  <a id="commenter" href="/user/profile/{OTHER_UID}">评论者A</a>
                  <span class="content">这条评论必须完整保留可见！</span>
                  <div class="show-more" id="expand-replies" onclick="window.__expandedReplies=true">展开 3 条回复</div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</div>
</body></html>"""

LOGIN_HTML = """<!doctype html><html><head><meta charset="utf-8"></head><body>
<div class="header-dual"><header>小红书</header></div>
<div class="login-container" style="width:320px;height:400px">手机号登录 / 扫码登录</div>
</body></html>"""


def main():
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.environ["CHROMIUM"], args=["--no-sandbox"])
        page = browser.new_page(viewport={"width": 390, "height": 844})
        errors = []
        page.on("pageerror", lambda e: errors.append(str(e)))

        def serve(route):
            u = route.request.url
            if "login-case" in u:
                route.fulfill(status=200, content_type="text/html", body=LOGIN_HTML)
            elif route.request.resource_type == "document":
                route.fulfill(status=200, content_type="text/html", body=PROFILE_HTML)
            else:
                route.abort()

        page.route("**/*", serve)

        # 1. Auto UID detection on first run (uid empty)
        page.goto(f"https://www.xiaohongshu.com/user/profile/{OWN_UID}?tab=fav&subTab=note")
        page.evaluate("()=>{window.__events=[];window.LeafXhs={onUid:u=>__events.push(['uid',u]),blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login'])}}")
        page.evaluate(JS + "\nwindow.__leafXhsApply({uid:'', unlocked:false});")
        events = page.evaluate("window.__events")
        assert ["uid", OWN_UID] in events, f"Expected onUid({OWN_UID}), got {events}"

        # 2. Focus mode CSS: chrome & non-fav tabs hidden, 收藏 + sub-tabs + cards visible
        assert page.locator(".header-dual").is_hidden()
        assert page.locator(".bottom-menu-ai").is_hidden()
        assert page.locator(".floating-btn-sets").is_hidden()
        assert page.locator("#userPageContainer .user").is_hidden()
        assert page.locator(".user-page-sticky").is_hidden()
        assert page.locator("#tab-note").is_hidden()
        assert page.locator("#tab-fav").is_hidden()
        assert page.locator("#tab-like").is_hidden()
        assert page.locator("#tab-hist").is_hidden()
        assert page.locator("#sub-board").is_visible()
        assert page.locator("#card-cover").is_visible()
        # Viewport meta injected for mobile CSS width
        vp = page.evaluate("document.querySelector('meta[name=viewport]').content")
        assert "width=device-width" in vp, vp

        # 3. URL allowlist checks (preserving xsec_token, blocking bare /explore, search, other user)
        checks = page.evaluate(f"""() => ({{
            favNote: __leafXhsIsAllowed('https://www.xiaohongshu.com/user/profile/{OWN_UID}?tab=fav&subTab=note', '{OWN_UID}'),
            favBoard: __leafXhsIsAllowed('https://www.xiaohongshu.com/user/profile/{OWN_UID}?tab=fav&subTab=board', '{OWN_UID}'),
            favFile: __leafXhsIsAllowed('https://www.xiaohongshu.com/user/profile/{OWN_UID}?tab=fav&subTab=file', '{OWN_UID}'),
            ownLikesBlocked: __leafXhsIsAllowed('https://www.xiaohongshu.com/user/profile/{OWN_UID}?tab=liked', '{OWN_UID}'),
            noteCard: __leafXhsIsAllowed('https://www.xiaohongshu.com/user/profile/{OWN_UID}/686c7c6f000000000d0258be?xsec_token=TOK123&xsec_source=pc_user', '{OWN_UID}'),
            noteDetail: __leafXhsIsAllowed('https://www.xiaohongshu.com/explore/686c7c6f000000000d0258be?xsec_token=TOK123&xsec_source=pc_user', '{OWN_UID}'),
            boardDetail: __leafXhsIsAllowed('https://www.xiaohongshu.com/board/abc123', '{OWN_UID}'),
            bareExploreBlocked: __leafXhsIsAllowed('https://www.xiaohongshu.com/explore', '{OWN_UID}'),
            searchBlocked: __leafXhsIsAllowed('https://www.xiaohongshu.com/search_result?keyword=ai', '{OWN_UID}'),
            otherUserBlocked: __leafXhsIsAllowed('https://www.xiaohongshu.com/user/profile/{OTHER_UID}', '{OWN_UID}'),
            appSchemeBlocked: __leafXhsIsAllowed('xhsdiscover://item/123', '{OWN_UID}'),
            externalBlocked: __leafXhsIsAllowed('https://evil.example/explore/123', '{OWN_UID}')
        }})""")
        assert checks["favNote"] and checks["favBoard"] and checks["favFile"] and checks["noteCard"] and checks["noteDetail"] and checks["boardDetail"], checks
        assert not (checks["ownLikesBlocked"] or checks["bareExploreBlocked"] or checks["searchBlocked"] or checks["otherUserBlocked"] or checks["appSchemeBlocked"] or checks["externalBlocked"]), checks

        # 4. SPA pushState guard blocks /explore and /search_result while allowing /explore/<id>?xsec_token=...
        before_href = page.evaluate("location.href")
        page.evaluate("history.pushState({}, '', '/explore')")
        assert page.evaluate("location.href") == before_href, "Bare /explore pushState should be blocked"
        page.evaluate("history.pushState({}, '', '/search_result?keyword=test')")
        assert page.evaluate("location.href") == before_href, "/search_result pushState should be blocked"
        page.evaluate("history.pushState({}, '', '/explore/686c7c6f000000000d0258be?xsec_token=TOK123&xsec_source=pc_user')")
        assert "xsec_token=TOK123" in page.evaluate("location.href"), "xsec_token must be preserved on note detail"

        # 5. Open note modal -> comments KEPT & interactive, "猜你想搜" & follow button HIDDEN, hashtag click BLOCKED
        page.evaluate("document.getElementById('modal').style.display='block'")
        page.wait_for_timeout(200)
        assert page.locator("#detail-title").is_visible()
        assert page.locator("#detail-desc").is_visible()
        assert page.locator("#comments").is_visible()
        assert page.locator(".comments-container .total").is_visible()
        assert page.locator("#guess-box").is_hidden(), "猜你想搜 must be hidden"
        assert page.locator("#modal-follow").is_hidden(), "Follow button must be hidden"
        # Expanding replies inside comments still works!
        page.locator("#expand-replies").click()
        assert page.evaluate("window.__expandedReplies === true")
        # Clicking hashtag search link is blocked (no navigation)
        cur_url = page.evaluate("location.href")
        page.locator("#hash-tag").click()
        assert page.evaluate("location.href") == cur_url, "Hashtag search navigation should be blocked"

        # 6. Android Back helper closes modal first, then returns false on second call
        assert page.evaluate("window.__leafXhsBack()") is True
        assert page.evaluate("window.__closedModal === true")
        assert page.locator("#modal").is_hidden()
        assert page.evaluate("window.__leafXhsBack()") is False

        # 7. Login modal case: never hides login dialog and calls loginNeeded()
        page.goto("https://www.xiaohongshu.com/explore?login-case=1")
        page.evaluate("()=>{window.__events=[];window.LeafXhs={onUid:u=>__events.push(['uid',u]),blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login'])}}")
        page.evaluate(JS + "\nwindow.__leafXhsApply({uid:'', unlocked:false});")
        assert page.locator(".login-container").is_visible(), "Login modal must stay visible"
        assert ["login"] in page.evaluate("window.__events"), page.evaluate("window.__events")

        assert not errors, errors
        print("PASS Xiaohongshu focus mode: UID detect, chrome hide, comments kept, guess-search hidden, SPA/click/Back guards, login intact")
        browser.close()


if __name__ == "__main__":
    main()
