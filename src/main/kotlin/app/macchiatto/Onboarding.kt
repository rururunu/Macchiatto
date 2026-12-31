package app.macchiatto

import androidx.compose.animation.*
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

@Composable internal fun LanguageStep(tabs: ConnectionTabs) {
    var selected by remember { mutableStateOf(tabs.language) }
    val preview = remember(selected) { Strings(selected) }
    val labels = preview.languageLabels
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        languages.keys.forEachIndexed { index, id ->
            val active = id == selected
            Press({ selected = id }, Modifier.fillMaxWidth().height(36.dp),
                if (active) ink.wash else androidx.compose.ui.graphics.Color.Transparent) {
                Txt(labels[index], 14, if (active) ink.accent else ink.text,
                    mod = Modifier.weight(1f).padding(start = 12.dp))
                if (active) Glyph("check", ink.accent)
                Spacer(Modifier.width(12.dp))
            }
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Btn(tr("skip")) { tabs.nextOnboarding(null) }
        Spacer(Modifier.weight(1f))
        Btn(preview("continueSetup"), true) { tabs.nextOnboarding(selected) }
    }
}

@Composable internal fun FirstConnection(s: Store) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.Center).padding(bottom=32.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            BrandLogo(Modifier.height(54.dp))
            Spacer(Modifier.height(30.dp))
            if(s.profiles.isNotEmpty()) {
                Btn(tr("openSaved"),true,"add"){ s.tabs.showPicker=true }
            } else {
                Txt(tr("welcomeTitle"),22,weight=FontWeight.SemiBold)
                Spacer(Modifier.height(9.dp))
                Txt(tr("welcomeHint"),14,ink.muted)
                Spacer(Modifier.height(24.dp))
                Press({s.dialog="create"},Modifier.height(40.dp).border(Dp.Hairline,ink.primaryEdge,shape(10)),ink.primary,ink.primaryHover,radius=10) {
                    val foreground=ink.onPrimary
                    Spacer(Modifier.width(18.dp));Glyph("add",foreground,17);Spacer(Modifier.width(6.dp))
                    Txt(tr("create"),14,foreground,FontWeight.SemiBold)
                    Spacer(Modifier.width(12.dp))
                    Txt(shortcut+"K",11,foreground.copy(.85f),code=true)
                    Spacer(Modifier.width(18.dp))
                }

            }
            if(s.notice=="error") Txt(tr("error")+" · "+s.reason,12,ink.fail,
                mod=Modifier.widthIn(max=420.dp).padding(top=14.dp),max=3)
        }
    }
}

@Composable internal fun ConnectionLanding(s: Store) {
    val profile=s.profile ?: return
    val busy=s.link=="connecting" || s.link=="retry"
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.Center).widthIn(max=440.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Glyph("link",ink.muted,24)
            Spacer(Modifier.height(16.dp))
            Txt(profile.name,22,weight=FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Txt(profile.endpoint,13,ink.muted,code=true)
            if(busy || s.link=="failed") Txt(tr(s.link),13,if(busy)ink.muted else ink.fail,mod=Modifier.padding(top=10.dp))
            if(s.notice=="error") Txt(s.reason,12,ink.fail,max=3,mod=Modifier.padding(top=8.dp))
            Row(Modifier.padding(top=22.dp),horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                if(!busy) Btn(tr("edit")){s.dialog="edit"}
                Btn(tr(if(busy)"cancel" else "connect"),!busy){s.toggle()}
            }
        }
    }
}

@Composable internal fun Disclosure(label:String, expanded:Boolean, onClick:()->Unit) {
    Press(onClick,Modifier.fillMaxWidth().height(31.dp)) {
        Txt(label,13,ink.text,FontWeight.Medium,mod=Modifier.padding(start=4.dp).weight(1f))
        Box(Modifier.rotate(if(expanded) 180f else 0f).padding(5.dp)) { Glyph("down",sz=14) }
    }
}

@Composable internal fun Reveal(open:Boolean, content:@Composable ()->Unit) {
    AnimatedVisibility(open,enter=expandVertically(motion())+fadeIn(motion()),
        exit=shrinkVertically(motion())+fadeOut(motion())) {
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(9.dp)) { content() }
    }
}
