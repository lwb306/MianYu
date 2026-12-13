package cn.mianyu.asmr.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.*
import kotlin.random.Random

private data class Sky(val zenith: Color, val glow: Color, val horizon: Color)
private val skies = listOf(
    Sky(Color(0xff322b65), Color(0xff9f74cf), Color(0xffffbea7)),
    Sky(Color(0xff102e5b), Color(0xff387fba), Color(0xff84ded3)),
    Sky(Color(0xff312046), Color(0xff975989), Color(0xffffb292)),
    Sky(Color(0xff143352), Color(0xff3a8e99), Color(0xffc7ebc3)),
    Sky(Color(0xff272351), Color(0xff6269c3), Color(0xfff6addf))
)

/** A deterministic landscape for absent or hidden art. Never reuse another work's cover. */
@Composable
fun AlbumBackdrop(id: String, modifier: Modifier) {
    Box(modifier.drawWithCache {
        val seed=id.hashCode() and Int.MAX_VALUE
        val random=Random(seed)
        val sky=skies[seed%skies.size]
        val w=size.width
        val h=size.height
        val unit=size.minDimension.coerceAtLeast(1f)
        val moon=Offset(w*(.64f+random.nextFloat()*.16f),h*(.27f+random.nextFloat()*.13f))
        val radius=unit*.102f
        val dawn=Brush.verticalGradient(0f to sky.zenith, .48f to sky.glow,.72f to sky.horizon,1f to sky.zenith)
        val light=Brush.radialGradient(listOf(Color(0x8ffff7db),Color.Transparent),moon,radius*3.8f)
        val stars=List(48) { Offset(w*random.nextFloat(),h*random.nextFloat()*.52f) }
        val ridges=List(4) { layer ->
            val phase=random.nextFloat()*6f
            val path=Path().apply {
                moveTo(0f,h)
                for (i in 0..120) {
                    val t=i/120f
                    val height=.55f+.096f*layer + .077f*sin(5*t+phase) + .026f*sin(14*t+phase) +
                        .012f*cos(31*t+phase) + .014f*random.nextFloat()
                    lineTo(w*t,h*height)
                }
                lineTo(w,h)
                close()
            }
            val base=Color(0xff141831)
            path to Brush.verticalGradient(listOf(sky.zenith.copy(alpha=.64f+.1f*layer),base),
                startY=h*(.45f+.1f*layer),endY=h)
        }
        onDrawBehind {
            drawRect(dawn)
            stars.forEachIndexed { index,point ->
                drawCircle(Color.White.copy(alpha=if(index%5==0) .78f else .42f),
                    maxOf(.65f,unit*(if(index%5==0) .006f else .003f)),point)
            }
            drawCircle(light,radius*3.8f,moon)
            drawCircle(Color(0xfffff5dc),radius,moon)
            drawCircle(Color(0x50fff5dc),radius*1.21f,moon,style=Stroke(maxOf(.7f,unit*.003f)))
            ridges.forEach { (path,fill) -> drawPath(path,fill) }
        }
    })
}
