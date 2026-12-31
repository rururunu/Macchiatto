package app.macchiatto

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import org.jetbrains.jewel.window.utils.clientRegion
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.background
import androidx.compose.material.MaterialTheme
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import org.jetbrains.jewel.intui.window.styling.lightWithLightHeader
import org.jetbrains.jewel.intui.window.styling.dark
import org.jetbrains.jewel.window.styling.TitleBarStyle
import java.awt.Dimension
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.intui.standalone.theme.*
import org.jetbrains.jewel.intui.window.decoratedWindow
import org.jetbrains.jewel.ui.ComponentStyling
import org.jetbrains.jewel.window.*

// Preview scenes have no native window for Jewel to register hit targets with.
@Composable internal fun Modifier.captionControl(name: String): Modifier =
    if (LocalInspectionMode.current) this else clientRegion(name)

internal val captionHeight = 56.dp

fun main(args: Array<String>) = application {
    val state = rememberWindowState(width = 1220.dp, height = 780.dp)
    val scope = rememberCoroutineScope()
    val tabs=remember { ConnectionTabs(scope,args).apply { beginOnboarding() } }
    val store=tabs.current
    LaunchedEffect(tabs) {
        while (true) {
            tabs.updates.check()
            kotlinx.coroutines.delay(6 * 60 * 60 * 1000L)
        }
    }
    val dark = store.dark
    val palette=remember(dark,tabs.primaryRgb){Ink(dark,tabs.primaryRgb)}
    val appIcon=remember { Brand.iconPainter() }
    val strings=remember(store.language){Strings(store.language)}
    DisposableEffect(Unit){onDispose{tabs.close()}}
    val theme = remember(dark) { if (dark) JewelTheme.darkThemeDefinition() else JewelTheme.lightThemeDefinition() }
    IntUiTheme(theme, ComponentStyling.decoratedWindow()) {
        DecoratedWindow(onCloseRequest = {
            if (tabs.updates.phase != UpdatePhase.Preparing) exitApplication()
        }, state = state, title = "Macchiatto", icon = appIcon,
            onPreviewKeyEvent={e ->
                if(e.type!=KeyEventType.KeyDown || store.dialog.isNotEmpty() || tabs.showPicker ||
                    (!e.isMetaPressed && !e.isCtrlPressed)) false
                else when(e.key) {
                    Key.F -> { if(store.workspaceOpen) store.searchFocus++;true }
                    Key.P,Key.T -> { tabs.showPicker=true;true }
                    Key.W -> { if(store.profile!=null) store.requestClose();true }
                    Key.Tab -> {
                        val count=tabs.open.size
                        if(count>1) {
                            val next=(tabs.open.indexOf(store)+(if(e.isShiftPressed) -1 else 1)+count)%count
                            tabs.openProfile(requireNotNull(tabs.open[next].profile))
                        }
                        true
                    }
                    Key.K -> { store.dialog="create";true }
                    Key.N -> { if(store.profile==null) store.dialog="create" else if(store.workspaceOpen) store.dialog="subscribe" else store.toggle();true }
                    Key.E -> { if(store.workspaceOpen && store.hasHistory) store.dialog="export";true }
                    Key.Comma -> { store.dialog="settings";true }
                    else -> false
                }
            }) {
            SideEffect { window.minimumSize=Dimension(1040,640);tabs.setWindowActive(!state.isMinimized) }
            CompositionLocalProvider(LocalInk provides palette,LocalStrings provides strings) {
              MaterialTheme(colors=if(dark) darkColors(primary=palette.primary,onPrimary=palette.onPrimary,secondary=palette.accent,onSecondary=palette.accent.foreground())
                  else lightColors(primary=palette.primary,onPrimary=palette.onPrimary,secondary=palette.accent,onSecondary=palette.accent.foreground())) {
                Box(Modifier.fillMaxSize().background(palette.canvas)) {
                    // JBR owns caption buttons and resizing. Put the title surface behind both columns.
                    key(dark) {
                        val style=if(dark) TitleBarStyle.dark() else TitleBarStyle.lightWithLightHeader()
                        Column { TitleBar(Modifier.height(captionHeight),style=style) { Spacer(Modifier.width(4.dp)) } }
                    }
                    Box(Modifier.fillMaxSize().background(palette.canvas)) {
                        DesktopContent(tabs)
                    }
                    Dialogs(store,window,::exitApplication)
                }
              }
            }
        }
    }
}

@Composable internal fun DesktopContent(tabs: ConnectionTabs) {
    val store=tabs.current
    if (store.dialog == "chooseLanguage" || store.dialog == "firstConnection") {
        Box(Modifier.fillMaxSize().background(ink.shell))
        return
    }
    Row(Modifier.fillMaxSize().background(ink.shell).padding(8.dp,0.dp,8.dp,8.dp)) {
        key(store) { Box(Modifier.padding(top=8.dp)) { Sidebar(store) } }
        Spacer(Modifier.width(8.dp))
        ConnectionWorkspace(tabs, Modifier.weight(1f).fillMaxHeight()) {
            key(store) {
                when {
                    store.profile==null -> FirstConnection(store)
                    store.workspaceOpen -> {
                        Toolbar(store)
                        Box(Modifier.fillMaxWidth().weight(1f)) { Stream(store) }
                        Composer(store)
                    }
                    else -> ConnectionLanding(store)
                }
            }
        }
    }
}
