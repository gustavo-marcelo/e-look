package ai.espalha.elook.vpn

import android.content.Context
import android.provider.Settings

/// Detecta se o "DNS Privado" do sistema está no modo estrito (hostname),
/// que pode sobrepor o DNS anunciado pela VPN.
object PrivateDnsDetector {
    private const val PRIVATE_DNS_MODE = "private_dns_mode"
    private const val MODE_HOSTNAME = "2"

    fun isStrictMode(context: Context): Boolean = runCatching {
        Settings.Global.getString(context.contentResolver, PRIVATE_DNS_MODE) == MODE_HOSTNAME
    }.getOrDefault(false)
}
