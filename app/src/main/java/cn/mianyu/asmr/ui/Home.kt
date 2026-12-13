package cn.mianyu.asmr.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.mianyu.asmr.R
import cn.mianyu.asmr.SiteIssue
import cn.mianyu.asmr.data.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home() {
    val vm=LocalVM.current
    val feed=vm.feed
    val problem=vm.siteIssue
    val hideSamples=vm.adultSection && LocalSettings.current.hideSamples
    val category=vm.category
    val available=remember(vm.catalog,vm.unlocked,feed,hideSamples) {
        selectWorks(feed,vm.catalog.works,vm.unlocked).filtered(Category.ALL,hideSamples)
    }
    val items=remember(available,category,feed,vm.rotation,vm.order,vm.homeRevision) {
        val filtered=available.filtered(category,false)
        if (feed==Feed.FOR_YOU) {
            val ranks=vm.recommendations()
            selectWorks(feed,ranks.rank(filtered),vm.unlocked,vm.rotation)
        } else when(vm.order) {
            Order.POPULAR -> vm.recommendations().rank(filtered)
            Order.LATEST -> filtered.sortedByDescending { it.publishedAt }
            Order.LONGEST -> filtered.sortedByDescending { it.duration }
        }
    }
    val grid=rememberLazyGridState()
    val recommended=feed==Feed.FOR_YOU && items.isNotEmpty()
    val scope=rememberCoroutineScope()
    var source by remember { mutableStateOf(false) }
    var pulling by remember { mutableStateOf(false) }
    LaunchedEffect(vm.loading) { if (!vm.loading) pulling=false }
    LaunchedEffect(feed,category,vm.order,hideSamples) { grid.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        HomeHeader()
        FeedTabs { source=true }
        PullToRefreshBox(isRefreshing=vm.loading && pulling,onRefresh={ pulling=true; vm.refresh() },
            modifier=Modifier.fillMaxSize()) {
            val columns=when {
                windowWidthDp() >= 900 -> 4
                windowWidthDp() >= 600 -> 3
                else -> 2
            }
            LazyVerticalGrid(columns=GridCells.Fixed(columns),state=grid,
                contentPadding=PaddingValues(start=20.dp,end=20.dp,bottom=30.dp),
                horizontalArrangement=Arrangement.spacedBy(14.dp),
                modifier=Modifier.fillMaxSize()) {
                if (feed!=Feed.FOR_YOU && (available.isNotEmpty() || vm.currentCatalog.works.isNotEmpty())) {
                    item(key="topics",span={GridItemSpan(maxLineSpan)}) {
                        Column {
                            Section("ASMR 分类") {
                                if (vm.adultSection) SampleToggle()
                                else Text("共 ${available.size} 部",fontSize=13.sp,color=Sub)
                            }
                            CategoryFilters(available,category,{ vm.chooseCategory(it) },Modifier.padding(top=4.dp,bottom=13.dp))
                            HorizontalDivider(color=Line)
                            OrderControls()
                        }
                    }
                }
                if (recommended) {
                    item(key="feature",span={ GridItemSpan(maxLineSpan) }) {
                        key(items.first().id) {
                            Hero(items.take(4))
                        }
                    }
                    item(key="recommend",span={ GridItemSpan(maxLineSpan) }) {
                        Section("为你推荐",Modifier.padding(top=13.dp,bottom=7.dp)) {
                            SmallAction("换一批",R.drawable.ic_refresh_cw) {
                                vm.rotate()
                                scope.launch { grid.animateScrollToItem(0) }
                            }
                        }
                    }
                }
                if (!recommended && problem!=null) {
                    item(key="notice",span={GridItemSpan(maxLineSpan)}) {
                        Box(Modifier.fillMaxWidth().padding(bottom=14.dp)) {
                            SourceNotice(problem) { vm.refresh() }
                        }
                    }
                }
                if (items.isEmpty()) {
                    item(key="empty",span={GridItemSpan(maxLineSpan)}) {
                        if (vm.loading) Box(Modifier.fillMaxWidth().padding(42.dp),contentAlignment=Alignment.Center) { Spinner(30) }
                        else if (hideSamples && vm.currentCatalog.works.any { category.accepts(it) && it.sample }) {
                            Placeholder(R.drawable.ic_headphones,"已隐藏试听片段",
                                "当前筛选下只有试听内容。","显示试听") { vm.hideSamples(false) }
                        } else if (category!=Category.ALL) {
                            Placeholder(R.drawable.ic_headphones,"这个分类暂无作品",
                                "换个分类，或查看全部作品。","查看全部") { vm.chooseCategory(Category.ALL) }
                        } else Placeholder(R.drawable.ic_headphones,"暂时没有符合条件的 ASMR",
                            if (vm.adultSection) "只收录明确标有成人分级的 ASMR。试试下拉刷新或更换音源。"
                            else "请添加包含全年龄 ASMR 的音源。内置声景可在下载页离线收听。",
                            "管理音源") { vm.editSources() }
                    }
                }
                items(if (recommended) items.drop(1) else items,key={it.id}) { work ->
                    WorkCard(work)
                }
                item(key="footnote",span={GridItemSpan(maxLineSpan)}) {
                    Column(Modifier.fillMaxWidth().padding(top=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        if (recommended && problem!=null) {
                            SourceNotice(problem) { vm.refresh() }
                        }
                        if (items.isNotEmpty()) Text(if (vm.adultSection) "共 ${items.size} 部  ·  R18" else
                            "共 ${items.size} 部  ·  全年龄",
                            Modifier.padding(top=16.dp),color=Muted,fontSize=12.sp)
                    }
                }
            }
        }
    }

    if (source) Sheet(onDismiss={source=false}) {
        val settings=LocalSettings.current
        Column(Modifier.padding(horizontal=22.dp)) {
            Section("我的音库")
            Text(syncSummary(vm.currentCatalog,vm.adultSection,vm.unlocked),color=Text,fontSize=16.sp,lineHeight=24.sp)
            Text(sourceSummary(settings,vm.adultSection),Modifier.padding(top=6.dp),color=Sub,fontSize=13.sp,lineHeight=20.sp)
            if (vm.currentCatalog.staleSources>0) Text("${vm.currentCatalog.staleSources} 个来源未能更新，已保留可用缓存。",
                Modifier.padding(top=8.dp),color=Coral,fontSize=13.sp)
            vm.siteIssue?.let { Text(it.message,Modifier.padding(top=8.dp),color=Coral,fontSize=14.sp) }
            Row(Modifier.padding(top=21.dp,bottom=9.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Pill("管理音源",Modifier.weight(1f),R.drawable.ic_settings_2,primary=false) { source=false; vm.editSources() }
                Pill("立即同步",Modifier.weight(1f),R.drawable.ic_refresh_cw,enabled=!vm.loading) { source=false; vm.refresh() }
            }
        }
    }
}

@Composable
private fun HomeHeader() {
    val vm=LocalVM.current
    val remaining by vm.play.timeLeft.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().padding(start=18.dp,end=11.dp,top=7.dp,bottom=2.dp)
        .heightIn(min=53.dp),verticalAlignment=Alignment.CenterVertically) {
        Image(painterResource(R.drawable.brand),contentDescription=null,Modifier.size(39.dp))
        Spacer(Modifier.width(8.dp))
        Text("眠屿",color=Text,fontSize=28.sp,fontFamily=Brand,letterSpacing=1.sp)
        if (windowWidthDp()>=345 && LocalConfiguration.current.fontScale<=1.15f)
            Text("ASMR",Modifier.padding(start=8.dp,top=6.dp),fontSize=11.sp,fontWeight=FontWeight.Bold,
                letterSpacing=1.8.sp,color=Lilac)
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(CircleShape).background(Lilac.copy(alpha=.11f))
            .clickable(role=Role.Button) { vm.openSite() }.padding(horizontal=10.dp,vertical=9.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Glyph(if(vm.unlocked) R.drawable.ic_audio_lines else R.drawable.ic_lock_keyhole,14,Lilac,"HentaiASMR")
            if (windowWidthDp()>=348 && LocalConfiguration.current.fontScale<=1.15f) {
                Spacer(Modifier.width(5.dp))
                Text("站点",fontSize=13.sp,lineHeight=17.sp,color=Lilac)
            }
        }
        RoundAction(R.drawable.ic_search,"搜索",size=24) { vm.searchOpen=true }
        RoundAction(R.drawable.ic_moon_star,"睡眠定时",size=23,color=if(remaining!=0L) Lilac else Text) { vm.showTimer=true }
    }
}

@Composable
private fun FeedTabs(openSource: ()->Unit) {
    val vm=LocalVM.current
    Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            Feed.entries.forEachIndexed { index,feed ->
                val selected=vm.feed==feed
                if (index>0) Spacer(Modifier.width(24.dp))
                Column(Modifier.semantics { this.selected=selected }
                    .clickable(role=Role.Tab) { vm.changeFeed(feed) }.padding(top=7.dp,bottom=3.dp),
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    Row(Modifier.heightIn(min=29.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(feed.title,fontSize=if (selected) 21.sp else 17.sp,
                            color=if (selected) Text else Sub,fontWeight=if (selected) FontWeight.Bold else FontWeight.Medium)
                        if (feed==Feed.ADULT && !vm.unlocked) {
                            Spacer(Modifier.width(4.dp))
                            Glyph(R.drawable.ic_lock_keyhole,13,Muted,"已锁定")
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.size(22.dp,3.dp).clip(CircleShape).background(if (selected) Lilac else Color.Transparent))
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        val narrow=windowWidthDp()<370 || LocalConfiguration.current.fontScale>1.15
        Row(Modifier.clip(CircleShape).background(Lilac.copy(alpha=.085f)).clickable(role=Role.Button,onClick=openSource)
            .padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
            if (vm.loading) Spinner(14) else Glyph(if (vm.siteIssue!=null) R.drawable.ic_cloud_off else R.drawable.ic_globe,
                14,Lilac,if (narrow) "数据源" else null)
            if (!narrow) {
                Spacer(Modifier.width(5.dp))
                Text(when {
                    vm.loading -> "连接中"
                    vm.siteIssue!=null -> if(vm.currentCatalog.works.isEmpty()) "未连接" else "本机缓存"
                    vm.currentCatalog.staleSources>0 -> "部分同步"
                    vm.currentCatalog.checkedAt==0L -> "音源"
                    else -> "已同步"
                },color=Lilac,fontSize=11.sp,lineHeight=14.sp,maxLines=1)
            }
        }
    }
}

@Composable
private fun Hero(works: List<Work>) {
    val vm=LocalVM.current
    val pager=rememberPagerState(pageCount={works.size})
    val landscape=windowWidthDp() > 600
    val scale=LocalConfiguration.current.fontScale
    val big=scale>1.18f
    val ratio=when { landscape->2.5f; big->1.5f; else->1.86f }
    val minHeight=(36f+166f*scale.coerceIn(1f,1.75f)).dp
    val height=((windowWidthDp()-40).dp/ratio).coerceIn(minHeight,330.dp)
    Box(Modifier.fillMaxWidth().height(height)
        .clip(RoundedCornerShape(22.dp)).background(Raised)) {
        HorizontalPager(state=pager,modifier=Modifier.fillMaxSize()) { index ->
            val work=works[index]
            Box(Modifier.fillMaxSize().clickable { vm.inspect(work) }) {
                Artwork(work, Modifier.matchParentSize(),Alignment.Center)
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to Color(0xED0F0D22), .49f to Color(0xB40E0B21), .8f to Color(0x510E0D22), 1f to Color(0x250E0D22))))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Transparent, .65f to Color.Transparent, 1f to Color(0x89151229))))
                Column(Modifier.fillMaxHeight().fillMaxWidth(if (landscape) .59f else .78f)
                    .padding(start=20.dp,top=19.dp,bottom=19.dp),verticalArrangement=Arrangement.Center) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_sparkles,15,Color(0xFFDBCBFF))
                        Spacer(Modifier.width(6.dp))
                        val source=when {
                            work.builtIn -> "内置声景"
                            work.sample -> "试听片段"
                            else -> "全年龄"
                        }
                        Text("为你推荐 · $source",maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=12.sp,lineHeight=17.sp,fontWeight=FontWeight.SemiBold,letterSpacing=1.2.sp,
                            color=Color(0xFFE1D4FF))
                    }
                    Spacer(Modifier.height(9.dp))
                    val title=work.display()
                    Text(title,color=Color.White,fontSize=if (title.length<=8) 29.sp else 21.sp,
                        lineHeight=if (title.length<=8) 36.sp else 25.sp,fontWeight=FontWeight.Bold,
                        maxLines=if (title.length<=8 || big) 1 else 2,overflow=TextOverflow.Ellipsis)
                    Spacer(Modifier.height(5.dp))
                    Text(work.subtitle,color=Color(0xFFDED9EE),fontSize=13.sp,
                        maxLines=1,overflow=TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    Pill("立即播放",icon=R.drawable.ic_play,height=38) { vm.start(work) }
                }
            }
        }
        if (works.size>1) Row(Modifier.align(Alignment.BottomEnd).padding(end=18.dp,bottom=18.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            works.indices.forEach { i ->
                Box(Modifier.size(if (i==pager.currentPage) 17.dp else 5.dp,5.dp).clip(CircleShape)
                    .background(if (i==pager.currentPage) Color.White else Color.White.copy(alpha=.5f)))
            }
        }
    }
}

