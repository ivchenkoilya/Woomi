package io.woomi.vpn

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun Analytics(history:List<Visit>){
    var days by remember{mutableIntStateOf(7)}
    var chosen by remember(days){mutableIntStateOf(-1)}
    val count=if(days==1)24 else days
    val span=days*86400000L/count
    val end=System.currentTimeMillis()
    val start=end-span*count
    val period=history.filter{it.date in start..end}
    val points=period.groupBy{((it.date-start)/span).toInt().coerceIn(0,count-1)}
    val bars=List(count){i->points[i].orEmpty().sumOf{it.up+it.down}}
    val peak=(bars.maxOrNull()?:0).coerceAtLeast(1)
    val latencies=period.map{it.latency}.filter{it>=0}
    val ms=if(latencies.isEmpty())"—" else latencies.average().toInt().toString()+" ms"
    Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){
        listOf(1 to t("День","Day"),7 to t("Неделя","Week"),30 to t("Месяц","Month")).forEach{(n,label)->
            FilterChip(days==n,{days=n},{Text(label)})
        }
    }
    Column(Modifier.fillMaxWidth().background(panel,rounded(24)).padding(17.dp)){
        Text(if(chosen<0)bytes(bars.sum()) else bytes(bars[chosen]),fontSize=27.sp,fontFamily=Heavy)
        val fmt=SimpleDateFormat("dd.MM HH:mm",Locale.getDefault())
        Info(if(chosen<0)t("По времени окончания сеансов","By session end time")
            else fmt.format(Date(start+chosen*span))+" – "+fmt.format(Date(start+(chosen+1)*span)))
        Canvas(Modifier.fillMaxWidth().height(94.dp).pointerInput(count){
            detectTapGestures{p->
                val i=(p.x*count/size.width).toInt().coerceIn(0,count-1)
                chosen=if(chosen==i)-1 else i
            }
        }){
            val w=size.width/count
            bars.forEachIndexed{i,n->
                val x=(i+.5f)*w
                drawLine(Color(0x229874F5),Offset(x,0f),Offset(x,size.height),w*.55f,StrokeCap.Round)
                if(n>0)drawLine(if(i==chosen)Orange else Color(0xFF9874F5),Offset(x,size.height),
                    Offset(x,size.height*(1-n.toFloat()/peak)),w*.55f,StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(12.dp))
        Info(t("Подключений","Sessions")+" · "+period.size+"     "+elapsed(period.sumOf{it.seconds}))
        Info(t("Среднее время HTTPS","Mean HTTPS time")+" · "+ms)
        val names=period.map{it.server}.filter{it.isNotBlank()}.distinct()
        if(names.isNotEmpty())Info(names.joinToString(" · "))
    }
}
