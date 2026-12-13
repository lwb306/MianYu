package cn.mianyu.asmr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.mianyu.asmr.data.Work
import cn.mianyu.asmr.translation.JapaneseText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun localized(raw:String,restricted:Boolean,japaneseContext:Boolean=false):String {
    val vm=LocalVM.current
    if (restricted && !vm.unlocked) return ""
    if (!LocalSettings.current.translateJapanese) return raw
    val needsTranslation=remember(raw) { JapaneseText.needs(raw) }
    if (!needsTranslation && !japaneseContext) return raw
    JapaneseText.contextualTerm(raw)?.let { return it }
    if (!needsTranslation) return raw
    val cache=vm.translations
    var translated by remember(cache,raw,restricted) { mutableStateOf(cache.cached(raw,restricted)) }
    LaunchedEffect(cache,raw,restricted) {
        if (translated==null) translated=withContext(Dispatchers.Default) { cache.translate(raw,restricted) }
    }
    return translated ?: raw
}

@Composable
internal fun Work.display(raw:String=title):String {
    if (builtIn) return raw
    val context=remember(this,raw) { JapaneseText.contextualTerm(raw)!=null && hasJapanese() }
    return localized(raw,rating.restricted,context)
}

internal fun Work.hasJapanese() = !builtIn && (JapaneseText.needs(title) ||
    tracks.any { JapaneseText.needs(it.name) } || itemLabels.any(JapaneseText::needs) ||
    itemKeywords.any(JapaneseText::needs) || tags.any { it!=publisher && JapaneseText.needs(it) })

@Composable
internal fun TranslationSwitch(modifier:Modifier=Modifier) {
    val vm=LocalVM.current
    val on=LocalSettings.current.translateJapanese
    Row(modifier.clip(CircleShape).background(Surface).border(1.dp,Line,CircleShape)
        .padding(3.dp).selectableGroup().semantics { stateDescription=if (on) "日语译为中文" else "显示原文" },
        verticalAlignment=Alignment.CenterVertically) {
        for (translate in listOf(true,false)) {
            val chosen=on==translate
            Box(Modifier.clip(CircleShape).background(if (chosen) Lilac else Surface)
                .selectable(selected=chosen,role=Role.RadioButton) { vm.translateJapanese(translate) }
                .widthIn(min=48.dp).heightIn(min=30.dp).padding(horizontal=10.dp,vertical=5.dp),
                contentAlignment=Alignment.Center) {
                Text(if (translate) "译文" else "原文",fontSize=13.sp,lineHeight=18.sp,
                    color=if (chosen) Ink else Sub,fontWeight=if(chosen) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

/** The publisher's tags are kept separate from the app's own category and age labels. */
@Composable
internal fun JapaneseTags(work:Work) {
    val tags=remember(work) {
        val japanese=work.hasJapanese()
        (work.itemLabels+work.itemKeywords+work.tags).asSequence()
            .map { it.trim() }.filter { it!=work.publisher && it.length in 1..120 &&
                (JapaneseText.needs(it) || (japanese && JapaneseText.contextualTerm(it)!=null)) }
            .distinct().toList()
    }
    if (tags.isEmpty()) return
    Row(Modifier.fillMaxWidth().padding(top=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text("日语标签",fontSize=12.sp,color=Sub,modifier=Modifier.padding(end=10.dp))
        LazyRow(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            items(tags,key={it}) { tag -> ChipText(localized(tag,work.rating.restricted,true),Mint) }
        }
    }
}
