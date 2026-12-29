package br.com.elook

import br.com.elook.bridge.ElookBridge
import io.flutter.app.FlutterApplication

class ElookApplication : FlutterApplication() {
    override fun onCreate() {
        super.onCreate()
        ElookBridge.attach(applicationContext)
    }
}
