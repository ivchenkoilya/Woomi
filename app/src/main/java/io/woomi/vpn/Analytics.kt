package io.woomi.vpn

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

// Keep rolling windows. A session ending exactly at a boundary belongs to one bucket.
internal class TrafficWindow(history:List<Visit>, days:Int, end:Long) {
    val count=if(days==1)24 else days
    val span=days*86400000L/count
    val start=end-span*count
    val visits=history.filter{it.date in start..end}
    private val buckets=visits.groupBy { ((it.date-start)/span).toInt().coerceAtMost(count-1) }
    fun entries(i:Int)=if(i<0)visits else buckets[i].orEmpty()
    val values=List(count){i->entries(i).sumOf{it.up+it.down}}
    fun at(fraction:Float)=(fraction.coerceIn(0f,1f)*(count-1)).roundToInt()
}

@Composable
fun Analytics(history:List<Visit>){
    var days by remember{mutableIntStateOf(7)}
    var chosen by remember(days){mutableIntStateOf(-1)}
    val end=System.currentTimeMillis()
    val data=remember(history,days,end/60000L){TrafficWindow(history,days,end)}
    val rows=data.entries(chosen)
    val down=rows.sumOf{it.down}
    val up=rows.sumOf{it.up}
    val latencies=rows.map{it.latency}.filter{it>=0}
    val ms=if(latencies.isEmpty())"—" else latencies.average().roundToInt().toString()+t(" мс"," ms")
    val names=rows.map{it.server}.filter{it.isNotBlank()}.distinct()
    val ink=fg
    val violet=if(ink==Ink) Color(0xFF7041BE) else Color(0xFFB295FF)
    val warm=accent
    val range=when(days){1->t("За 24 часа","Last 24 hours");7->t("За 7 дней","Last 7 days");else->t("За 30 дней","Last 30 days")}
    val fmt=remember{SimpleDateFormat("dd.MM HH:mm",Locale.getDefault())}
    fun stamp(i:Int)=fmt.format(Date(data.start+data.span*i))
    val label=if(chosen<0)range else stamp(chosen)+" – "+stamp(chosen+1)
    Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){
        listOf(1 to t("День","Day"),7 to t("Неделя","Week"),30 to t("Месяц","Month")).forEach{(n,title)->
            FilterChip(days==n,{days=n;chosen=-1},{Text(title)})
        }
    }
    val shape=rounded(24)
    Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(
        lerp(panel,violet,.085f),panel,panel)),shape).border(1.dp,ink.copy(.07f),shape).padding(18.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(t("Трафик","Traffic"),color=soft,fontSize=14.sp)
                Text(bytes(down+up),fontSize=30.sp,lineHeight=37.sp,fontFamily=Heavy,color=ink)
            }
            if(chosen<0) Text(range,Modifier.background(violet.copy(.12f),rounded(14))
                .padding(horizontal=10.dp,vertical=6.dp),fontSize=12.sp,color=violet)
            else TextButton({chosen=-1}){Text(t("Весь период","All intervals"))}
        }
        if(chosen>=0)Text(label,fontSize=13.sp,color=warm)
        Spacer(Modifier.height(9.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
            listOf(true,false).forEach { incoming->
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically){
                    val color=if(incoming)warm else violet
                    Icon(if(incoming)Icons.Rounded.SouthWest else Icons.Rounded.NorthEast,
                        if(incoming)t("Получено","Received") else t("Отправлено","Sent"),
                        Modifier.size(17.dp),tint=color)
                    Spacer(Modifier.width(5.dp))
                    Text(bytes(if(incoming)down else up),color=color,fontSize=14.sp,fontWeight=FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        if(data.visits.isEmpty()){
            Column(Modifier.fillMaxWidth().background(violet.copy(.055f),rounded(16)).padding(18.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(Icons.Rounded.ShowChart,null,Modifier.size(30.dp),tint=violet)
                Text(t("За этот период сеансов нет","No sessions in this period"),color=soft,fontSize=14.sp)
            }
        }else{
            TrafficCurve(data,days,chosen,ink,violet,warm,label){chosen=it}
        }
        HorizontalDivider(Modifier.padding(vertical=15.dp),color=ink.copy(.10f))
        @Composable fun metric(title:String,value:String){
            Row(Modifier.fillMaxWidth().padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically){
                Text(title,Modifier.weight(1f).padding(end=8.dp),fontSize=14.sp,color=soft)
                Text(value,fontFamily=Heavy,fontSize=15.sp,color=ink)
            }
        }
        metric(t("Подключений","Connections"),rows.size.toString())
        metric(t("Время в VPN","Time on VPN"),elapsed(rows.sumOf{it.seconds}))
        metric(t("Среднее время HTTPS","Mean HTTPS time"),ms)
        if(names.isNotEmpty()){
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Rounded.Public,null,Modifier.size(16.dp),tint=violet)
                Text(names.joinToString(" · "),Modifier.padding(start=7.dp),fontSize=13.sp,color=soft)
            }
        }
    }
}

@Composable
private fun TrafficCurve(data:TrafficWindow,days:Int,chosen:Int,ink:Color,violet:Color,warm:Color,
                         label:String,select:(Int)->Unit){
    val points=data.values
    val peak=(points.maxOrNull()?:0).coerceAtLeast(1)
    val latest by rememberUpdatedState(chosen)
    val describe=t("Трафик по окончании сеансов","Traffic by session end time")
    val back=t("Предыдущий интервал","Previous interval")
    val next=t("Следующий интервал","Next interval")
    val reset=t("Весь период","Entire period")
    val axis=remember(days){SimpleDateFormat(if(days==1)"HH:mm" else "dd.MM",Locale.getDefault())}
    val margin=12.dp
    // Labels are separate layout children. Even the outer glow stays inside the plot.
    Canvas(Modifier.fillMaxWidth().height(126.dp)
        .semantics{
            contentDescription=describe
            stateDescription=label+" · "+bytes(if(chosen<0)points.sum() else points[chosen])
            customActions=listOf(
                CustomAccessibilityAction(back){select(if(chosen<0)points.lastIndex else (chosen-1).coerceAtLeast(0));true},
                CustomAccessibilityAction(next){select((chosen+1).coerceAtMost(points.lastIndex));true},
                CustomAccessibilityAction(reset){select(-1);true})
        }.pointerInput(data.count){
            fun index(x:Float)=data.at((x-margin.toPx())/(size.width-2*margin.toPx()).coerceAtLeast(1f))
            detectTapGestures{val i=index(it.x);select(if(latest==i)-1 else i)}
        }.pointerInput(data.count){
            detectHorizontalDragGestures{change,_->change.consume()
                select(data.at((change.position.x-margin.toPx())/(size.width-2*margin.toPx()).coerceAtLeast(1f)))}
        }){
        val pad=margin.toPx()
        val low=size.height-pad
        val dx=(size.width-2*pad)/points.lastIndex
        fun point(i:Int)=Offset(pad+i*dx,low-(low-pad)*points[i].toFloat()/peak)
        clipRect{
            repeat(4){k->
                val y=low-(low-pad)*k/3f
                drawLine(ink.copy(.09f),Offset(pad,y),Offset(size.width-pad,y),1.dp.toPx(),
                    pathEffect=PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(),5.dp.toPx())))
            }
            // Horizontal tangents avoid overshoot and preserve zero-volume intervals.
            val curve=Path().apply {
                moveTo(pad,point(0).y)
                for(i in 1..points.lastIndex){
                    val a=point(i-1);val b=point(i)
                    cubicTo(a.x+dx*.41f,a.y,b.x-dx*.41f,b.y,b.x,b.y)
                }
            }
            val fill=Path().apply{addPath(curve);lineTo(size.width-pad,low);lineTo(pad,low);close()}
            drawPath(fill,Brush.verticalGradient(listOf(warm.copy(.29f),violet.copy(.15f),violet.copy(.015f))))
            drawPath(curve,violet.copy(.11f),style=Stroke(8.dp.toPx(),cap=StrokeCap.Round))
            drawPath(curve,Brush.horizontalGradient(listOf(violet,Color(0xFFCE83C3),warm)),
                style=Stroke(2.6.dp.toPx(),cap=StrokeCap.Round))
            val active=if(chosen>=0)chosen else points.indexOfLast{it>0}.coerceAtLeast(0)
            val marker=point(active)
            if(chosen>=0)drawLine(warm.copy(.45f),Offset(marker.x,pad),Offset(marker.x,low),1.dp.toPx())
            drawCircle(warm.copy(.20f),10.dp.toPx(),marker)
            drawCircle(warm,5.5.dp.toPx(),marker)
            drawCircle(Color.White,2.6.dp.toPx(),marker)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top=4.dp),horizontalArrangement=Arrangement.SpaceBetween){
        listOf(0,points.lastIndex/2,points.lastIndex).forEach { i->
            Text(axis.format(Date(data.start+(i+1)*data.span)),color=soft,fontSize=12.sp)
        }
    }
}
