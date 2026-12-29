package ai.espalha.elook

import android.content.Intent
import android.content.pm.PackageManager
import ai.espalha.elook.bridge.ElookBridge
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

class MainActivity : FlutterActivity() {
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        ElookBridge.onActivityResult(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ElookBridge.onRequestPermissionsResult(requestCode, granted)
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        ElookBridge.attach(applicationContext)
        ElookBridge.register(flutterEngine.dartExecutor.binaryMessenger)
        ElookBridge.registerActivityLauncher { requestCode, intent ->
            @Suppress("DEPRECATION")
            startActivityForResult(intent, requestCode)
        }
        ElookBridge.registerPermissionLauncher { requestCode, permissions ->
            @Suppress("DEPRECATION")
            requestPermissions(permissions, requestCode)
        }
    }
}
