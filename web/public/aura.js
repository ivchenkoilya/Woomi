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
let plan=1,method='rub',config,receipt=null,timer;
const modal=$('#modal'),pay=$('#pay'),ok=$('#confirm');
$('.dismiss').onclick=()=>modal.close();
modal.onclose=()=>clearTimeout(timer);
const money=(p)=>p[method].toLocaleString('ru-RU')+(method==='rub'?' ₽':' ★');
function render(){
  const live=config[method];
  $('#periods').replaceChildren(...config.plans.map((p,i)=>{
    const b=document.createElement('button');b.className='plan';
    b.setAttribute('aria-pressed',String(plan===i));
    const label=document.createElement('span'),sub=document.createElement('small'),price=document.createElement('strong');
    label.textContent=p.name;
    const saved=Math.round(100*(1-p[method]/(p.days/30*config.plans[0][method])));
    sub.textContent=p.days+' дней'+(saved>0?' · экономия '+saved+'%':'');
    label.append(sub);price.textContent=money(p);b.append(document.createElement('i'),label,price);
    b.onclick=()=>{plan=i;render();$('#periods').children[i].focus({preventScroll:true})};
    return b
  }));
  document.querySelectorAll('[data-method]').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.method===method)));
  $('#mode').textContent=live?'Разовый платёж':'Демо';
  $('#hint').textContent=method==='rub'?'На странице оплаты ЮKassa в браузере.':'В личном чате с ботом через Telegram Stars.';
  $('#note').textContent=live?'Оплачивая заказ, ты принимаешь условия сервиса.':'Тестовый режим. Деньги не списываются.';
  pay.textContent=(live?'Оплатить · ':'Проверить заказ · ')+money(config.plans[plan]);
  if(live && method==='stars')pay.textContent='Открыть бота · '+money(config.plans[plan]);
  if(receipt)pay.textContent='Мой заказ';
  if(live && config.terms){
    const terms=document.createElement('a');terms.href=config.terms;terms.textContent='Условия';terms.target='_blank';terms.rel='noreferrer'
    $('#note').append(' ',terms)
  }
  pay.disabled=false;
}
function show(title,message,action,run){
  $('#modalTitle').textContent=title;$('#message').textContent=message;
  ok.textContent=action;ok.disabled=false;ok.onclick=run||(()=>modal.close());
  if(!modal.open)modal.showModal()
}
async function api(action,body){
  const res=await fetch('/api/checkout?a='+action,{method:body?'POST':'GET',headers:{'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined,cache:'no-store'});
  if(!res.ok)throw Error('offline');
  return res.json()
}
document.querySelectorAll('[data-method]').forEach(b=>b.onclick=()=>{method=b.dataset.method;render()});
function retry(){
  show('Пока нет ответа','Не повторяй оплату. Сначала проверь статус своего заказа.','Проверить статус',check)
}
async function check(){
  clearTimeout(timer);
  if(!receipt||check.busy)return;
  check.busy=true;
  try{
    const result=await api('status',receipt);
    if(result.state==='paid' && result.url){
      $('#newOrder')?.remove();
      show('Доступ готов','Сохрани ссылку и вставь её в WOOMI через «Добавить подписку». Не передавай её другим.','Скопировать ссылку',async()=>{
        try{await navigator.clipboard.writeText(result.url);ok.textContent='Скопировано'}catch{$('#message').textContent=result.url}
      });
    }else if(result.state==='expired'){
      show('Время заказа вышло','Если ты уже оплатил, не закрывай вкладку. Проверь статус через «Мой заказ» или свяжись с поддержкой. Номер заказа '+receipt.id,'Закрыть')
      if(!$('#newOrder')){
        const reset=document.createElement('button');reset.id='newOrder';reset.textContent='Не оплачивал · создать другой заказ'
        reset.onclick=()=>{sessionStorage.removeItem('woomi-order');receipt=null;reset.remove();render()}
        $('#pay').after(reset)
      }
    }else if(result.state==='cancelled'){
      $('#newOrder')?.remove();sessionStorage.removeItem('woomi-order');receipt=null;render();
      show('Заказ закрыт','Платёж не подтверждён. Если деньги списались, обратись в поддержку.','Закрыть')
    }else if(result.state==='review'){
      show('Проверка заказа','Обратись в поддержку. Не плати второй раз. Номер заказа '+receipt.id,'Закрыть')
    }else{
      show('Проверяем оплату','После подтверждения платежа здесь появится твоя подписка. Сохрани эту вкладку. Номер заказа '+receipt.id,'Проверить сейчас',check);
      timer=setTimeout(check,6000)
    }
  }catch{retry()}finally{check.busy=false}
}
pay.onclick=()=>{
  if(config[method] && method==='stars' && !receipt){location.assign(config.bot+'?start=plan_'+plan);return}
  const p=config.plans[plan],gateway=method==='rub'?'ЮKassa':'Telegram Stars';
  if(receipt){check();return}
  show(config[method]?'Твой заказ':'Проверка заказа',
    p.name+' · '+gateway+' · '+money(p)+'. '+(config[method]?'После оплаты вернись в эту вкладку за ключом.':'Это пример оформления. Оплата отключена, деньги не спишутся и ключ не будет выдан.'),
    config[method]?'Перейти к оплате':'Вернуться к тарифам',
    config[method]?async()=>{
      ok.disabled=true;
      try{
        const r=await api('create',{plan,method});
        receipt={id:r.id,token:r.token};
        sessionStorage.setItem('woomi-order',JSON.stringify(receipt));
        pay.textContent='Мой заказ';location.assign(r.checkout)
      }catch{show('Заказ недоступен','Пока нет доступного тарифа или платёжный сервис не отвечает. Деньги здесь не списывались.','Закрыть')}
    }:null)
};
async function init(){
  try{
    config=await api('catalog');
    if(config.bot){$('#bot').hidden=false;$('#bot').href=config.bot}
    if(config.support){$('#support').hidden=false;$('#support').href=config.support}
    if(!config.rub&&config.stars)method='stars';
    if(config.terms){$('#terms').hidden=false;$('#terms').href=config.terms}
  }catch{
    config={plans:[{name:'1 месяц',days:30,rub:199,stars:150},{name:'3 месяца',days:90,rub:499,stars:375},{name:'12 месяцев',days:360,rub:1590,stars:1200}]}
  }
  render();
  try{receipt=JSON.parse(sessionStorage.getItem('woomi-order'))}catch{}
  if(receipt){pay.textContent='Мой заказ';check()}
}
window.addEventListener('pageshow',e=>{if(e.persisted && receipt)check()});
init();
