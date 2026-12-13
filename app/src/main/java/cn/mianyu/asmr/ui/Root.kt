package cn.mianyu.asmr.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mianyu.asmr.MainViewModel
import cn.mianyu.asmr.R
import cn.mianyu.asmr.Tab
import cn.mianyu.asmr.data.*
import cn.mianyu.asmr.player.PlayState

@Composable
fun MianYu(vm: MainViewModel) {
    val settings by vm.library.settings.collectAsStateWithLifecycle()
    val state by vm.play.state.collectAsStateWithLifecycle()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/*"),vm::exportTo)
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val exportAction: (Work,Int)->Unit = { work,index ->
        val file = vm.prepareExport(work,index)
        if (file == null) vm.message("音频尚未下载") else {
            vm.pendingExport=file
            try { export.launch(file.name) } catch (_: Exception) { vm.message("无法打开系统文件选择器") }
        }
    }
    val enqueueAction: (Work,List<Int>)->Unit = { work, indices ->
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(vm.app,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.enqueue(work, indices)
    }
    MaterialTheme(colorScheme=Scheme) {
        CompositionLocalProvider(LocalVM provides vm, LocalSettings provides settings,
            LocalExport provides exportAction, LocalEnqueue provides enqueueAction) {
            RootContent(vm,state)
        }
    }
}

@Composable
private fun RootContent(vm: MainViewModel,state: PlayState) {
    BackHandler(enabled=(vm.site.visible || vm.showPlayer || vm.searchOpen || vm.showSettings || vm.tab!=Tab.HOME)) {
        when {
            vm.showPlayer -> vm.showPlayer=false
            vm.site.visible -> vm.site.back()
            vm.showSettings -> vm.showSettings=false
            vm.searchOpen -> vm.searchOpen=false
            else -> vm.navigate(Tab.HOME)
        }
    }
    Box(Modifier.fillMaxSize().background(Night)) {
        Box(Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF222039),Color(0xFF171725),Night), endY=1200f)))
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    vm.site.visible && vm.unlocked -> HentaiPage()
                    vm.showSettings -> SettingsPage()
                    vm.searchOpen -> SearchPage()
                    else -> when (vm.tab) {
                        Tab.HOME -> Home()
                        Tab.DOWNLOADS -> DownloadPage()
                        Tab.FAVORITES -> FavoritesPage()
                        Tab.PROFILE -> ProfilePage()
                    }
                }
            }
            if (state.item?.work?.allowed(vm.unlocked)==true && !vm.showSettings) MiniPlayer(state)
            if (!vm.searchOpen && !vm.showSettings && !vm.site.visible) BottomTabs(vm)
            else Spacer(Modifier.navigationBarsPadding())
        }
        AnimatedVisibility(visible=vm.showPlayer && state.item?.work?.allowed(vm.unlocked)==true,
            enter=slideInVertically(initialOffsetY={ it })+fadeIn(),
            exit=slideOutVertically(targetOffsetY={ it })+fadeOut()) { PlayerPage(state) }
        if (vm.editingSources) SourceEditor()
        else if (vm.updates.prompt) UpdateSheet()
        else {
            vm.selected?.takeIf { it.allowed(vm.unlocked) }?.let { DetailSheet(it) }
            if (vm.showTimer) TimerSheet()
            vm.pendingDelete?.let { task ->
                Confirm(if (task.phase==Phase.DONE) "删除离线音频？" else "移除下载任务？",
                    "将移除「${task.work.display(task.track.name)}」在应用内的文件和下载记录。已导出的文件会保留。","移除",
                    onCancel={vm.pendingDelete=null}) {
                    if (state.item?.key==task.key && state.offline) vm.play.close()
                    vm.downloads.remove(task)
                    vm.pendingDelete=null
                }
            }
            if (vm.confirmAge) {
                Confirm("确认年龄", if (vm.forSite)
                    "HentaiASMR 是独立的成人站点，部分作品未注明分级。请确认你已满 18 岁，且所在地允许访问。确认后将连接原站，同时解锁本次运行中的 R18 分区。"
                    else "R18 分区只收录明确标注成人分级的 ASMR。独立站点的部分作品未注明分级。请确认你已满 18 岁，且所在地允许访问。解锁仅在本次运行期间有效。",
                    "我已满 18 岁", "返回", { vm.respondAge(false) }) { vm.respondAge(true) }
            }
        }
    }
}

@Composable
private fun BottomTabs(vm: MainViewModel) {
    val icons=listOf(R.drawable.ic_house,R.drawable.ic_download,R.drawable.ic_heart,R.drawable.ic_user_round)
    Column(Modifier.fillMaxWidth().background(Color(0xFF181826)).navigationBarsPadding()) {
        HorizontalDivider(color=Line,thickness=.65.dp)
        Row(Modifier.fillMaxWidth().heightIn(min=66.dp).padding(horizontal=6.dp)) {
            Tab.entries.forEachIndexed { index,tab ->
                val selected = vm.tab==tab
                val color by animateColorAsState(if (selected) Lilac else Muted,label="Tab")
                Column(Modifier.weight(1f).semantics { this.selected=selected }
                    .clickable(role=Role.Tab) { vm.navigate(tab) }.padding(top=10.dp,bottom=8.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Glyph(icons[index],23,color)
                    Spacer(Modifier.height(4.dp))
                    Text(tab.label,color=color,fontSize=11.sp,lineHeight=15.sp,fontWeight=if(selected) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun MiniPlayer(state: PlayState) {
    val vm=LocalVM.current
    val item=state.item ?: return
    val position by vm.play.position.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=7.dp)
        .clip(RoundedCornerShape(18.dp)).background(Color(0xFF2B293D)).clickable { vm.showPlayer=true }) {
        Row(Modifier.fillMaxWidth().padding(start=8.dp,end=5.dp,top=7.dp,bottom=7.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Artwork(item.work, Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.work.display(item.title),fontWeight=FontWeight.SemiBold,color=Text,maxLines=1,
                    overflow=TextOverflow.Ellipsis,fontSize=15.sp)
                Text(if (state.error.isNotBlank()) "播放出错，点此重试"
                    else timeText(position/1000)+"  /  "+timeText(state.duration/1000),
                    color=Sub,fontSize=11.sp, maxLines=1)
            }
            if (state.loading) Box(Modifier.size(42.dp),contentAlignment=Alignment.Center) { Spinner() }
            else RoundAction(if(state.playing) R.drawable.ic_pause else R.drawable.ic_play,
                if(state.playing) "暂停" else "播放",color=Lilac,size=21,diameter=42) { vm.play.toggle() }
            RoundAction(R.drawable.ic_skip_forward,"下一首",diameter=40,size=19) { vm.play.skip(1) }
            RoundAction(R.drawable.ic_x,"关闭播放器",diameter=38,size=17,color=Sub) { vm.play.close() }
        }
        LinearProgressIndicator(progress={ if (state.duration==0L) 0f else position.toFloat()/state.duration },
            modifier=Modifier.fillMaxWidth().height(2.dp),color=Lilac,trackColor=Line,
            gapSize=0.dp,drawStopIndicator={})
    }
}
