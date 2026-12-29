package br.com.elook

import android.app.Application
import br.com.elook.bridge.ElookBridge

class ElookApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ElookBridge.attach(applicationContext)
    }
}
