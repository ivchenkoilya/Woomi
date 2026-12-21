// Operator-only. Never ship this script or token to the browser.
const {PUBLIC_ORIGIN,TELEGRAM_BOT_NAME,TELEGRAM_BOT_TOKEN,TELEGRAM_WEBHOOK_SECRET}=process.env
async function call(method,data){
  const res=await fetch('https://api.telegram.org/bot'+TELEGRAM_BOT_TOKEN+'/'+method,
    {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data),redirect:'error',signal:AbortSignal.timeout(10000)})
  if(!res.ok)throw Error()
  const {ok,result}=await res.json()
  if(!ok)throw Error()
  return result
}
try{
  if(!TELEGRAM_BOT_TOKEN||!TELEGRAM_BOT_NAME||!/^https:\/\/[^/]+$/.test(PUBLIC_ORIGIN)||
    !/^[A-Za-z0-9_-]{32,128}$/.test(TELEGRAM_WEBHOOK_SECRET||''))throw Error()
  const bot=await call('getMe',{})
  if(bot.username.toLowerCase()!==TELEGRAM_BOT_NAME.toLowerCase())throw Error()
  const url=PUBLIC_ORIGIN+'/api/checkout?a=telegram'
  await call('setMyCommands',{commands:[
    {command:'start',description:'Главное меню'},
    {command:'buy',description:'Выбрать подписку'},
    {command:'my',description:'Мои покупки в боте'},
    {command:'help',description:'Настроить WOOMI'},
    {command:'terms',description:'Условия сервиса'},
    {command:'paysupport',description:'Помощь с оплатой'}
  ]})
  await call('setWebhook',{url,secret_token:TELEGRAM_WEBHOOK_SECRET,allowed_updates:['message','callback_query','pre_checkout_query']})
  const hook=await call('getWebhookInfo',{})
  if(hook.url!==url)throw Error()
  console.log('Подключён @'+bot.username)
}catch{
  console.error('Регистрация не подтверждена. Проверь переменные, имя бота и доступ к Telegram Bot API.')
  process.exitCode=1
}
