package io.woomi.vpn

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import androidx.lifecycle.compose.*
import java.util.Date
import kotlinx.coroutines.*

private fun Vault.errorText(e:Throwable)=when(e){
    is EmptySubscription->t("Нет совместимых узлов. Проверь ссылку или выбери формат VLESS, VMess, Trojan или Shadowsocks.","No compatible servers. Check the URL or use VLESS, VMess, Trojan or Shadowsocks.")
    is ProviderError->t("Провайдер вернул HTTP ","Provider returned HTTP ")+e.status+t(". Проверь срок действия и ссылку.",". Check expiry and URL.")
    is java.io.IOException-> t("Провайдер недоступен. Проверь сеть и повтори.","Provider unreachable. Check your connection.")
    else-> t("Не удалось прочитать подписку. Нужна HTTPS-ссылка или ключ сервера.","Cannot read subscription. Use an HTTPS link or server key.")
}

@Composable
private fun ProtectedDialog(title:String,value:String?,busy:Boolean,error:String,close:()->Unit,submit:(String)->Unit) {
    val a=LocalHost.current
    var text by remember(value){ mutableStateOf(value.orEmpty()) }
    var reveal by remember(value){ mutableStateOf(false) }
    val adding=value==null
    AlertDialog(
        properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        onDismissRequest={if(!busy)close()},
        title={Text(title,fontFamily=Heavy)},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(if(adding)t("Вставь ссылку провайдера или ключ сервера. Ссылка хранится на этом устройстве.",
                    "Paste a provider URL or a server key. The link stays on this device.")
                    else t("Даёт доступ к VPN. Не передавай ключ другим.","This grants VPN access. Keep it private."),fontSize=14.sp)
                OutlinedTextField(text,{if(it.length<=100000)text=it},readOnly=!adding,enabled=!busy,
                    modifier=Modifier.fillMaxWidth(),maxLines=5,shape=rounded(16),
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false),
                    visualTransformation=if(reveal)VisualTransformation.None else PasswordVisualTransformation(),
                    placeholder={Text("https://…")})
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton({reveal=!reveal}){Text(if(reveal)t("Скрыть","Hide") else t("Показать","Show"))}
                    Spacer(Modifier.weight(1f))
                    if(adding)TextButton({
                        val clip=a.getSystemService(ClipboardManager::class.java).primaryClip
                        clip?.getItemAt(0)?.text?.toString()?.take(100000)?.let{text=it}
                    },enabled=!busy){Text(t("Вставить","Paste"))}
                }
                if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
                if(busy)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
            }
        },
        confirmButton={Button({
            if(adding)submit(text) else {
                val clip=ClipData.newPlainText("WOOMI",text)
                clip.description.extras=PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
                a.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                a.vm.msg("Скопировано","Copied")
                close()
            }
        },enabled=!busy && text.isNotBlank()){Text(if(adding)t("Добавить","Add") else t("Копировать","Copy"))}},
        dismissButton={TextButton(close,enabled=!busy){Text(t("Закрыть","Close"))}}
    )
}

