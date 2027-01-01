package app.zilli

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import app.zilli.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ZilliApp
        setContent {
            val s by app.prefs.settings.collectAsState()
            ZilliTheme(s.darkTheme) { Root(app) }
        }
    }
    override fun onStop() { super.onStop(); (application as ZilliApp).tracker.stop() }
}
