import {createHash,randomBytes,randomUUID,timingSafeEqual} from 'node:crypto';

const plans=[
  {name:'1 месяц',days:30,rub:199,stars:150},
  {name:'3 месяца',days:90,rub:499,stars:375},
  {name:'12 месяцев',days:360,rub:1590,stars:1200}
];
const env=process.env;
const hash=x=>createHash('sha256').update(x).digest('hex');
const eq=(a,b)=>typeof a==='string' && typeof b==='string' &&
    timingSafeEqual(Buffer.from(hash(a)),Buffer.from(hash(b)));
const valid=id=>typeof id==='string' && /^[a-f0-9-]{36}$/.test(id);

const https=s=>{try{const u=new URL(s);return u.protocol==='https:' && !u.username && !u.password}catch{return false}}
const username=()=>/^[A-Za-z0-9_]{5,32}$/i.test(env.TELEGRAM_BOT_NAME||'')?env.TELEGRAM_BOT_NAME:null
function catalog(){
  const common=[env.PUBLIC_ORIGIN,env.TERMS_URL,env.SUPPORT_URL,env.SUPABASE_URL].every(https)
    && !!env.SUPABASE_SERVICE_ROLE_KEY && env.PAYMENTS_LIVE==='yes'
  const bot=env.TELEGRAM_BOT_TOKEN && /^[A-Za-z0-9_-]{32,128}$/.test(env.TELEGRAM_WEBHOOK_SECRET||'') && username()
  return {plans,terms:https(env.TERMS_URL)?env.TERMS_URL:null,support:https(env.SUPPORT_URL)?env.SUPPORT_URL:null,
    bot:bot?'https://t.me/'+bot:null,stars:!!(common && bot),rub:!!(common && env.YOOKASSA_SHOP_ID && env.YOOKASSA_SECRET)}
}
async function request(url,body,headers={}){
  const res=await fetch(url,{headers:{'Content-Type':'application/json',...headers},
    method:body?'POST':'GET',body:body?JSON.stringify(body):undefined,redirect:'error',
    signal:AbortSignal.timeout(4200)})
  if(!res.ok)throw Error('provider')
  return res.json()
}
function rpc(action,params){
  const k=env.SUPABASE_SERVICE_ROLE_KEY
  return request(env.SUPABASE_URL+'/rest/v1/rpc/woomi_store',{action,params},{apikey:k,Authorization:'Bearer '+k})
}
async function telegram(action,data){
  const res=await request('https://api.telegram.org/bot'+env.TELEGRAM_BOT_TOKEN+'/'+action,data)
  if(res.ok!==true)throw Error('telegram')
  return res.result
}
const yk=(path,body,key)=>request('https://api.yookassa.ru/v3/payments'+path,body,{
  Authorization:'Basic '+Buffer.from(env.YOOKASSA_SHOP_ID+':'+env.YOOKASSA_SECRET).toString('base64'),
  ...(key?{'Idempotence-Key':key}:{})
})
const planAt=i=>Number.isInteger(i)&&i>=0&&i<plans.length?plans[i]:null
const approved=(data,order)=>data.id===order.invoice && data.metadata?.order===order.id
  && data.amount?.currency==='RUB' && data.amount.value===Number(order.amount).toFixed(2)
  && data.test===false && String(data.recipient?.account_id)===env.YOOKASSA_SHOP_ID
