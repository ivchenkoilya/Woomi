const $=q=>document.querySelector(q);
const sky=$('.sky');
for(let i=0;i<148;i++){
  const dot=document.createElement('i');
  const size=i%7===0?2.4:1.3;
  dot.style.cssText='left:'+Math.random()*100+'%;top:'+Math.random()*100+'%;width:'+size+'px;height:'+size+'px;animation-delay:-'+Math.random()*6+'s';
  if(i%5!==0){dot.style.animation='none';dot.style.opacity=.11+Math.random()*.45}
  sky.append(dot)
}

function select(group,id){
  for(const item of document.querySelectorAll('[data-'+group+']')){
    const active=item.dataset[group]===id
    item.setAttribute('aria-pressed',String(active))
    document.getElementById(item.dataset[group]).hidden=!active
  }
}
for(const group of ['topic','path'])for(const b of document.querySelectorAll('[data-'+group+']')){
 b.onclick=()=>select(group,b.dataset[group])
}
function trouble(){
 if(location.hash!=='#trouble')return
 select('topic','network')
 $('#trouble').open=true
 $('#trouble').scrollIntoView()
}
addEventListener('hashchange',trouble)
document.querySelector('[href="#trouble"]').onclick=()=>setTimeout(trouble,0)
trouble()
const login=$('#login'),mail=$('#email'),code=$('#otp'),alertBox=$('#alert')
let mailReady=false,pending=false,sent=false,user=null,until=Number(localStorage.getItem('retry')||0)
const messages={smtp_off:'В приложении доступен локальный профиль. Вход на сайте откроется после подключения почты.',limited:'Слишком много попыток. Попробуй позже.',invalid:'Проверь адрес или запроси новый код.',session:'Войди заново.'}
async function api(op,fields={}){
  const r=await fetch('/api/id',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({op,...fields})})
  const value=await r.json().catch(()=>{throw Error('Сервис пока недоступен. Попробуй позже.')})
  if(!r.ok)throw Object.assign(Error(messages[value.error]||'Нет связи с WOOMI ID. Попробуй позже.'),{status:r.status})
  return value
}
function line(target,tag,text){
  const el=document.createElement(tag);el.textContent=text;target.append(el);return el
}
function retry(){
  const seconds=Math.max(0,Math.ceil((until-Date.now())/1000))
  $('#resend').disabled=!mailReady||pending||seconds>0
  $('#resend').textContent=seconds?'Повтор через '+seconds+' с':'Отправить ещё'
  $('#submit').disabled=!mailReady||pending||(!sent&&seconds>0)
  $('#submit').textContent=pending?'Проверяем…':sent?'Подтвердить':seconds?'Повтор через '+seconds+' с':'Продолжить'
}
function step(active){
  sent=active;code.value='';code.required=active;mail.disabled=active||!mailReady
  $('#welcome').textContent=active?'Проверьте почту':'Добро пожаловать'
  $('#prompt').textContent=active?mail.value:'Один аккаунт для сайта и приложения'
  $('#verification').hidden=$('#again').hidden=!active;$('#emailLabel').hidden=active
  document.querySelector('.scene').classList.toggle('mail',active)
  retry()
  if(active)code.focus()
}
function profile(p){
  user=p;login.hidden=!!p||!mailReady;$('#start').hidden=!!p||mailReady;$('#account').hidden=!p
  if(!p){step(false);if(!mailReady)alertBox.textContent=messages.smtp_off;mail.value='';$('#history').replaceChildren();$('#user').textContent='';return}
  $('#user').textContent=p.email
  $('#membership').textContent='WOOMI '+p.plan+' · '+({active:'активен',free:'бесплатный',expired:'истёк',revoked:'отозван'}[p.status]||p.status)+(p.expires?' · '+p.expires.slice(0,10):'')
  $('#notice').textContent=p.notice?'Отключить напоминания':'Напоминать об окончании'
  $('#history').replaceChildren()
  for(const [label,rows] of [['Устройства',p.devices],['История входов',p.events],['Платежи',p.payments]]){
    const detail=line($('#history'),'details','')
    line(detail,'summary',label+' · '+rows.length)
    for(const row of rows)line(detail,'p',[(row.at||row.seen||row.created).slice(0,16).replace('T',' ')+' UTC',row.platform,row.current?'✓':'',row.kind,row.state,row.sandbox?'Тест':'',row.minor?row.minor/100+' '+row.currency:''].filter(Boolean).join(' · '))
    if(!rows.length)line(detail,'p','Записей пока нет')
  }
}
async function act(op){
  if(pending||(!mailReady&&['send','verify'].includes(op)))return
  pending=true;retry();if(op!=='profile')alertBox.textContent=''
  try{
    if(op==='verify'&&!localStorage.device)localStorage.device=crypto.randomUUID()
    const r=await api(op,op==='send'?{email:mail.value}:op==='verify'?{email:mail.value,code:code.value,device:localStorage.device}:
      op==='delete'?{confirm:user.email}:op==='notice'?{enabled:!user.notice}:{})
    if(op==='send'){
      localStorage.retry=until=Date.now()+60000;step(true)
    }else if(r.profile){
      alertBox.textContent=''
      if(op==='verify'){step(false);window.dispatchEvent(new Event('woomi-success'))}
      profile(r.profile)
    }else profile(null)
  }catch(e){
    if(e.status===401){profile(null);if(op==='profile')return}
    alertBox.textContent=e.message
  }finally{pending=false;retry()}
}
$('#change').onclick=()=>{if(!pending){step(false);mail.focus()}}
$('#resend').onclick=()=>act('send')
code.oninput=()=>{code.value=code.value.replace(/\D/g,'').slice(0,6)}
login.onsubmit=e=>{e.preventDefault();if(!sent&&until>Date.now())return;act(sent?'verify':'send')}
$('#notice').onclick=()=>act('notice')
$('#logout').onclick=()=>act('local')
$('#global').onclick=()=>{if(confirm('Завершить все сеансы?'))act('global')}
$('#delete').onclick=()=>{if(confirm('Навсегда удалить WOOMI ID и историю аккаунта?'))act('delete')}
setInterval(retry,1000)
setInterval(()=>{if(user&&!document.hidden)act('profile')},60000)
document.addEventListener('visibilitychange',()=>{if(!document.hidden&&!sent)act('profile')})
act('profile')
api('catalog').then(c=>{
  mailReady=c.ready===true
  $('#start').hidden=mailReady||!!user
  $('#availability').textContent=mailReady?'Вход без пароля':'ALIVE EDITION'
  login.hidden=!mailReady||!!user
  mail.disabled=!mailReady||sent
  retry()
  if(!mailReady&&!user)alertBox.textContent=messages.smtp_off
  for(const plan of c.plans){
    const row=line($('#pricing'),'div','');row.className='row'
    line(row,'b','WOOMI '+plan.code)
    line(row,'span',plan.minor?plan.minor/100+' ₽ / '+plan.days+' дн.':'Бесплатно')
  }
}).catch(()=>line($('#pricing'),'p','Тарифы временно недоступны'))
