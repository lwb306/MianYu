package cn.mianyu.asmr.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import cn.mianyu.asmr.R
import cn.mianyu.asmr.data.*
import cn.mianyu.asmr.player.PlayState
import java.util.Locale

@Composable
fun PlayerPage(state: PlayState) {
    val vm=LocalVM.current
    val item=state.item ?: return
    var speed by remember { mutableStateOf(false) }
    var queue by remember { mutableStateOf(false) }
    val work=item.work
    val translatable=remember(work) { work.hasJapanese() }
    val separateTitle=translatable && work.tracks.size>1
    val timer by vm.play.timeLeft.collectAsStateWithLifecycle()
    val tasks by vm.downloads.items.collectAsStateWithLifecycle()
    val task=tasks.firstOrNull { it.key==item.key }
    val enqueue=LocalEnqueue.current
    val export=LocalExport.current
    val colors=listOf(0xFF453264,0xFF174366,0xFF613934,0xFF22504F,0xFF723A5A,0xFF123854)
    val top=Color(colors[work.artwork.coerceIn(0,5)])
    BoxWithConstraints(Modifier.fillMaxSize().background(Night)
        .background(Brush.verticalGradient(listOf(top,Color(0xFF201F35),Night)))
        .windowInsetsPadding(WindowInsets.safeDrawing)) {
        val available=maxHeight-(if (separateTitle) 32.dp else 0.dp)
        val compact=translatable && maxHeight<625.dp
        val side=minOf((available-410.dp).coerceAtLeast(if(compact) 154.dp else 190.dp),maxWidth-66.dp,440.dp)
        val gaps=if (compact) 6.dp else ((available-side-380.dp)/4).coerceIn(9.dp,32.dp)
        val hpad=if (maxWidth<355.dp) 18.dp else 28.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp).heightIn(min=if(compact) 50.dp else 61.dp),
                verticalAlignment=Alignment.CenterVertically) {
                RoundAction(R.drawable.ic_chevron_down,"收起播放器",size=27) { vm.showPlayer=false }
                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("正在播放",fontSize=16.sp,fontWeight=FontWeight.SemiBold,color=Text)
                    if (timer!=0L) Text(if (timer<0) "本曲结束后暂停" else "定时 "+timeText(timer),
                        color=Lilac,fontSize=11.sp)
                }
                RoundAction(R.drawable.ic_info,"作品详情",size=22) { vm.inspect(work) }
            }
            Spacer(Modifier.height(gaps))
            Box(Modifier.size(side).shadow(22.dp,RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp)).border(1.dp,Color.White.copy(alpha=.16f),RoundedCornerShape(28.dp))) {
                Artwork(work,Modifier.matchParentSize(),if (work.artwork==0) Alignment.CenterEnd else Alignment.Center)
                if (state.loading) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha=.20f)),
                    contentAlignment=Alignment.Center) { Spinner(44,Text) }
                if (translatable) TranslationSwitch(Modifier.align(Alignment.TopStart).padding(12.dp).testTag("player-language"))
            }
            Spacer(Modifier.height(gaps+8.dp))
            Column(Modifier.widthIn(max=520.dp).fillMaxWidth().padding(horizontal=hpad)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(work.display(item.title),fontSize=23.sp,lineHeight=30.sp,fontWeight=FontWeight.Bold,color=Text,
                            maxLines=2,overflow=TextOverflow.Ellipsis)
                        if (separateTitle)
                            Text(work.display(),Modifier.padding(top=4.dp).testTag("player-work"),
                                fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.Medium,color=Lilac,
                                maxLines=2,overflow=TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Glyph(if (state.offline) R.drawable.ic_circle_check else R.drawable.ic_headphones,14,
                                if (state.offline) Mint else Sub)
                            Spacer(Modifier.width(6.dp))
                            Text(when {
                                work.builtIn -> "内置声景  ·  ${work.subtitle}"
                                work.fromHentai -> (if(state.offline) "离线播放" else "HentaiASMR")+" · "+work.rating.label+
                                    if (work.tracks.size>1 && !separateTitle) " · "+work.title else ""
                                state.offline -> if (separateTitle) "离线播放" else "离线播放  ·  "+work.display()
                                else -> work.author
                            },color=Sub,fontSize=13.sp, maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    FavoriteButton(work,26,44)
                }
                if (state.error.isNotBlank()) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(state.error,Modifier.weight(1f),fontSize=13.sp,color=Coral)
                    SmallAction("重试",color=Lilac) {
                        if (work.builtIn || state.offline) vm.play.toggle() else vm.refresh(retryWork=work)
                    }
                }
                Spacer(Modifier.height(if(compact) 6.dp else 13.dp))
                SeekBar(state)
                Spacer(Modifier.height(gaps.coerceAtLeast(if(compact) 9.dp else 16.dp)))
                TransportControls(state)
                Spacer(Modifier.height(gaps+8.dp))
                Row(Modifier.fillMaxWidth().padding(bottom=18.dp),
                    horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.widthIn(min=38.dp).clip(RoundedCornerShape(10.dp)).clickable { speed=true }
                        .padding(vertical=6.dp).semantics { contentDescription="调整倍速" },
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(speedLabel(state.speed),fontSize=15.sp,color=Lilac,fontWeight=FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text("倍速",fontSize=11.sp,color=Sub)
                    }
                    val mode=state.repeat
                    ToolButton(when (mode) {
                        Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_1
                        Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat
                        else -> R.drawable.ic_list_ordered
                    }, when (mode) {
                        Player.REPEAT_MODE_ONE -> "单曲循环"
                        Player.REPEAT_MODE_ALL -> "列表循环"
                        else -> "顺序播放"
                    }, action=vm.play::cycleRepeat)
                    when {
                        work.builtIn || task?.phase==Phase.DONE -> ToolButton(R.drawable.ic_file_down,"导出") { export(work,item.index) }
                        task?.busy==true -> ToolButton(R.drawable.ic_pause,"${task.percent}%") { vm.downloads.pause(task) }
                        else -> ToolButton(R.drawable.ic_download,if (task==null) "下载" else "继续下载") {
                            enqueue(work,listOf(item.index))
                        }
                    }
                    ToolButton(R.drawable.ic_moon_star,"定时",if (timer!=0L) Lilac else Text) { vm.showTimer=true }
                    ToolButton(R.drawable.ic_list_music,"播放列表") { queue=true }
                }
            }
        }
    }
    if (speed) Sheet(onDismiss={speed=false}) {
        Column(Modifier.padding(horizontal=22.dp)) {
            Section("播放倍速")
            listOf(listOf(.5f,.75f,1f),listOf(1.25f,1.5f,2f)).forEach { group ->
                Row(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    group.forEach { rate ->
                        Pill(speedLabel(rate),modifier=Modifier.weight(1f),primary=state.speed==rate) {
                            vm.play.changeSpeed(rate)
                            speed=false
                        }
                    }
                }
            }
        }
    }
    if (queue) Sheet(onDismiss={queue=false}) {
        Row(Modifier.fillMaxWidth().padding(horizontal=22.dp),verticalAlignment=Alignment.CenterVertically) {
            Section("播放列表 · "+state.queue.size,Modifier.weight(1f))
            if (translatable) TranslationSwitch()
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=440.dp)) {
            itemsIndexed(state.queue,key={ _,media -> media.key }) { index,entry ->
                val active=index==state.cursor
                Row(Modifier.fillMaxWidth().clickable { vm.play.jump(index); queue=false }
                    .padding(horizontal=23.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    if (active) Glyph(R.drawable.ic_audio_lines,22,Lilac)
                    else Text((index+1).toString().padStart(2,'0'),Modifier.width(22.dp),fontSize=14.sp,color=Muted)
                    Spacer(Modifier.width(16.dp))
                    Text(entry.work.display(entry.title),Modifier.weight(1f),color=if (active) Lilac else Text,
                        fontSize=16.sp, maxLines=2,overflow=TextOverflow.Ellipsis)
                    if (entry.track.seconds>0) Text(timeText(entry.track.seconds),color=Sub,fontSize=13.sp)
                }
            }
        }
    }
}

