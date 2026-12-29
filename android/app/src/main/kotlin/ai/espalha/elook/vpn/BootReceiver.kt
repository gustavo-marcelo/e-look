package ai.espalha.elook.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import ai.espalha.elook.data.Preferences

/// Reinicia a proteção após o boot somente se o usuário ativou a opção
/// (desligada por padrão) e o consentimento VPN já foi concedido.
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Preferences(context)
        if (!prefs.autoStartOnBoot) return
        if (VpnService.prepare(context) != null) return
        runCatching { ElookVpnService.start(context) }
    }
}
