package io.woomi.vpn

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import java.util.Locale

val Mint=Color(0xFF66EDC9)
val Lavender=Color(0xFFB899FF)
val Edge @Composable get()=if(fg==Ink)Color(0xFFD9C5BB) else Color(0xFF514865)
val Iris @Composable get()=if(fg==Ink)Color(0xFF7041A1) else Color(0xFFC4BCDE)
val Good @Composable get()=if(fg==Ink)Color(0xFF007860) else Mint
val Sunrise=Brush.linearGradient(listOf(Color(0xFFFFCC9E), Color(0xFFFF9B63), Color(0xFFFF713D)))

@Composable
fun Fit(text:String, size:Int, modifier:Modifier=Modifier, color:Color=fg,
        heavy:Boolean=true, min:Int=11, align:TextAlign=TextAlign.Start){
    BasicText(text,modifier,style=TextStyle(color=color,fontFamily=if(heavy)Heavy else null,
        fontWeight=if(heavy)FontWeight.Black else FontWeight.Medium,textAlign=align,
        fontSize=size.sp,letterSpacing=if(heavy)(-.24).sp else 0.sp),
        autoSize=TextAutoSize.StepBased(min.sp,size.sp,.5.sp),maxLines=1,overflow=TextOverflow.Ellipsis)
}

@Composable
fun Modifier.glass(radius:Int=20,selected:Boolean=false):Modifier {
    val shape=rounded(radius)
    val base=if(selected)lerp(panel,Good,.10f) else panel
    return clip(shape).background(Brush.linearGradient(listOf(lerp(base,Iris,.045f),base)))
        .border(if(selected)1.1.dp else .8.dp,if(selected)Good else Edge,shape)
}

@Composable
fun OrbitNav(active:Page){
    val m=LocalModel.current
    val labels=listOf(t("Главная","Home"),t("Приложения","Apps"),t("Статистика","Statistics"))
    Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=5.dp)){
        listOf(Page.HOME,Page.APPS,Page.DATA).forEachIndexed { i,page->
            val col=if(active==page)accent else Iris
            Column(Modifier.weight(1f).clip(rounded(20))
                .selectable(active==page,role=Role.Tab,onClick={
                    if(m.page!=page){m.show(Page.HOME);if(page!=Page.HOME)m.show(page)}
                }).padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
                Canvas(Modifier.size(24.dp)){
                    val s=size.width/24
                    val stroke=Stroke(2*s,cap=StrokeCap.Round,join=StrokeJoin.Round)
                    when(i){
                        0->drawPath(Path().apply {
                            moveTo(2*s,10*s);lineTo(12*s,2*s);lineTo(22*s,10*s)
                            lineTo(22*s,20*s);quadraticTo(22*s,22*s,20*s,22*s)
                            lineTo(15*s,22*s);lineTo(15*s,16*s);lineTo(9*s,16*s)
                            lineTo(9*s,22*s);lineTo(4*s,22*s);quadraticTo(2*s,22*s,2*s,20*s);close()
                        },col,style=stroke)
                        1->repeat(4){k->drawRoundRect(col,Offset((2+12*(k%2))*s,(2+12*(k/2))*s),Size(8*s,8*s),CornerRadius(1.8f*s),style=stroke)}
                        else->{
                            val points=listOf(Offset(2*s,19*s),Offset(10*s,9*s),Offset(15*s,13*s),Offset(22*s,4*s))
                            for(k in 0..2)drawLine(col,points[k],points[k+1],1.8f*s)
                            points.forEach{drawCircle(col,2.25f*s,it)}
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Fit(labels[i],13,Modifier.fillMaxWidth(),col,false,10,TextAlign.Center)
            }
        }
    }
}

@Composable
fun OrbitTitle(title:String) {
    Box(Modifier.fillMaxWidth().heightIn(min=62.dp),contentAlignment=Alignment.CenterStart){
        if(fg!=Ink){
            Image(painterResource(R.drawable.aurora),null,Modifier.matchParentSize(),
                contentScale=ContentScale.FillWidth,alignment=Alignment.TopCenter)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(
                MaterialTheme.colorScheme.background,Color.Transparent)))
                .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent,MaterialTheme.colorScheme.background))))
        }
        Fit(title,29,Modifier.fillMaxWidth(.72f).padding(start=19.dp,top=10.dp,bottom=10.dp))
    }
}

