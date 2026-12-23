"""Regression test for assets/zh_focus.js (phone and landscape Zhihu Collections reflow & guards)."""
import os
from pathlib import Path
from playwright.sync_api import sync_playwright

JS = Path("assets/zh_focus.js").read_text(encoding="utf-8")

MINE_HTML = """<!doctype html><html><head><meta charset="utf-8"><style>
body { margin: 0; }
header.AppHeader { width: 1175px; height: 62px; }
.Collections-container { display: flex; width: 1032px; margin: 10px auto; }
.Collections-mainColumn { width: 694px; }
.css-bkewaf { width: 296px; margin-left: 10px; }
.Card { width: 694px; }
</style></head><body>
<header class="AppHeader"><nav><a href="https://www.zhihu.com/">推荐</a><a href="https://www.zhihu.com/hot">热榜</a></nav></header>
<div class="Collections-container">
  <div class="Collections-mainColumn">
    <div class="Card CollectionsHeader">
      <div class="CollectionsHeader-mainContent">
        <a class="CollectionsHeader-tabsLink is-active" id="tab-mine" href="/collections/mine">我创建的收藏夹</a>
        <a class="CollectionsHeader-tabsLink" id="tab-follow" href="/collections">我关注的收藏夹</a>
        <button class="CollectionsHeader-addFavlistButton" id="btn-new">新建收藏夹</button>
      </div>
    </div>
    <div class="Card SelfCollectionItem">
      <a class="SelfCollectionItem-title" id="folder-1" target="_blank" href="/collection/969095919">我的收藏</a>
      <div class="SelfCollectionItem-footer">2026-12-21 更新 · 568 条内容</div>
    </div>
  </div>
  <div class="css-bkewaf" id="hashed-sidebar">创作中心 / 大家都在搜 / 广告</div>
</div>
</body></html>"""

ANSWER_HTML = """<!doctype html><html><head><meta charset="utf-8"><style>
body { margin: 0; }
header.AppHeader { width: 1175px; height: 62px; }
.QuestionHeader-content { width: 1000px; display: flex; }
.Question-main { width: 1000px; display: flex; }
.Question-mainColumn { width: 694px; }
.Question-sideColumn { width: 296px; }
.ContentItem-actions.is-fixed { position: fixed; bottom: 0; width: 694px; }
</style></head><body>
<header class="AppHeader">知乎顶栏</header>
<div class="QuestionHeader">
  <div class="QuestionHeader-content">
    <div class="QuestionHeader-main"><h1 class="QuestionHeader-title">一个很长的知乎收藏回答问题标题测试手机端换行</h1></div>
    <div class="QuestionHeader-side" id="q-side">关注者 1200</div>
  </div>
  <div class="QuestionHeader-footer" id="q-footer"><button>关注问题</button><button>写回答</button></div>
</div>
<div class="Question-main">
  <div class="Question-mainColumn">
    <div class="ViewAll" id="view-all"><a href="/question/12345">查看全部 88 个回答</a></div>
    <div class="Card AnswerCard">
      <div class="AnswerItem">
        <a id="author-link" href="/people/somebody">答主</a>
        <button class="FollowButton" id="follow-btn">关注</button>
        <div class="RichText ztext" id="answer-body">这是收藏的目标回答正文内容，必须完整保留并自适应 390px 宽度。</div>
        <div class="ContentItem-actions is-fixed"><button>赞同 99</button><button id="open-cmt">评论 12</button></div>
        <div class="Comments-container" id="comments">
          <div class="CommentListV2"><a id="cmt-user" href="/people/other">评论者</a><span>这条评论必须完整保留可见！</span></div>
        </div>
      </div>
    </div>
    <div class="QuestionAnswers-answers" id="more-answers">其他未收藏的回答</div>
  </div>
  <div class="Question-sideColumn" id="q-sidebar">相关推荐与广告</div>
</div>
<div class="Modal-wrapper" id="cmt-modal" style="display:none">
  <div class="Modal"><button class="Modal-closeButton" id="modal-close" onclick="document.getElementById('cmt-modal').style.display='none';window.__closedModal=true">X</button></div>
</div>
</body></html>"""

SIGNIN_HTML = """<!doctype html><html><head><meta charset="utf-8"></head><body>
<div class="SignFlow" id="signin-box" style="width:360px;height:400px">验证码登录 / 密码登录</div>
</body></html>"""


