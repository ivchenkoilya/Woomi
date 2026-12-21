package io.woomi.vpn

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.wireguard.crypto.KeyPair
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.*

const val SITE="https://woomi-aura.vercel.app"
private const val API="https://zxwdodxtyineutmmwqfo.supabase.co/functions/v1/woomi-id"
private class IdError(val code:String):Exception()
private fun call(op:String,data:JSONObject=JSONObject(),token:String=""):JSONObject{
    val c=URL(API).openConnection(java.net.Proxy.NO_PROXY) as HttpsURLConnection
    try{
        c.instanceFollowRedirects=false
        c.useCaches=false
        c.connectTimeout=6500
        c.readTimeout=15500
        c.requestMethod="POST"
        c.doOutput=true
        c.setRequestProperty("Content-Type","application/json")
        if(token.isNotBlank())c.setRequestProperty("Authorization","Bearer $token")
        c.outputStream.use{it.write(data.put("op",op).toString().toByteArray())}
        val status=c.responseCode
        val input=if(status==200)c.inputStream else c.errorStream
        val r=input?.bufferedReader()?.use{JSONObject(it.readText())}?:throw IdError("offline")
        if(status!=200)throw IdError(if(status==401)"session" else r.optString("error"))
        return r
    }finally{c.disconnect()}
}
private val idLock=Mutex()
private suspend fun Vault.account(op:String,data:JSONObject=JSONObject()):JSONObject=withContext(Dispatchers.IO){
    idLock.withLock {
        if(op=="send"||op=="catalog")return@withLock call(op,data)
        if(op=="verify"){
            val device=str("install").ifEmpty{UUID.randomUUID().toString().also{put("install",it)}}
            val result=call(op,data.put("platform","Android").put("device",device))
            identity(result)
            return@withLock result.getJSONObject("profile")
        }
        val session=identity()?:throw IdError("session")
        try{
            if(session.optLong("expires")<System.currentTimeMillis()/1000+90){
                val fresh=call("refresh",JSONObject().put("refresh",session.getString("refresh")))
                for(k in fresh.keys())session.put(k,fresh.get(k))
                identity(session)
            }
            val r=call(op,data,session.getString("access"))
            when(op){
                "global","local","delete"->{ identity(null);r }
                "config"->r
                else->{identity(session.put("profile",r.getJSONObject("profile")));r.getJSONObject("profile")}
            }
        }catch(e:IdError){
            if(e.code=="session")identity(null)
            throw e
        }
    }
}

private fun JSONObject.rows(key:String):List<JSONObject>{
    val a=optJSONArray(key)?:return emptyList()
    return List(a.length()){a.getJSONObject(it)}
}

