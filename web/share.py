"""Take the release card screenshot for Open Graph using genuine Android captures."""
from pathlib import Path
import shutil
from playwright.sync_api import sync_playwright

out=Path(__file__).resolve().parent/'public'
html="""<!doctype html>
<html lang="ru"><meta charset="utf-8">
<style>
@font-face{font-family:W;src:url('nunito.woff');font-weight:900}
*{box-sizing:border-box}
body{width:1200px;height:630px;overflow:hidden;margin:0;padding:73px 0 0 65px;
font-family:W,system-ui;color:#fff9f4;background:
 radial-gradient(ellipse at 64% 103%,#cf5b353d,transparent 42%),
 radial-gradient(ellipse at 76% 38%,#5d379680,transparent 59%),
 linear-gradient(135deg,#0d0a18,#120c21 65%,#190f2a)}
.mark{display:flex;align-items:center;font:900 40px W;letter-spacing:-1.7px}
.mark i{width:27px;height:27px;background:#fff9f4;border-radius:50%;margin:1px;display:grid;place-items:center}
.mark i:before{content:'';position:relative;left:3px;background:#110d1c;width:12px;height:13px;border-radius:50%}
.mark span{margin-left:14px;font:900 14px W;letter-spacing:.6px;padding:6px 11px;color:#ffad75;border-radius:10px;background:#ff843821}
h1{position:relative;font:900 66px/1.04 W;letter-spacing:-.047em;margin:96px 0 0}
em{font-style:normal;background:linear-gradient(110deg,#ffdaae,#ff8044 54%,#ed98ce);background-clip:text;color:transparent}
aside{margin-top:108px;color:#c7afff;letter-spacing:3px;font-size:17px}
aside b{color:#f7efff;font-size:17px;letter-spacing:1.3px}
aside span{color:#ff915a;margin:0 14px}
img{display:block;position:absolute;width:254px;background:#100e1b;padding:4px;border:1.5px solid #a793ca6b;
box-shadow:-20px 32px 62px #08041696,inset 0 0 3px 1px #fff3;border-radius:36px;overflow:hidden}
img.first{top:62px;right:316px;transform:rotate(-4deg)}
img.main{top:26px;right:55px;transform:rotate(4deg);width:265px;border-color:#ffb77d99}
.orbit{position:absolute;left:571px;top:63px;width:804px;height:490px;border-radius:50%;border:1px solid #ab79ff4a;
box-shadow:0 0 30px #9151fc1f,inset 0 0 30px #9151fc21;transform:rotate(-27deg)}
.orbit.second{transform:rotate(-27deg) scale(1.18);opacity:.54}
.orbit:before{content:'';position:absolute;top:36%;left:1%;width:11px;height:11px;border-radius:50%;background:#ffbc76;box-shadow:0 0 15px 5px #ff996365}
.space{position:absolute;inset:0;pointer-events:none;z-index:-1}
.space i{position:absolute;border-radius:50%;background:#f3e1ff}
</style>
<div class="space"></div>
<div class="orbit"></div><div class="orbit second"></div>
<div class="mark">W<i></i><i></i>MI<span>VPN</span></div>
<h1>Интернет<br><em>под капюшоном</em></h1>
<aside>ALIVE EDITION<span>·</span><b>0.5.0</b></aside>
<img class="first" alt="Знакомство" src="guide/00-welcome.webp">
<img class="main" alt="Главный экран" src="guide/04-night.webp">
<script>
let seed=9572
const rand=()=>((seed=Math.imul(16807,seed)>>>0)/4294967296)
for(let i=0;i<330;i++){
  const star=document.createElement('i'),x=rand()*1200,y=rand()*630
  if(x<620&&x>50&&y>60&&y<536)continue
  const size=rand()**3*2.9+.55
  star.style.cssText='left:'+x+'px;top:'+y+'px;width:'+size+'px;height:'+size+'px;opacity:'+(rand()*.72+.14)+';box-shadow:0 0 '+3*size+'px #c698ff'
  document.querySelector('.space').append(star)
}
</script>
</html>"""
with sync_playwright() as p:
    browser=p.chromium.launch(executable_path=shutil.which('google-chrome') or shutil.which('chromium'),headless=True)
    page=browser.new_page(viewport={'width':1200,'height':630})
    page.goto((out/'alive.html').as_uri())
    page.set_content(html)
    page.evaluate("document.fonts.ready")
    page.locator('img').evaluate_all("imgs=>Promise.all(imgs.map(img=>img.decode()))")
    page.screenshot(path=out/'share.png')
    browser.close()