# A nested card, a long slug, a fixed-width embed, and the desktop close control
# exercise actual content widths. Hiding overflow on <body> alone must not pass.
WIDE_TITLE = "收藏里还没读完的文章 · " + "reading-list-" * 9
FOLDER_HTML = f"""<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<style>
body {{font:16px sans-serif;margin:0}}
.CollectionDetailPage {{display:flex;width:1032px}}
.CollectionDetailPage-mainColumn,.CollectionDetailPage-header,.CollectionDetailPage-title,.ContentItem-title,.ContentItem-actions,.CommentItemV2,.CommentItemV2-content,.Pagination {{width:694px;min-width:694px}}
.CollectionDetailPage-title,.ContentItem-title,.CommentItemV2-content {{white-space:nowrap;overflow:hidden;height:24px}}
.Modal-wrapper {{position:fixed;inset:0;align-items:center;background:#0005}}
.Modal {{position:relative;width:680px;background:white}}
.Modal-closeButton {{position:absolute;right:-54px;top:0;width:28px;height:28px}}
.Modal-inner {{height:650px}}
.Modal-title {{padding:16px}}
</style></head><body>
<div class="CollectionDetailPage">
  <header class="CollectionDetailPage-header"><h1 class="CollectionDetailPage-title">{WIDE_TITLE}</h1></header>
  <div class="CollectionDetailPage-mainColumn">
    <div class="List-item"><div class="CollectionDetailPageItem"><div class="AnswerCard">
      <h2 class="ContentItem-title"><a href="/question/123/answer/456">{WIDE_TITLE}</a></h2>
      <div class="RichText" id="body">
        正文在移动屏幕采用单层留白
        <pre id="sample-code" style="min-width:1100px">{'example.' * 40}</pre>
        <img id="wide-photo" width="1200" height="600" alt="示例图" src="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='1200' height='600'%3E%3Crect width='1200' height='600' fill='silver'/%3E%3C/svg%3E">
      </div>
      <div class="ContentItem-actions">
        <button>赞同 1608</button><button id="open" onclick="document.querySelector('.Modal-wrapper').style.display='flex'">查看评论</button>
        <button>添加收藏</button><button>分享</button>
      </div>
    </div></div></div>
  </div>
  <div class="Pagination">{''.join('<button>'+str(i)+'</button>' for i in range(1,10))}
    <button id="next" onclick="this.textContent='已翻页'">下一页</button>
  </div>
</div>
<button class="Modal-closeButton" hidden>隐藏的按钮</button>
<div class="Modal-wrapper" style="display:none">
  <div class="Modal">
    <div class="Modal-inner">
      <div class="Modal-title">评论</div>
      <div class="Modal-content"><div class="CommentItemV2">
        <div class="CommentItemV2-content">读者在帖子下的长评论 {'abcde' * 240}</div>
        <div class="CommentItemV2-footer"><button id="reply" onclick="this.textContent='已展开'">展开回复</button></div>
      </div></div>
    </div>
    <button id="close" class="Modal-closeButton" onclick="document.querySelector('.Modal-wrapper').style.display='none'">关闭</button>
  </div>
</div>
</body></html>"""


