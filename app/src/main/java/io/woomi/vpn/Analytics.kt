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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.roundToInt

// Keep rolling windows. A session ending exactly at a boundary belongs to one bucket.
internal class TrafficWindow(history:List<Visit>, days:Int, end:Long) {
    val count=if(days==1)24 else days
    // Calendar boundaries account for local 23/25-hour days. Day mode always spans 24 hours.
    private val bounds=LongArray(count+1).also { times ->
        val c=Calendar.getInstance().apply{timeInMillis=end}
        for(i in count downTo 0){
            times[i]=c.timeInMillis
            c.add(if(days==1)Calendar.HOUR_OF_DAY else Calendar.DATE,-1)
        }
    }
    fun stamp(index:Int)=Date(bounds[index])
    val visits=history.filter{it.date in bounds.first()..end}
    private val buckets=visits.groupBy {
        val pos=bounds.binarySearch(it.date)
        (if(pos<0)-pos-2 else pos).coerceIn(0,count-1)
    }
    fun entries(i:Int)=if(i<0)visits else buckets[i].orEmpty()
    val values=List(count){i->entries(i).sumOf{it.up+it.down}}
    fun at(fraction:Float)=(fraction.coerceIn(0f,1f)*(count-1)).roundToInt()
}

private fun formatVolume(value:Long,ru:Boolean):String{
    val units=if(ru)listOf("Б","КБ","МБ","ГБ","ТБ") else listOf("B","KB","MB","GB","TB")
    var count=value.toDouble()
    var i=0
    while(count>=1024 && i<4){i++;count/=1024}
    return String.format(if(ru)Locale.forLanguageTag("ru") else Locale.ENGLISH,when{ i==0->"%.0f %s";count>=100->"%.1f %s";else->"%.2f %s"},count,units[i])
}

