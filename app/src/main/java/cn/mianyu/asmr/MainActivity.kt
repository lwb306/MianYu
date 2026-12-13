package cn.mianyu.asmr

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import cn.mianyu.asmr.ui.MianYu

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(0xFF181826.toInt()),
        )
        if (savedInstanceState == null) route(intent)
        setContent { MianYu(model) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        route(intent)
    }

    private fun route(intent: Intent) {
        if (intent.action==Intent.ACTION_SEND && intent.type=="text/plain") {
            model.sharedText(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
            return
        }
        if (intent.getBooleanExtra("open_downloads",false)) model.navigate(Tab.DOWNLOADS)
        if (intent.getBooleanExtra("open_player",false) && model.play.state.value.item != null) model.showPlayer = true
    }

    override fun onResume() {
        super.onResume()
        model.checkOnResume()
    }

    override fun onStop() {
        model.play.save()
        super.onStop()
    }
}