@Composable
fun ServerBanner(enabled:Boolean,subtitle:String,action:()->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth().glass(23).clickable(enabled,onClick=action)){
        val h=(maxWidth*.308f).coerceIn(110.dp,158.dp)
        Box(Modifier.fillMaxWidth().height(h)){
            Image(painterResource(R.drawable.dusk),null,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color(0x75271945),Color.Transparent))))
            Image(painterResource(R.drawable.plush),null,Modifier.align(Alignment.TopEnd).padding(end=6.dp)
                .width(h*1.31f).offset(y=(-3).dp).graphicsLayer{scaleX=-1f},
                alignment=Alignment.TopCenter,contentScale=ContentScale.FillWidth)
            Row(Modifier.align(Alignment.CenterStart).fillMaxWidth(.61f).padding(start=10.dp),verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Rounded.Bolt,null,Modifier.size(30.dp),tint=Color(0xFFFFB585))
                Column(Modifier.weight(1f)){
                    Fit(t("Автовыбор","Automatic"),23,color=Color.White)
                    Spacer(Modifier.height(3.dp))
                    Text(subtitle,color=Color(0xFFE2D8FF),fontSize=13.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val flagPattern=Regex("[\\x{1F1E6}-\\x{1F1FF}]{2}")
private val known=mapOf("нидерланды" to "NL","netherlands" to "NL","германия" to "DE","germany" to "DE",
    "финляндия" to "FI","finland" to "FI","франция" to "FR","france" to "FR","сша" to "US","usa" to "US",
    "швеция" to "SE","sweden" to "SE","великобритания" to "GB","польша" to "PL","poland" to "PL",
    "турция" to "TR","turkey" to "TR","россия" to "RU","russia" to "RU","латвия" to "LV","latvia" to "LV")

internal fun placeTitle(name:String)=name.replace(flagPattern,"").trim().ifEmpty{name}

@Composable
fun ServerMark(title:String,auto:Boolean=false,diameter:Dp=40.dp){
    val flag=remember(title){
        val code=known[title.lowercase().split(" · "," - ",","," | ").first().trim()]
        flagPattern.find(title)?.value ?: code?.let{Location(it,"","","").flag}
    }
    Box(Modifier.size(diameter).clip(CircleShape)
        .background(Brush.linearGradient(listOf(Iris.copy(.44f),Iris.copy(.10f))))
        .border(.8.dp,Iris.copy(.43f),CircleShape),contentAlignment=Alignment.Center){
        if(flag!=null && !auto){
            // Clip just the flag, never infer a flag from a relay IP or latency.
            Text(flag,fontSize=with(LocalDensity.current){(diameter*.96f).toSp()},maxLines=1,
                modifier=Modifier.requiredSize(diameter*1.6f).wrapContentSize(Alignment.Center).scale(1.46f))
        }else Icon(if(auto)Icons.Rounded.Bolt else Icons.Rounded.Public,null,Modifier.size(diameter*.68f),tint=Iris)
    }
}

@Composable
fun ResponseTime(ms:Int) {
    val tint=when { ms<=70->Good; ms<160->accent; else->MaterialTheme.colorScheme.error }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Canvas(Modifier.size(18.dp,15.dp)){
            repeat(4){ i->
                val h=size.height*(.31f+.23f*i)
                val alpha=if(i==3 && ms>70 || i==2 && ms>=160).25f else 1f
                drawRoundRect(tint.copy(alpha),Offset(size.width*i/4,size.height-h),Size(size.width*.15f,h),CornerRadius(size.width*.1f))
            }
        }
        Fit("$ms"+t(" мс"," ms"),14,Modifier.widthIn(max=75.dp),heavy=false)
    }
}

@Composable
fun FindField(q:String,label:String,update:(String)->Unit){
    OutlinedTextField(q,update,Modifier.fillMaxWidth(),singleLine=true,shape=rounded(19),
        colors=OutlinedTextFieldDefaults.colors(unfocusedBorderColor=Edge,unfocusedContainerColor=panel,focusedContainerColor=panel),
        leadingIcon={Icon(Icons.Rounded.Search,null,tint=Iris)},
        placeholder={Text(label,color=Iris,maxLines=1,overflow=TextOverflow.Ellipsis)},
        trailingIcon=if(q.isBlank())null else {{IconButton({update("")}){Icon(Icons.Rounded.Close,t("Очистить","Clear"))}}})
}
