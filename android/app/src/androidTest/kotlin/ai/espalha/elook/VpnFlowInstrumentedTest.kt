package ai.espalha.elook

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/// Fluxo ponta a ponta no aparelho: ativa a proteção (aceitando os diálogos do
/// sistema), confirma a VPN ativa e para a proteção, verificando que a UI sai
/// de "Parando…" e não exibe erro.
@RunWith(AndroidJUnit4::class)
class VpnFlowInstrumentedTest {
    private lateinit var device: UiDevice
    private lateinit var context: Context

    @Before
    fun setUp() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        device = UiDevice.getInstance(instrumentation)
        context = ApplicationProvider.getApplicationContext()
        runCatching { device.wakeUp() }
        device.executeShellCommand("am start -n ai.espalha.elook/.MainActivity")
        assertTrue(
            "Tela inicial do e-look não apareceu",
            device.wait(Until.hasObject(By.text("e-look")), 15_000),
        )
    }

    @Test
    fun ativarEConsentirDepoisPararSemTravar() {
        // Garante estado inicial desligado (caso o teste rode com VPN ativa).
        if (device.hasObject(By.text("Parar proteção"))) {
            stopProtectionAndWait()
        }

        assertTrue(
            "Botão Ativar proteção não encontrado",
            device.wait(Until.hasObject(By.text("Ativar proteção")), 10_000),
        )
        device.findObject(By.text("Ativar proteção")).click()

        acceptSystemDialogsUntilActive()

        assertTrue(
            "Proteção não ficou ativa",
            device.wait(Until.hasObject(By.text("Parar proteção")), 20_000),
        )
        assertTrue("VPN não apareceu como rede ativa", isVpnActive())

        stopProtectionAndWait()

        assertFalse("VPN continuou ativa após parar", isVpnActive())
        assertFalse(
            "Mensagem de erro exibida",
            device.hasObject(By.textContains("PlatformException")) ||
                device.hasObject(By.textContains("Falha ao parar")),
        )
        // Garante que o botão voltou a permitir ativar a proteção.
        assertTrue(
            "Botão Ativar proteção não voltou",
            device.wait(Until.hasObject(By.text("Ativar proteção")), 5_000),
        )
    }

    private fun stopProtectionAndWait() {
        device.findObject(By.text("Parar proteção")).click()
        assertTrue(
            "Proteção não parou (botão preso em Parando…)",
            device.wait(Until.hasObject(By.text("Ativar proteção")), 15_000),
        )
    }

    private fun acceptSystemDialogsUntilActive() {
        val deadline = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < deadline) {
            if (device.hasObject(By.text("Parar proteção"))) return
            val allow = listOf(
                By.res("com.android.permissioncontroller", "permission_allow_button"),
                By.res("com.android.permissioncontroller", "permission_allow_foreground_only_button"),
                By.res("android", "button1"),
                By.textContains("Permitir"),
                By.textContains("Aceitar"),
                By.textContains("Concordo"),
                By.text("OK"),
            ).firstNotNullOfOrNull { selector -> device.findObject(selector) }
            if (allow != null) {
                allow.click()
                Thread.sleep(400)
            } else {
                Thread.sleep(250)
            }
        }
    }

    private fun isVpnActive(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(network)?.hasTransport(
            NetworkCapabilities.TRANSPORT_VPN,
        ) == true
    }
}
