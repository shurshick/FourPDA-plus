package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal enum class ForumTab(val label: String) {
    Sections("Разделы"), Devices("DevDB"), Mentions("Упоминания"), History("История")
}

@Composable
internal fun ForumTabs(selected: ForumTab, select: (ForumTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scroll = windowWidthDp() < 340 * androidx.compose.ui.platform.LocalDensity.current.fontScale
    Row(Modifier.fillMaxWidth().background(colors.background).selectableGroup()
        .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
        .padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (tab in ForumTab.entries) {
            val active = tab == selected
            Box(Modifier.heightIn(min = 48.dp).selectable(active, role = Role.Tab) { select(tab) },
                contentAlignment = Alignment.Center) {
                Text(tab.label, Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                if (active) Box(Modifier.align(Alignment.BottomCenter).width(56.dp)
                    .heightIn(min = 3.dp).background(colors.primary))
            }
        }
    }
}

@Composable
internal fun AppDock(selected: Section, select: (Section) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.background).navigationBarsPadding()) {
        androidx.compose.material3.HorizontalDivider()
        Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 6.dp, vertical = 2.dp)) {
            for (section in Section.entries) {
                Destination(section, selected == section, Modifier.weight(1f), select)
            }
        }
    }
}

@Composable
private fun Destination(section: Section, active: Boolean, modifier: Modifier, select: (Section) -> Unit, rail: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val tint = animateColorAsState(if (active) colors.primary else colors.onSurface, label = "navigation").value
    Box(modifier.heightIn(min = 48.dp).semantics { contentDescription = section.title }.selectable(active, role = Role.Tab) { select(section) },
        contentAlignment = Alignment.Center) {
        if (rail) {
            Column(Modifier.clearAndSetSemantics {}.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(if (active) section.selectedIcon else section.icon), null, Modifier.size(22.dp), tint = tint)
                Text(section.title, color = tint, style = MaterialTheme.typography.labelMedium)
            }
        } else Icon(painterResource(if (active) section.selectedIcon else section.icon),
            null, Modifier.size(25.dp), tint = tint)
        if (section == Section.Qms) {
            val unread = LocalContacts.current.value.sumOf { it.unreadCount }
            if (unread > 0) androidx.compose.material3.Badge(
                modifier = Modifier.align(Alignment.TopCenter).padding(start = 24.dp, top = 3.dp),
                containerColor = colors.primary, contentColor = colors.onPrimary,
            ) { Text(unread.toString()) }
        }
    }
}

@Composable
internal fun AppRail(selected: Section, select: (Section) -> Unit, modifier: Modifier) {
    androidx.compose.foundation.lazy.LazyColumn(modifier.width(96.dp).selectableGroup()) {
        for (section in Section.entries) item {
            Destination(section, section == selected, Modifier.fillMaxWidth(), select, rail = true)
        }
    }
}

@Composable
internal fun windowWidthDp(): Float =
    androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width /
        androidx.compose.ui.platform.LocalDensity.current.density
