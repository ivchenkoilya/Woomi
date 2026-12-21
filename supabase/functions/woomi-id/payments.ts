type Order={id:string,minor:number,currency:string}
type Channel="bank_card"|"sbp"
type Settlement={order:string,invoice:string,provider:string,minor:number,currency:string,status:string,sandbox:boolean}
export interface PaymentProvider {
  create(order:Order,method:Channel):Promise<{invoice:string,redirect:string}>
  verify(event:Record<string,any>):Promise<Settlement>
}
// Only server-side credentials belonging to a YooKassa test shop are accepted.
// The API is queried independently. No entitlement decision uses fields from a webhook alone.
export class YooSandbox implements PaymentProvider {
  private shop:string
  private key:string
  private site:string
  constructor(shop:string,key:string,site:string){
    this.shop=shop;this.key=key;this.site=site
    if(!shop || !key.startsWith('test_') || !site.startsWith('https://')) throw Error()
  }
  private async call(path:string,body?:object,id?:string){
    const r=await fetch('https://api.yookassa.ru/v3/'+path,{
      method:body?'POST':'GET',redirect:'error',signal:AbortSignal.timeout(6800),
      headers:{Authorization:'Basic '+btoa(this.shop+':'+this.key),'Content-Type':'application/json',
        ...(id?{'Idempotence-Key':id}:{})},body:body?JSON.stringify(body):undefined})
    if(!r.ok)throw Error()
    return await r.json()
  }
  async create(o:Order,method:Channel){
    if(!['bank_card','sbp'].includes(method))throw Error()
    const p=await this.call('payments',{amount:{value:(o.minor/100).toFixed(2),currency:o.currency},
      capture:true,payment_method_data:{type:method},metadata:{order:o.id},
      description:'WOOMI PLUS · sandbox',confirmation:{type:'redirect',return_url:this.site+'/#plans'}},o.id)
    const redirect=new URL(p.confirmation.confirmation_url)
    if(p.test!==true||redirect.protocol!=='https:'||String(p.recipient.account_id)!==this.shop)throw Error()
    return {invoice:p.id,redirect:redirect.href}
  }
  async verify(event:Record<string,any>){
    const id=event.object?.id
    if(typeof id!=='string'||!/^[a-f0-9-]{36}$/.test(id))throw Error()
    const refund=event.event==='refund.succeeded'?await this.call('refunds/'+id):null
    if(refund&&(refund.id!==id||refund.status!=='succeeded'))throw Error()
    const invoice=refund?.payment_id||id
    const p=await this.call('payments/'+encodeURIComponent(invoice))
    if(p.test!==true||p.id!==invoice||String(p.recipient.account_id)!==this.shop||p.amount.currency!=='RUB')throw Error()
    const minor=Math.round(Number(p.amount.value)*100)
    if(!Number.isSafeInteger(minor)||minor<=0||p.amount.value!==(minor/100).toFixed(2))throw Error()
    const refunded=p.refunded_amount
    if(refund&&(!refunded||refunded.currency!=='RUB'||refunded.value!==p.amount.value))throw Error()
    const status=refunded?.value===p.amount.value?'refunded':p.status==='succeeded'&&p.paid?'paid':p.status==='canceled'?'canceled':null
    if(!status)throw Error()
    return {provider:'yookassa',sandbox:true,order:p.metadata.order,invoice,minor,currency:'RUB',status}
  }
}
