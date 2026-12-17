"""Run with Playwright and Google Chrome. No checkout credentials needed."""
from functools import partial
from http.server import SimpleHTTPRequestHandler,ThreadingHTTPServer
from pathlib import Path
from threading import Thread
from playwright.sync_api import sync_playwright

class Demo(SimpleHTTPRequestHandler):
    def do_GET(self):
        if self.path.startswith('/api/checkout'):
            self.send_response(503)
            self.end_headers()
        else:
            super().do_GET()

server=ThreadingHTTPServer(('127.0.0.1',0),partial(Demo,directory='public'))
Thread(target=server.serve_forever,daemon=True).start()
Path('screens').mkdir(exist_ok=True)
with sync_playwright() as p:
    browser=p.chromium.launch(channel='chrome',headless=True,args=['--enable-unsafe-swiftshader','--use-angle=swiftshader','--enable-webgl'])
    for width,height in [(1380,925),(393,852)]:
        page=browser.new_page(viewport={'width':width,'height':height})
        errors=[]
        page.on('pageerror',lambda err: errors.append(str(err)))
        page.on('console',lambda msg: print(msg.text[:240]) if msg.type in ('warning','error') else None)
        page.goto('http://127.0.0.1:%s/'%server.server_port)
        page.wait_for_timeout(600)
        def snap(name):
            page.screenshot(path=f'screens/{width}-{name}.jpg',quality=89)
        snap('loading')
        assert page.evaluate('document.documentElement.scrollWidth')<=width
        assert page.evaluate("document.querySelector('nav').getBoundingClientRect().left - document.querySelector('.logo').getBoundingClientRect().right > 5")
        page.locator('canvas.ready').wait_for(timeout=15000)
        snap('main')
        page.locator('.pet').click()
        page.locator('canvas[data-pose="wave"]').wait_for(timeout=12000)
        snap('wave')
        page.locator('canvas[data-pose="idle"]').wait_for(timeout=12000)
        page.locator('.pet').click()
        page.locator('canvas[data-pose="hood"]').wait_for(timeout=12000)
        snap('hood')
        page.locator('#pause').click()
        assert page.locator('#pause').get_attribute('aria-pressed')=='true'
        page.locator('[data-method="stars"]').click()
        page.locator('#periods button').first.click()
        page.locator('#pay').click()
        assert '150' in page.locator('#message').inner_text()
        page.locator('#confirm').click()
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
        page.goto('http://127.0.0.1:%s/'%server.server_port)
        page.locator('canvas.ready').wait_for(timeout=15000)
        assert page.locator('#pause').get_attribute('aria-pressed')=='true'
        page.close()
    browser.close()
server.shutdown()