def check_mobile_layout(browser, serve, errors):
    page = browser.new_page(viewport={"width": 320, "height": 640}, is_mobile=True, has_touch=True)
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.route("**/*", serve)

    def check_bounds(selector, min_height=0):
        rects = page.locator(selector).evaluate_all("""els => els.map(el => {
            const b=el.getBoundingClientRect()
            return [b.x,b.right,b.height,el.clientWidth,el.scrollWidth,el.className]
        })""")
        assert rects, selector
        for rect in rects:
            x, right, height, cw, sw, _ = rect
            assert x >= -1 and right <= w + 1 and height >= min_height, (w, selector, rect)
            assert sw <= cw + 1, (w, selector, rect)

    sizes = [(320, 640), (360, 780), (412, 915), (844, 390)]
    page.goto("https://www.zhihu.com/collections/mine")
    page.evaluate("""title=>{
        const a=document.getElementById("folder-1")
        a.textContent=title
        a.style.cssText='width:690px;white-space:nowrap;height:22px;overflow:hidden'
    }""", WIDE_TITLE)
    page.evaluate(JS + "\nwindow.__leafZhApply({unlocked:false});")
    for w, h in sizes:
        page.set_viewport_size({"width": w, "height": h})
        page.wait_for_function("width => innerWidth === width", arg=w)
        check_bounds("#tab-mine,#tab-follow,#btn-new,#folder-1", 44)
        assert abs(page.locator("#tab-mine").bounding_box()["y"] - page.locator("#btn-new").bounding_box()["y"]) < 1
        assert page.locator("#folder-1").evaluate("el=>el.scrollHeight<=el.clientHeight+1")
    page.locator("#folder-1").tap()
    page.wait_for_url("**/collection/969095919")
    page.evaluate(JS + "\nwindow.__leafZhApply({unlocked:false});")
    page.evaluate(JS + "\nwindow.__leafZhApply({unlocked:false});")
    assert page.locator("#leaf-zh-focus-style").count() == 1
    for w, h in sizes:
        page.set_viewport_size({"width": w, "height": h})
        page.wait_for_function("width => innerWidth === width", arg=w)
        assert page.locator(".CollectionDetailPage-header").is_visible()
        assert page.locator("#next").is_visible()
        check_bounds(".CollectionDetailPage-title,.ContentItem-title,#body,#wide-photo")
        check_bounds(".ContentItem-actions button,.Pagination button", 44)
        assert page.locator("#body").bounding_box()["width"] >= min(w, 740) - 33
        assert page.locator("#sample-code").evaluate("el=>el.scrollWidth>el.clientWidth && getComputedStyle(el).overflowX==='auto'")
        page.locator("#open").tap()
        check_bounds(".Modal,.CommentItemV2-content")
        check_bounds("#close,#reply", 44)
        assert page.locator("#close").bounding_box()["y"] >= -1
        assert page.locator(".CommentItemV2-content").evaluate("el=>el.scrollHeight<=el.clientHeight+1")
        page.locator("#reply").tap()
        assert page.locator("#reply").inner_text() == "已展开"
        if w == 320:
            assert page.evaluate("window.__leafZhBack()") is True
        else:
            page.locator("#close").tap()
        assert page.locator(".Modal-wrapper").is_hidden()
        page.locator("#next").tap()
        assert page.locator("#next").inner_text() == "已翻页"
    page.close()


