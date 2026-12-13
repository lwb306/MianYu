package cn.mianyu.asmr.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.mianyu.asmr.R
import cn.mianyu.asmr.SiteList
import cn.mianyu.asmr.data.*

@Composable
fun HentaiPage() {
    val vm=LocalVM.current
    if (!vm.unlocked) return
    val site=vm.site
    val keyboard=LocalSoftwareKeyboardController.current
    val list=rememberLazyListState()
    val shelf=site.shelf
    val cards=shelf.cards
    val search=site.query.isNotBlank()
    LaunchedEffect(site.query,site.section) { list.scrollToItem(0) }
    LaunchedEffect(shelf.updated) { if (shelf.pages==1) list.scrollToItem(0) }
    fun submit() { keyboard?.hide(); site.submit() }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("HentaiASMR",back=site::back) {
            if (site.busy) RoundAction(R.drawable.ic_x,"取消读取",size=19,action=site::cancel)
            else RoundAction(R.drawable.ic_refresh_cw,"刷新站点",size=19) { site.refresh() }
            RoundAction(R.drawable.ic_lock_keyhole,"锁定成人内容",size=19,color=Lilac) { vm.lock() }
        }
        Row(Modifier.fillMaxWidth().padding(start=17.dp,end=10.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
            TextField(site.input,site::edit,Modifier.weight(1f),
                placeholder={ Text("关键词、作品编号或链接",fontSize=14.sp,color=Muted,maxLines=1,overflow=TextOverflow.Ellipsis) },
                singleLine=true,keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                keyboardActions=KeyboardActions(onSearch={submit()}),shape=RoundedCornerShape(17.dp),
                trailingIcon=if (site.input.isNotBlank()) {{ RoundAction(R.drawable.ic_x,"清空",size=16) {
                    if(search) site.change(site.section) else site.edit("")
                } }} else null,
                colors=TextFieldDefaults.colors(focusedContainerColor=Raised,unfocusedContainerColor=Raised,
                    focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent))
            TextButton(onClick={submit()},contentPadding=PaddingValues(4.dp),modifier=Modifier.width(55.dp)) {
                Text(if (HentaiLinks.work(site.input)!=null || site.input.contains("://")) "打开" else "搜索",fontSize=15.sp)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=17.dp,vertical=4.dp),
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            SiteList.entries.forEach { section ->
                val picked=!search && site.section==section
                Box(Modifier.semantics { selected=picked }.clip(RoundedCornerShape(13.dp))
                    .background(if (picked) Lilac else Raised)
                    .clickable(role=Role.Tab) { keyboard?.hide();site.change(section) }
                    .padding(horizontal=15.dp,vertical=11.dp)) {
                    Text(section.label,color=if(picked) Night else Sub,fontSize=14.sp,lineHeight=19.sp,
                        fontWeight=if(picked) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        if (site.busy) {
            Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=9.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Spinner(14)
                Text(site.status,Modifier.padding(start=8.dp).weight(1f),color=Lilac,fontSize=13.sp)
                Text("取消",Modifier.clickable(onClick=site::cancel).padding(5.dp),color=Sub,fontSize=13.sp)
            }
        }
        if (site.issue.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal=17.dp,vertical=8.dp).clip(RoundedCornerShape(12.dp))
                .background(Raised).padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(site.issue,Modifier.weight(1f),fontSize=13.sp,color=Coral,lineHeight=19.sp)
                if (site.canRetry) SmallAction("重试",color=Lilac) { site.retry() }
                RoundAction(R.drawable.ic_x,"关闭提示",size=15,diameter=34,action=site::cancel)
            }
        }
        LazyColumn(state=list,modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=24.dp)) {
            item(key="summary") {
                Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=12.dp,bottom=9.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(if (search) "搜索结果" else "站点作品",fontWeight=FontWeight.Bold,color=Text,fontSize=19.sp)
                        Spacer(Modifier.weight(1f))
                        Text(if(shelf.pages>1) "已加载 "+shelf.pages+" 页 · "+cards.size+" 部" else "共 "+cards.size+" 部",
                            color=Sub,fontSize=12.sp)
                    }
                    Text("仅限成年人，作品不并入全年龄或 R18 音库。",Modifier.padding(top=5.dp),
                        color=Sub,fontSize=12.sp,lineHeight=18.sp)
                    if (site.issue.isNotEmpty() && cards.isNotEmpty())
                        Text("当前显示上次读取的列表",fontSize=12.sp,color=Muted)
                }
            }
            if (cards.isEmpty() && !site.busy && site.issue.isEmpty()) item {
                Placeholder(R.drawable.ic_audio_lines,"本页没有符合要求的 ASMR",
                    if (search) "可尝试其他关键词或直接粘贴原站作品链接。" else "试试其他分类或下一页。")
            }
            items(cards,key={it.id}) { card ->
                SiteCard(card,site.detailId==card.id) {
                    keyboard?.hide()
                    site.inspectCard(card)
                }
            }
            if (shelf.next!=null) item(key="more") {
                Pill("加载下一页",Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),
                    icon=R.drawable.ic_chevron_down,primary=false,enabled=!site.busy) { site.refresh(more=true) }
            } else if (cards.isNotEmpty() && !site.busy) item {
                Text(if (shelf.pages>=30 || cards.size>=360) "已达本次浏览上限，可搜索其他作品" else "已到最后一页",
                    Modifier.fillMaxWidth().padding(18.dp),color=Muted,fontSize=12.sp,
                    textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** Avoid contacting image hosts or loading explicit artwork when scrolling. */
@Composable
private fun SiteCard(card:HentaiCard, busy:Boolean, open:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled=!busy,role=Role.Button,onClick=open)
        .padding(horizontal=18.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(62.dp,72.dp).clip(RoundedCornerShape(15.dp)).background(Raised),
            contentAlignment=Alignment.Center) {
            AlbumBackdrop(card.id,Modifier.matchParentSize())
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0x660E0C1E)),contentAlignment=Alignment.Center) {
                if (busy) Spinner(17) else Glyph(R.drawable.ic_audio_lines,18,Text)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(card.code.uppercase(),Modifier.weight(1f),color=Lilac,fontSize=12.sp,
                    lineHeight=16.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
                Text(card.grade.label,fontSize=11.sp,lineHeight=15.sp,
                    color=if (card.grade==Rating.ADULT) Coral else Sub)
            }
            Text(card.title,Modifier.padding(vertical=4.dp),fontWeight=FontWeight.Medium,
                color=Text,fontSize=15.sp,lineHeight=21.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            val sub=remember(card) {
                val topics=ContentLabels.categories(card.title,card.labels).filterNot { it==Category.OTHER }
                    .take(2).map { it.title }
                (listOf("ASMR")+topics+if (card.seconds>0) listOf(timeText(card.seconds)) else emptyList()).joinToString(" · ")
            }
            Text(sub,color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        Glyph(R.drawable.ic_chevron_right,15,Muted)
    }
    HorizontalDivider(Modifier.padding(start=92.dp,end=18.dp),color=Line)
}
