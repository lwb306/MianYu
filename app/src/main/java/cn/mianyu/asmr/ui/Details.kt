package cn.mianyu.asmr.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mianyu.asmr.R
import cn.mianyu.asmr.data.*
import cn.mianyu.asmr.translation.JapaneseText

@Composable
fun DetailSheet(work: Work) {
    val vm = LocalVM.current
    val translatable=remember(work) { work.hasJapanese() }
    val downloads by vm.downloads.items.collectAsStateWithLifecycle()
    val history by vm.library.history.collectAsStateWithLifecycle()
    val saved = history.firstOrNull { it.work.id==work.id }
    val export=LocalExport.current
    val enqueue=LocalEnqueue.current
    val maxHeight=with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp().value }*.78f
    Sheet(onDismiss=vm::dismissDetail) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=maxHeight.dp),contentPadding=PaddingValues(horizontal=22.dp)) {
            item {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(if (work.builtIn) "内置声景" else if (work.sample) "试听片段" else "作品详情",Modifier.weight(1f),
                        color=Text,fontSize=20.sp,fontWeight=FontWeight.Bold)
                    if (translatable) TranslationSwitch(Modifier.padding(end=4.dp).testTag("detail-language"))
                    if (work.fromHentai) {
                        if (vm.site.busy) Spinner(18)
                        else RoundAction(R.drawable.ic_refresh_cw,"刷新音轨",size=18,color=Sub) { vm.site.detail(work.page) }
                    } else if (work.online && !vm.loading)
                        RoundAction(R.drawable.ic_refresh_cw,"刷新音库",size=18,color=Sub) { vm.refresh(adult=work.rating.restricted) }
                    RoundAction(R.drawable.ic_x,"关闭详情",size=21,color=Sub,action=vm::dismissDetail)
                }
                Spacer(Modifier.height(13.dp))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Artwork(work,Modifier.size(104.dp).clip(RoundedCornerShape(18.dp)))
                    Spacer(Modifier.width(15.dp))
                    Column(Modifier.weight(1f)) {
                        Text(work.display(),color=Text,fontSize=18.sp,lineHeight=25.sp,fontWeight=FontWeight.SemiBold,
                            maxLines=if(translatable) Int.MAX_VALUE else 4,overflow=TextOverflow.Ellipsis)
                        Spacer(Modifier.height(7.dp))
                        Text(if(work.fromHentai) work.author+" · "+work.id.removePrefix("ha_").uppercase() else work.author,
                            fontSize=12.sp,color=Sub)
                        Spacer(Modifier.height(6.dp))
                        Text(if (work.duration>0) "${work.rating.label}  ·  ${timeText(work.duration)}" else work.rating.label,
                            fontSize=12.sp,color=if(work.rating.restricted) Coral else Lilac)
                    }
                    if (work.allowed(vm.unlocked)) FavoriteButton(work,23)
                }
                if (work.categories.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top=16.dp),
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if (translatable) Text("内容分类",Modifier.align(Alignment.CenterVertically).padding(end=2.dp),
                            fontSize=12.sp,color=Sub)
                        work.categories.forEach { topic ->
                            if (work.builtIn || work.fromHentai) ChipText(topic.title)
                            else Box(Modifier.clip(RoundedCornerShape(7.dp)).clickable { vm.chooseCategory(topic,work.rating.restricted) }) {
                                ChipText(topic.title)
                            }
                        }
                        if (work.sample) ChipText("试听",Coral)
                    }
                }
                if (translatable) {
                    JapaneseTags(work)
                    val single=work.tracks.singleOrNull()?.name
                    if (single!=null && single!=work.title && JapaneseText.needs(single))
                        Text("音轨 · "+work.display(single),Modifier.padding(top=12.dp),color=Text,fontSize=14.sp)
                }
                if (work.fromHentai) {
                    Text("按原站顺序播放，已下载的音轨优先从本机读取。请仅下载有权使用的音轨。",
                        Modifier.padding(top=12.dp),fontSize=12.sp,lineHeight=18.sp,color=Muted)
                }
                if (work.description.isNotBlank()) {
                    Text(work.description,Modifier.padding(top=14.dp),color=Sub,lineHeight=23.sp,fontSize=14.sp)
                }
                Spacer(Modifier.height(19.dp))
                when {
                    work.tracks.isEmpty() -> Text("旧版来源已停用。已下载音轨可在下载页离线播放。",color=Sub)
                    work.tracks.isNotEmpty() -> {
                        val single=work.tracks.size==1
                        val keys=work.tracks.indices.map(work::key).toSet()
                        val tasks=downloads.filter { it.key in keys && it.work.eligible }
                        val done=tasks.count { it.phase==Phase.DONE }
                        val singleTask=tasks.firstOrNull()
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            Pill(if ((saved?.ms?:0)>5000L) "继续播放" else "开始播放",
                                Modifier.weight(1f),R.drawable.ic_play) { vm.start(work) }
                            when {
                                work.builtIn || (done==1 && single) -> Pill("导出音频",Modifier.weight(1f),R.drawable.ic_file_down,false) {
                                    export(work,0)
                                }
                                !work.online -> Unit
                                single && singleTask?.busy==true -> Pill("暂停下载",Modifier.weight(1f),R.drawable.ic_pause,false) {
                                    vm.downloads.pause(singleTask)
                                }
                                !single && tasks.count { it.busy || it.phase==Phase.DONE }==work.tracks.size && done<work.tracks.size ->
                                    Pill("下载中 · "+done+"/"+work.tracks.size,Modifier.weight(1f),primary=false,enabled=false) {}
                                !single && done==work.tracks.size -> Pill("已全部下载",Modifier.weight(1f),R.drawable.ic_check,false,enabled=false) {}
                                else -> Pill(when {
                                    !single -> "全部下载"
                                    singleTask?.phase==Phase.PAUSED -> "继续下载"
                                    singleTask?.phase==Phase.FAILED -> "重试下载"
                                    else -> "下载音频"
                                },Modifier.weight(1f),R.drawable.ic_download,false) {
                                    enqueue(work,work.tracks.indices.toList())
                                }
                            }
                        }
                        if (single && singleTask!=null) {
                            Spacer(Modifier.height(14.dp))
                            DownloadStatus(singleTask)
                        }
                        if (!single) {
                            Spacer(Modifier.height(16.dp))
                            Section("音轨 · ${work.tracks.size}")
                        }
                    }
                }
            }
            if (work.tracks.size>1) itemsIndexed(work.tracks) { index,track ->
                val task=downloads.find { it.key==work.key(index) }
                Row(Modifier.fillMaxWidth().clickable { vm.start(work,index,false) }.padding(vertical=9.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text((index+1).toString().padStart(2,'0'),color=Lilac,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                    Spacer(Modifier.width(15.dp))
                    Column(Modifier.weight(1f)) {
                        Text(work.display(track.name),color=Text,fontSize=15.sp, maxLines=2,overflow=TextOverflow.Ellipsis)
                        if (task!=null) DownloadStatus(task)
                        else if (track.seconds>0L) Text(timeText(track.seconds),fontSize=12.sp,color=Muted)
                    }
                    when {
                        task?.phase==Phase.DONE -> RoundAction(R.drawable.ic_file_down,"导出此音轨",size=19,color=Mint) { export(work,index) }
                        task?.busy==true -> RoundAction(R.drawable.ic_pause,"暂停下载",size=18,color=Sub) { vm.downloads.pause(task) }
                        !work.online -> Unit
                        else -> RoundAction(R.drawable.ic_download,"下载此音轨",size=19,color=Sub) { enqueue(work,listOf(index)) }
                    }
                }
            }
            item { Spacer(Modifier.height(10.dp)) }
        }
    }
}