def main():
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=os.environ["CHROMIUM"], args=["--no-sandbox"])
        page = browser.new_page(viewport={"width": 390, "height": 844})
        errors = []
        page.on("pageerror", lambda e: errors.append(str(e)))

        def serve(route):
            u = route.request.url
            if "/signin" in u:
                route.fulfill(status=200, content_type="text/html", body=SIGNIN_HTML)
            elif "/collection/" in u:
                route.fulfill(status=200, content_type="text/html", body=FOLDER_HTML)
            elif "/question/" in u:
                route.fulfill(status=200, content_type="text/html", body=ANSWER_HTML)
            elif route.request.resource_type == "document":
                route.fulfill(status=200, content_type="text/html", body=MINE_HTML)
            else:
                route.abort()

        page.route("**/*", serve)

        # 1. /collections/mine at 390x844: kills 1175px/1032px overflow, hides header & hashed 296px sidebar
        page.goto("https://www.zhihu.com/collections/mine")
        assert page.evaluate("document.documentElement.scrollWidth") > 900, "Fixture should overflow before reflow"
        page.evaluate("()=>{window.__events=[];window.LeafZh={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafZhApply({unlocked:false});")

        sw = page.evaluate("document.documentElement.scrollWidth")
        iw = page.evaluate("window.innerWidth")
        assert sw <= iw + 1, f"Collections page still overflows: scrollWidth={sw} > innerWidth={iw}"
        assert page.locator("header.AppHeader").is_hidden()
        assert page.locator("#hashed-sidebar").is_hidden(), "Hashed 296px sidebar sibling must be hidden"
        assert page.locator("#tab-mine").is_visible() and page.locator("#folder-1").is_visible()
        assert page.locator("#folder-1").get_attribute("target") is None
        assert ["ready"] in page.evaluate("window.__events")

        # A hashed wrapper can receive a pagination row after the initial render.
        page.evaluate("""document.getElementById('hashed-sidebar').innerHTML='<div class="Pagination"><button>下一页</button></div>'""")
        page.wait_for_selector("#hashed-sidebar .Pagination button", state="visible")

        # 2. URL allowlist checks
        checks = page.evaluate("""() => ({
            mine: __leafZhIsAllowed('https://www.zhihu.com/collections/mine'),
            followed: __leafZhIsAllowed('https://www.zhihu.com/collections'),
            folder: __leafZhIsAllowed('https://www.zhihu.com/collection/969095919?page=2'),
            answer: __leafZhIsAllowed('https://www.zhihu.com/question/12345/answer/67890'),
            zhuanlan: __leafZhIsAllowed('https://zhuanlan.zhihu.com/p/123456'),
            pin: __leafZhIsAllowed('https://www.zhihu.com/pin/123456'),
            zvideo: __leafZhIsAllowed('https://www.zhihu.com/zvideo/123456'),
            signin: __leafZhIsAllowed('https://www.zhihu.com/signin?next=%2Fcollections%2Fmine'),
            homeBlocked: __leafZhIsAllowed('https://www.zhihu.com/'),
            hotBlocked: __leafZhIsAllowed('https://www.zhihu.com/hot'),
            searchBlocked: __leafZhIsAllowed('https://www.zhihu.com/search?q=ai'),
            peopleBlocked: __leafZhIsAllowed('https://www.zhihu.com/people/somebody'),
            mobileBlocked: __leafZhIsAllowed('https://m.zhihu.com/collections/mine'),
            appSchemeBlocked: __leafZhIsAllowed('zhihu://answer/67890'),
            externalBlocked: __leafZhIsAllowed('https://evil.example/collections/mine')
        })""")
        assert all(checks[k] for k in ("mine","followed","folder","answer","zhuanlan","pin","zvideo","signin")), checks
        assert not any(checks[k] for k in ("homeBlocked","hotBlocked","searchBlocked","peopleBlocked","mobileBlocked","appSchemeBlocked","externalBlocked")), checks

        # 3. Single collected answer page at 390x844: 0 overflow, hides ViewAll/more-answers/sidebar/follow, keeps comments
        page.goto("https://www.zhihu.com/question/12345/answer/67890")
        assert page.evaluate("document.documentElement.scrollWidth") > 900, "Answer fixture should overflow before reflow"
        page.evaluate("()=>{window.__events=[];window.LeafZh={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafZhApply({unlocked:false});")

        sw2 = page.evaluate("document.documentElement.scrollWidth")
        iw2 = page.evaluate("window.innerWidth")
        assert sw2 <= iw2 + 1, f"Answer page still overflows: scrollWidth={sw2} > innerWidth={iw2}"
        assert page.locator("#answer-body").is_visible()
        assert page.locator("#comments").is_visible()
        assert page.locator("#view-all").is_hidden(), "ViewAll link must be hidden"
        assert page.locator("#more-answers").is_hidden(), "Other answers must be hidden"
        assert page.locator("#q-sidebar").is_hidden(), "Question sidebar must be hidden"
        assert page.locator("#follow-btn").is_hidden(), "Follow button must be hidden"

        # SPA pushState & window.open guards
        cur = page.evaluate("location.href")
        page.evaluate("history.pushState({}, '', '/hot')")
        assert page.evaluate("location.href") == cur, "/hot pushState must be blocked"
        assert page.evaluate("window.open('https://www.zhihu.com/')") is None

        # 4. Back helper closes modal first
        page.evaluate("document.getElementById('cmt-modal').style.display='block'")
        assert page.evaluate("window.__leafZhBack()") is True
        assert page.evaluate("window.__closedModal === true")
        assert page.evaluate("window.__leafZhBack()") is False

        # 5. Signin page untouched & signals loginNeeded
        page.goto("https://www.zhihu.com/signin?next=%2Fcollections%2Fmine")
        page.evaluate("()=>{window.__events=[];window.LeafZh={blocked:m=>__events.push(['blocked',m]),loginNeeded:()=>__events.push(['login']),onReady:()=>__events.push(['ready'])}}")
        page.evaluate(JS + "\nwindow.__leafZhApply({unlocked:false});")
        assert page.locator("#signin-box").is_visible()
        assert page.evaluate("!document.getElementById('leaf-zh-focus-style')")
        assert ["login"] in page.evaluate("window.__events")

        check_mobile_layout(browser, serve, errors)
        assert not errors, errors
        print("PASS Zhihu online Collections focus mode: 320/360/390/412/844px folder, answer, touch, pagination, dialog reflow (0 overflow), hashed sidebar & more-answers hidden, comments kept, SPA/window.open/Back/login guards")
        browser.close()


if __name__ == "__main__":
    main()
