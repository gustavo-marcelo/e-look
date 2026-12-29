package ai.espalha.elook

import android.app.Application
import ai.espalha.elook.bridge.ElookBridge

class ElookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ElookBridge.attach(applicationContext)
    }
}
