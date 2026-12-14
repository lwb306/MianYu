package cn.mianyu.asmr.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mianyu.asmr.BuildConfig
import cn.mianyu.asmr.R
import cn.mianyu.asmr.Tab
import cn.mianyu.asmr.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun DownloadPage() {
    val vm=LocalVM.current
    val tasks by vm.downloads.items.collectAsStateWithLifecycle()
    val visible=tasks.filter { it.work.allowed(vm.unlocked) }
    val downloaded=visible.filter { it.phase==Phase.DONE }
    val pending=visible.filter { it.phase!=Phase.DONE }
    var section by rememberSaveable { mutableIntStateOf(if (pending.isNotEmpty()) 1 else 0) }
    val export=LocalExport.current
    var more by remember { mutableStateOf<Download?>(null) }
    Column(Modifier.fillMaxSize()) {
        TopBar("下载") {
            RoundAction(R.drawable.ic_settings_2,"下载设置") { vm.showSettings=true }
        }
        Segments(listOf("已下载 ${downloaded.size}", "任务 ${pending.size}", "内置声景"),section) { section=it }
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(top=8.dp,bottom=24.dp)) {
            when (section) {
                0 -> {
                    if (downloaded.isEmpty()) item {
                        Placeholder(R.drawable.ic_folder_down,"还没有下载作品","在作品详情中下载音轨，就可以离线收听。","浏览作品") {
                            vm.navigate(Tab.HOME)
                        }
                        SimpleRow(R.drawable.ic_headphones, "内置声景","${soundscapes.size} 段立体声音频，随时离线收听",
                            onClick={ section=2 })
                    }
                    else {
                        item {
                            Text("已用空间  ${sizeText(downloaded.sumOf { it.bytes })}",
                                Modifier.padding(horizontal=20.dp,vertical=8.dp),fontSize=13.sp,color=Sub)
                        }
                        items(downloaded,key={it.key}) { task ->
                            WorkLine(task.work, (if (task.work.tracks.size>1) task.work.display(task.track.name)+" · " else "")+
                                task.track.extension.uppercase()+" · "+sizeText(task.bytes),
                                { vm.start(task.work,task.index) }) {
                                RoundAction(R.drawable.ic_ellipsis_vertical,"离线选项",color=Sub,size=19) { more=task }
                            }
                        }
                    }
                }
                1 -> {
                    if (pending.isEmpty()) item {
                        Placeholder(R.drawable.ic_circle_check,"没有进行中的任务","下载进度、暂停和失败的任务会显示在这里。")
                    }
                    items(pending,key={it.key}) { task ->
                        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=10.dp,top=12.dp,bottom=12.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Artwork(task.work,Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(task.work.display(task.track.name),Modifier.clickable { vm.inspect(task.work) },fontWeight=FontWeight.SemiBold,
                                    fontSize=15.sp,color=Text,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Spacer(Modifier.height(5.dp))
                                if (task.work.fromHentai) Text("HentaiASMR · "+task.work.rating.label,color=Sub,fontSize=12.sp)
                                DownloadStatus(task)
                            }
                            if (task.busy) RoundAction(R.drawable.ic_pause,"暂停下载",size=18,color=Lilac) { vm.downloads.pause(task) }
                            else RoundAction(if(task.phase==Phase.FAILED) R.drawable.ic_refresh_cw else R.drawable.ic_play,
                                if (task.phase==Phase.FAILED) "重新下载" else "继续下载",size=18,color=Lilac) {
                                vm.enqueue(task.work,listOf(task.index))
                            }
                            RoundAction(R.drawable.ic_x,"移除下载",size=18,color=Sub,diameter=36) { vm.pendingDelete=task }
                        }
                    }
                }
                else -> {
                    item {
                        Text("随应用提供，已可离线播放",Modifier.padding(horizontal=20.dp,vertical=8.dp),
                            color=Sub,fontSize=13.sp)
                    }
                    items(soundscapes,key={it.id}) { work ->
                        WorkLine(work,work.subtitle+"  ·  "+timeText(work.duration),{vm.start(work)}) {
                            RoundAction(R.drawable.ic_file_down,"导出${work.display()}",color=Sub,size=20) { export(work,0) }
                        }
                    }
                }
            }
        }
    }
    more?.takeIf { chosen -> visible.any { it.requestId==chosen.requestId } }?.let { item ->
        Sheet(onDismiss={more=null}) {
            Text(item.work.display(item.track.name),Modifier.padding(horizontal=20.dp,vertical=10.dp),color=Text,
                fontSize=19.sp,fontWeight=FontWeight.Bold, maxLines=2,overflow=TextOverflow.Ellipsis)
            SimpleRow(R.drawable.ic_play,"播放音轨",onClick={ more=null; vm.start(item.work,item.index) })
            SimpleRow(R.drawable.ic_info,"作品详情",onClick={more=null; vm.inspect(item.work)})
            SimpleRow(R.drawable.ic_file_down,"导出到文件夹",onClick={more=null; export(item.work,item.index)})
            SimpleRow(R.drawable.ic_trash_2,"删除离线文件",onClick={more=null; vm.pendingDelete=item})
        }
    }
}