@Composable
private fun OrderControls() {
    val vm=LocalVM.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top=13.dp,bottom=15.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Order.entries.forEach { order ->
            val on=order==vm.order
            Text(order.title,Modifier.clip(CircleShape).background(if (on) Lilac.copy(alpha=.18f) else Raised)
                .semantics { selected=on }.clickable(role=Role.Tab) { vm.setOrderTo(order) }.padding(horizontal=14.dp,vertical=9.dp),
                fontSize=13.sp,fontWeight=FontWeight.Medium,color=if(on) Lilac else Sub)
        }
    }
}

@Composable
private fun WorkCard(work: Work) {
    val vm=LocalVM.current
    Column(Modifier.fillMaxWidth().padding(bottom=16.dp).clip(RoundedCornerShape(14.dp))
        .clickable { vm.inspect(work) }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.52f).clip(RoundedCornerShape(15.dp))) {
            Artwork(work, Modifier.matchParentSize())
            if (work.rating.restricted || work.builtIn || work.sample) Text(when {
                work.builtIn -> "内置"
                work.sample && work.rating.restricted -> "R18 · 试听"
                work.sample -> "试听"
                else -> "R18"
            },
                Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color(0xBF261A34)).padding(horizontal=6.dp,vertical=3.dp),
                fontSize=10.sp,color=if(work.builtIn) Mint else Color(0xFFFFD0DD))
            Row(Modifier.align(Alignment.BottomEnd).padding(7.dp).clip(RoundedCornerShape(7.dp))
                .background(Color(0xB8131120)).padding(horizontal=6.dp,vertical=3.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Glyph(R.drawable.ic_audio_lines,12,Color.White)
                Spacer(Modifier.width(4.dp))
                Text(if (work.duration>0) timeText(work.duration) else "ASMR",color=Color.White,fontSize=10.sp,lineHeight=13.sp,
                    fontWeight=FontWeight.Medium)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(work.display(),Modifier.weight(1f),color=Text,fontWeight=FontWeight.SemiBold,fontSize=16.sp,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            FavoriteButton(work,size=17,diameter=28)
        }
        Text(work.subtitle,fontSize=12.sp,lineHeight=17.sp,color=Sub,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
fun SourceNotice(issue: SiteIssue, reload: ()->Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Raised)
        .padding(start=14.dp,end=10.dp,top=7.dp,bottom=7.dp),verticalAlignment=Alignment.CenterVertically) {
        Glyph(R.drawable.ic_cloud_off,18,Sub)
        Spacer(Modifier.width(10.dp))
        Text(issue.message,Modifier.weight(1f),color=Sub,fontSize=13.sp,lineHeight=19.sp)
        RoundAction(R.drawable.ic_refresh_cw,"重新加载",size=17,diameter=36,color=Lilac,action=reload)
    }
}
