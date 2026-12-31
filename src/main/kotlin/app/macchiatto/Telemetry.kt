package app.macchiatto

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Both states share the same header and surface. Only the header toggles details. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Telemetry(s: Store) {
    var expanded by remember(s.profile) { mutableStateOf(false) }
    val stats = s.stats
    val colors = ink
    val strings = tr
    val title = strings("telemetry")
    val rate = strings.number(stats.rate)
    val unit = strings("rateUnit")
    val total = strings("total", stats.total)
    val version = s.profile?.protocol.orEmpty()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val highlight by animateFloatAsState(if (hovered || focused) 1f else 0f, motion())
    val angle by animateFloatAsState(if (expanded) 180f else 0f, motion())
    val edge = if (focused) colors.accent.copy(.42f) else Color.Transparent
    val hint = "MQTT $version  ·  $total\n" + strings("realAck") + "\n" + strings("cached")
    Column(Modifier.fillMaxWidth().surface(if(expanded) colors.card else colors.text.copy(.04f * highlight),edge,10).animateContentSize(motion())) {
        Row(Modifier.fillMaxWidth().height(40.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics { stateDescription = if (expanded) strings("less") else strings("more") }
            .clickable(interaction,null,role=Role.Button,
                onClickLabel=if (expanded) strings("less") else strings("more")) { expanded = !expanded }
            .padding(horizontal=8.dp), verticalAlignment=Alignment.CenterVertically) {
            TooltipArea(tooltip = {
                Txt(hint, 11, mod = Modifier.widthIn(max=360.dp).surface(ink.card,ink.line,8,4).padding(10.dp), max=5)
            }, delayMillis = 650) {
                Glyph("pulse",colors.muted,16)
            }
            Spacer(Modifier.width(7.dp))
            Txt(title,12,colors.text,FontWeight.Medium,mod=Modifier.weight(1f))
            if (expanded) Txt(total,11,colors.muted,code=true,mod=Modifier.widthIn(max=100.dp))
            else {
                Txt(rate,13,colors.text,FontWeight.SemiBold,code=true,mod=Modifier.widthIn(max=74.dp))
                Txt(" $unit",10,colors.muted)
            }
            Spacer(Modifier.width(7.dp))
            Box(Modifier.rotate(angle)) { Glyph("down",lerp(colors.muted,colors.text,highlight),13) }
        }
        if (expanded) {
            Row(Modifier.fillMaxWidth().padding(start=13.dp,end=12.dp,top=2.dp,bottom=12.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.widthIn(min=76.dp,max=113.dp)) {
                    Txt(rate,if(rate.length>7) 17 else 23,colors.text,FontWeight.SemiBold,code=true)
                    Txt(unit,11,colors.muted)
                }
                Spacer(Modifier.width(8.dp))
                RateChart(stats.wave, colors.ok, Modifier.weight(1f).height(40.dp))
            }
            Box(Modifier.padding(horizontal=13.dp).fillMaxWidth().height(1.dp).background(colors.line))
            Row(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=11.dp),
                verticalAlignment=Alignment.CenterVertically) {
                val latency = if(stats.latency<0) "—" else strings.number(stats.latency,2)
                Metric(strings("latency"),latency,if(stats.latency<0) "" else "ms")
                Box(Modifier.width(1.dp).height(25.dp).background(colors.line))
                Spacer(Modifier.width(14.dp))
                val mib=stats.memory>=104858
                Metric(strings("memory"),strings.number(stats.memory/if(mib)1048576.0 else 1024.0,1),
                    if(mib)"MiB" else "KiB")
            }
        }
    }
}

@Composable
private fun RowScope.Metric(label:String, value:String, unit:String) {
    Column(Modifier.weight(1f)) {
        Txt(label,11,ink.muted)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Txt(value,13,ink.text,FontWeight.Medium,code=true,mod=Modifier.alignByBaseline())
            if(unit.isNotEmpty()) Txt(" $unit",10,ink.muted,code=true,mod=Modifier.alignByBaseline())
        }
    }
}

@Composable
private fun RateChart(samples:List<Float>, color:Color, modifier:Modifier) {
    Canvas(modifier) {
        val pad = 5.dp.toPx()
        val baseline = size.height-pad
        val span = (size.width-2*pad).coerceAtLeast(1f)
        val peak = (samples.maxOrNull() ?: 0f).coerceAtLeast(1f)
        val step = span/51f
        val start = size.width-pad-(samples.size-1).coerceAtLeast(0)*step
        val zero = color.copy(alpha=.17f)
        drawLine(zero, Offset(pad,baseline), Offset(size.width-pad,baseline),1.dp.toPx())
        if(samples.isEmpty()) return@Canvas
        val line = Path()
        var x = start
        var y = baseline
        samples.forEachIndexed { i, value ->
            val nextX = start+i*step
            val nextY = baseline-(value/peak).coerceIn(0f,1f)*(baseline-pad)
            if(i==0) line.moveTo(nextX,nextY)
            else {
                // Horizontal tangents stay within each pair of measured samples.
                val mid = (x+nextX)/2f
                line.cubicTo(mid,y,mid,nextY,nextX,nextY)
            }
            x=nextX
            y=nextY
        }
        val area=Path().apply {
            addPath(line)
            lineTo(x,baseline)
            lineTo(start,baseline)
            close()
        }
        drawPath(area,Brush.verticalGradient(listOf(color.copy(.19f),color.copy(.015f))))
        drawPath(line,color.copy(if(peak==1f && samples.all {it==0f}) .38f else .92f),
            style=Stroke(1.45.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
        drawCircle(color.copy(.14f),4.5.dp.toPx(),Offset(x,y))
        drawCircle(color,2.35.dp.toPx(),Offset(x,y))
    }
}