@Composable
fun FavoritesPage() {
    val vm=LocalVM.current
    val list by vm.library.favorites.collectAsStateWithLifecycle()
    val visible=list.filter { it.allowed(vm.unlocked) }
    var topic by remember { mutableStateOf(Category.ALL) }
    LaunchedEffect(visible) { if (visible.none { topic.accepts(it) }) topic=Category.ALL }
    Column(Modifier.fillMaxSize()) {
        TopBar("收藏") {
            RoundAction(R.drawable.ic_search,"搜索") { vm.searchOpen=true }
        }
        if (visible.isEmpty()) Placeholder(R.drawable.ic_heart,"还没有收藏作品",
            "点按作品旁的爱心，把喜欢的声音留在这里。","发现作品") { vm.navigate(Tab.HOME) }
        else LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=20.dp)) {
            item { Text("共 ${visible.size} 部作品",Modifier.padding(horizontal=20.dp,vertical=8.dp),color=Sub,fontSize=13.sp) }
            if (visible.size>1) item {
                CategoryFilters(visible,topic,{ topic=it },Modifier.padding(horizontal=20.dp,vertical=8.dp))
            }
            items(visible.filter { topic.accepts(it) },key={it.id}) { work -> WorkLine(work) { FavoriteButton(work) } }
        }
    }
}

internal fun recentTime(millis: Long): String {
    val date=Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    return when (date.toLocalDate()) {
        LocalDate.now() -> "今天 "+date.format(DateTimeFormatter.ofPattern("HH:mm"))
        LocalDate.now().minusDays(1) -> "昨天 "+date.format(DateTimeFormatter.ofPattern("HH:mm"))
        else -> date.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    }
}

@Composable
fun ProfilePage() {
    val vm=LocalVM.current
    val history by vm.library.history.collectAsStateWithLifecycle()
    val settings=LocalSettings.current
    val visible=history.filter { it.work.allowed(vm.unlocked) }
    val left by vm.play.timeLeft.collectAsStateWithLifecycle()
    var clear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("我的") { RoundAction(R.drawable.ic_settings,"设置") { vm.showSettings=true } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding=PaddingValues(bottom=22.dp)) {
            item {
                Column(Modifier.padding(horizontal=20.dp,vertical=8.dp).clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(Raised,Surface)))) {
                    SimpleRow(R.drawable.ic_moon_star,"睡眠定时",
                        if (left<0) "本曲结束时暂停" else if(left>0) "剩余 "+timeText(left) else null,
                        onClick={ vm.showTimer=true })
                    SimpleRow(R.drawable.ic_lock_keyhole, if (vm.unlocked) "锁定 R18 分区" else "解锁 R18 分区",
                        "同时管理独立站点的访问",
                        onClick={ if (vm.unlocked) vm.lock() else vm.requestAge { vm.message("本次运行已解锁") } })
                    SimpleRow(R.drawable.ic_audio_lines,"HentaiASMR",if (vm.unlocked) "独立站点 · 查看作品与音轨" else "独立站点 · 仅限成年人",
                        onClick={ vm.openSite() })
                    SimpleRow(R.drawable.ic_globe,"音库与偏好","分区音源、播放与版本更新",onClick={vm.showSettings=true})
                }
            }
            item {
                Section("最近播放",Modifier.padding(horizontal=20.dp,vertical=6.dp)) {
                    if (visible.isNotEmpty()) SmallAction("清空",R.drawable.ic_trash_2) { clear=true }
                }
            }
            if (visible.isEmpty()) item {
                Placeholder(R.drawable.ic_history,if (settings.keepHistory) "还没有播放记录" else "播放记录已关闭",
                    if (settings.keepHistory) "开始收听后，可从这里继续播放。" else "可在设置中重新开启记录。")
            }
            items(visible,key={it.work.id}) { entry ->
                WorkLine(entry.work, recentTime(entry.savedAt)+"  ·  已听 "+timeText(entry.ms/1000),
                    {vm.start(entry.work,entry.index)}) {
                    RoundAction(R.drawable.ic_play,"继续收听",color=Lilac,size=19) { vm.start(entry.work,entry.index) }
                }
            }
        }
    }
    if (clear) Confirm("清空全部播放记录？","本机全部播放进度都会被清除，收藏和下载会保留。","清空",
        onCancel={clear=false}) { vm.library.clearHistory(); clear=false }
}

