package com.aumakua.app.ui.nav

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aumakua.app.ui.theme.GlassBackdrop

/** Four equal destinations + a separate settings utility. No Material default purple or
 * label-dependent icon movement; each item keeps one geometry in every selected state. */
@Composable
internal fun MusicNavigation(tabs: List<Tab>, current: String?, backdrop: GraphicsLayer,
    origin: Offset, modifier: Modifier = Modifier, onSelect: (Tab) -> Unit) {
    Row(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.widthIn(max = 420.dp).weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).shadow(3.dp, RoundedCornerShape(40.dp))) {
                GlassBackdrop(backdrop, origin, Modifier.matchParentSize()) {}
                Row(Modifier.fillMaxWidth().selectableGroup().padding(4.dp)) {
                    tabs.filter { it.route != "settings" }.forEach { tab ->
                        val selected = tab.route == current
                        val fill by animateColorAsState(if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.58f)
                            else Color.Transparent, tween(180), label = "tab selection")
                        val ink by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant, tween(180), label = "tab ink")
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(32.dp)).background(fill)
                            .selectable(selected, role = Role.Tab, onClick = { onSelect(tab) })
                            .testTag("tab-${tab.route}").heightIn(min = 56.dp).padding(horizontal = 2.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(if (selected) tab.selectedIcon else tab.unselectedIcon, null, Modifier.size(23.dp), tint = ink)
                            Text(stringResource(tab.labelRes), color = ink, fontSize = 10.sp, lineHeight = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            val settings = tabs.first { it.route == "settings" }
            Box(Modifier.size(60.dp).shadow(3.dp, CircleShape).clip(CircleShape)) {
                GlassBackdrop(backdrop, origin, Modifier.matchParentSize()) {}
                Column(Modifier.fillMaxSize().clip(CircleShape)
                    .selectable(current == settings.route, role = Role.Tab, onClick = { onSelect(settings) })
                    .testTag("tab-settings"), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(settings.unselectedIcon, stringResource(settings.labelRes), Modifier.size(24.dp),
                        tint = if (current == settings.route) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
