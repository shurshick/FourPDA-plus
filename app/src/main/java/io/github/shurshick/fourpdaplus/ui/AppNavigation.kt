package io.github.shurshick.fourpdaplus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
    PrimaryScrollableTabRow(edgePadding = 0.dp, selectedTabIndex = selected.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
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
    val small = windowWidthDp() /
        androidx.compose.ui.platform.LocalDensity.current.fontScale < 375
    Column(Modifier.fillMaxWidth().background(colors.surface).navigationBarsPadding()) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).selectableGroup()) {
            for (section in Section.entries) {
                val active = section == selected
                val ink = if (active) colors.primary else colors.onSurfaceVariant
                Column(
                    Modifier.weight(if (small && active) 1.65f else 1f).heightIn(min = 54.dp).selectable(active, role = Role.Tab, onClick = { select(section) })
                        .padding(vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(width = 42.dp, height = 26.dp).background(
                        if (active) colors.primaryContainer else colors.surface, MaterialTheme.shapes.large,
                    ), contentAlignment = Alignment.Center) {
                        Icon(painterResource(section.icon), if (small && !active) section.title else null, Modifier.size(20.dp), tint = ink)
                    }
                    if (!small || active) Text(section.title, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = ink)
                }
            }
        }
    }
}

@Composable
internal fun AppRail(selected: Section, select: (Section) -> Unit, modifier: Modifier) {
    androidx.compose.foundation.lazy.LazyColumn(modifier.width(96.dp).selectableGroup()) {
        for (section in Section.entries) item {
            val active = section == selected
            Column(Modifier.fillMaxWidth().selectable(active, role = Role.Tab) { select(section) }.padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(painterResource(section.icon), null, Modifier.size(22.dp),
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(section.title, style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

@Composable
internal fun windowWidthDp(): Float =
    androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width /
        androidx.compose.ui.platform.LocalDensity.current.density
