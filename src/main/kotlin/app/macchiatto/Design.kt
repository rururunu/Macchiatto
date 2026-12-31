package app.macchiatto

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import org.jetbrains.jewel.intui.standalone.Inter
import org.jetbrains.jewel.intui.standalone.JetBrainsMono
import java.util.Locale

internal const val defaultPrimary = Brand.red and 0xFFFFFF

internal fun Color.foreground() = if (luminance() > .179f) Color.Black else Color.White

// Derive a readable tint once per palette. Keep the user's exact RGB for solid fills.
private fun Color.readableOn(surface: Color, dark: Boolean): Color {
    val background = surface.luminance() + .05f
    val target = if (dark) Color.White else Color.Black
    for (step in 0..20) {
        val candidate = target.copy(alpha = step / 20f).compositeOver(this)
        val light = candidate.luminance() + .05f
        if (maxOf(light, background) / minOf(light, background) >= 4.6f) return candidate
    }
    return target
}

@Immutable internal class Ink(val dark:Boolean, primaryRgb: Int = defaultPrimary) {
    val shell=Color(if(dark) 0xff15161a else 0xffedeff3)
    val canvas=Color(if(dark) 0xff202126 else 0xffffffff)
    val subtle=Color(if(dark) 0xff1c1d22 else 0xfff7f8fa)
    val card=Color(if(dark) 0xff26282e else 0xffffffff)
    val text=Color(if(dark) 0xffeeeff3 else 0xff202329)
    val muted=Color(if(dark) 0xffb7bcc6 else 0xff535c69)
    val panelEdge=text.copy(alpha=if(dark) .10f else .075f)
    val line=text.copy(alpha=if(dark) .12f else .09f)
    val primary=colorRGB(primaryRgb)
    val onPrimary=primary.foreground()
    val primaryEdge=if (kotlin.math.abs(primary.luminance()-card.luminance()) < .12f) text.copy(.26f) else Color.Transparent
    val primaryHover=if (onPrimary == Color.White) Color.Black.copy(.085f) else Color.White.copy(.12f)
    val accent=primary.readableOn(if(dark) card else subtle, dark)
    val selection=accent.copy(alpha=if(dark) .15f else .09f).compositeOver(canvas)
    val wash=accent.copy(alpha=if(dark) .14f else .075f).compositeOver(subtle)
    val out=accent.copy(alpha=if(dark) .13f else .055f).compositeOver(card)
    val ok=Color(if(dark) 0xff5eceab else 0xff128765)
    val warn=Color(if(dark) 0xffffb460 else 0xffc47714)
    val fail=Color(if(dark) 0xffff8790 else 0xffc33849)
    val number=Color(if(dark) 0xffffbd88 else 0xffad4808)
    val key=Color(if(dark) 0xff91baff else 0xff1c55ba)
    val literal=Color(if(dark) 0xffd1a4ff else 0xff8134b4)
    val string=Color(if(dark) 0xff75deba else 0xff007450)
}
internal val LocalInk=staticCompositionLocalOf { Ink(false) }
internal val ink: Ink @Composable get()=LocalInk.current
internal fun <T> motion()=spring<T>(Spring.DampingRatioNoBouncy,Spring.StiffnessMediumLow)
internal val mono get()=FontFamily.JetBrainsMono
private val windows=System.getProperty("os.name").startsWith("Windows")
@OptIn(ExperimentalTextApi::class)
private val systemSans by lazy {
    val fonts = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
        .getAvailableFontFamilyNames(Locale.ENGLISH).toSet()
    listOf("Microsoft YaHei UI", "Microsoft YaHei").firstOrNull { it in fonts }?.let { FontFamily(it) }
}
@OptIn(ExperimentalTextApi::class)
internal val sans by lazy { if (windows) FontFamily("Segoe UI") else FontFamily.Inter }
internal fun interfaceFont(text: String) = if (windows && text.any { it.code in 0x3400..0x9fff }) systemSans ?: sans else sans

@OptIn(ExperimentalTextApi::class)
internal val desktopText = if (windows) PlatformTextStyle(
    spanStyle = null,
    paragraphStyle = PlatformParagraphStyle(FontRasterizationSettings(
        FontSmoothing.SubpixelAntiAlias, FontHinting.Full, false, false
    ))
) else null