@Composable
fun SettingsPage() {
    val vm=LocalVM.current
    val settings=LocalSettings.current
    val downloads by vm.downloads.items.collectAsStateWithLifecycle()
    val unavailable by vm.translator.unavailable.collectAsStateWithLifecycle()
    val excluded=downloads.filterNot { it.work.eligible }
    var clean by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar("设置",back={ vm.showSettings=false })
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=25.dp)) {
            Section("音库",Modifier.padding(horizontal=20.dp))
            SimpleRow(R.drawable.ic_globe,"管理全年龄音源",sourceSummary(settings),onClick={vm.editSources(false)})
            SimpleRow(R.drawable.ic_lock_keyhole,"管理 R18 音源",
                if (vm.unlocked) sourceSummary(settings,true) else "确认年龄后可单独设置",onClick={vm.editSources(true)})
            SimpleRow(R.drawable.ic_refresh_cw,if (vm.loading) "同步中…" else
                if(vm.adultSection) "同步 R18 分区" else "同步全年龄分区",
                vm.siteIssue?.message ?: syncSummary(vm.currentCatalog,vm.adultSection,vm.unlocked),
                onClick={ if (!vm.loading) vm.refresh() })
            val channel = if (BuildConfig.UPDATE_BASE == UpdateOrigin.LATEST) "GitHub" else "更新服务器"
            SimpleRow(R.drawable.ic_history,"自动检查新版本","从"+channel+"检查版本，确认后优先下载差异，安装时再次确认") {
                Switch(settings.checkUpdates,vm::automatic)
            }
            SimpleRow(R.drawable.ic_download,"检查版本更新",vm.updates.status,
                onClick={ vm.updates.check(manual=true) })
            HorizontalDivider(Modifier.padding(horizontal=20.dp,vertical=10.dp),color=Line)
            Section("收听偏好",Modifier.padding(horizontal=20.dp))
            SimpleRow(R.drawable.ic_languages,"日语翻译",
                if (unavailable && settings.translateJapanese) "本机暂时仅能离线翻译常用术语，其他内容保留原文"
                else "离线翻译作品标题、标签和音轨名，关闭后显示原文") {
                Switch(settings.translateJapanese,vm::translateJapanese)
            }
            SimpleRow(R.drawable.ic_headphones,"隐藏 R18 试听片段","仅在 R18 分类和搜索中隐藏已标明的试听") {
                Switch(settings.hideSamples,vm::hideSamples)
            }
            if (vm.unlocked && excluded.isNotEmpty()) {
                SimpleRow(R.drawable.ic_trash_2,"清理已移出的下载",
                    "${excluded.size} 项 · ${sizeText(excluded.sumOf { it.bytes })} · 文件仍在本机",onClick={clean=true})
            }
            SimpleRow(R.drawable.ic_wifi,"仅非计费网络下载","适用于新加入的任务") {
                Switch(settings.wifiOnly, { vm.library.update(settings.copy(wifiOnly=it)) })
            }
            SimpleRow(R.drawable.ic_history,"记录播放进度","在本机保留最近 60 部作品的进度") {
                Switch(settings.keepHistory, { vm.library.update(settings.copy(keepHistory=it)) })
            }
            SimpleRow(R.drawable.ic_eye_off,"隐藏受限作品封面","用山景插画代替作品封面") {
                Switch(settings.hideRestrictedArt, { visible ->
                    if (!visible && !vm.unlocked) vm.requestAge { vm.library.update(settings.copy(hideRestrictedArt=false)) }
                    else vm.library.update(settings.copy(hideRestrictedArt=visible))
                })
            }
            SimpleRow(R.drawable.ic_lock_keyhole,if (vm.unlocked) "重新锁定 R18" else "R18 分区已锁定",
                "只锁定成人分区，不影响全年龄播放",onClick={ if (vm.unlocked) vm.lock() else vm.requestAge {} })
            HorizontalDivider(Modifier.padding(horizontal=20.dp,vertical=10.dp),color=Line)
            Text("眠屿 ASMR  v${BuildConfig.VERSION_NAME}",Modifier.padding(horizontal=20.dp,vertical=6.dp),
                color=Text,fontWeight=FontWeight.SemiBold,fontSize=16.sp)
            Text("在线音库只收录 ASMR。根据单集标题和分类筛选，排除聊天、访谈和普通环境音。内置声景保留在下载页。R18 仅收录明确标注成人分级的 ASMR。HentaiASMR 为独立入口，部分作品分级未注明，需确认成年才会访问。请仅保存有权下载的音频。播放记录、收藏和下载保存在本机，卸载前请导出需要保留的文件。",
                Modifier.padding(horizontal=20.dp,vertical=4.dp),color=Sub,fontSize=13.sp,lineHeight=22.sp)
        }
    }
    if (clean && vm.unlocked) Confirm("清理已移出的下载？",
        "将删除因类型或分级不符而移出的本机下载和未完成任务。已收录的 ASMR、内置声景和导出文件会保留。","确认清理",
        onCancel={clean=false}) {
        vm.downloads.clearExcluded()
        clean=false
    }
}
