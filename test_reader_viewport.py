"""Verify full-screen reader CSS and the blank-tap control affordance."""
from pathlib import Path
import os
from playwright.sync_api import sync_playwright

nonce="reader-viewport-test"
html=Path("assets/read.html").read_text()
script="\n".join(Path("assets",name).read_text() for name in ["outline.js","notes.js"])
for pattern,value in {
    "{{KEY}}":nonce,"{{JS}}":script,"{{TITLE}}":"全屏阅读测试","{{INFO}}":"本地示例",
    "{{HTML}}":"<p>行宽跟随窗口变化。长按仍可选择文字。</p>"*60,
}.items():
    html=html.replace(pattern,value)
with sync_playwright() as play:
    browser=play.chromium.launch(executable_path=os.environ["CHROMIUM"],args=["--no-sandbox"])
    page=browser.new_page(viewport={"width":390,"height":760})
    page.route("**/*",lambda route:route.fulfill(status=200,content_type="text/html",body=html)
        if route.request.resource_type=="document" else route.abort())
    page.add_init_script("window.LeafNotes={toggle(){window.toggles=(window.toggles||0)+1}}")
    page.goto("https://leaf.invalid/reader")
    page.wait_for_function("typeof window.readerChrome === 'function'")
    page.evaluate("window.readerChrome(false)")
    assert page.locator("#headline").evaluate("(el)=>getComputedStyle(el).paddingLeft")=="0px"
    assert page.locator("body").evaluate("(el)=>getComputedStyle(el).paddingBottom")=="24px"
    page.locator("#article p").first.click()
    assert page.evaluate("window.toggles") == 1
    page.evaluate("window.readerChrome(true)")
    assert page.locator("#headline").evaluate("(el)=>getComputedStyle(el).paddingLeft")=="30px"
    page.set_viewport_size({"width":1200,"height":840})
    page.evaluate("window.layout(false,'white',20,162,25,false,880)")
    assert page.locator("body").evaluate("(el)=>getComputedStyle(el).maxWidth")=="880px"
    page.set_viewport_size({"width":700,"height":840})
    assert page.locator("body").evaluate("(el)=>getComputedStyle(el).maxWidth")=="670px"
    print("PASS phone/tablet width, full-screen reading and toolbar toggle affordance")
    browser.close()
