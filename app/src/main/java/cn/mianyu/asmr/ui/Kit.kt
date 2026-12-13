package cn.mianyu.asmr.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import cn.mianyu.asmr.MainViewModel
import cn.mianyu.asmr.R
import cn.mianyu.asmr.data.*
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

@Composable
fun windowWidthDp(): Float = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp().value }

val Night = Color(0xFF11111D)
val Surface = Color(0xFF1C1C2C)
val Raised = Color(0xFF28283B)
val Lilac = Color(0xFFC2B2FF)
val Text = Color(0xFFF4F2FC)
val Sub = Color(0xFFAAA9BD)
val Muted = Color(0xFF8D8DA6)
val Coral = Color(0xFFFFABBE)
val Mint = Color(0xFF98E0D4)
val Ink = Color(0xFF27213D)
val Line = Color.White.copy(alpha=.075f)
val Brand = FontFamily(Font(R.font.brand))
val Scheme = darkColorScheme(
    primary=Lilac, onPrimary=Ink, primaryContainer=Raised, onPrimaryContainer=Text,
    secondary=Mint, onSecondary=Ink, background=Night, surface=Surface, onSurface=Text,
    onBackground=Text, surfaceVariant=Raised, onSurfaceVariant=Sub, outline=Muted,
    error=Coral
)

val LocalVM = staticCompositionLocalOf<MainViewModel> { error("No view model") }
val LocalExport = staticCompositionLocalOf<(Work,Int)->Unit> { { _,_ -> } }
val LocalEnqueue = staticCompositionLocalOf<(Work,List<Int>)->Unit> { { _,_ -> } }
val LocalSettings = staticCompositionLocalOf { Settings() }

@Composable
fun Glyph(@DrawableRes icon: Int, size: Int = 22, color: Color = Text, description: String? = null, modifier: Modifier = Modifier) {
    Icon(painterResource(icon),description,modifier.size(size.dp),tint=color)
}

@Composable
fun RoundAction(
    @DrawableRes icon: Int, label: String, modifier: Modifier = Modifier,
    color: Color = Text, bg: Color = Color.Transparent, diameter: Int = 44, size: Int = 23,
    action: () -> Unit
) {
    Box(modifier.size(diameter.dp).clip(CircleShape).background(bg)
        .clickable(role=Role.Button,onClick=action),contentAlignment=Alignment.Center) {
        Glyph(icon,size,color,label)
    }
}

@Composable
fun Pill(
    title: String, modifier: Modifier = Modifier, icon: Int? = null,
    primary: Boolean = true, height: Int = 44, enabled: Boolean = true,
    action: () -> Unit
) {
    val color = when { !enabled -> Muted; primary -> Ink; else -> Lilac }
    Row(modifier.heightIn(min=height.dp).clip(CircleShape)
        .background(if (primary && enabled) Lilac else Raised)
        .clickable(enabled=enabled,role=Role.Button,onClick=action)
        .padding(horizontal=16.dp,vertical=6.dp),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
        if (icon != null) {
            Glyph(icon,17,color)
            Spacer(Modifier.width(7.dp))
        }
        Text(title,color=color,fontSize=14.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
fun SmallAction(text: String, icon: Int? = null, color: Color = Sub, action: () -> Unit) {
    Row(Modifier.heightIn(min=40.dp).clip(CircleShape).clickable(role=Role.Button,onClick=action)
        .padding(horizontal=4.dp), verticalAlignment=Alignment.CenterVertically) {
        if (icon != null) {
            Glyph(icon,15,color)
            Spacer(Modifier.width(5.dp))
        }
        Text(text,fontSize=13.sp,color=color,fontWeight=FontWeight.Medium,maxLines=1)
    }
}

@Composable
fun TopBar(title: String, back: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start=if (back==null) 20.dp else 8.dp,end=12.dp)
        .heightIn(min=64.dp), verticalAlignment=Alignment.CenterVertically) {
        if (back != null) RoundAction(R.drawable.ic_arrow_left,"返回",action=back)
        Text(title,Modifier.weight(1f),fontSize=if (back==null) 26.sp else 20.sp,fontWeight=FontWeight.Bold,
            color=Text,maxLines=1,overflow=TextOverflow.Ellipsis)
        trailing()
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontSize=20.sp,fontWeight=FontWeight.Bold,color=Text)
        trailing()
    }
}

