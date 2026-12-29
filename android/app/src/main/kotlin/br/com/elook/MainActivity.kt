package br.com.elook

import android.content.Intent
import br.com.elook.bridge.ElookBridge
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

class MainActivity : FlutterActivity() {
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        ElookBridge.onActivityResult(requestCode, resultCode)
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        ElookBridge.register(flutterEngine.dartExecutor.binaryMessenger)
        ElookBridge.registerActivityLauncher { requestCode, intent ->
            @Suppress("DEPRECATION")
            startActivityForResult(intent, requestCode)
        }
    }
}
