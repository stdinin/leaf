"""Regression test for assets/dy_focus.js (Douyin Collections touch, rotation, live comments & guards)."""
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

JS = Path("assets/dy_focus.js").read_text(encoding="utf-8")

FAV_HTML = """<!doctype html><html><head><meta charset="utf-8"><style>
body { margin: 0; }
#root { width: 1024px; }
[data-e2e="douyin-navigation"] { position: fixed; left: 0; top: 56px; width: 72px; height: 600px; }
header { position: fixed; left: 72px; top: 0; width: 952px; height: 56px; }
[data-e2e="user-detail"] { width: 952px; margin-left: 72px; }
[data-e2e="user-post-list"], [data-e2e="scroll-list"] { width: 892px; }
[data-e2e="scroll-list"] ul { display: grid; grid-template-columns: repeat(3, 286px); gap: 16px; list-style: none; padding: 0; }
[data-e2e="scroll-list"] li { width: 286px; }
[data-e2e="page-footer"] { width: 952px; height: 350px; }
/* Video modal where desktop 336px #videoSideCard crushes .xgplayer to 54px before reflow */
.modal-video-container { position: fixed; inset: 0; display: flex; width: 390px; height: 844px; background: #000; }
#slideMode { flex: 1 1 auto; display: flex; position: relative; }
.xgplayer { flex: 1 1 auto; height: 844px; }
#rail { position: absolute; right: 8px; bottom: 120px; }
#videoSideCard { width: 336px; flex: 0 0 336px; height: 844px; background: #161823; color: #fff; }
</style></head><body style="min-width: 1024px;">
<div id="root">
  <div data-e2e="douyin-navigation"><a href="/">推荐</a><a href="/discover">精选</a></div>
  <header><input data-e2e="searchbar-input" placeholder="搜索你感兴趣的内容"></header>
  <div data-e2e="user-detail">
    <div id="profile-wrap">
      <div data-e2e="live-avatar">头像</div>
      <div data-e2e="user-info"><h1>飞猫队长</h1><div>关注 48</div></div>
    </div>
    <div id="user-tabbar">
      <div role="tablist" class="semi-tabs-bar semi-tabs-bar-line">
        <div role="tab" class="semi-tabs-tab" id="ptab-work">作品 17</div>
        <div role="tab" class="semi-tabs-tab semi-tabs-tab-active" id="ptab-fav" aria-selected="true">收藏</div>
      </div>
    </div>
    <div role="tablist" class="semi-tabs-bar semi-tabs-bar-button" id="sub-tabs">
      <div role="tab" class="semi-tabs-tab-button" id="sub-folder">收藏夹</div>
      <div role="tab" class="semi-tabs-tab-button" id="sub-video">视频</div>
    </div>
    <div data-e2e="user-post-list">
      <div data-e2e="scroll-list">
        <ul>
          <li><a id="vid-1" target="_blank" href="/video/7575178537243746722"><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7" width="286" height="380"><div>收藏视频一</div></a></li>
          <li><a id="vid-2" target="_blank" href="/video/7714265194037739427"><img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7" width="286" height="380"><div>收藏视频二</div></a></li>
        </ul>
      </div>
    </div>
  </div>
  <footer data-e2e="page-footer">抖音页脚</footer>
</div>

<div data-e2e="modal-video-container" class="modal-video-container" id="modal" style="display:none">
  <div id="modal-close" style="position:fixed;left:35px;top:35px;width:64px;height:64px" onclick="document.getElementById('modal').style.display='none';window.__closedModal=true"><svg width="20" height="20"></svg></div>
  <div id="slideMode" data-e2e="feed-active-video">
    <div class="xgplayer" id="player"><video id="vid"></video></div>
    <div id="rail">
      <div data-e2e="feed-follow-icon" id="follow-btn">+</div>
      <div data-e2e="feed-comment-icon" id="comment-btn" onclick="document.getElementById('videoSideCard').style.display='block'">评论 382</div>
      <div id="listen-btn">听抖音</div>
    </div>
  </div>
  <div id="videoSideCard" style="display:none">
    <div style="display:flex;align-items:center;justify-content:space-between;height:48px">
      <div role="tablist" class="semi-tabs-bar">
        <div role="tab" id="stab-ai">AI</div>
        <div role="tab" id="stab-cmt" aria-selected="true">评论</div>
        <div role="tab" id="stab-author">TA的作品</div>
        <div role="tab" id="stab-folder">收藏夹</div>
        <div role="tab" id="stab-rec">相关推荐</div>
      </div>
      <button id="side-close" aria-label="关闭" onclick="document.getElementById('videoSideCard').style.display='none';window.__closedSide=true"><svg width="16" height="16"></svg></button>
    </div>
    <div id="merge-all-comment-container">
      <div id="hot-search">大家都在搜：热带鱼芙芙</div>
      <div data-e2e="comment-list">
        <div data-e2e="comment-item" id="cmt-1">
          <a id="cmt-user" href="/user/MS4wLjABAAAA999">评论用户</a>
          <span>这条抖音评论必须完整保留可见！</span>
          <div class="comment-reply-expand-btn" id="expand-btn" onclick="window.__expanded=true">展开56条回复</div>
        </div>
      </div>
    </div>
  </div>
</div>
</body></html>"""