@Composable
fun ChipText(title: String, color: Color = Lilac) {
    Text(title,Modifier.clip(RoundedCornerShape(7.dp)).background(color.copy(alpha=.105f))
        .padding(horizontal=9.dp,vertical=5.dp),color=color,fontSize=12.sp,
        maxLines=1,overflow=TextOverflow.Ellipsis)
}

@Composable
fun Segments(names: List<String>, index: Int, onSelect: (Int)->Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=6.dp).clip(RoundedCornerShape(14.dp))
        .background(Surface).padding(4.dp)) {
        names.forEachIndexed { i,name ->
            val selected = index==i
            Box(Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                .background(if (selected) Lilac.copy(alpha=.16f) else Color.Transparent)
                .semantics { this.selected=selected }
                .clickable(role=Role.Tab) { onSelect(i) }.heightIn(min=38.dp),
                contentAlignment=Alignment.Center) {
                Text(name,fontWeight=FontWeight.SemiBold,color=if (selected) Lilac else Sub,fontSize=14.sp)
            }
        }
    }
}

@Composable
fun Placeholder(icon: Int, title: String, description: String, actionLabel: String? = null, action: ()->Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical=48.dp,horizontal=28.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).clip(CircleShape).background(Lilac.copy(alpha=.10f)),contentAlignment=Alignment.Center) {
            Glyph(icon,33,Lilac)
        }
        Spacer(Modifier.height(22.dp))
        Text(title,color=Text,fontSize=18.sp,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
        Spacer(Modifier.height(9.dp))
        Text(description,color=Sub,fontSize=14.sp,textAlign=TextAlign.Center,lineHeight=22.sp)
        if (actionLabel!=null) {
            Spacer(Modifier.height(22.dp))
            Pill(actionLabel,primary=false,action=action)
        }
    }
}

private object Illustrations {
    private val bitmaps = ConcurrentHashMap<Int,Bitmap>()
    private val lock = Any()
    private var sheet: Bitmap? = null
    fun get(index: Int) = bitmaps[index]
    fun load(context: Context, index: Int): Bitmap = synchronized(lock) {
        bitmaps[index]?.let { return@synchronized it }
        val image=sheet ?: context.assets.open("soundscapes.png").use { BitmapFactory.decodeStream(it) }.also { sheet=it }
        val w=image.width/2
        val h=image.height/3
        Bitmap.createBitmap(image,(index%2)*w+2,(index/2)*h+3,w-4,h-5).also {
            bitmaps[index]=it
            if (bitmaps.size==6) sheet=null
        }
    }
}

@Composable
fun Artwork(work: Work, modifier: Modifier, alignment: Alignment = Alignment.Center) {
    Box(modifier.background(Brush.linearGradient(listOf(Raised,Surface)))) {
        if (work.builtIn) {
            val app=LocalContext.current.applicationContext
            val i=work.artwork
            val cover by key(i) {
                produceState(initialValue=Illustrations.get(i)) {
                    if (value==null) value=withContext(Dispatchers.IO) { Illustrations.load(app,i) }
                }
            }
            cover?.let {
                Image(bitmap=it.asImageBitmap(),contentDescription=null,modifier=Modifier.matchParentSize(),
                    contentScale=ContentScale.Crop,alignment=alignment)
            }
        } else {
            val hidden=work.rating.restricted && LocalSettings.current.hideRestrictedArt
            AlbumBackdrop(work.id,Modifier.matchParentSize())
            if (hidden) {
                Box(Modifier.align(Alignment.TopEnd).padding(7.dp).clip(CircleShape)
                    .background(Color(0x70201B30)).padding(5.dp)) {
                    Glyph(R.drawable.ic_eye_off,13,Text,"已隐藏封面")
                }
            } else if (work.online && work.cover.isNotBlank()) key(work.cover) {
                AsyncImage(model=work.cover,contentDescription=null,modifier=Modifier.matchParentSize(),
                    contentScale=ContentScale.Crop,alignment=alignment)
            }
        }
    }
}

