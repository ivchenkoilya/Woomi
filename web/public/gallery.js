const film=document.querySelector('video')
const reduce=window.matchMedia('(prefers-reduced-motion: reduce)')
if(!reduce.matches) film.play().catch(()=>{})
reduce.addEventListener('change',()=>{if(reduce.matches)film.pause()})
document.addEventListener('visibilitychange',()=>{if(document.hidden)film.pause()})
const rail=document.querySelector('#rail')
const controls=document.querySelector('#actions')
const [prev,next]=controls.querySelectorAll('button')
function sync(){
  controls.hidden=rail.scrollWidth<=rail.clientWidth
  prev.disabled=rail.scrollLeft<2
  next.disabled=rail.scrollLeft+rail.clientWidth>=rail.scrollWidth-2
}
function move(direction){
  const step=rail.children[1].offsetLeft-rail.children[0].offsetLeft
  rail.scrollBy({left:direction*step,behavior:reduce.matches?'instant':'smooth'})
}
prev.onclick=()=>move(-1)
next.onclick=()=>move(1)
rail.addEventListener('scroll',sync,{passive:true})
new ResizeObserver(sync).observe(rail)
sync()