private fun speedLabel(rate: Float) = String.format(Locale.ROOT,"%.2f",rate).removeSuffix("0")+"×"

@Composable
private fun ToolButton(icon: Int, title: String, tint: Color = Text, action: ()->Unit) {
    Column(Modifier.widthIn(min=40.dp).clip(RoundedCornerShape(10.dp)).clickable(role=Role.Button,onClick=action)
        .padding(horizontal=2.dp,vertical=6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Glyph(icon,21,tint)
        Spacer(Modifier.height(6.dp))
        Text(title,fontSize=11.sp,color=Sub,maxLines=1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(state: PlayState) {
    val vm=LocalVM.current
    val ms by vm.play.position.collectAsStateWithLifecycle()
    var drag by remember(state.item?.key) { mutableStateOf<Float?>(null) }
    val value=drag ?: (ms.toFloat()/state.duration.coerceAtLeast(1)).coerceIn(0f,1f)
    Slider(value=value,onValueChange={drag=it},enabled=state.duration>0,
        onValueChangeFinished={
            drag?.let { vm.play.seek((it*state.duration).toLong()) }
            drag=null
        },
        modifier=Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription="播放进度" },
        thumb={ Box(Modifier.size(13.dp).clip(CircleShape).background(Text)) },
        track={
            Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(alpha=.14f))) {
                Box(Modifier.fillMaxWidth(value).fillMaxHeight().clip(CircleShape).background(Lilac))
            }
        })
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(timeText((value*state.duration).toLong()/1000),fontSize=12.sp,color=Sub)
        Text(timeText(state.duration/1000),fontSize=12.sp,color=Sub)
    }
}

@Composable
private fun TransportControls(state: PlayState) {
    val play=LocalVM.current.play
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalAlignment=Alignment.CenterVertically) {
        SkipSeconds(false) { play.seek(play.position.value-15000) }
        RoundAction(R.drawable.ic_skip_back,"上一首",size=24) { play.skip(-1) }
        RoundAction(if (state.playing) R.drawable.ic_pause else R.drawable.ic_play,
            if (state.playing) "暂停" else "播放",diameter=72,size=32,bg=Lilac,color=Ink,action=play::toggle)
        RoundAction(R.drawable.ic_skip_forward,"下一首",size=24) { play.skip(1) }
        SkipSeconds(true) { play.seek(play.position.value+15000) }
    }
}

@Composable
private fun SkipSeconds(forward: Boolean, action: () -> Unit) {
    Box(Modifier.size(43.dp).clip(CircleShape).clickable(role=Role.Button,onClick=action)
        .clearAndSetSemantics {
            contentDescription=if (forward) "快进 15 秒" else "后退 15 秒"
            onClick { action(); true }
        },contentAlignment=Alignment.Center) {
        Glyph(if(forward) R.drawable.ic_rotate_cw else R.drawable.ic_rotate_ccw,28,Sub)
        Text("15",color=Text,fontSize=10.sp,fontWeight=FontWeight.Bold)
    }
}