@Composable
fun Subscriptions(enabled:Boolean,filter:String,search:(String)->Unit) {
    val a=LocalHost.current
    val m=a.vm
    val v=m.v
    val scope=rememberCoroutineScope()
    var books by remember{mutableStateOf<List<Subscription>>(emptyList())}
    var key by remember{mutableStateOf<String?>(null)}
    var pending by remember{mutableStateOf<Subscription?>(null)}
    var task by remember{mutableStateOf("")}
    var error by remember{mutableStateOf("")}
    var active by remember{mutableStateOf(v.str("selected").substringBeforeLast('-'))}
    val idle=task.isBlank()
    val current by state.collectAsStateWithLifecycle()
    val pings=remember{mutableStateMapOf<String,Int>()}
    val ids=v.set("subs")
    LaunchedEffect(ids){
        books=withContext(Dispatchers.IO){ids.mapNotNull{runCatching{v.subscription(it)}.getOrNull()}.sortedByDescending{it.updated}}
        if(books.size!=ids.size)error=v.t("Не удалось расшифровать часть подписок","Some subscriptions could not be decrypted")
    }
    fun load(input:String,id:String){
        if(!idle)return
        task=id;error=""
        scope.launch{
            try{
                val book=withContext(Dispatchers.IO){
                    val result=fetchSubscription(input)
                    check(id=="add"||result.id==id)
                    ensureActive()
                    v.saveBook(result)
                    result
                }
                m.importBook=false
                active=book.id
                books=listOf(book)+books.filterNot{it.id==book.id}
                pings.clear()
                m.msg("Список обновлён · "+book.keys.size,"List updated · "+book.keys.size)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error=v.errorText(e)}
            finally{task=""}
        }
    }
    fun ping(entries:List<RouteKey>){
        if(!idle || !enabled)return
        task="ping"
        scope.launch{
            try{
                for(batch in entries.chunked(4)){
                    val tests=batch.map{r->pings[r.id]=0;async(Dispatchers.IO){r.id to r.latency()}}
                    tests.awaitAll().forEach{(id,ms)->pings[id]=ms}
                }
            }finally{task=""}
        }
    }

    if(m.importBook)ProtectedDialog(t("Добавить подписку","Add subscription"),null,!idle,error,
        {m.importBook=false;error=""}){load(it,"add")}
    key?.let{secret->ProtectedDialog(t("Ссылка или ключ","Link or key"),secret,false,"",{key=null}){}}
    pending?.let{item->
        AlertDialog(onDismissRequest={pending=null},title={Text(t("Удалить подписку?","Remove subscription?"))},
            text={Text(t("Список удалится только с телефона. Оплата у провайдера продолжится.","Removes it on this device. Billing at the provider continues."))},
            confirmButton={TextButton({v.deleteBook(item.id);pending=null},enabled=enabled){Text(t("Удалить","Remove"))}},
            dismissButton={TextButton({pending=null}){Text(t("Отмена","Cancel"))}})
    }
    if(ids.isNotEmpty()){
        val book=books.firstOrNull{it.id==active} ?: books.firstOrNull{v.str("selected").startsWith(it.id+"-")} ?: books.firstOrNull()
        ServerBanner(enabled && idle && book!=null,if(task=="auto")t("Проверяю отклик…","Testing…") else
            if(books.size>1)book?.title.orEmpty() else t("Самый быстрый сервер","Fastest server")){
            if(book!=null && idle){
                task="auto"
                scope.launch{
                    try{
                        val results=mutableListOf<Pair<RouteKey,Int>>()
                        withTimeoutOrNull(15000L){
                            for(batch in book.keys.chunked(4)){
                                val tests=batch.map{r->async(Dispatchers.IO){r to r.latency()}}
                                tests.awaitAll().forEach{(r,ms)->
                                    pings[r.id]=ms
                                    if(ms>0)results.add(r to ms)
                                }
                            }
                        }
                        val fastest=results.minByOrNull{it.second}?.first
                        if(fastest==null)m.msg("Нет ответа от серверов","No server responded")
                        else if(!state.value.phase.busy() && book.id in v.set("subs")){
                            v.choose(book,fastest);m.show(Page.HOME)
                        }
                    }finally{task=""}
                }
            }
        }
        FindField(filter,t("Страна или город","Country or city"),search)
    }
    if(error.isNotEmpty() && !m.importBook)Info(error)
    books.forEach{book->
        androidx.compose.runtime.key(book.id){
            val expanded=filter.isNotEmpty() || active==book.id || (books.size==1 && active!="closed")
            var details by remember { mutableStateOf(false) }
            var limit by remember(filter){mutableIntStateOf(12)}
            val fav=v.set("fav")
            var sort by remember{mutableIntStateOf(0)}
            val filtered=book.keys.filter{(it.title+" "+it.protocol).contains(filter,true) && (sort!=2 || book.keyId(it) in fav)}
                .sortedBy{if(sort==1)pings[it.id]?.takeIf{n->n>0}?:Int.MAX_VALUE else 0}
            val shown=filtered.take(limit)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Fit(if(books.size==1)t("Моя подписка","My subscription") else book.title,20,
                    Modifier.weight(1f).clickable{active=if(expanded)"closed" else book.id}.padding(vertical=9.dp))
                if(book.source.isNotBlank())IconButton({load(book.source,book.id)},enabled=idle && enabled){
                    Icon(Icons.Rounded.Refresh,t("Обновить","Refresh"),tint=accent)
                }
                IconButton({details=!details}){Icon(Icons.Rounded.MoreHoriz,t("Управление подпиской","Manage subscription"),tint=Iris)}
            }
            if(task==book.id || task=="auto" || task=="ping")LinearProgressIndicator(Modifier.fillMaxWidth())
            if(details){
                Column(Modifier.fillMaxWidth().glass().padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Text(book.title,fontFamily=Heavy,fontSize=17.sp)
                    Info(t("Серверов ","Servers ")+book.keys.size+"  ·  "+DateFormat.format("dd.MM HH:mm",Date(book.updated)))
                    val quota=when{
                        book.total>0 && book.used>=0 -> t("Осталось ","Left ")+bytes((book.total-book.used).coerceAtLeast(0))+t(" из "," of ")+bytes(book.total)
                        book.total>0 ->t("Лимит ","Quota ")+bytes(book.total)
                        book.total==0L ->t("Без лимита","Unlimited")
                        else -> t("Лимит не указан","Quota unavailable")
                    }
                    Text(quota,fontWeight=FontWeight.Bold)
                    if(book.total>0 && book.used>=0)LinearProgressIndicator(
                        progress={1f-(book.used.toFloat()/book.total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth(),color=accent)
                    if(book.used>=0)Info(t("Потрачено ","Used ")+bytes(book.used))
                    Info(when {
                        book.expires>0 && book.expires<253402300800L ->
                            (if(book.expires*1000L<System.currentTimeMillis())t("Истекла ","Expired ") else t("Действует до ","Expires "))+DateFormat.format("dd.MM.yyyy",Date(book.expires*1000L))
                        book.expires==0L ->t("Без срока действия","No expiry")
                        else ->t("Срок не указан","Expiry unavailable")
                    })
                    if(book.skipped>0)Info(t("Пропущено несовместимых или повторных записей · ","Skipped duplicates or unsupported · ")+book.skipped)
                    Row{
                        if(book.source.isNotBlank())IconButton({a.url(book.website)}){Icon(Icons.Rounded.Language,t("Сайт","Website"))}
                        IconButton({key=book.source.ifEmpty{book.keys.first().raw}}){Icon(Icons.Rounded.Key,t("Ключ подписки","Subscription key"))}
                        IconButton({pending=book},enabled=enabled&&idle){Icon(Icons.Rounded.DeleteOutline,t("Удалить","Delete"))}
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                        listOf(t("Список","All"),"TCP",t("Избранное","Favorites")).forEachIndexed{i,title->
                            FilterChip(sort==i,{sort=i},{Text(title)})
                        }
                    }
                    TextButton({ping(shown)},enabled=idle && enabled && shown.isNotEmpty()){
                        Text(t("Измерить отклик TCP","Test TCP latency"))
                    }
                }
            }
            if(expanded){
                if(shown.isEmpty())Info(t("Ничего не найдено","No matches"))
                else Column(Modifier.fillMaxWidth().glass(19)){
                    shown.forEachIndexed { index,r->
                        val id=book.keyId(r)
                        val selected=v.str("selected")==id
                        val online=current.id==id && current.phase==Phase.ONLINE
                        val ms=if(online)current.time else pings[r.id]
                        var menu by remember(id){mutableStateOf(false)}
                        if(index>0)HorizontalDivider(Modifier.padding(horizontal=13.dp),color=Edge.copy(.65f))
                        Row(Modifier.fillMaxWidth().then(if(selected)Modifier.glass(18,true) else Modifier)
                            .padding(start=12.dp,end=2.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(3.dp)){
                            Row(Modifier.weight(1f).clickable(enabled && idle){
                                v.choose(book,r);m.show(Page.HOME);a.connect()
                            }.padding(vertical=11.dp),verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                ServerMark(r.title,diameter=38.dp)
                                Column(Modifier.weight(1f)){
                                    Fit(placeTitle(r.title),16)
                                    Fit(r.protocol+(if(id in fav)"  ★" else ""),13,color=Iris,heavy=false)
                                }
                            }
                            Box(Modifier.heightIn(min=46.dp).clickable(enabled && idle){ping(listOf(r))},contentAlignment=Alignment.Center){
                                if(ms!=null && ms>0)ResponseTime(ms)
                                else Fit(when{ms==null->t("Пинг","Ping");ms==0->"…";else->t("Нет связи","Timeout")},12,color=Iris,heavy=false)
                            }
                            Box{
                                IconButton({menu=true}){
                                    Icon(if(selected)Icons.Rounded.CheckCircleOutline else Icons.Rounded.RadioButtonUnchecked,
                                        t("Действия сервера","Server options"),tint=if(selected)Good else Iris)
                                }
                                DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                                    DropdownMenuItem(text={Text(t("Выбрать","Select"))},enabled=enabled && idle,
                                        onClick={menu=false;v.choose(book,r);m.show(Page.HOME)})
                                    DropdownMenuItem(text={Text(if(id in fav)t("Убрать из избранного","Unfavorite") else t("В избранное","Favorite"))},
                                        onClick={menu=false;v.put("fav",if(id in fav)fav-id else fav+id)})
                                    DropdownMenuItem(text={Text(t("Ключ сервера","Server key"))},onClick={menu=false;key=r.raw})
                                }
                            }
                        }
                    }
                }
                if(filtered.size>limit)TextButton({limit+=12}){Text(t("Показать ещё","Show more"))}
            }
        }
    }
    Row(Modifier.fillMaxWidth().glass(18).border(1.dp,Iris,rounded(18)).clickable(enabled && idle){
        error="";m.importBook=true
    }.padding(19.dp,15.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
        Icon(Icons.Rounded.Link,null,tint=accent)
        Fit(t("Добавить подписку","Add subscription"),17)
    }
}