@Composable
fun DownloadStatus(task: Download) {
    if (task.busy) {
        if (task.total>0L) LinearProgressIndicator(progress={task.percent/100f},
            modifier=Modifier.fillMaxWidth().padding(vertical=5.dp).height(3.dp),color=Lilac,trackColor=Raised)
        else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical=5.dp).height(3.dp),color=Lilac,trackColor=Raised)
    }
    Text(when {
        task.error.isNotBlank() -> task.error
        task.phase==Phase.DONE -> "已下载 · ${sizeText(task.bytes)}"
        task.phase==Phase.QUEUED && LocalSettings.current.wifiOnly -> "等待非计费网络"
        task.total>0 -> "${task.phase.label} ${task.percent}%  ·  ${sizeText(task.bytes)} / ${sizeText(task.total)}"
        else -> "${task.phase.label}  ·  ${sizeText(task.bytes)}"
    },fontSize=12.sp,color=if (task.phase==Phase.FAILED) Coral else Sub,
        maxLines=2,overflow=TextOverflow.Ellipsis)
}

@Composable
fun TimerSheet() {
    val vm=LocalVM.current
    val left by vm.play.timeLeft.collectAsStateWithLifecycle()
    val playing by vm.play.state.collectAsStateWithLifecycle()
    Sheet(onDismiss={vm.showTimer=false}) {
        Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Glyph(R.drawable.ic_moon_star,23,Lilac)
                Spacer(Modifier.width(10.dp))
                Text("睡眠定时",color=Text,fontSize=21.sp,fontWeight=FontWeight.Bold)
            }
            Text(when {
                left<0 -> "将在当前音轨播放结束时暂停"
                left>0 -> "还剩 ${timeText(left)}"
                playing.item==null -> "可先设定时长，开始播放后开始计时。"
                else -> "到达设定时间后自动暂停播放。"
            },Modifier.padding(top=10.dp,bottom=18.dp),color=Sub,fontSize=14.sp)
            for (row in listOf(listOf(10,15,20),listOf(30,45,60))) {
                Row(Modifier.fillMaxWidth().padding(bottom=12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    row.forEach { minutes ->
                        Pill("$minutes 分钟",modifier=Modifier.weight(1f),primary=false) {
                            vm.play.sleepTimer(minutes)
                            vm.showTimer=false
                            vm.message("已设置 $minutes 分钟定时")
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Pill("本曲结束",Modifier.weight(1f),R.drawable.ic_timer,primary=false,enabled=playing.item!=null) {
                    vm.play.sleepTimer(-1)
                    vm.showTimer=false
                }
                Pill("关闭定时",modifier=Modifier.weight(1f),primary=false,enabled=left!=0L) {
                    vm.play.sleepTimer(0)
                    vm.showTimer=false
                }
            }
        }
    }
}