internal const val panelRadius = 12
internal fun shape(r:Int=8)=RoundedCornerShape(r.dp)
internal fun Modifier.surface(color:Color,line:Color,r:Int=10,elevation:Int=0): Modifier {
    val rect=shape(r)
    return (if(elevation>0) shadow(elevation.dp,rect,clip=false,ambientColor=Color(0x200f2244),spotColor=Color(0x280f2244)) else this)
        .clip(rect).background(color).border(Dp.Hairline,line,rect)
}
@Composable internal fun Txt(s:String, size:Int=13, color:Color=ink.text, weight:FontWeight=FontWeight.Normal,
    code:Boolean=false, mod:Modifier=Modifier, max:Int=1) {
    val points = if (windows && size in 10..13) size+1 else size
    BasicText(s,mod,style=TextStyle(platformStyle=desktopText,color=color,fontSize=points.sp,fontWeight=if(code && weight==FontWeight.Normal) FontWeight.Medium else weight,fontFamily=if(code) mono else interfaceFont(s),
        fontFeatureSettings="tnum",lineHeight=(points+5).sp),maxLines=max,overflow=TextOverflow.Ellipsis)
}

private val paths=mapOf(
"settings" to "M10 2 H14 L14.7 4.6 L16.5 5.6 L19 5 L21 8.5 L19 10.4 V13.6 L21 15.5 L19 19 L16.5 18.4 L14.7 19.4 L14 22 H10 L9.3 19.4 L7.5 18.4 L5 19 L3 15.5 L5 13.6 V10.4 L3 8.5 L5 5 L7.5 5.6 L9.3 4.6 Z M15.25 12 A3.25 3.25 0 1 1 8.75 12 A3.25 3.25 0 1 1 15.25 12",
"add" to "M12 5 V19 M5 12 H19",
"close" to "M6 6 L18 18 M6 18 L18 6",
"search" to "M17 10 A7 7 0 1 1 3 10 A7 7 0 1 1 17 10 M15 15 L21 21",
"down" to "M6 9 L12 15 L18 9",
"arrow" to "M12 4 V20 M5 13 L12 20 L19 13",
"pause" to "M8 5 V19 M16 5 V19",
"play" to "M7 4 L20 12 L7 20 Z",
"trash" to "M3 6 H21 M9 6 V3 H15 V6 M6 6 L7 21 H17 L18 6 M10 10 V17 M14 10 V17",
"moon" to "M20 15 A9 9 0 0 1 9 3 A9 9 0 1 0 20 15 Z",
"sun" to "M17 12 A5 5 0 1 1 7 12 A5 5 0 1 1 17 12 M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M5 5 L6 6 M18 18 L19 19 M5 19 L6 18 M18 6 L19 5",
"layout" to "M3 5 H21 V10 H3 Z M3 14 H21 V19 H3 Z",
"expand" to "M4 9 V4 H9 M15 4 H20 V9 M20 15 V20 H15 M9 20 H4 V15",
"copy" to "M9 9 H20 V21 H9 Z M5 15 H3 V3 H15 V5",
"format" to "M9 3 Q6 3 6 6 V9 Q6 12 3 12 Q6 12 6 15 V18 Q6 21 9 21 M15 3 Q18 3 18 6 V9 Q18 12 21 12 Q18 12 18 15 V18 Q18 21 15 21",
"forward" to "M14 4 L21 11 L14 18 V14 Q7 14 3 20 Q4 8 14 8 Z",
"filter" to "M3 6 H21 M6 12 H18 M10 18 H14",
"edit" to "M4 16 L17 3 L21 7 L8 20 L3 21 Z M14 6 L18 10",
"globe" to "M22 12 A10 10 0 1 1 2 12 A10 10 0 1 1 22 12 M2 12 H22 M12 2 Q4 12 12 22 Q20 12 12 2",
"export" to "M12 3 V15 M7 10 L12 15 L17 10 M4 15 V20 H20 V15",
"save" to "M5 3 H19 V21 L12 16 L5 21 Z",
"templates" to "M4 4 H20 V20 H4 Z M4 9 H20 M10 9 V20",
"send" to "M12 20 V4 M5 11 L12 4 L19 11",
"update" to "M12 3 V15 M7 10 L12 15 L17 10 M4 19 H20",
"pulse" to "M2 12 H7 L10 4 L14 20 L17 12 H22",
"hash" to "M10 3 L6 21 M18 3 L14 21 M4 9 H21 M3 15 H20",
"check" to "M4 12 L10 18 L20 6",
"power" to "M12 2 V12 M6 6 A9 9 0 1 0 18 6",
"link" to "M9 14 L15 8 M8 10 L5 13 A4 4 0 0 0 11 19 L14 16 M10 7 L13 4 A4 4 0 0 1 19 10 L16 13",
"history" to "M3 11 A9 9 0 1 1 5 18 M3 4 V11 H9 M12 7 V12 L16 14"
).mapValues { PathParser().parsePathString(it.value).toPath() }
@Composable internal fun Glyph(id:String,tint:Color=ink.muted,sz:Int=16) {
    Canvas(Modifier.size(sz.dp)) {
        scale(size.width/24f, pivot=androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(paths.getValue(id),tint,style=Stroke(1.75f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

@Composable internal fun Press(action:()->Unit,mod:Modifier=Modifier,base:Color=Color.Transparent,
    hover:Color=ink.text.copy(.055f), radius:Int=7, content:@Composable RowScope.()->Unit) {
    val src=remember { MutableInteractionSource() }
    val hot by src.collectIsHoveredAsState()
    val pressed by src.collectIsPressedAsState()
    val focus by src.collectIsFocusedAsState()
    val scale by animateFloatAsState(if(pressed) .97f else 1f,motion())
    val fill by animateColorAsState(if(hot || focus) hover.compositeOver(base) else base,motion())
    Row(mod.graphicsLayer { scaleX=scale;scaleY=scale }.clip(shape(radius)).background(fill)
        .pointerHoverIcon(PointerIcon.Hand).clickable(src,null,onClick=action),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center,content=content)
}
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun Tool(icon:String,hint:String,active:Boolean=false,sz:Int=30,action:()->Unit) {
    TooltipArea(tooltip={Box(Modifier.surface(ink.card,ink.line,7,3).padding(8.dp,5.dp)){Txt(hint,12)}},delayMillis=450) {
        Press(action,Modifier.size(sz.dp).semantics { contentDescription=hint },if(active)ink.wash else Color.Transparent) {
            Glyph(icon,if(active) ink.accent else ink.muted)
        }
    }
}
@Composable internal fun Btn(text:String,primary:Boolean=false,icon:String?=null,action:()->Unit) {
    val fg=if(primary) ink.onPrimary else ink.text
    Press(action,Modifier.height(32.dp).border(Dp.Hairline,if(primary) ink.primaryEdge else ink.line,shape(7)),
        if(primary) ink.primary else ink.card,if(primary) ink.primaryHover else ink.text.copy(.05f)) {
        Spacer(Modifier.width(11.dp))
        if(icon!=null) { Glyph(icon,fg,15);Spacer(Modifier.width(6.dp)) }
        Txt(text,13,fg,FontWeight.Medium)
        Spacer(Modifier.width(11.dp))
    }
}
@Composable internal fun Seg(labels:List<String>,selected:Int,action:(Int)->Unit) {
    Row(Modifier.background(ink.text.copy(.055f),shape()).padding(3.dp)) {
        labels.forEachIndexed { index,label ->
            val yes=selected==index
            Press({action(index)},Modifier.height(24.dp),if(yes) ink.card else Color.Transparent,radius=5) {
                Txt(label,12,if(yes) ink.text else ink.muted,if(yes) FontWeight.Medium else FontWeight.Normal,
                    mod=Modifier.padding(horizontal=9.dp))
            }
        }
    }
}
@Composable internal fun Toggle(value:Boolean,label:String,activeColor:Color=ink.primary,action:()->Unit) {
    val shift by animateDpAsState(if(value) 14.dp else 0.dp,motion())
    val bg by animateColorAsState(if(value) activeColor else ink.muted.copy(.36f),motion())
    Box(Modifier.size(34.dp,20.dp).clip(shape(10)).background(bg).border(Dp.Hairline,ink.line,shape(10)).semantics {contentDescription=label}
        .pointerHoverIcon(PointerIcon.Hand).clickable(onClick=action).padding(2.dp)) {
        val thumb = if (value && activeColor.luminance() > .5f) Color(0xff303238) else Color.White
        Box(Modifier.offset(x=shift).size(16.dp).shadow(1.dp,shape(8)).background(thumb))
    }
}
@Composable internal fun Input(value:String,hint:String,mod:Modifier=Modifier,icon:String?=null,
    code:Boolean=false,secret:Boolean=false,flat:Boolean=false,changed:(String)->Unit) {
    var focus by remember { mutableStateOf(false) }
    val edge by animateColorAsState(if(focus) ink.accent.copy(.7f) else ink.line,motion())
    BasicTextField(value,changed,mod.onFocusChanged { focus=it.isFocused }.height(32.dp)
        .then(if(flat) Modifier.background(if(focus) ink.text.copy(.04f) else Color.Transparent,shape()) else Modifier.surface(ink.card,edge,8))
        .padding(horizontal=9.dp),singleLine=true,textStyle=TextStyle(platformStyle=desktopText,color=ink.text,fontFamily=if(code) mono else interfaceFont(value),fontSize=14.sp),
        cursorBrush=SolidColor(ink.accent),visualTransformation=if(secret) androidx.compose.ui.text.input.PasswordVisualTransformation()
        else androidx.compose.ui.text.input.VisualTransformation.None,decorationBox={ field ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(icon!=null) { Glyph(icon,ink.muted,15);Spacer(Modifier.width(6.dp)) }
                Box(Modifier.weight(1f),contentAlignment=Alignment.CenterStart) {
                    if(value.isEmpty()) Txt(hint,12,ink.muted)
                    field()
                }
                if(icon=="search" && value.isNotEmpty()) Tool("close",tr("clearSearch"),sz=20){changed("")}
            }
        })
}
@Composable internal fun Pick(label:String,items:List<String>,selected:Int=-1,icon:String?=null,flat:Boolean=false,action:(Int)->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Press({open=true},Modifier.height(30.dp).then(if(flat) Modifier else Modifier.border(Dp.Hairline,ink.line,shape())),
            if(flat) Color.Transparent else ink.card) {
            Spacer(Modifier.width(8.dp))
            if(icon!=null) {Glyph(icon,ink.muted,14);Spacer(Modifier.width(5.dp))}
            Txt(label,12); Spacer(Modifier.width(5.dp));Glyph("down",sz=12);Spacer(Modifier.width(7.dp))
        }
        Options(open,{open=false},items,selected,action=action)
    }
}
@Composable internal fun Options(open:Boolean,dismiss:()->Unit,items:List<String>,selected:Int=-1,focusable:Boolean=true,action:(Int)->Unit) {
    if(!open) return
    val placement=remember { object:androidx.compose.ui.window.PopupPositionProvider {
        override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
            val y=if(anchorBounds.bottom+popupContentSize.height <= windowSize.height) anchorBounds.bottom
                else (anchorBounds.top-popupContentSize.height).coerceAtLeast(0)
            return IntOffset(anchorBounds.left.coerceIn(0,(windowSize.width-popupContentSize.width).coerceAtLeast(0)),y)
        }
    }}
    androidx.compose.ui.window.Popup(popupPositionProvider=placement,onDismissRequest=dismiss,
        properties=androidx.compose.ui.window.PopupProperties(focusable=focusable)) {
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(Unit){visible=true}
        val k by animateFloatAsState(if(visible)1f else .94f,motion())
        Column(Modifier.padding(5.dp).graphicsLayer { scaleX=k;scaleY=k }
            .width(IntrinsicSize.Max).widthIn(130.dp,360.dp).heightIn(max=300.dp)
            .surface(ink.card,ink.line,10,5).verticalScroll(rememberScrollState()).padding(5.dp)) {
            items.forEachIndexed { i,s ->
                Press({dismiss();action(i)},Modifier.fillMaxWidth().height(32.dp),if(i==selected) ink.wash else Color.Transparent) {
                    Txt(s,13,mod=Modifier.padding(horizontal=10.dp).weight(1f))
                    if(i==selected) Glyph("check",ink.accent)
                    Spacer(Modifier.width(6.dp))
                }
            }
        }
    }
}
