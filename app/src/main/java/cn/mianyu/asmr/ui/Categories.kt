package cn.mianyu.asmr.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.mianyu.asmr.R
import cn.mianyu.asmr.data.*

/** Count works once per topic, including across queries. ALL is always the unique total. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryFilters(
    works: List<Work>, selected: Category, onSelect: (Category) -> Unit, modifier: Modifier=Modifier,
) {
    val counts=remember(works) { works.counts() }
    FlowRow(modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),
        verticalArrangement=Arrangement.spacedBy(7.dp)) {
        for (topic in Category.entries) {
            val count=counts[topic] ?: 0
            val chosen=topic==selected
            if (count>0 || chosen || topic==Category.ALL) {
                Row(Modifier.clip(RoundedCornerShape(12.dp))
                    .background(if(chosen) Lilac else Raised)
                    .semantics { this.selected=chosen }.clickable(role=Role.Tab) { onSelect(topic) }
                    .heightIn(min=40.dp).padding(horizontal=12.dp,vertical=7.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(topic.title,fontSize=14.sp,color=if(chosen) Ink else Text,
                        fontWeight=if(chosen) FontWeight.Bold else FontWeight.Medium)
                    Text(count.toString(),Modifier.padding(start=6.dp),fontSize=12.sp,
                        color=if(chosen) Ink.copy(alpha=.73f) else Sub)
                }
            }
        }
    }
}

@Composable
fun SampleToggle() {
    val vm=LocalVM.current
    val hide=LocalSettings.current.hideSamples
    Row(Modifier.clip(CircleShape).toggleable(value=hide,role=Role.Checkbox,onValueChange=vm::hideSamples)
        .heightIn(min=40.dp).padding(horizontal=3.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(17.dp).clip(RoundedCornerShape(5.dp))
            .background(if(hide) Lilac else Color.Transparent)
            .border(1.dp,if(hide) Lilac else Muted,RoundedCornerShape(5.dp)),contentAlignment=Alignment.Center) {
            if(hide) Glyph(R.drawable.ic_check,13,Ink)
        }
        Text("隐藏试听",Modifier.padding(start=6.dp),fontSize=13.sp,color=if(hide) Lilac else Sub)
    }
}