LOGIN_HTML = """<!doctype html><html><head><meta charset="utf-8"></head><body>
<div id="login-pannel" style="width:360px;height:420px">登录后即可观看喜欢、收藏的视频（扫码登录 / 验证码登录）</div>
</body></html>"""


def exercise_touch(page):
    page.goto("https://www.douyin.com/user/self?showTab=favorite_collection")
    page.evaluate("""() => {
        const tabs = document.getElementById('sub-tabs')
        for (const label of ['音乐', '合集', '短剧', '其他收藏']) {
            tabs.insertAdjacentHTML('beforeend','<div role="tab" class="semi-tabs-tab-button">'+label+'</div>')
        }
        tabs.lastElementChild.onclick = () => window.reachedLastTab = true
        const posts = document.querySelector('[data-e2e="user-post-list"]')
        const master = document.createElement('div')
        master.style.cssText = 'display:flex;width:940px'
        master.innerHTML = '<div id="folders" style="width:260px"><div>新建收藏夹</div>' +
            '<button>最爱的一组长视频</button>'.repeat(24) + '</div>'
        posts.before(master)
        master.appendChild(posts)
        const ul = document.querySelector('[data-e2e="scroll-list"] ul')
        for (let i = 0; i < 4; i++) {
            const node = ul.firstElementChild.cloneNode(true)
            node.querySelector('a').removeAttribute('id')
            ul.appendChild(node)
        }
        document.querySelector('#vid-1 div').textContent = '标题包含很长的单词' + 'long'.repeat(38)
        const comments = document.querySelector('[data-e2e="comment-list"]')
        comments.insertAdjacentHTML('beforeend', '<div data-e2e="comment-item" id="real-comment">大家都在搜这句话</div>')
        const items = '<div data-e2e="comment-item" style="min-width:440px">' + 'verylongword'.repeat(15) + '</div>'
        comments.insertAdjacentHTML('beforeend', items.repeat(16) + '<textarea id="draft">待发送的文字</textarea>')
        // An old, hidden DOM can coexist with the active sheet.
        document.getElementById('modal').insertAdjacentHTML('afterbegin',
            '<div id="relatedVideoCard" style="display:none"><button aria-label="关闭"></button></div>')
        document.getElementById('side-close').insertAdjacentHTML('beforebegin',
            '<button aria-label="关闭" style="display:none" onclick="window.closedWrong=true"></button>')
    }""")
    for _ in range(2):
        page.evaluate(JS + "\nwindow.__leafDyApply({unlocked:false});")
    for w, h, cols in ((320, 640, 2), (375, 812, 2), (600, 350, 3), (844, 390, 4)):
        page.set_viewport_size({"width":w, "height":h})
        page.wait_for_function("w => innerWidth === w", arg=w)
        grid = page.evaluate("""() => {
            const cards = Array.from(document.querySelectorAll('[data-e2e="scroll-list"] li'))
            const first = cards[0].getBoundingClientRect()
            const tabs = Array.from(document.querySelectorAll('#sub-tabs [role="tab"]'))
            const list = document.querySelector('#folders')
            return {
                cols:cards.filter(c=>c.getBoundingClientRect().y===first.y).length,
                fit:cards.every(c=>c.scrollWidth<=c.clientWidth+1 && c.getBoundingClientRect().right<=innerWidth-8),
                touch:tabs.every(t=>t.getBoundingClientRect().height>=44),
                folders:list.scrollHeight>list.clientHeight && list.clientHeight<=innerHeight*.32+1 && first.y<innerHeight*.7,
                poster:document.querySelector('#vid-1 img').getBoundingClientRect()
            }
        }""")
        assert grid['cols'] == cols and grid['fit'] and grid['folders'] and grid['touch'], (w, grid)
        assert abs(grid['poster']['height'] / grid['poster']['width'] - 4/3) < .01, (w, grid)

    page.set_viewport_size({"width":320,"height":640})
    page.locator('#sub-tabs [role="tab"]').last.tap()
    assert page.evaluate("window.reachedLastTab===true")

    # A fast tap before the first debounce tick must survive modal hydration.
    page.evaluate("""() => {
        history.pushState({}, '', '/user/self?modal_id=123&showTab=favorite_collection')
        document.getElementById('modal').style.display='flex'
        document.querySelector('#comment-btn').click()
    }""")
    page.wait_for_selector('.leaf-dy-side-open #videoSideCard')
    assert page.locator('#real-comment').is_visible()
    assert page.locator('#hot-search').is_hidden()
    assert page.locator('#side-close').bounding_box()['width'] >= 44
    assert page.locator('#modal-close').bounding_box()['height'] >= 44
    assert page.locator('#comment-btn').bounding_box()['height'] >= 44
    page.locator('#expand-btn').tap()
    assert page.evaluate('window.__expanded')
    for w, h in ((320,640), (412,820), (844,390), (390,844)):
        page.set_viewport_size({"width":w, "height":h})
        page.wait_for_function("w => innerWidth === w", arg=w)
        out = page.evaluate("""() => {
            const panel=document.querySelector('#videoSideCard')
            const feed=document.querySelector('#merge-all-comment-container')
            feed.scrollTop=64
            return {
                side:panel.getBoundingClientRect(), player:document.getElementById('player').getBoundingClientRect(),
                scrollable:feed.scrollTop>0 && feed.scrollWidth<=feed.clientWidth+1 && panel.scrollWidth<=panel.clientWidth+1,
                styles:document.querySelectorAll('#leaf-dy-focus-style').length
            }
        }""")
        player, side = out['player'], out['side']
        assert out['scrollable'] and out['styles']==1, (w, out)
        assert abs(side['right']-w)<1 and abs(side['bottom']-h)<1, (w, out)
        if w > h:
            assert 0.5*w <= player['width'] and abs(player['right']-side['left'])<1 and side['height']>=h-1, out
        else:
            assert player['width']>=w-1 and abs(player['bottom']-side['top'])<1 and side['width']>=w-1, out

    # An editor with a draft loses focus first. Closing the sheet restores video height.
    page.locator('#draft').focus()
    assert page.evaluate('__leafDyBack()')
    assert page.locator('#draft').input_value() == '待发送的文字' and page.locator('#videoSideCard').is_visible()
    assert page.evaluate('__leafDyBack()')
    page.wait_for_function("!document.querySelector('.leaf-dy-side-open')")
    assert page.locator('#player').bounding_box()['height'] >= 843
    assert page.evaluate('!window.closedWrong')
    page.locator('#comment-btn').tap()
    page.wait_for_selector('.leaf-dy-side-open #videoSideCard')
    page.locator('#side-close').tap()
    assert page.locator('#videoSideCard').is_hidden()
    assert page.evaluate('__leafDyBack()')
    assert page.locator('#modal').is_hidden()
    assert not page.evaluate('__leafDyBack()')

    # A new video that opened the sheet itself should dismiss it only once.
    page.evaluate("""() => {
        history.pushState({}, '', '/user/self?modal_id=456&showTab=favorite_collection')
        document.getElementById('modal').style.display='flex'
        document.getElementById('videoSideCard').style.display='block'
    }""")
    page.locator('#videoSideCard').wait_for(state='hidden')
    page.locator('#comment-btn').tap()
    page.wait_for_selector('.leaf-dy-side-open #videoSideCard')
    assert page.locator('#real-comment').is_visible() and page.locator('#stab-folder').is_visible()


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
                route.fulfill(status=200, content_type="text/html", body=FAV_HTML)
            else:
                route.abort()

        page.route("**/*", serve)

        # 1. Collections page at 390x844: kills 1024px overflow, hides sidebar/header/profile/tabbar/footer, 2-col grid
        page.goto("https://www.douyin.com/user/self?showTab=favorite_collection")
        assert page.evaluate("document.documentElement.scrollWidth") > 900, "Fixture should overflow before reflow"
        page.evaluate("()=>{window.__events=[];window.LeafDy={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafDyApply({unlocked:false});")

        sw = page.evaluate("document.documentElement.scrollWidth")
        iw = page.evaluate("window.innerWidth")
        assert sw <= iw + 1, f"Douyin list still overflows horizontally: scrollWidth={sw} > innerWidth={iw}"
        assert page.locator('[data-e2e="douyin-navigation"]').is_hidden()
        assert page.locator("header").is_hidden()
        assert page.locator("#profile-wrap").is_hidden()
        assert page.locator("#user-tabbar").is_hidden()
        assert page.locator('[data-e2e="page-footer"]').is_hidden()
        assert page.locator("#sub-folder").is_visible() and page.locator("#sub-video").is_visible()
        b1 = page.locator("#vid-1").bounding_box()
        b2 = page.locator("#vid-2").bounding_box()
        assert b1 and b2 and b1["x"] + b1["width"] <= 391 and b2["x"] + b2["width"] <= 391, (b1, b2)
        assert abs(b1["y"] - b2["y"]) < 5 and b2["x"] > b1["x"], f"Expected 2-col row: {b1}, {b2}"
        assert page.locator("#vid-1").get_attribute("target") is None
        assert ["ready"] in page.evaluate("window.__events")

        # 2. URL allowlist checks
        checks = page.evaluate("""() => ({
            fav: __leafDyIsAllowed('https://www.douyin.com/user/self?showTab=favorite_collection'),
            folder: __leafDyIsAllowed('https://www.douyin.com/user/self?showSubTab=favorite_folder&showTab=favorite_collection'),
            modal: __leafDyIsAllowed('https://www.douyin.com/user/self?modal_id=7575178537243746722&showTab=favorite_collection'),
            video: __leafDyIsAllowed('https://www.douyin.com/video/7575178537243746722'),
            note: __leafDyIsAllowed('https://www.douyin.com/note/7575178537243746722'),
            sso: __leafDyIsAllowed('https://sso.douyin.com/login'),
            otherTabBlocked: __leafDyIsAllowed('https://www.douyin.com/user/self?showTab=like'),
            homeBlocked: __leafDyIsAllowed('https://www.douyin.com/'),
            discoverBlocked: __leafDyIsAllowed('https://www.douyin.com/discover'),
            searchBlocked: __leafDyIsAllowed('https://www.douyin.com/search/ai'),
            otherUserBlocked: __leafDyIsAllowed('https://www.douyin.com/user/MS4wLjABAAAA999'),
            liveBlocked: __leafDyIsAllowed('https://live.douyin.com/12345'),
            appSchemeBlocked: __leafDyIsAllowed('snssdk1128://aweme/detail/123'),
            externalBlocked: __leafDyIsAllowed('https://evil.example/user/self')
        })""")
        assert all(checks[k] for k in ("fav","folder","modal","video","note","sso")), checks
        assert not any(checks[k] for k in ("otherTabBlocked","homeBlocked","discoverBlocked","searchBlocked","otherUserBlocked","liveBlocked","appSchemeBlocked","externalBlocked")), checks

        # 3. Video modal + comments bottom sheet: player stays full-width (NOT crushed to 54px!), comments visible
        page.evaluate("history.pushState({}, '', '/user/self?modal_id=7575178537243746722&showTab=favorite_collection'); document.getElementById('modal').style.display='flex';")
        page.wait_for_timeout(200)
        assert page.locator("#follow-btn").is_hidden(), "Follow icon must be hidden"
        assert page.locator("#listen-btn").is_hidden(), "听抖音 button must be hidden"
        # User clicks comment button -> #videoSideCard opens as fixed full-width bottom sheet without crushing player
        page.locator("#comment-btn").click()
        page.wait_for_timeout(200)
        pbox = page.locator("#player").bounding_box()
        sbox = page.locator("#videoSideCard").bounding_box()
        assert pbox and pbox["width"] >= 370, f"Player must NOT be crushed when comments open, got {pbox}"
        assert sbox and sbox["width"] >= 385 and sbox["y"] > 200, f"Comments must open as full-width bottom sheet, got {sbox}"
        assert page.locator("#stab-ai").is_hidden()
        assert page.locator("#stab-author").is_hidden()
        assert page.locator("#stab-rec").is_hidden()
        assert page.locator("#stab-cmt").is_visible()
        assert page.locator("#stab-folder").is_visible()
        assert page.locator("#hot-search").is_hidden(), "大家都在搜 must be hidden"
        assert page.locator("#cmt-1").is_visible()
        page.locator("#expand-btn").click()
        assert page.evaluate("window.__expanded === true")

        # 4. SPA pushState & window.open guards
        cur = page.evaluate("location.href")
        page.evaluate("history.pushState({}, '', '/discover')")
        assert page.evaluate("location.href") == cur, "/discover pushState must be blocked"
        assert page.evaluate("window.open('https://www.douyin.com/')") is None

        # 5. Back helper closes comments sheet first, then video modal second, then returns false
        assert page.evaluate("window.__leafDyBack()") is True
        assert page.evaluate("window.__closedSide === true")
        assert page.locator("#videoSideCard").is_hidden()
        assert page.evaluate("window.__leafDyBack()") is True
        assert page.evaluate("window.__closedModal === true")
        assert page.locator("#modal").is_hidden()
        assert page.evaluate("window.__leafDyBack()") is False

        # 6. Login screen stays untouched & signals loginNeeded
        page.goto("https://www.douyin.com/user/self?login-case=1")
        page.evaluate("()=>{window.__events=[];window.LeafDy={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafDyApply({unlocked:false});")
        assert page.locator("#login-pannel").is_visible()
        assert page.evaluate("!document.getElementById('leaf-dy-focus-style')")
        assert ["login"] in page.evaluate("window.__events")

        touch = browser.new_page(viewport={"width":320, "height":640}, is_mobile=True, has_touch=True, device_scale_factor=2)
        touch.set_default_timeout(6000)
        touch.on("pageerror", lambda e: errors.append(str(e)))
        touch.route("**/*", serve)
        exercise_touch(touch)
        assert not errors, errors
        print("PASS Douyin Collections focus mode: 320–844px responsive grid, folder scrolling, touch and rotation, portrait sheet and landscape comments, recs/search/sidebar hidden, SPA/window.open/Back/login guards")
        browser.close()


if __name__ == "__main__":
    main()
