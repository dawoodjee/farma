package app.farma.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.farma.android.ui.FarmaApp
import app.farma.android.ui.FarmaTheme

class MainActivity : ComponentActivity() {
    private lateinit var store: FarmaStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        store = FarmaStore(applicationContext)
        store.start()
        setContent {
            FarmaTheme {
                FarmaApp(store)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized) store.onAppResume()
    }

    override fun onDestroy() {
        if (::store.isInitialized) store.close()
        super.onDestroy()
    }
}
