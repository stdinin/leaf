"""Offline mobile layout, gesture and navigation regression tests for Xiaohongshu Collections."""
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


# Simulate an unresponsive desktop SPA. Dimensions and inline positioning are
# intentionally much larger than a phone. No requests go to the actual site.
DESKTOP_CSS = """
body {font:15px sans-serif; color: #232323;}
a {text-decoration:none;color:inherit}
#global,.main-container,#userPageContainer,.feeds-container {width:1170px;min-width:1170px;margin-left:160px}
.sub-tab-list {width:900px}
.sub-tab-list .active {font-weight:700}
.feeds-container {position:relative;height:5000px}
.note-item,.board-item {position:absolute;width:260px}
.note-item .cover {display:block;position:relative;height:350px;overflow:hidden;border-radius:9px}
.note-item .cover img {position:absolute;width:100%;height:100%}
.note-item .footer {padding:6px 4px}
.note-item .title {display:block;font-weight:600}
.note-item .author-link {display:block;color:#666;font-size:13px;margin-top:4px}
.note-detail-mask {position:fixed;left:42px;top:40px;width:1052px;height:780px;background:white}
.note-container {display:flex;width:980px;height:720px;transform:translate(65px,20px);overflow:hidden}
.media-container,.xhs-slider-container {width:610px;height:720px}
.interaction-container {width:370px;min-width:370px;overflow:hidden}
.note-scroller {width:370px;overflow-y:auto;height:450px}
.note-content,.comments-container {width:370px;padding:24px}
.note-content h1 {margin-top:0}
.note-content .bottom-container {font-size:13px;color:#666}
.comment-item .content {white-space:nowrap}
.show-more {color:#487ba4}
.close-box {position:absolute;left:-50px;top:-50px}
"""

# Simulate SPA updates without rebuilding the document. The same nodes retain
# their original event handlers and can be tapped before and after rotation.
DESKTOP_SETUP = """() => {
    window.inFavCount = 0
    window.LeafXhs = {onInFav: () => inFavCount++}
    const list = document.querySelector('.feeds-container')
    const template = list.firstElementChild.cloneNode(true)
    list.textContent = ''
    const picture = (i, w, h) => {
        const fill = ['#86a6b9','#cb8e5d','#658879','#c6a28e'][i%4]
        const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}"><rect width="100%" height="100%" fill="${fill}"/></svg>`
        return 'data:image/svg+xml,' + encodeURIComponent(svg)
    }
    window.appendNotes = n => {
        for(let j=0;j<n;j++){
            const i=list.children.length
            const card=template.cloneNode(true)
            card.querySelectorAll('[id]').forEach(el=>el.removeAttribute('id'))
            card.style.transform = 'translate('+(i%4*280)+'px,'+(Math.floor(i/4)*420)+'px)'
            const img=new Image()
            img.src=picture(i,240,300)
            card.querySelector('.cover').replaceChildren(img)
            card.querySelector('.title').textContent=['清晨的山顶','书桌上的一束花','成都小吃记录','散步时遇见的猫'][i%4]
            if(i===7)card.querySelector('.title').textContent='LongTitle'.repeat(9)
            card.querySelector('.cover').onclick = e => {
                e.preventDefault()
                history.pushState({},'',e.currentTarget.href)
                document.getElementById('modal').style.display='block'
            }
            list.append(card)
        }
    }
    appendNotes(12)
    document.querySelector('#sub-board').onclick=()=>{window.boardTapped=true}
    document.querySelector('.xhs-slider-container img').src=picture(1,750,1250)
    document.querySelector('#detail-desc').append(' 很长的正文。'.repeat(38))
    document.querySelector('.comment-item .content').append('LongComment'.repeat(25))
    document.querySelector('#modal-close').textContent='×'
}"""


