"""Run with Playwright and Google Chrome. No checkout credentials needed."""
import shutil
import os,subprocess,atexit,socket,time
from pathlib import Path
from playwright.sync_api import sync_playwright

with socket.socket() as sock:
    sock.bind(('127.0.0.1',0))
    port=sock.getsockname()[1]
origin='http://127.0.0.1:'+str(port)
server=subprocess.Popen(['node','serve.mjs'],env={**os.environ,'PORT':str(port),'PUBLIC_ORIGIN':origin})
atexit.register(server.terminate)
for i in range(40):
    try:
        socket.create_connection(('127.0.0.1',port),timeout=.5).close()
        break
    except OSError:
        time.sleep(.1)
Path('screens').mkdir(exist_ok=True)
def until(page, expression):
    for _ in range(150):
        if page.evaluate(expression):
            return
        page.wait_for_timeout(100)
    raise AssertionError(expression)
with sync_playwright() as p:
    browser=p.chromium.launch(executable_path=shutil.which('google-chrome') or shutil.which('chromium'),headless=True,args=['--enable-unsafe-swiftshader','--use-angle=swiftshader','--enable-webgl'])
    for width,height in [(1380,925),(393,852)]:
        page=browser.new_page(viewport={'width':width,'height':height})
        errors=[]
        page.on('pageerror',lambda err: errors.append(str(err)))
        page.on('console',lambda msg: print(msg.text[:240]) if msg.type in ('warning','error') else None)
        page.goto(origin)
        page.wait_for_timeout(600)
        def snap(name):
            page.screenshot(path=f'screens/{width}-{name}.jpg',quality=89)
        snap('loading')
        assert page.evaluate('document.documentElement.scrollWidth')<=width
        assert page.evaluate("document.querySelector('nav').getBoundingClientRect().left - document.querySelector('.logo').getBoundingClientRect().right > 5")
        page.locator('canvas.ready').wait_for(timeout=35000)
        page.get_by_text('WOOMI PLUS',exact=True).wait_for(timeout=20000)
        assert page.locator('#account').is_hidden()
        snap('main')
        page.locator('.pet').click()
        page.locator('canvas[data-pose="wave"]').wait_for(timeout=30000)
        snap('wave')
        page.locator('canvas[data-pose="idle"]').wait_for(timeout=30000)
        page.locator('.pet').click()
        page.locator('canvas[data-pose="hood"]').wait_for(timeout=30000)
        snap('hood')
        page.locator('#pause').click()
        assert page.locator('#pause').get_attribute('aria-pressed')=='true'
        if page.locator('#start').is_visible():
            assert page.locator('#email').is_hidden()
            assert page.locator('.install').get_attribute('href').endswith('WOOMI-VPN-0.5.0.apk')
        else:
            assert page.locator('#email').is_enabled()
        assert not page.locator('#account').is_visible()
        assert page.locator('a[href="/terms.html"]').first.get_attribute('href')=='/terms.html'
        page.locator('[data-path="free"]').click()
        page.locator('[href="#trouble"]').click()
        page.wait_for_timeout(850)
        assert page.locator('#trouble p').is_visible()
        snap('faq')
        page.locator('[data-path="own"]').click()
        page.evaluate('document.querySelector("#how").scrollIntoView({behavior:"instant"})')
        page.wait_for_timeout(400)
        snap('how')
        assert not errors,errors
        page.emulate_media(reduced_motion="reduce")
        page.goto(origin)
        page.locator('canvas.ready').wait_for(timeout=35000)
        assert page.locator('#pause').get_attribute('aria-pressed')=='true'
        page.goto(origin+'/alive.html')
        assert page.locator('video').evaluate('v=>v.paused && v.controls')
        assert page.evaluate('document.documentElement.scrollWidth')<=width
        assert page.locator('.rail img').count()>=5
        page.locator('.rail img').evaluate_all('imgs=>Promise.all(imgs.map(img=>{img.loading="eager";return img.decode()}))')
        page.locator('.rail').scroll_into_view_if_needed()
        snap('gallery')
        page.get_by_role('button',name='Следующий снимок').click()
        until(page, "document.querySelector('.rail').scrollLeft>10")
        page.get_by_role('button',name='Предыдущий снимок').click()
        until(page, "document.querySelector('.rail').scrollLeft<=2")
        page.emulate_media(reduced_motion="no-preference")
        page.reload()
        until(page, "document.querySelector('video').currentTime>0")
        assert not errors,errors
        page.close()
    browser.close()
server.terminate()