@Composable
fun Welcome(){
    BoxWithConstraints(Modifier.fillMaxSize()){
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=22.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(9.dp)){
            Row(Modifier.padding(top=13.dp),verticalAlignment=Alignment.CenterVertically){
                Logo()
                Text(" ID",fontFamily=Heavy,fontSize=26.sp,color=accent)
            }
            Text("A L I V E   E D I T I O N   2.0",color=soft,fontSize=10.sp,fontWeight=FontWeight.Bold,letterSpacing=1.3.sp)
            Account(true, (this@BoxWithConstraints.maxHeight*.40f).coerceIn(178.dp,390.dp))
        }
    }
}
@Composable
fun Account(welcome:Boolean=false,sceneHeight:Dp=192.dp){
    val a=LocalHost.current
    val v=a.vault
    val owner=LocalLifecycleOwner.current
    val scope=rememberCoroutineScope()
    var profile by remember{mutableStateOf<JSONObject?>(null)}
    var address by remember{mutableStateOf("")}
    val focus=LocalFocusManager.current
    fun enter(){
        focus.clearFocus()
        v.put("welcomed",true)
        a.vm.welcoming=false
        a.vm.show(Page.HOME)
    }
    var loading by remember{mutableStateOf(true)}
    var email by remember{mutableStateOf("")}
    var code by remember{mutableStateOf("")}
    var sent by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf("")}
    var msg by remember{mutableStateOf("")}
    var offline by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf("")}
    var success by remember{mutableStateOf(false)}
    var next by remember{mutableLongStateOf(v.str("resend").toLongOrNull()?:0L)}
    var left by remember{mutableIntStateOf(0)}
    LaunchedEffect(next){
        do{
            left=((next-System.currentTimeMillis()+999)/1000).coerceIn(0,60).toInt()
            delay(500)
        }while(left>0)
    }
    LaunchedEffect(owner){
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            profile=withContext(Dispatchers.IO){runCatching{v.identity()?.optJSONObject("profile")}.getOrNull()}
            address=withContext(Dispatchers.IO){runCatching{v.localAddress()}.getOrDefault("")}
            loading=false
            while(isActive){
                if(profile!=null && busy.isEmpty()){
                    runCatching{v.account("profile")}.onSuccess{profile=it;offline=false}.onFailure{
                        if(it is IdError && it.code=="session")profile=null
                        offline=true
                    }
                }
                delay(60000)
            }
        }
    }
    fun run(op:String){
        if(busy.isNotEmpty())return
        busy=op;msg=""
        scope.launch{
            try{
                if(op=="device"||op=="forget"){
                    val local=if(op=="device")email.trim() else ""
                    withContext(Dispatchers.IO){v.saveLocal(local)}
                    address=local
                    email=""
                    if(op=="device") enter()
                    else { v.put("welcomed",false);a.vm.welcoming=true;a.vm.show(Page.HOME) }
                    return@launch
                }
                val data=when(op){
                    "send","verify"->JSONObject().put("email",email.trim()).put("code",code)
                    "delete"->JSONObject().put("confirm",profile?.optString("email"))
                    "notice"->JSONObject().put("enabled",profile?.optBoolean("notice")!=true)
                    else->JSONObject()
                }
                val r=v.account(op,data)
                offline=false
                when(op){
                    "send"->{sent=true;code="";next=System.currentTimeMillis()+60000;v.put("resend",next.toString())}
                    "local","global","delete"->{profile=null;sent=false;success=false;code="";email=""}
                    else->{profile=r;success=op=="verify";code=""
                        if(success){address="";if(welcome){delay(1250);enter()}}
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                msg=when((e as? IdError)?.code){
                    "smtp_off"->v.t("Отправка кодов пока отключена. Для своих профилей вход не требуется.","Email delivery is off. Local profiles work without sign-in.")
                    "limited"->v.t("Лимит запросов. Попробуй позже.","Too many attempts. Try later.")
                    "invalid"->v.t("Проверь адрес или запроси новый код. Код мог устареть.","Check your email address or request a new code.")
                    "session"->{profile=null;v.t("Войди заново","Sign in again")}
                    else->{offline=true;v.t("Нет связи с WOOMI ID","WOOMI ID unavailable")}
                }
            }finally{busy=""}
        }
    }
    var ready by remember{mutableStateOf<Boolean?>(null)}
    LaunchedEffect(Unit){ready=runCatching{v.account("catalog").getBoolean("ready")}.getOrNull()}
    SideEffect { a.vm.privateProfile=loading || profile!=null || sent || email.isNotEmpty() || address.isNotEmpty() }
    DisposableEffect(Unit){ onDispose { a.vm.privateProfile=true } }
    val user=profile
    val deviceOnly=ready!=true && !sent
    val idle=busy.isEmpty()
    Box(Modifier.fillMaxWidth().height(if(user==null)sceneHeight else 140.dp)){
        Pet(Live(if(success)Phase.ONLINE else if(busy=="send")Phase.STARTING else Phase.OFF),Modifier.fillMaxSize())
        if(busy=="send" || user==null && sent){
            val lift by animateFloatAsState(if(sent)1f else 0f,tween(640),label="mail")
            Icon(Icons.Rounded.Mail,null,Modifier.align(Alignment.Center).offset(63.dp,(-24*lift).dp).rotate(-14f).size(40.dp),tint=Orange)
        }
    }
    if(loading){LinearProgressIndicator(Modifier.fillMaxWidth());return}
    if(user==null){
        if(address.isNotEmpty()&&!welcome){
            Text(address,fontFamily=Heavy,fontSize=20.sp)
            Info(t("Локальный профиль · Почта не подтверждена. Синхронизация выключена.","Local profile · Email unverified. Sync off."))
            Cell(t("Удалить адрес с телефона","Remove local address"),icon=Icons.AutoMirrored.Rounded.Logout,enabled=idle){run("forget")}
        }
        if(address.isEmpty() || !deviceOnly || welcome){
        Text(if(sent)t("Проверьте почту","Check your email") else if(welcome)t("Привет, я Вуми!","Hi, I'm Woomi!") else t("Добро пожаловать","Welcome"),
            modifier=Modifier.fillMaxWidth(),textAlign=if(welcome)TextAlign.Center else TextAlign.Start,fontFamily=Heavy,fontSize=if(welcome)31.sp else 26.sp)
        if(!sent)Text(if(deviceOnly)t("Создай профиль на этом телефоне. Почта останется здесь, код не нужен.","Use email on this phone only. No code or sync.")
            else t("Войди по коду из письма","Sign in with an email code"),Modifier.fillMaxWidth().padding(horizontal=8.dp),
            color=soft,textAlign=if(welcome)TextAlign.Center else TextAlign.Start,fontSize=14.sp,lineHeight=19.sp)
        if(sent){
            Info(email)
            BasicTextField(code,{code=it.filter{c->c in '0'..'9'}.take(6)},enabled=idle,
                singleLine=true,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.NumberPassword),
                textStyle=androidx.compose.ui.text.TextStyle(color=Color.Transparent),cursorBrush=SolidColor(Color.Transparent),
                modifier=Modifier.fillMaxWidth(),decorationBox={inner->
                    Box {
                        Box(Modifier.matchParentSize()){inner()}
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            repeat(6){i->Box(Modifier.weight(1f).height(56.dp).background(panel,rounded(14))
                                .border(1.dp,if(i==code.length)accent else soft.copy(.28f),rounded(14)),contentAlignment=Alignment.Center){
                                Text(code.getOrNull(i)?.toString().orEmpty(),fontSize=25.sp,fontFamily=Heavy)
                            }}
                        }
                    }
                })
            Action(t("Подтвердить","Verify"),idle&&code.length==6){run("verify")}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton({sent=false;code="";msg=""},enabled=idle){Text(t("Изменить email","Change email"))}
                TextButton({run("send")},enabled=idle&&left==0){Text(if(left>0)"$left s" else t("Отправить ещё","Resend"))}
            }
        }else{
            OutlinedTextField(email,{email=it.take(254)},Modifier.fillMaxWidth(),enabled=idle,singleLine=true,
                shape=rounded(20),leadingIcon={Icon(Icons.Rounded.MailOutline,null)},label={Text(t("Электронная почта","Email"))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email))
            val valid=idle && left==0 && android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
            Button({run(if(deviceOnly)"device" else "send")},enabled=valid,contentPadding=PaddingValues(0.dp),
                modifier=Modifier.fillMaxWidth().height(60.dp),shape=CircleShape,
                colors=ButtonDefaults.buttonColors(containerColor=Color.Transparent,disabledContainerColor=Color.Transparent)){
                Row(Modifier.fillMaxSize().background(Sunrise).padding(horizontal=21.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                    Text((if(deviceOnly)t("Продолжить","Continue") else t("Получить код","Send code"))+(if(left>0)" · $left s" else ""),color=Ink,fontFamily=Heavy,fontSize=19.sp)
                    Icon(Icons.Rounded.East,null,tint=Ink)
                }
            }
        }
        }
        if(welcome)TextButton({enter()},enabled=idle,modifier=Modifier.fillMaxWidth()){
            Text(t("Продолжить без почты","Continue without email"),color=fg,fontWeight=FontWeight.Bold)
        }
    }else{
        Text(user.optString("email"),fontFamily=Heavy,fontSize=20.sp)
        Info(t("В WOOMI с ","Joined ")+user.optString("created").take(10))
        if(offline)Info(t("Нет синхронизации. Показана сохранённая копия.","Offline. Showing cached data."))
        val expiry=if(user.isNull("expires"))"" else " · "+user.optString("expires").take(10)
        val status=when(user.optString("status")){
            "active"->t("Активна","Active")
            "revoked"->t("Доступ отозван","Revoked")
            "expired"->t("Срок истёк","Expired")
            else->t("Бесплатный тариф","Free plan")
        }
        Cell("WOOMI "+user.optString("plan"),status+expiry,Icons.Rounded.VerifiedUser){run("profile")}
        Cell(t("Напоминать об окончании","Expiry notice"),checked=user.optBoolean("notice"),enabled=idle){run("notice")}
        for((key,title) in listOf("devices" to t("Устройства","Devices"),"events" to t("Входы и выходы","Sign-ins"),"payments" to t("Платежи","Payments"))){
            val rows=user.rows(key)
            var open by remember(key){mutableStateOf(false)}
            Cell(title,end=rows.size.toString()){open=!open}
            if(open)rows.forEach{r->
                Info(when(key){
                    "devices"->r.optString("platform")+" · "+r.optString("seen").take(16).replace("T"," ")+" UTC"+if(r.optBoolean("current"))" ✓" else ""
                    "events"->r.optString("kind")+" · "+r.optString("platform")+" · "+r.optString("at").take(16)+" UTC"
                    else->r.optString("created").take(10)+" · "+r.optInt("minor")/100.0+" "+r.optString("currency")+" · "+r.optString("state")+if(r.optBoolean("sandbox"))" · TEST" else ""
                })
            }
        }
        Cell(t("Выйти","Sign out"),enabled=idle){run("local")}
        Cell(t("Выйти на всех устройствах","Sign out everywhere"),enabled=idle){confirm="global"}
        Cell(t("Удалить аккаунт","Delete account"),enabled=idle){confirm="delete"}
        if(confirm!="")AlertDialog(onDismissRequest={confirm=""},title={Text(if(confirm=="delete")t("Навсегда удалить аккаунт и данные?","Permanently delete account and data?") else t("Завершить все сеансы?","Revoke all sessions?"))},
            confirmButton={TextButton({run(confirm);confirm=""}){Text(t("Подтвердить","Confirm"))}},
            dismissButton={TextButton({confirm=""}){Text(t("Отмена","Cancel"))}})
    }
    if(!idle)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(msg.isNotEmpty())Text(msg,color=accent)
    if(welcome){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
            TextButton({a.url("$SITE/privacy.html")}){Text(t("Конфиденциальность","Privacy"),color=soft,fontSize=12.sp)}
            TextButton({a.url("$SITE/terms.html")}){Text(t("Условия","Terms"),color=soft,fontSize=12.sp)}
        }
        return
    }
    Cell(t("Политика конфиденциальности","Privacy policy")){a.url("$SITE/privacy.html")}
    Cell(t("Условия использования","Terms of use")){a.url("$SITE/terms.html")}
    Cell(t("Поддержка","Support")){a.url("$SITE/#faq")}
}

