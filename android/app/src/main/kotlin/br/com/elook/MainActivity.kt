package br.com.elook

import android.app.Activity
import android.content.Intent
import br.com.elook.bridge.ElookBridge
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

class MainActivity : FlutterActivity() {
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_VPN_PREPARE) {
            ElookBridge.onPrepareResult(resultCode == Activity.RESULT_OK)
        }
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        ElookBridge.register(flutterEngine.dartExecutor.binaryMessenger)
        ElookBridge.registerPrepareLauncher { intent ->
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_VPN_PREPARE)
        }
    }

    companion object {
        private const val REQUEST_VPN_PREPARE = 6101
    }
}
