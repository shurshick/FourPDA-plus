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
    val white = androidx.compose.ui.graphics.Color.White
    val accent = spaceColor()
    val scroll = windowWidthDp() < 340 * androidx.compose.ui.platform.LocalDensity.current.fontScale
    Row(Modifier.fillMaxWidth().background(accent).selectableGroup()
        .then(if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
        .padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (tab in ForumTab.entries) {
            val active = tab == selected
            Box(Modifier.heightIn(min = 48.dp).selectable(active, role = Role.Tab) { select(tab) },
                contentAlignment = Alignment.Center) {
                Text(tab.label, Modifier.background(if (active) white else white.copy(alpha = .12f),
                    MaterialTheme.shapes.extraLarge).padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    color = if (active) accent else white)
            }
        }
    }
}

@Composable
internal fun AppDock(selected: Section, select: (Section) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val labels = windowWidthDp() / androidx.compose.ui.platform.LocalDensity.current.fontScale >= 316
    Box(Modifier.fillMaxWidth().background(colors.background).navigationBarsPadding().padding(horizontal = 10.dp, vertical = 5.dp)) {
        androidx.compose.material3.Surface(shape = MaterialTheme.shapes.extraLarge, shadowElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                for (section in Section.entries) {
                    val active = selected == section
                    val showName = active && labels
                    Destination(section, active, showName, Modifier.weight(if (showName) 2.45f else 1f), select)
                }
            }
        }
    }
}

@Composable
private fun Destination(section: Section, active: Boolean, label: Boolean, modifier: Modifier, select: (Section) -> Unit, rail: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val tint = animateColorAsState(if (active) colors.primary else colors.onSurfaceVariant, label = "navigation").value
    Box(modifier.heightIn(min = 48.dp).semantics { contentDescription = section.title }.selectable(active, role = Role.Tab) { select(section) },
        contentAlignment = Alignment.Center) {
        if (rail) {
            Column(Modifier.clearAndSetSemantics {}.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(if (active) section.selectedIcon else section.icon), null, Modifier.size(22.dp), tint = tint)
                Text(section.title, color = tint, style = MaterialTheme.typography.labelMedium)
            }
        } else Row(Modifier.clearAndSetSemantics {}.background(if (active) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
            MaterialTheme.shapes.large).padding(horizontal = if (label) 8.dp else 6.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(if (active) section.selectedIcon else section.icon),
                null, Modifier.size(21.dp), tint = tint)
            if (label) Text(section.title, maxLines = 1, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold, color = tint)
        }
    }
}

@Composable
internal fun AppRail(selected: Section, select: (Section) -> Unit, modifier: Modifier) {
    androidx.compose.foundation.lazy.LazyColumn(modifier.width(96.dp).selectableGroup()) {
        for (section in Section.entries) item {
            Destination(section, section == selected, false, Modifier.fillMaxWidth(), select, rail = true)
        }
    }
}

@Composable
internal fun windowWidthDp(): Float =
    androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width /
        androidx.compose.ui.platform.LocalDensity.current.density
