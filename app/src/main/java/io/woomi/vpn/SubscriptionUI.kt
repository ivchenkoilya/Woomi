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
fun Subscriptions(enabled:Boolean) {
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
    Cell(t("Добавить подписку","Add subscription"),t("Ссылка или ключ · VLESS, Trojan, VMess, SS","URL or key · VLESS, Trojan, VMess, SS"),
        Icons.Rounded.AddLink,enabled=enabled && idle){error="";m.importBook=true}
    if(error.isNotEmpty() && !m.importBook)Info(error)
    books.forEach{book->
        androidx.compose.runtime.key(book.id){
            val isCurrent=v.str("selected").startsWith(book.id+"-")
            val expanded=active==book.id || (books.size==1 && active!="closed")
            fun date(time:Long)=DateFormat.format("dd.MM.yyyy",Date(time)).toString()
            Column(Modifier.fillMaxWidth().clip(rounded(24)).background(Brush.linearGradient(
                listOf(Color(0xFF49356E),Color(0xFF231E40)))).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(7.dp)){
                Row(Modifier.fillMaxWidth().clickable{active=if(expanded)"closed" else book.id},
                    verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(book.title,color=Paper,fontFamily=Heavy,fontSize=20.sp,maxLines=2)
                        Text(t("Серверов ","Servers ")+book.keys.size+"  ·  "+DateFormat.format("dd.MM HH:mm",Date(book.updated)),
                            color=Color(0xFFD8CCEF),fontSize=12.sp)
                    }
                    Icon(if(expanded)Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,t("Раскрыть","Expand"),tint=Paper)
                }
                if(expanded){
                    val quota=when{
                        book.total>0 && book.used>=0 -> t("Осталось ","Left ")+bytes((book.total-book.used).coerceAtLeast(0))+t(" из "," of ")+bytes(book.total)
                        book.total>0 ->t("Лимит ","Quota ")+bytes(book.total)
                        book.total==0L ->t("Без лимита","Unlimited")
                        else -> t("Лимит не указан","Quota unavailable")
                    }
                    Text(quota,color=Paper,fontWeight=FontWeight.Bold)
                    if(book.total>0 && book.used>=0)LinearProgressIndicator(
                        progress={1f-(book.used.toFloat()/book.total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth(),
                        color=Color(0xFFFF9D69),trackColor=Color.White.copy(.16f))
                    if(book.used>=0)Text(t("Потрачено ","Used ")+bytes(book.used),color=Paper,fontSize=13.sp)
                    val expires=when {
                        book.expires>0 && book.expires<253402300800L ->
                            (if(book.expires*1000L<System.currentTimeMillis())t("Истекла ","Expired ") else t("Действует до ","Expires "))+date(book.expires*1000L)
                        book.expires==0L -> t("Без срока действия","No expiry")
                        else ->t("Срок не указан","Expiry unavailable")
                    }
                    Text(expires,color=Paper,fontSize=14.sp)
                    if(book.skipped>0)Text(t("Пропущено несовместимых или повторных записей · ","Skipped duplicates or unsupported · ")+book.skipped,color=Paper,fontSize=12.sp)
                    if(task==book.id)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                        if(book.source.isNotBlank()){
                            FilledTonalButton({load(book.source,book.id)},enabled=idle,contentPadding=PaddingValues(10.dp)){
                                Icon(Icons.Rounded.Refresh,null,Modifier.size(18.dp))
                                Text(t(" Обновить"," Refresh"),fontSize=13.sp)
                            }
                            IconButton({a.url(book.website)}){Icon(Icons.Rounded.Language,t("Сайт","Website"),tint=Paper)}
                        }
                        IconButton({key=book.source.ifEmpty{book.keys.first().raw}}){
                            Icon(Icons.Rounded.Key,t("Ключ подписки","Subscription key"),tint=Paper)}
                        IconButton({pending=book},enabled=enabled&&idle){
                            Icon(Icons.Rounded.DeleteOutline,t("Удалить","Delete"),tint=Paper.copy(if(enabled)1f else .5f))}
                    }
                }
            }
            if(expanded){
                var filter by remember{mutableStateOf("")}
                var limit by remember{mutableIntStateOf(12)}
                Field(filter,t("Найти сервер","Search servers")){filter=it;limit=12}
                val fav=v.set("fav")
                var sort by remember{mutableIntStateOf(0)}
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    listOf(t("Список","All"),"TCP",t("Избранное","Favorites")).forEachIndexed{i,title->
                        FilterChip(sort==i,{sort=i},{Text(title)})
                    }
                }
                val filtered=book.keys.filter{it.title.contains(filter,true) && (sort!=2 || book.keyId(it) in fav)}
                    .sortedBy{if(sort==1)pings[it.id]?.takeIf{n->n>0}?:Int.MAX_VALUE else 0}
                val shown=filtered.take(limit)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(t("Пинг TCP","TCP ping"),Modifier.weight(1f),fontWeight=FontWeight.Bold)
                    TextButton({ping(shown)},enabled=idle && enabled && shown.isNotEmpty()){
                        Text(if(task=="ping")t("Проверяю…","Testing…") else t("Проверить список","Test list"))
                    }
                }
                Info(t("Пинг проверяет отклик порта. Статус VPN подтверждается запросом через туннель.",
                    "Ping measures port response. VPN status requires a successful tunnel check."))
                shown.forEach{r->
                    val id=book.keyId(r)
                    val selected=isCurrent && v.str("selected")==id
                    val online=current.id==id && current.phase==Phase.ONLINE
                    val ms=pings[r.id]
                    val status=when{
                        online->"HTTPS · "+current.time+" ms"
                        current.id==id && current.phase.busy()->current.phase.label(v.ru)
                        ms==null->t("Пинг","Ping")
                        ms==0->"…"
                        ms<0->t("Нет ответа","Timeout")
                        else->"$ms ms"
                    }
                    Row(Modifier.fillMaxWidth().clip(rounded(20)).background(panel).padding(start=12.dp,end=3.dp),
                        verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f).clickable(enabled && idle){
                            v.choose(book,r);m.show(Page.HOME);a.connect()
                        }.padding(vertical=13.dp)){
                            Text(r.title,color=fg,fontWeight=FontWeight.Bold,maxLines=2)
                            Text((if(online)v.t("Подключён · ","Online · ") else if(selected)v.t("Выбран · ","Selected · ") else "")+r.protocol,color=if(selected)accent else soft,fontSize=12.sp)
                        }
                        TextButton({ping(listOf(r))},enabled=enabled&&idle,contentPadding=PaddingValues(5.dp)){
                            Text(status,fontSize=12.sp,color=if(online || (ms?:-1)>0)accent else soft)}
                        IconButton({v.put("fav",if(id in fav)fav-id else fav+id)}){
                            Icon(if(id in fav)Icons.Rounded.Star else Icons.Rounded.StarOutline,t("Избранное","Favorite"),tint=accent)}
                        IconButton({key=r.raw}){Icon(Icons.Rounded.Key,t("Ключ сервера","Server key"),tint=soft)}
                    }
                }
                if(filtered.size>limit)TextButton({limit+=12}){Text(t("Показать ещё","Show more"))}
            }
        }
    }
}
