package cn.mianyu.asmr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import cn.mianyu.asmr.BuildConfig
import cn.mianyu.asmr.R
import cn.mianyu.asmr.data.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

fun sourceSummary(settings: Settings, adult: Boolean=false): String {
    val feeds=settings.feedsFor(adult)
    val kind=if(adult) "R18" else "全年龄"
    return if (feeds.isEmpty()) "$kind · 默认订阅" else "$kind · ${feeds.size} 个自定义订阅"
}

fun syncSummary(data: Catalog, adult: Boolean, unlocked: Boolean): String {
    if (adult && !unlocked) return "解锁后可同步 R18 音库"
    if (data.checkedAt==0L) return if (adult) "进入 R18 分区后加载" else "尚未同步 · 内置声景可离线收听"
    val date=Instant.ofEpochMilli(data.checkedAt).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    return "${data.works.count { it.allowed(unlocked) }} 部在线作品 · $date 同步"
}

@Composable
fun SourceEditor() {
    val vm=LocalVM.current
    val settings=LocalSettings.current
    val adult=vm.editingAdult
    val defaults=vm.app.defaultsFor(adult)
    val busy=vm.loadingSection(adult)
    var urls by remember(adult) { mutableStateOf(settings.feedsFor(adult).ifEmpty { defaults }.joinToString("\n")) }
    Sheet(onDismiss={ if (!busy) vm.editingSources=false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()) {
            Section(if(adult) "管理 R18 音源" else "管理全年龄音源",Modifier.padding(horizontal=20.dp)) {
                SmallAction("恢复默认",color=Lilac) {
                    urls=defaults.joinToString("\n")
                }
            }
            Column(Modifier.padding(horizontal=20.dp,vertical=10.dp)) {
                Text(if (adult) "每行一个 HTTPS RSS 地址，最多 8 个。单集需同时标有 ASMR 或触发音，以及 R18、18+ 等成人分级。"
                    else "每行一个 HTTPS RSS 地址，最多 8 个。只收录分级为全年龄的 ASMR、采耳、敲击等触发音。",color=Sub,fontSize=14.sp,lineHeight=22.sp)
                OutlinedTextField(urls,{urls=it.take(16000)},Modifier.fillMaxWidth().padding(top=10.dp),
                    minLines=4,maxLines=7,label={Text("订阅地址")},enabled=!busy)
                Text("按单集标题和分类筛选 ASMR，排除聊天、访谈等播客。只写在频道名或推广关键词里的 ASMR 不计入。",Modifier.padding(top=12.dp),color=Muted,fontSize=13.sp,lineHeight=20.sp)
                vm.sourceError?.let { Text(it,Modifier.padding(top=10.dp),color=Coral,fontSize=14.sp) }
                Row(Modifier.padding(top=20.dp,bottom=8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Pill("取消",Modifier.weight(1f),primary=false,enabled=!busy) { vm.editingSources=false }
                    Pill(if(busy) "连接中…" else "验证并保存",Modifier.weight(1.3f),enabled=!busy) {
                        vm.saveSources(urls)
                    }
                }
            }
        }
    }
}

@Composable
fun UpdateSheet() {
    val updates=LocalVM.current.updates
    val plan=updates.plan ?: return
    val release=plan.update
    val busy=updates.progress>=0
    val ready=plan.transferBytes==0L
    val kind=when {
        ready -> "已就绪"
        plan.incremental -> "增量更新"
        plan.resume>0 -> "断点续传"
        else -> "完整更新"
    }
    val action=when {
        busy -> if (ready) "校验中…" else "${updates.progress}%"
        ready -> "继续安装"
        plan.resume>0 -> "继续下载"
        else -> "下载更新"
    }
    Sheet(onDismiss={ if (!busy) updates.prompt=false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).verticalScroll(rememberScrollState())) {
            Text("眠屿 ${release.versionName}",color=Text,fontSize=21.sp,fontWeight=FontWeight.Bold)
            Text("当前 ${BuildConfig.VERSION_NAME}",Modifier.padding(top=5.dp),color=Sub,fontSize=14.sp)
            Column(Modifier.padding(top=16.dp).fillMaxWidth()
                .background(Raised,RoundedCornerShape(16.dp)).padding(horizontal=16.dp,vertical=13.dp)) {
                Text(kind,color=Mint,fontSize=13.sp,fontWeight=FontWeight.Medium)
                Text(if (ready) "无需再次下载" else "本次下载 ${sizeText(plan.transferBytes)}",
                    Modifier.padding(top=4.dp),color=Text,fontSize=20.sp,fontWeight=FontWeight.Bold)
                val detail=when {
                    ready -> "已在本机保存完整安装包"
                    plan.transferBytes<release.size ->
                        "节省 ${sizeText(release.size-plan.transferBytes)} · 完整包 ${sizeText(release.size)}"
                    else -> "本次需要下载完整安装包"
                }
                Text(detail,Modifier.padding(top=4.dp),color=Sub,fontSize=13.sp,lineHeight=19.sp)
                if (busy && !ready) LinearProgressIndicator(progress={ updates.progress.coerceIn(0,100)/100f },
                    modifier=Modifier.padding(top=12.dp).fillMaxWidth(),color=Mint,trackColor=Muted.copy(alpha=.25f))
            }
            if (release.notes.isNotBlank()) Text(release.notes,Modifier.padding(top=16.dp),color=Text,lineHeight=23.sp)
            Text("校验文件、版本和签名后，由系统提示你确认安装。",Modifier.padding(top=12.dp),color=Sub,fontSize=14.sp,lineHeight=21.sp)
            if (!updates.status.startsWith("发现 ")) Text(updates.status,Modifier.padding(top=10.dp),color=Lilac,fontSize=13.sp)
            if (updates.offerFull && !busy) TextButton(onClick=updates::selectFull) {
                Text("改用完整包 · ${sizeText(release.size)}",color=Lilac)
            }
            Row(Modifier.padding(top=20.dp,bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Pill(if (!busy) "稍后" else if (ready) "取消" else "暂停下载",Modifier.weight(1f),primary=false) {
                    if (busy) updates.cancelDownload() else updates.prompt=false
                }
                Pill(action,Modifier.weight(1.3f),if (ready || busy) null else R.drawable.ic_download,
                    enabled=!busy,action=updates::install)
            }
        }
    }
}
