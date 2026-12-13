package cn.mianyu.asmr.ui

import androidx.compose.foundation.layout.*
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
    val release=updates.release ?: return
    val busy=updates.progress>=0
    Sheet(onDismiss={ if (!busy) updates.prompt=false }) {
        Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).verticalScroll(rememberScrollState())) {
            Text("眠屿 ${release.versionName}",color=Text,fontSize=21.sp,fontWeight=FontWeight.Bold)
            Text("当前 ${BuildConfig.VERSION_NAME} · ${sizeText(release.size)}",Modifier.padding(top=7.dp),color=Sub)
            if (release.notes.isNotBlank()) Text(release.notes,Modifier.padding(top=16.dp),color=Text,lineHeight=23.sp)
            Text("下载后将核对文件、版本和签名，再由系统提示你确认安装。",Modifier.padding(top=16.dp),color=Sub,fontSize=14.sp,lineHeight=21.sp)
            Text(updates.status,Modifier.padding(top=10.dp),color=Lilac,fontSize=13.sp)
            Row(Modifier.padding(top=20.dp,bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Pill(if (busy) "取消下载" else "稍后",Modifier.weight(1f),primary=false) {
                    if (busy) updates.cancelDownload() else updates.prompt=false
                }
                Pill(if (busy) "${updates.progress}%" else "下载更新",Modifier.weight(1.3f),R.drawable.ic_download,enabled=!busy) { updates.install() }
            }
        }
    }
}
