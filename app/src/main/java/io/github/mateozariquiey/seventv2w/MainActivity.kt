package io.github.mateozariquiey.seventv2w

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.gif.AnimatedImageDecoder
import io.github.mateozariquiey.seventv2w.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Coil pinta las imágenes de la interfaz. Con este decodificador, los WebP animados se mueven.
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context).components { add(AnimatedImageDecoder.Factory()) }.build()
        }
        enableEdgeToEdge()
        setContent { App() }
    }
}
