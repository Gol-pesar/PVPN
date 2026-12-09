package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.StoredSettings
import com.example.data.VpnPrefsRepo
import com.example.model.AmirProtocolType
import com.example.model.AppColorTheme
import com.example.model.AppLang
import com.example.model.PerAppMode
import com.example.model.SubscriptionGroup
import com.example.model.ThemePref
import com.example.model.TunnelMode
import com.example.model.UpstreamProxyConfig
import com.example.model.UpstreamProxyType
import com.example.model.VpnProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("PNG", appName)
    assertEquals("PNG VPN", context.getString(R.string.qs_tile_label))
  }

  @Test
  fun `backup encode and decode preserves profiles subscriptions and all settings`() {
    val sub = SubscriptionGroup(
      id = "sub-1",
      name = "My Group",
      url = "https://example.com/sub.txt",
      lastUpdatedMs = 123456789L
    )
    val profile = VpnProfile(
      id = "prof-1",
      name = "Worker One",
      uuid = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
      workerHost = "demo.workers.dev",
      workerUrl = "wss://demo.workers.dev/",
      cleanIp = "104.16.132.229",
      useCleanIp = true,
      socksPort = 40444,
      protocol = AmirProtocolType.AMIR2,
      proxyIp = "proxy.example.com:443",
      subscriptionId = "sub-1"
    )
    val original = StoredSettings(
      profiles = listOf(profile),
      subscriptions = listOf(sub),
      activeProfileId = "prof-1",
      tunnelMode = TunnelMode.SOCKS5_ONLY,
      allowLan = true,
      bypassIran = true,
      autoReconnect = false,
      autoFailover = true,
      upstreamProxy = UpstreamProxyConfig(
        enabled = true,
        type = UpstreamProxyType.HTTP,
        host = "127.0.0.1",
        port = 8080,
        username = "u",
        password = "p"
      ),
      perAppMode = PerAppMode.BYPASS_SELECTED,
      perAppPackages = setOf("ir.mci.ecareapp", "com.digikala"),
      themePref = ThemePref.DARK,
      colorTheme = AppColorTheme.COBALT,
      lang = AppLang.EN
    )

    val encoded = VpnPrefsRepo.encodeBackup(original)
    val restoredRes = VpnPrefsRepo.decodeBackup(encoded)
    assertTrue("Expected backup decode to succeed: ${restoredRes.exceptionOrNull()}", restoredRes.isSuccess)
    val restored = restoredRes.getOrThrow()

    assertEquals(1, restored.profiles.size)
    assertEquals("prof-1", restored.profiles[0].id)
    assertEquals("104.16.132.229", restored.profiles[0].cleanIp)
    assertEquals("sub-1", restored.profiles[0].subscriptionId)
    assertEquals(1, restored.subscriptions.size)
    assertEquals("My Group", restored.subscriptions[0].name)
    assertEquals("prof-1", restored.activeProfileId)
    assertEquals(TunnelMode.SOCKS5_ONLY, restored.tunnelMode)
    assertTrue(restored.allowLan)
    assertTrue(restored.bypassIran)
    assertFalse(restored.autoReconnect)
    assertTrue(restored.autoFailover)
    assertTrue(restored.upstreamProxy.enabled)
    assertEquals(UpstreamProxyType.HTTP, restored.upstreamProxy.type)
    assertEquals(8080, restored.upstreamProxy.port)
    assertEquals(PerAppMode.BYPASS_SELECTED, restored.perAppMode)
    assertEquals(setOf("ir.mci.ecareapp", "com.digikala"), restored.perAppPackages)
    assertEquals(ThemePref.DARK, restored.themePref)
    assertEquals(AppColorTheme.COBALT, restored.colorTheme)
    assertEquals(AppLang.EN, restored.lang)

    assertTrue(VpnPrefsRepo.decodeBackup("not valid json").isFailure)
    assertTrue(VpnPrefsRepo.decodeBackup("{\"format\":\"wrong\"}").isFailure)
  }

  @Test
  fun `mainActivity launches and renders without crashing`() {
    val fa = com.example.ui.i18n.stringsFor(AppLang.FA)
    val en = com.example.ui.i18n.stringsFor(AppLang.EN)
    assertEquals("PalaNG", fa.brandTitle)
    assertEquals("PalaNG", en.brandTitle)
    assertTrue(fa.settingsBackupTitle.isNotBlank())
    assertTrue(en.settingsBackupTitle.isNotBlank())

    val controller = org.robolectric.Robolectric.buildActivity(MainActivity::class.java)
    val activity = controller.create().start().resume().get()
    assertTrue(activity != null)
    assertTrue(activity.window.decorView != null)
    controller.pause().stop().destroy()
  }

  @Test
  fun `backup encode and decode preserves custom local ports and AMIR4 protocol`() {
    val amir4Profile = VpnProfile(
      id = "p-amir4",
      name = "AMIR4 Main",
      uuid = "7890",
      workerHost = "amir4.sub.workers.dev",
      workerUrl = "wss://amir4.sub.workers.dev/",
      cleanIp = "172.67.70.244",
      useCleanIp = true,
      protocol = AmirProtocolType.AMIR4,
      proxyIp = "140.82.34.205"
    )
    val original = StoredSettings(
      profiles = listOf(amir4Profile),
      activeProfileId = amir4Profile.id,
      localSocksPort = 41446,
      localHttpPort = 41445
    )
    val json = VpnPrefsRepo.encodeBackup(original)
    val restored = VpnPrefsRepo.decodeBackup(json).getOrThrow()
    assertEquals(41446, restored.localSocksPort)
    assertEquals(41445, restored.localHttpPort)
    assertEquals(1, restored.profiles.size)
    assertEquals(AmirProtocolType.AMIR4, restored.profiles[0].protocol)
    assertEquals("7890", restored.profiles[0].uuid)
  }
}