@Composable
fun FavoriteButton(work: Work, size: Int = 21, diameter: Int = 40, bg: Color = Color.Transparent) {
    val vm=LocalVM.current
    val favorites by vm.library.favorites.collectAsState()
    val liked=favorites.any { it.id==work.id }
    RoundAction(if (liked) R.drawable.ic_heart_fill else R.drawable.ic_heart,
        if (liked) "取消收藏" else "收藏作品", color=if (liked) Coral else Sub, bg=bg,
        size=size,diameter=diameter) { vm.toggleFavorite(work) }
}

@Composable
fun WorkLine(work: Work, detail: String = work.subtitle, onClick: (() -> Unit)? = null,
             trailing: @Composable RowScope.()->Unit = {}) {
    val vm = LocalVM.current
    Row(Modifier.fillMaxWidth().clickable { if (onClick != null) onClick() else vm.inspect(work) }
        .padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        Artwork(work,Modifier.size(66.dp,58.dp).clip(RoundedCornerShape(12.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(work.display(),color=Text,fontSize=16.sp,fontWeight=FontWeight.SemiBold,
                maxLines=1,overflow=TextOverflow.Ellipsis)
            Spacer(Modifier.height(5.dp))
            Text(if(work.fromHentai) work.rating.label+" · "+detail else detail,
                color=Sub,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(7.dp))
        trailing()
    }
}

@Composable
fun Spinner(diameter: Int = 20, color: Color = Lilac) {
    CircularProgressIndicator(Modifier.size(diameter.dp),color=color,strokeWidth=2.dp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: ()->Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest=onDismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true),
        containerColor=Surface,scrimColor=Color.Black.copy(alpha=.64f),
        dragHandle={ BottomSheetDefaults.DragHandle(color=Muted.copy(alpha=.46f)) },
        shape=RoundedCornerShape(topStart=28.dp,topEnd=28.dp)) {
        content()
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
fun SimpleRow(icon: Int, title: String, caption: String? = null, onClick: (() -> Unit)? = null,
              trailing: @Composable RowScope.()->Unit = { if (onClick != null) Glyph(R.drawable.ic_chevron_right,17,Muted) }) {
    Row(Modifier.fillMaxWidth().then(if (onClick!=null) Modifier.clickable(onClick=onClick) else Modifier)
        .padding(horizontal=20.dp,vertical=11.dp).heightIn(min=36.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Glyph(icon,21,Lilac)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title,fontSize=15.sp,fontWeight=FontWeight.Medium,color=Text)
            if (!caption.isNullOrEmpty()) Text(caption,Modifier.padding(top=3.dp),fontSize=12.sp,
                lineHeight=18.sp,color=Sub)
        }
        Spacer(Modifier.width(6.dp))
        trailing()
    }
}

@Composable
fun Confirm(title: String, text: String, accept: String, cancel: String = "取消",
            onCancel: ()->Unit, onAccept: ()->Unit) {
    AlertDialog(onDismissRequest=onCancel, containerColor=Raised, titleContentColor=Text,
        textContentColor=Sub, title={Text(title,fontSize=20.sp,fontWeight=FontWeight.Bold)},
        text={ Text(text,fontSize=15.sp,lineHeight=24.sp) },
        confirmButton={ TextButton(onClick=onAccept) { Text(accept,color=Lilac,fontWeight=FontWeight.Bold) } },
        dismissButton={ TextButton(onClick=onCancel) { Text(cancel,color=Sub) } })
}
