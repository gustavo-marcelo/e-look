package ai.espalha.elook.vpn

/// Configuração da interface TUN em modo DNS-only.
object VpnConfig {
    /// Endereço da interface virtual (rede /24 reservada, sem rota 0.0.0.0/0).
    const val VPN_ADDRESS = "10.0.0.1"
    const val VPN_PREFIX = 24

    /// Servidor DNS virtual anunciado ao sistema.
    const val DNS_SERVER = "10.0.0.53"

    const val MTU = 1500
    const val NOTIFICATION_ID = 202612
    const val CHANNEL_ID = "elook_vpn"
    const val ACTION_STOP = "ai.espalha.elook.action.STOP_VPN"
}