def mobile_layout(browser):
    page = browser.new_page(viewport={"width": 320, "height": 640}, is_mobile=True, has_touch=True)
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.set_default_timeout(10000)
    page.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=PROFILE_HTML)
               if r.request.resource_type == "document" else r.abort())
    page.goto(f"https://www.xiaohongshu.com/user/profile/{OWN_UID}?tab=fav&subTab=note")
    page.add_style_tag(content=DESKTOP_CSS)
    page.evaluate(DESKTOP_SETUP)
    page.evaluate(JS + "\nwindow.__leafXhsApply({uid:'', unlocked:false});")
    page.wait_for_function("innerWidth === 320")
    page.locator("#sub-board").tap()
    assert page.evaluate("window.boardTapped")
    assert page.locator("#sub-board").bounding_box()["height"] >= 44

    for width, height, columns in [(320, 640, 2), (390, 844, 2), (640, 320, 3), (844, 390, 4)]:
        page.set_viewport_size({"width": width, "height": height})
        page.wait_for_function("w => innerWidth === w", arg=width)
        assert page.evaluate("document.documentElement.scrollWidth") <= width, width
        boxes = page.locator(".feeds-container .note-item").evaluate_all(
            "els => els.map(el => el.getBoundingClientRect().toJSON())")
        assert sum(b["top"] == boxes[0]["top"] for b in boxes) == columns, boxes
        assert all(0 <= b["left"] < b["right"] <= width for b in boxes), boxes
        assert all(b["bottom"] <= boxes[i+columns]["top"] for i, b in enumerate(boxes[:-columns]))
        assert page.locator(".cover").first.bounding_box()["height"] > 100, "Collapsed cover"
        assert page.locator("#modal").is_hidden()
    page.evaluate("appendNotes(4)")
    page.wait_for_timeout(200)
    assert page.locator(".note-item").count() == 16
    assert page.evaluate("inFavCount") == 1, "Repeated WebView notifications while browsing"
    page.set_viewport_size({"width": 320, "height": 640})
    page.locator(".note-item .cover").nth(8).tap()
    assert page.locator("#modal").is_visible()
    assert "xsec_token=TOK123" in page.url
    assert page.evaluate("scrollY") > 0
    for width, height in [(320,640), (844,390), (390,844)]:
        page.set_viewport_size({"width": width, "height": height})
        page.wait_for_function("w => innerWidth === w", arg=width)
        # A responsive grid legitimately changes height and anchor after
        # rotation. The foreground scroll must leave that new position alone.
        list_y = page.evaluate("scrollY")
        assert page.locator("#noteContainer").evaluate("el=>el.scrollWidth<=el.clientWidth")
        close = page.locator("#modal-close").bounding_box()
        assert close["width"] >= 44 and close["height"] >= 44
        assert 0 <= close["x"] <= width-close["width"] and close["y"] >= 0
        media = page.locator(".media-container img").bounding_box()
        body = page.locator(".interaction-container").bounding_box()
        assert 100 < media["height"] <= height
        assert media["x"] >= 0 and media["x"] + media["width"] <= width
        if width < height:
            assert body["y"] >= media["y"] + media["height"] - 1
            assert body["width"] == width
        else:
            assert body["x"] >= media["x"] + media["width"] - 1
            assert body["x"] + body["width"] <= width
        assert page.locator(".comment-item").evaluate("el=>el.scrollWidth<=el.clientWidth")
        assert page.locator("#expand-replies").bounding_box()["height"] >= 44
        page.evaluate("window.__expandedReplies=false")
        page.locator("#expand-replies").tap()
        assert page.evaluate("window.__expandedReplies"), "Comment replies are unreachable"
        assert page.evaluate("scrollY") == list_y, "Modal unexpectedly scrolled the feed"
        page.evaluate("""() => {
            document.querySelector('#noteContainer').scrollTop = 0
            document.querySelector('.interaction-container').scrollTop = 0
        }""")
    page.evaluate("""() => {
        const video = document.createElement('video')
        video.controls = true
        video.width = 1280
        video.height = 720
        document.querySelector('.media-container').replaceChildren(video)
    }""")
    video = page.locator("video[controls]").bounding_box()
    assert 0 < video["width"] <= 390 and 0 < video["height"] <= 844
    page.locator("#modal-close").tap()
    assert page.locator("#modal").is_hidden()
    assert page.evaluate("scrollY") == list_y
    assert page.locator(".note-item .cover").nth(8).evaluate(
        "el=>el.getBoundingClientRect().top<innerHeight&&el.getBoundingClientRect().bottom>0")
    # The SPA can replace a desktop feed with a working native waterfall.
    # Preserve its positioning (including virtual offsets) while it fits.
    page.evaluate("""() => {
        const old = document.querySelector('.feeds-container')
        const feed = document.createElement('div')
        feed.className = 'feeds-container'
        for(const x of [0,195]){
            const note = document.createElement('section')
            note.className = 'note-item'
            note.style.cssText = 'width:184px;height:200px;transform:translate('+x+'px,600px)'
            note.textContent = '移动端原生瀑布流'
            feed.appendChild(note)
        }
        old.replaceWith(feed)
    }""")
    page.wait_for_timeout(250)
    card = page.locator(".note-item").last
    assert card.evaluate("el=>getComputedStyle(el).position==='absolute'")
    assert card.bounding_box()["x"] == 195
    # When the viewport shrinks further the native layout would be clipped.
    page.set_viewport_size({"width": 320, "height": 640})
    page.wait_for_function("document.documentElement.scrollWidth<=320")
    assert card.bounding_box()["x"] + card.bounding_box()["width"] <= 320
    # A board can arrive after hydration independently of the notes.
    page.evaluate("""() => {
        const board = document.createElement('div')
        board.className = 'feeds-container'
        board.innerHTML = '<a class="board-item" href="/board/abc123">假期旅行</a>'.repeat(4)
        document.querySelector('.feeds-container').replaceWith(board)
    }""")
    page.wait_for_function("""() => {
        const boards = document.querySelectorAll('.board-item')
        return boards[1].getBoundingClientRect().left >= boards[0].getBoundingClientRect().right
    }""")
    boards = page.locator(".board-item")
    assert boards.first.bounding_box()["height"] >= 44
    assert boards.last.bounding_box()["y"] > boards.first.bounding_box()["y"]
    # Deactivation removes all focus rules, preserving the original page.
    page.evaluate("window.__leafXhsApply({unlocked:true})")
    assert page.locator("#leaf-xhs-focus-style").count() == 0
    assert page.locator(".header-dual").is_visible()
    assert not errors, errors
    page.close()
    print("PASS Xiaohongshu mobile 320/390/640/844: adaptive grid, native waterfall, boards, touch, rotation, media, replies, feed position, deactivation")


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
        mobile_layout(browser)
        browser.close()


if __name__ == "__main__":
    main()