async function sync(order){
  if(!['pending','expired'].includes(order.state)||!order.invoice)return order
  const p=await yk('/'+encodeURIComponent(order.invoice))
  if(!approved(p,order))throw Error('mismatch')
  if(p.status==='succeeded' && p.paid===true)
    return rpc('paid',{id:order.id,method:'rub',charge:p.id,amount:order.amount})
  if(p.status==='canceled')return rpc('cancel',{id:order.id})
  return order
}
async function createWeb(plan,actor){
  const p=planAt(plan)
  if(!p||!catalog().rub)return null
  const token=randomBytes(32).toString('hex'),id=randomUUID()
  const held=await rpc('reserve',{id,digest:hash(token),actor:hash(actor),amount:p.rub,days:p.days,method:'rub'})
  if(!held)return null
  const pmt=await yk('',{amount:{value:p.rub.toFixed(2),currency:'RUB'},capture:true,
    metadata:{order:id},description:'WOOMI · '+p.days+' дней',
    confirmation:{type:'redirect',return_url:new URL('/?return=1',env.PUBLIC_ORIGIN).href}},id)
  const checkout=pmt.confirmation?.confirmation_url
  if(!valid(pmt.id)||pmt.test!==false||!https(checkout))throw Error('checkout')
  if(!await rpc('bind',{id,invoice:pmt.id}))throw Error('order')
  return {id,token,checkout}
}
const access=o=>o.state==='paid' && https(o.url)?o.url:null
const setup='Открой WOOMI 0.4 → карточка над «Подключить» → «Добавить подписку» → «Вставить» → «Добавить». Нажми название сервера, затем «Согласен» и подтверди запрос Android.'
async function botEvent(update){
  const cfg=catalog()
  const q=update.pre_checkout_query
  if(q){
    const ok=!!(cfg.stars && q.currency==='XTR' && valid(q.invoice_payload) &&
      await rpc('authorize',{id:q.invoice_payload,owner:String(q.from.id),amount:q.total_amount,query:q.id}))
    await telegram('answerPreCheckoutQuery',{pre_checkout_query_id:q.id,ok,
      ...(!ok?{error_message:'Заказ истёк или недоступен. Выбери срок заново через /buy.'}:{})})
    return
  }
  const callback=update.callback_query, msg=callback?.message||update.message
  const user=callback?.from||msg?.from
  if(!user||user.is_bot||!msg||msg.chat?.type!=='private'||user.id!==msg.chat.id)return
  const owner=String(user.id),send=(text,rows=[])=>telegram('sendMessage',{
    chat_id:user.id,text,protect_content:true,link_preview_options:{is_disabled:true},
    ...(rows.length?{reply_markup:{inline_keyboard:rows}}:{})})
  const button=(text,callback_data)=>({text,callback_data})
  const help=()=>send(cfg.support?'Поддержка WOOMI. Пришли номер заказа и дату оплаты. Не отправляй ключ или данные карты.\n'+cfg.support:
    'Демонстрационный режим. Продажи отключены.')
  const deliver=o=>access(o)?send('Твоя подписка на '+o.days+' дней. Заказ '+o.id+
    '\n\n'+o.url+'\n\nСкопируй ссылку целиком. Не пересылай её другим.\n'+setup):
    send('Нужна проверка платежа. Не плати второй раз. Напиши /paysupport и укажи номер заказа '+o.id)
  const paid=msg.successful_payment
  if(paid){
    if(!valid(paid.invoice_payload)||paid.currency!=='XTR'||!paid.telegram_payment_charge_id)return help()
    const o=await rpc('paid',{id:paid.invoice_payload,owner,method:'stars',charge:paid.telegram_payment_charge_id,amount:paid.total_amount})
    return deliver(o||{id:paid.invoice_payload})
  }
  const command=callback?.data||msg.text||''
  if(callback)await telegram('answerCallbackQuery',{callback_query_id:callback.id})
  if(command==='/paysupport'||command==='/support')return help()
  if(command==='/terms')return send(cfg.terms||'Пока доступна только демонстрация.')
  if(command==='/help'||command==='help')return send(setup+'\nПинг проверяет отклик порта. Статус «VPN подключён» подтверждает выход через туннель.\n/my — мои заказы\n/paysupport — помощь с оплатой')
  if(command==='/my'||command==='orders'){
    if(!env.SUPABASE_SERVICE_ROLE_KEY)return send('Пока нет оплаченных заказов.')
    const list=await rpc('mine',{owner})
    if(!list?.length)return send('В этом чате пока нет оплаченных заказов. Если платил на сайте, вернись в ту же вкладку браузера.')
    return send('Выбери покупку, чтобы получить ссылку. Последние 10 заказов.',list.map(o=>
      [button(o.days+' дней · '+o.created.slice(0,10)+' · '+o.id.slice(0,6),'key_'+o.id)]))
  }
  if(command.startsWith('key_')&&valid(command.slice(4))){
    const o=await rpc('key',{owner,id:command.slice(4)})
    return o?deliver(o):help()
  }
  if(command==='/buy'||command==='buy')
    return send(cfg.stars?'Выбери срок. Оплата звёздами Telegram, без автопродления.':'Демо. Оплата и выдача ключей отключены.',
      plans.map((p,i)=>[button(p.days+' дней · '+p.stars+' ⭐','plan_'+i)]))
  const match=command.match(/^(?:\/start )?(plan|confirm)_([0-2])$/)
  if(!match)return send('Привет, я Вуми! Здесь можно выбрать подписку и найти уже оплаченные заказы.\n/terms — условия\n/paysupport — помощь с оплатой',
    [[button('Выбрать подписку','buy')],[button('Мои заказы','orders'),button('Как подключиться','help')]])
  const p=plans[+match[2]]
  if(!cfg.stars)return send('Демо · '+p.days+' дней за '+p.stars+' ⭐. Деньги не списываются, ключ не выдаётся.')
  if(match[1]==='plan')return send('WOOMI · '+p.days+' дней за '+p.stars+' ⭐. Разовая покупка новой подписки для Android. Ознакомься с условиями перед оплатой.',
    [[{text:'Условия',url:cfg.terms}],[button('Принимаю условия · к оплате','confirm_'+match[2])]])
  const id=randomUUID()
  const held=await rpc('reserve',{id,owner,actor:hash(owner),amount:p.stars,days:p.days,method:'stars',event:String(update.update_id)})
  if(!held)return send('Нет свободных ключей или уже есть открытый счёт. Проверь чат либо попробуй позже. Списаний нет.')
  return telegram('sendInvoice',{chat_id:user.id,title:'WOOMI · '+p.days+' дней',description:'Новая подписка. Ссылка придёт сюда после оплаты.',
    payload:id,start_parameter:'plan_'+match[2],currency:'XTR',provider_token:'',prices:[{label:'Доступ',amount:p.stars}]})
}
export default async function handler(req,res){
  res.setHeader('Cache-Control','private, no-store')
  const done=(code,value={})=>res.status(code).json(value)
  const a=req.query.a,cfg=catalog(),b=req.body||{}
  try{
    if(a==='catalog'&&req.method==='GET')return done(200,cfg)
    if(req.method!=='POST'||!req.headers['content-type']?.startsWith('application/json'))return done(405)
    if(a==='telegram'){
      if(!cfg.bot||!eq(req.headers['x-telegram-bot-api-secret-token'],env.TELEGRAM_WEBHOOK_SECRET))return done(403)
      await botEvent(b)
      return done(200)
    }
    if(a==='yoo' && env.YOOKASSA_SHOP_ID && env.YOOKASSA_SECRET && env.SUPABASE_SERVICE_ROLE_KEY){
      if(!valid(b.object?.id)||!['payment.succeeded','payment.canceled'].includes(b.event))return done(400)
      const o=await rpc('invoice',{invoice:b.object.id})
      if(o)await sync(o)
      return done(200)
    }
    if(a==='create'){
      if(!cfg.rub||b.method!=='rub'||req.headers.origin!==new URL(env.PUBLIC_ORIGIN).origin)return done(403)
      const item=await createWeb(b.plan,req.headers['x-vercel-forwarded-for']||req.headers['x-real-ip']||'guest')
      return item?done(200,item):done(409)
    }
    if(a==='status'&&env.SUPABASE_SERVICE_ROLE_KEY&&valid(b.id)&&/^[a-f0-9]{64}$/.test(b.token)){
      let o=await rpc('lookup',{id:b.id,digest:hash(b.token)})
      if(!o)return done(404)
      if(env.YOOKASSA_SHOP_ID && env.YOOKASSA_SECRET)o=await sync(o)
      return done(200,{state:o.state,url:access(o)})
    }
    return done(404)
  }catch{return done(503,{error:'temporarily_unavailable'})}
}
