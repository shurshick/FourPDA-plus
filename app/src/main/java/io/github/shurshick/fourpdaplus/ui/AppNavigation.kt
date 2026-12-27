package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.unit.sp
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal enum class ForumTab(val label: String) {
    Sections("Разделы"), Devices("DevDB"), Mentions("Упоминания"), History("История")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ForumTabs(selected: ForumTab, select: (ForumTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    if (windowWidthDp() >= 316 * androidx.compose.ui.platform.LocalDensity.current.fontScale) {
        Row(Modifier.fillMaxWidth().background(colors.surface).selectableGroup().padding(horizontal = 4.dp)) {
            for (tab in ForumTab.entries) {
                val active = tab == selected
                androidx.compose.foundation.layout.Box(
                    Modifier.weight(if (tab == ForumTab.Mentions) 1.36f else 1f)
                        .heightIn(min = 48.dp).selectable(active, role = Role.Tab) { select(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tab.label, Modifier.background(if (active) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                        MaterialTheme.shapes.small).padding(horizontal = 6.dp, vertical = 7.dp),
                        style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        return
    }
    PrimaryScrollableTabRow(edgePadding = 0.dp, selectedTabIndex = selected.ordinal, containerColor = colors.surface) {
        for (tab in ForumTab.entries) Tab(
            selected = tab == selected, onClick = { select(tab) },
            selectedContentColor = MaterialTheme.colorScheme.primary,
            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            text = { Text(tab.label, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
        )
    }
}

@Composable
internal fun AppDock(selected: Section, select: (Section) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val labels = windowWidthDp() / androidx.compose.ui.platform.LocalDensity.current.fontScale >= 316
    Column(Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding()) {
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            for (section in Section.entries) {
                val weight = if (!labels) 1f else when (section) {
                    Section.News -> 1f
                    Section.Forum, Section.Qms -> .85f
                    else -> 1.15f
                }
                Destination(section, selected == section, labels, Modifier.weight(weight), select)
            }
        }
    }
}

@Composable
private fun Destination(section: Section, active: Boolean, label: Boolean, modifier: Modifier, select: (Section) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = animateColorAsState(if (active) colors.primary else colors.onSurfaceVariant, label = "navigation").value
    Column(
        modifier.heightIn(min = if (label) 56.dp else 50.dp)
            .selectable(active, role = Role.Tab) { select(section) }.padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        Box(Modifier.width(46.dp).heightIn(min = 28.dp).background(
            if (active) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
            MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
            Icon(painterResource(if (active) section.selectedIcon else section.icon),
                if (label) null else section.title, Modifier.size(22.dp),
                tint = if (active) colors.onPrimaryContainer else tint)
        }
        if (label) Text(section.title, maxLines = 1, style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = tint)
    }
}

@Composable
internal fun AppRail(selected: Section, select: (Section) -> Unit, modifier: Modifier) {
    androidx.compose.foundation.lazy.LazyColumn(modifier.width(96.dp).selectableGroup()) {
        for (section in Section.entries) item {
            Destination(section, section == selected, true, Modifier.fillMaxWidth(), select)
        }
    }
}

@Composable
internal fun windowWidthDp(): Float =
    androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width /
        androidx.compose.ui.platform.LocalDensity.current.density
