package cn.mianyu.asmr.ui

import android.os.SystemClock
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.mianyu.asmr.BuildConfig
import cn.mianyu.asmr.R
import cn.mianyu.asmr.SiteList
import cn.mianyu.asmr.data.*
import cn.mianyu.asmr.translation.JapaneseText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
    var checking by remember { mutableStateOf(false) }
    fun diagnose() { keyboard?.hide(); checking=true }
    if (checking) SiteConnectionSheet { checking=false }
    fun submit() { keyboard?.hide(); site.submit() }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar("HentaiASMR",back=site::back) {
            if (site.busy) RoundAction(R.drawable.ic_x,"取消读取",size=19,action=site::cancel)
            else {
                RoundAction(R.drawable.ic_wifi,"检查站点连接",size=19,action=::diagnose)
                RoundAction(R.drawable.ic_refresh_cw,"刷新站点",size=19) { site.refresh() }
            }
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
            Column(Modifier.fillMaxWidth().padding(horizontal=17.dp,vertical=8.dp).clip(RoundedCornerShape(14.dp))
                .background(Raised).padding(start=14.dp,end=5.dp,top=5.dp,bottom=4.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(site.issue,Modifier.weight(1f).padding(vertical=4.dp),fontSize=13.sp,color=Coral,lineHeight=19.sp)
                    RoundAction(R.drawable.ic_x,"关闭提示",size=15,diameter=36,action=site::cancel)
                }
                if (site.canRetry || site.canDiagnose) Row(
                    Modifier.fillMaxWidth().padding(end=10.dp),
                    horizontalArrangement=Arrangement.spacedBy(16.dp,Alignment.End),
                    verticalAlignment=Alignment.CenterVertically) {
                    if (site.canDiagnose) SmallAction("检查连接",icon=R.drawable.ic_wifi,color=Sub,action=::diagnose)
                    if (site.canRetry) SmallAction("重试",icon=R.drawable.ic_refresh_cw,color=Lilac) { site.retry() }
                }
            }
        }
        LazyColumn(state=list,modifier=Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=24.dp)) {
            item(key="summary") {
                Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=12.dp,bottom=9.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (search) "搜索结果" else "站点作品",fontWeight=FontWeight.Bold,color=Text,fontSize=19.sp)
                            Text(if(shelf.pages>1) "已加载 "+shelf.pages+" 页 · "+cards.size+" 部" else "共 "+cards.size+" 部",
                                color=Sub,fontSize=12.sp)
                        }
                        if (cards.isNotEmpty()) TranslationSwitch()
                    }
                    Text("仅限成年人，作品不并入全年龄或 R18 音库。",Modifier.padding(top=5.dp),
                        color=Sub,fontSize=12.sp,lineHeight=18.sp)
                    if (site.listFailed && cards.isNotEmpty())
                        Text("当前显示上次读取的列表",fontSize=12.sp,color=Muted)
                }
            }
            if (cards.isEmpty() && !site.busy && site.issue.isEmpty() && shelf.updated==0L) item {
                Pill("读取列表",Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),
                    icon=R.drawable.ic_refresh_cw,primary=false) { site.refresh() }
            } else if (cards.isEmpty() && !site.busy && site.issue.isEmpty()) item {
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
            Text(localized(card.title,true),Modifier.padding(vertical=4.dp),fontWeight=FontWeight.Medium,
                color=Text,fontSize=15.sp,lineHeight=21.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
            val topics=remember(card) {
                ContentLabels.categories(card.title,card.labels).filterNot { it==Category.OTHER }.take(2).map { it.title }
            }
            val tags=remember(card) {
                val japanese=JapaneseText.needs(card.title) || card.labels.any(JapaneseText::needs)
                card.labels.filter { JapaneseText.needs(it) || (japanese && JapaneseText.contextualTerm(it)!=null) }
                    .distinct().take(2)
            }
            val labels=mutableListOf("ASMR")
            for (tag in tags) labels.add(localized(tag,true,true))
            labels.addAll(topics)
            val sub=(labels.distinct().take(3)+if (card.seconds>0) listOf(timeText(card.seconds)) else emptyList())
                .joinToString(" · ")
            Text(sub,color=Muted,fontSize=12.sp,lineHeight=16.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        Glyph(R.drawable.ic_chevron_right,15,Muted)
    }
    HorizontalDivider(Modifier.padding(start=92.dp,end=18.dp),color=Line)
}

@Composable
private fun SiteConnectionSheet(onDismiss:()->Unit) {
    val vm=LocalVM.current
    val site=vm.site
    val scope=rememberCoroutineScope()
    val browser=LocalUriHandler.current
    val section=site.section
    var job by remember { mutableStateOf<Job?>(null) }
    var result by remember { mutableStateOf("") }
    var success by remember { mutableStateOf(false) }
    var confirmBrowser by remember { mutableStateOf(false) }

    fun connection()=vm.app.siteNetwork().label
    var network by remember { mutableStateOf(connection()) }
    fun close() { job?.cancel(); onDismiss() }
    fun runCheck() {
        if (job!=null || !vm.unlocked || !site.visible) return
        result=""
        success=false
        network=connection()
        val test=scope.launch(start=CoroutineStart.LAZY) {
            val start=SystemClock.elapsedRealtime()
            try {
                val count=site.checkCategory()
                success=true
                result="分类页连接正常 · "+(SystemClock.elapsedRealtime()-start)+" ms\n筛选后共 "+count+" 部作品"
            } catch (e:CancellationException) { throw e }
            catch (e:Exception) {
                success=false
                result=site.failureReason(e)
            } finally {
                network=connection()
                job=null
            }
        }
        job=test
        test.start()
    }
    Sheet(onDismiss=::close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start=22.dp,end=22.dp,bottom=12.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Glyph(R.drawable.ic_wifi,22,Lilac)
                Text("站点连接检查",Modifier.weight(1f).padding(start=10.dp),
                    fontSize=20.sp,color=Text,fontWeight=FontWeight.Bold)
                RoundAction(R.drawable.ic_x,"关闭连接检查",size=17,action=::close)
            }
            Text(network+"  ·  "+BuildConfig.VERSION_NAME,Modifier.padding(top=6.dp),fontSize=13.sp,color=Sub)
            Text("读取「"+section.label+"」第一页。不会发送搜索词、作品编号，也不会请求音频。",
                Modifier.padding(top=14.dp),fontSize=14.sp,lineHeight=22.sp,color=Sub)
            if (job!=null || result.isNotEmpty() || site.issue.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top=16.dp).clip(RoundedCornerShape(14.dp))
                    .background(Raised).padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                    if (job!=null) {
                        Spinner(16)
                        Text("正在检查分类页…",Modifier.padding(start=10.dp),color=Lilac,fontSize=14.sp)
                    } else Text(result.ifEmpty { site.issue },color=if(success) Mint else Coral,
                        fontSize=14.sp,lineHeight=21.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Pill(if(job!=null) "取消检查" else if(result.isEmpty()) "开始检查" else "重新检查",
                Modifier.fillMaxWidth(),icon=if(job!=null) R.drawable.ic_x else R.drawable.ic_refresh_cw) {
                if (job!=null) job?.cancel() else runCheck()
            }
            if (job==null) {
                Spacer(Modifier.height(8.dp))
                Pill("用浏览器检查",Modifier.fillMaxWidth(),icon=R.drawable.ic_globe,primary=false) {
                    confirmBrowser=true
                }
            }
        }
    }
    if (confirmBrowser) {
        Confirm("打开系统浏览器？","将打开 hentaiasmr.moe 的分类页，浏览器可能会保留访问记录。应用不会读取浏览器的登录或验证信息。",
            "打开","取消",{ confirmBrowser=false }) {
            confirmBrowser=false
            if (vm.unlocked && site.visible && vm.app.sessionUnlocked) {
                runCatching { browser.openUri(section.address) }.onFailure { vm.message("未找到可用的浏览器") }
            }
        }
    }
}