@Composable
fun ManagedServers(enabled:Boolean,query:String){
    val a=LocalHost.current
    val v=a.vault
    var result by remember{mutableStateOf<JSONObject?>(null)}
    var refresh by remember{mutableIntStateOf(0)}
    var error by remember{mutableStateOf("")}
    var working by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    LaunchedEffect(refresh){
        working=true
        runCatching{v.account("catalog")}.onSuccess{result=it;error=""}.onFailure{error=v.t("Каталог временно недоступен","Catalog unavailable")}
        working=false
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(t("Серверы WOOMI","WOOMI servers"),Modifier.weight(1f),fontFamily=Heavy,fontSize=20.sp)
        IconButton({refresh++},enabled=!working){Icon(Icons.Rounded.Refresh,t("Обновить","Refresh"),tint=accent)}
    }
    if(working)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotEmpty())Info(error)
    val nodes=result?.rows("servers")?:return
    if(nodes.isEmpty())Info(t("Проверенных серверов пока нет. Импортируй свой профиль.","No managed locations yet. Import your own configuration."))
    val visible=nodes.filter{ n->
        val code=n.optString("country")
        (n.optString("city")+" "+code+" "+java.util.Locale.forLanguageTag("und-$code").getDisplayCountry(
            if(v.ru)java.util.Locale.forLanguageTag("ru") else java.util.Locale.ENGLISH)).contains(query,true)
    }
    visible.forEach{n->
        val country=n.getString("country")
        val live=n.optBoolean("available")
        val load=if(n.isNull("load"))"" else " · "+n.optInt("load")+"%"
        Cell(Location(country,"","","").flag+"  "+n.optString("city")+" · "+country,
            n.optString("protocol")+" · "+n.optString("plan")+load+" · "+if(live)t("Доступен","Available") else t("Нет связи","Offline"),
            enabled=enabled&&live&&!working){
            working=true
            scope.launch {
                try{
                    val id=withContext(Dispatchers.IO){
                        val pair=v.managedKey()
                        val data=v.account("config",JSONObject().put("server",n.getString("id")).put("publicKey",pair.publicKey.toBase64()))
                        val raw=data.getString("profile")
                        require(raw.startsWith("[Interface]")&&!raw.contains("PrivateKey",true))
                        val config=raw.replaceFirst("[Interface]","[Interface]\nPrivateKey = "+pair.privateKey.toBase64())
                        val saved=v.save(config,n.getString("city")+" · "+country,null,null)
                        v.put("until-"+saved,data.getString("until"))
                        saved
                    }
                    if(id.isNotBlank())a.vm.show(Page.HOME)
                }catch(e:Exception){error=v.t("Нужен вход и доступ для ключа устройства.","Sign in and register your device key.")}
                finally{working=false}
            }
        }
    }
    if(nodes.isNotEmpty()){
        var key by remember{mutableStateOf("")}
        TextButton({scope.launch{key=withContext(Dispatchers.IO){v.managedKey().publicKey.toBase64()}}}){Text(t("Открытый ключ устройства","Device public key"))}
        if(key!="")androidx.compose.foundation.text.selection.SelectionContainer{Text(key)}
    }
}