@Composable
fun Analytics(history:List<Visit>){
    val ru=LocalModel.current.v.ru
    val locale=if(ru)Locale.forLanguageTag("ru") else Locale.ENGLISH
    var days by remember{mutableIntStateOf(7)}
    var chosen by remember(days){mutableIntStateOf(-1)}
    var now by remember{mutableLongStateOf(System.currentTimeMillis())}
    LaunchedEffect(history){
        while(true){now=System.currentTimeMillis();kotlinx.coroutines.delay(60000)}
    }
    val data=remember(history,days,now/60000L){
        val end=Calendar.getInstance().apply{
            timeInMillis=now
            set(Calendar.MILLISECOND,0);set(Calendar.SECOND,0);set(Calendar.MINUTE,0)
            if(days==1)add(Calendar.HOUR_OF_DAY,1) else {set(Calendar.HOUR_OF_DAY,0);add(Calendar.DATE,1)}
        }
        TrafficWindow(history,days,end.timeInMillis)
    }
    val rows=data.entries(chosen)
    val down=rows.sumOf{it.down}
    val up=rows.sumOf{it.up}
    val ms=rows.map{it.latency}.filter{it>=0}.let{if(it.isEmpty())"—" else it.average().roundToInt().toString()+t(" мс"," ms")}
    val violet=if(fg==Ink) Color(0xFF7543B9) else Color(0xFFBC8AFF)
    val warm=accent
    val date=remember(locale){SimpleDateFormat("d MMM",locale)}
    val hour=remember(locale){SimpleDateFormat("HH:mm",locale)}
    fun stamp(i:Int)=data.stamp(i)
    val label=when{
        chosen<0 && days==1->t("24 часа","24 hours")
        chosen<0->date.format(stamp(0))+" – "+date.format(stamp(data.count-1))
        days==1->date.format(stamp(chosen))+" · "+hour.format(stamp(chosen))
        else->date.format(stamp(chosen))
    }
    val chip=androidx.compose.foundation.shape.CircleShape
    Row(Modifier.fillMaxWidth().glass(28).padding(4.dp),verticalAlignment=Alignment.CenterVertically){
        listOf(1 to t("День","Day"),7 to t("Неделя","Week"),30 to t("Месяц","Month")).forEach{(n,title)->
            val isCurrent=days==n
            val tint by androidx.compose.animation.animateColorAsState(if(isCurrent)Color(0xFFFFA165) else Color.Transparent,label="period")
            Box(Modifier.weight(1f).heightIn(min=37.dp).clip(chip).background(tint)
                .semantics{this.selected=isCurrent}.clickable{days=n;chosen=-1},contentAlignment=Alignment.Center){
                Fit(title,15,color=if(isCurrent)Ink else Iris,heavy=isCurrent)
            }
        }
    }
    Column(Modifier.fillMaxWidth().glass(21).padding(horizontal=16.dp,vertical=13.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Fit(t("Трафик","Traffic"),18,Modifier.weight(1f))
            Fit(label,14,Modifier.weight(1.45f),Iris,false,10,androidx.compose.ui.text.style.TextAlign.End)
            if(chosen>=0)Icon(Icons.Rounded.Close,t("Весь период","All intervals"),Modifier.clickable{chosen=-1}.padding(start=5.dp).size(22.dp),tint=warm)
        }
        Fit(formatVolume(down+up,ru),34,Modifier.fillMaxWidth(),min=19)
        Row(Modifier.fillMaxWidth().padding(top=2.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            listOf(true,false).forEach { incoming->
                Row(Modifier.weight(1f,fill=false),verticalAlignment=Alignment.CenterVertically){
                    Icon(if(incoming)Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
                        if(incoming)t("Получено","Received") else t("Отправлено","Sent"),
                        Modifier.size(18.dp),tint=if(incoming)warm else violet)
                    Spacer(Modifier.width(3.dp))
                    Fit(formatVolume(if(incoming)down else up,ru),14,color=if(incoming)fg else Iris,heavy=false)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        TrafficCurve(data,days,chosen,fg,violet,warm,label,locale){chosen=it}
    }
    val duration=rows.sumOf{it.seconds}
    val time=when {
        duration>=3600->"${duration/3600}"+t(" ч "," h ")+"${duration/60%60}"+t(" мин"," min")
        duration>=60->"${duration/60}"+t(" мин "," m ")+"${duration%60}"+t(" с"," s")
        else->"$duration"+t(" с"," s")
    }
    Row(Modifier.fillMaxWidth().glass(19).padding(horizontal=10.dp,vertical=11.dp),verticalAlignment=Alignment.CenterVertically){
        @Composable fun RowScope.metric(title:String,value:String,weight:Float){
            Column(Modifier.weight(weight).padding(horizontal=6.dp)){
                Fit(title,13,color=Iris,heavy=false,min=9)
                Fit(value,21,min=11)
            }
        }
        metric(t("Сеансы","Sessions"),rows.size.toString(),.9f)
        VerticalDivider(Modifier.height(37.dp),color=Edge)
        metric(t("Время","Time"),time,1.4f)
        VerticalDivider(Modifier.height(37.dp),color=Edge)
        metric("HTTPS",ms,1.02f)
    }
    Section(t("Последние сеансы","Recent sessions"))
    if(rows.isEmpty())Info(if(chosen>=0)t("В этот интервал сеансов не было","No sessions in this interval")
        else t("Здесь появятся завершённые VPN-сеансы.","Completed VPN sessions will appear here."))
    else {
        var limit by remember(days,chosen){mutableIntStateOf(8)}
        Column(Modifier.fillMaxWidth().glass(17).padding(horizontal=14.dp)){
            rows.take(limit).forEachIndexed{index,item->
                var expanded by remember(item){mutableStateOf(false)}
                val name=item.server.ifBlank{item.id}
                if(index>0)HorizontalDivider(color=Edge)
                Row(Modifier.fillMaxWidth().clickable{expanded=!expanded}.padding(vertical=10.dp),
                    horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                    ServerMark(name,item.id.startsWith("pool-"),34.dp)
                    Column(Modifier.weight(1f)){
                        Fit(placeTitle(name),16)
                        val stamp=Date(item.date)
                        Fit(date.format(stamp)+" · "+hour.format(stamp),13,color=Iris,heavy=false)
                    }
                    Fit(elapsed(item.seconds),14,Modifier.widthIn(max=100.dp),heavy=false)
                }
                if(expanded)Info("↓ "+formatVolume(item.down,ru)+"    ↑ "+formatVolume(item.up,ru)+
                    if(item.latency>=0)"    HTTPS ${item.latency} ms" else "")
            }
            if(rows.size>limit)TextButton({limit+=12}){Text(t("Показать ещё","More sessions"))}
        }
    }
}

@Composable
private fun TrafficCurve(data:TrafficWindow,days:Int,chosen:Int,ink:Color,violet:Color,warm:Color,
                         label:String,locale:Locale,select:(Int)->Unit){
    val points=data.values
    val incoming=remember(data){List(data.count){n->data.entries(n).sumOf{it.down}}}
    val outgoing=remember(data){List(data.count){n->data.entries(n).sumOf{it.up}}}
    val latest by rememberUpdatedState(chosen)
    val describe=t("Трафик по окончании сеансов","Traffic by session end time")
    val back=t("Предыдущий интервал","Previous interval")
    val next=t("Следующий интервал","Next interval")
    val reset=t("Весь период","Entire period")
    val margin=7.dp
    val overlay=if(data.visits.isEmpty())t("Пока нет трафика","No traffic yet") else ""
    Box(contentAlignment=Alignment.Center){
        Canvas(Modifier.fillMaxWidth().height(128.dp)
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
                plot(incoming,outgoing,chosen,ink,warm,violet)
            }
        if(overlay.isNotEmpty())Text(overlay,Modifier.background(panel,rounded(20)).padding(11.dp,5.dp),fontSize=13.sp,color=Iris)
    }
    val axis=remember(days,locale){SimpleDateFormat(when(days){1->"HH";7->"EE";else->"dd.MM"},locale)}
    val few=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.4f
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
        val count=if(few)3 else if(days==7)7 else 5
        repeat(count){k->
            val i=(points.lastIndex*k.toFloat()/(count-1)).roundToInt()
            Text(axis.format(data.stamp(i)).replaceFirstChar{it.uppercaseChar()},color=Iris,
                fontSize=12.sp,maxLines=1,modifier=Modifier.clickable{select(if(chosen==i)-1 else i)})
        }
    }
}

@Composable
fun LivePlot(list:List<Pair<Long,Long>>){
    val ink=fg
    val warm=accent
    val violet=if(ink==Ink)Color(0xFF7543B9) else Lavender
    val a=list.map{it.first}
    val b=list.map{it.second}
    Canvas(Modifier.fillMaxWidth().height(112.dp).glass(19).padding(8.dp)){plot(a,b,-1,ink,warm,violet)}
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.plot(
    download:List<Long>,upload:List<Long>,chosen:Int,ink:Color,warm:Color,violet:Color
){
    val pad=7.dp.toPx()
    val low=size.height-pad
    val dx=(size.width-2*pad)/download.lastIndex
    val peak=maxOf(1L,download.maxOrNull()?:0L,upload.maxOrNull()?:0L)
    val dash=PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(),4.dp.toPx()))
    repeat(6){k->
        val y=low-(low-pad)*k/5f
        drawLine(ink.copy(.19f),Offset(pad,y),Offset(size.width-pad,y),.7.dp.toPx(),pathEffect=dash)
    }
    if(chosen>=0)drawLine(ink.copy(.46f),Offset(pad+chosen*dx,pad),Offset(pad+chosen*dx,low),1.dp.toPx())
    fun series(values:List<Long>,color:Color){
        if(values.all{it==0L})return
        val ys=FloatArray(values.size){i->low-(low-pad)*.94f*(values[i].toDouble()/peak).toFloat()}
        // Monotone cubic Hermite interpolation. Flat intervals and extrema have zero slope.
        fun slope(i:Int):Float{
            if(i==0)return ys[1]-ys[0]
            if(i==ys.lastIndex)return ys[i]-ys[i-1]
            val a=ys[i]-ys[i-1];val b=ys[i+1]-ys[i]
            return if(a*b<=0f)0f else 2f*a*b/(a+b)
        }
        val curve=Path().apply {
            moveTo(pad,ys[0])
            for(i in 1..ys.lastIndex){
                val x=pad+dx*i
                cubicTo(x-2*dx/3f,ys[i-1]+slope(i-1)/3f,x-dx/3f,ys[i]-slope(i)/3f,x,ys[i])
            }
        }
        val fill=Path().apply{addPath(curve);lineTo(size.width-pad,low);lineTo(pad,low);close()}
        drawPath(fill,Brush.verticalGradient(listOf(color.copy(.50f),color.copy(.02f)),ys.minOrNull()?:0f,low))
        drawPath(curve,color.copy(.10f),style=Stroke(5.dp.toPx(),cap=StrokeCap.Round))
        drawPath(curve,color,style=Stroke(2.45.dp.toPx(),cap=StrokeCap.Round))
        val i=if(chosen>=0)chosen else values.lastIndex
        val marker=Offset(pad+i*dx,ys[i])
        drawCircle(Color.White,4.6.dp.toPx(),marker)
        drawCircle(color,3.5.dp.toPx(),marker)
    }
    series(download,warm)
    series(upload,violet)
}
