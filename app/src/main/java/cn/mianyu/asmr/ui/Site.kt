package cn.mianyu.asmr.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mianyu.asmr.R
import cn.mianyu.asmr.data.*

@Composable
fun SearchPage() {
    val vm=LocalVM.current
    val focus=remember { FocusRequester() }
    val keyboard=LocalSoftwareKeyboardController.current
    val history by vm.library.history.collectAsStateWithLifecycle()
    val favorites by vm.library.favorites.collectAsStateWithLifecycle()
    val list by vm.downloads.items.collectAsStateWithLifecycle()
    val keyword=vm.keyword.trim()
    val adult=vm.adultSection
    val hideSamples=adult && LocalSettings.current.hideSamples
    var topic by remember(adult) { mutableStateOf(Category.ALL) }
    val matches=remember(keyword,history,favorites,list,vm.catalog,vm.unlocked,hideSamples,adult) {
        val local = vm.catalog.works + favorites + history.map { it.work } + list.map { it.work }
        selectWorks(if (adult) Feed.ADULT else Feed.GENERAL,local,vm.unlocked).filter { it.matches(keyword) }
            .filtered(Category.ALL,hideSamples)
    }
    val results=remember(matches,topic) { matches.filtered(topic,false) }
    fun submit() { keyboard?.hide() }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start=5.dp,end=10.dp,top=9.dp,bottom=12.dp),
            verticalAlignment=Alignment.CenterVertically) {
            RoundAction(R.drawable.ic_arrow_left,"退出搜索") { vm.searchOpen=false }
            TextField(value=vm.keyword,onValueChange={ topic=Category.ALL; vm.searchEditing(it) },modifier=Modifier.weight(1f).focusRequester(focus),
                placeholder={Text("搜索 ASMR 或触发音",fontSize=14.sp,color=Muted,maxLines=1)},
                singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                keyboardActions=KeyboardActions(onSearch={submit()}),shape=RoundedCornerShape(18.dp),
                trailingIcon= if (vm.keyword.isNotBlank()) {{ RoundAction(R.drawable.ic_x,"清空搜索",size=18) { topic=Category.ALL; vm.searchEditing("") } }} else null,
                colors=TextFieldDefaults.colors(focusedContainerColor=Raised,unfocusedContainerColor=Raised,
                    focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent))
            Spacer(Modifier.width(6.dp))
            TextButton(onClick={submit()},contentPadding=PaddingValues(4.dp),modifier=Modifier.width(44.dp)) {
                Text("搜索",fontSize=15.sp)
            }
        }
        Segments(listOf("全年龄","R18"),if(adult) 1 else 0) {
            vm.changeFeed(if (it==1) Feed.ADULT else Feed.GENERAL)
            keyboard?.hide()
        }
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=18.dp)) {
            item {
                Column(Modifier.padding(start=20.dp,end=20.dp,bottom=12.dp)) {
                    Section(if (keyword.isBlank()) "ASMR · ${results.size}" else "搜索结果 · ${results.size}") {
                        if (adult) SampleToggle()
                    }
                    if (matches.isNotEmpty() || topic!=Category.ALL)
                        CategoryFilters(matches,topic,{ topic=it },Modifier.padding(top=4.dp))
                }
            }
            if (results.isEmpty()) item {
                Placeholder(R.drawable.ic_search,"暂时没有匹配的作品","试试其他关键词、分类或试听设置。")
            }
            items(results,key={it.id}) { work ->
                WorkLine(work) {
                    RoundAction(R.drawable.ic_play,"播放${work.display()}",size=19,color=Lilac) { vm.start(work) }
                }
            }
        }
    }
    LaunchedEffect(Unit) { if (vm.keyword.isBlank()) focus.requestFocus() }
}

