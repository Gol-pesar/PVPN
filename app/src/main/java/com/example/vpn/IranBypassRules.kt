package com.example.vpn

import java.net.InetSocketAddress
import java.net.Socket

/**
 * Smart split-tunneling rules for Iranian domains, private/LAN addresses,
 * and automatic detection of Iranian banking & domestic Android apps.
 */
object IranBypassRules {

    private val IRANIAN_EXACT_OR_SUFFIX_DOMAINS = setOf(
        // E-commerce & classifieds
        "digikala.com",
        "digistyle.com",
        "digiclub.ir",
        "digipay.ir",
        "fidibo.com",
        "torob.com",
        "basalam.com",
        "emalls.ir",
        "technolife.ir",
        "banimode.com",
        "okala.com",
        "snapp.market",
        "snapp.cab",
        "snappbox.com",
        "snappexpress.com",
        "tapsi.cab",
        "alopeyk.com",
        "miare.ir",
        "sheypoor.com",
        "bama.ir",
        "mrbilit.com",
        "jabama.com",
        "jajiga.com",
        "otaghak.com",
        "flytoday.ir",
        // Banking, payments & fintech
        "blu.bank",
        "blubank.com",
        "behpardakht.com",
        "asanpardakht.net",
        "zarinpal.com",
        "ramzinex.com",
        "tsetmc.com",
        "emofid.com",
        "agah.com",
        // Domestic messengers & media
        "bale.ai",
        "eitaa.com",
        "igap.net",
        "gap.im",
        "aparat.com",
        "filimo.com",
        "telewebion.com",
        "tamasha.com",
        "varzesh3.com",
        "zoomit.ir",
        "digiato.com",
        "soft98.ir",
        "downloadha.com",
        "yasdl.com",
        // Maps, education, jobs, cloud
        "neshan.org",
        "quera.org",
        "maktabkhooneh.org",
        "faradars.org",
        "arvancloud.com",
        "parspack.com",
        "iranserver.com",
        "liara.run"
    )

    private val IRANIAN_APP_PACKAGE_PREFIXES = listOf(
        "ir.",
        "com.farsitel.bazaar",
        "com.digikala",
        "cab.snapp",
        "com.snapp",
        "taxi.tap30",
        "com.tapsi",
        "com.alopeyk",
        "com.miare",
        "com.tosan",
        "com.sadad",
        "com.behpardakht",
        "com.asanpardakht",
        "com.ap.",
        "com.bmi.",
        "com.mellat",
        "com.tejarat",
        "com.saman",
        "com.parsian",
        "com.pasargad",
        "com.saderat",
        "com.refah",
        "com.sepah",
        "com.ayandeh",
        "com.karafarin",
        "com.eghtesadnovin",
        "com.sina",
        "com.shahr",
        "com.dey",
        "com.gardeshgari",
        "com.postbank",
        "com.keshavarzi",
        "com.maskan",
        "com.resalat",
        "com.mehriran",
        "com.sb24",
        "net.blubank",
        "com.blubank",
        "com.wepod",
        "com.pat.hamrahcard",
        "com.bpm.",
        "com.fanap",
        "com.dotin",
        "com.isc.",
        "com.shaparak",
        "com.top.",
        "com.sekeh",
        "com.digipay",
        "com.bale",
        "com.rubika",
        "app.rbmain",
        "com.igap",
        "com.soroush",
        "com.gap.",
        "com.aparat",
        "com.filimo",
        "com.namava",
        "com.telewebion",
        "com.sheypoor",
        "org.rajman.neshan",
        "com.mci.",
        "com.irancell",
        "com.mtnirancell",
        "com.rightel",
        "com.torob",
        "com.basalam",
        "com.alibaba",
        "com.mrbilit",
        "com.jabama",
        "com.jajiga",
        "com.otaghak",
        "com.okala",
        "com.banimode",
        "com.fidibo",
        "com.taaghche",
        "com.myket",
        "com.varzesh3",
        "com.nobitex",
        "com.wallex",
        "com.bitpin",
        "com.ramzinex",
        "com.mofid",
        "com.agah",
        "com.azki",
        "com.bimebazar",
        "com.paziresh24",
        "com.doctoreto"
    )

    private val IRANIAN_APP_LABEL_KEYWORDS = listOf(
        "بانک",
        "همراه بانک",
        "همراه کارت",
        "بلو",
        "بلوبانک",
        "ویپاد",
        "آپ",
        "سکه",
        "تاپ",
        "شاپرک",
        "سجام",
        "بورس",
        "مفید",
        "نوبیتکس",
        "والکس",
        "بیت‌پین",
        "دیجی‌کالا",
        "دیجی کالا",
        "دیجی‌پی",
        "اسنپ",
        "تپسی",
        "دیوار",
        "شیپور",
        "ترب",
        "باسلام",
        "بله",
        "ایتا",
        "روبیکا",
        "آی‌گپ",
        "سروش",
        "نشان",
        "بلد",
        "بازار",
        "مایکت",
        "ایرانسل",
        "همراه من",
        "رایتل",
        "آپارات",
        "فیلیمو",
        "نماوا",
        "تلوبیون",
        "علی‌بابا",
        "مستر بلیط",
        "تخفیفان",
        "فیدیبو",
        "طاقچه",
        "ورزش۳",
        "بلوبانک",
        "blu bank",
        "blubank",
        "wepod",
        "snapp",
        "tapsi",
        "digikala",
        "divar",
        "bale",
        "eitaa",
        "rubika",
        "neshan",
        "balad",
        "myket",
        "cafebazaar",
        "irancell",
        "hamrah"
    )

    fun shouldBypassHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimEnd('.').lowercase()
        if (host.isEmpty()) return false

        // Localhost / LAN / private IPv4
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".lan")) return true
        if (isPrivateOrLocalIpv4(host)) return true

        // .ir ccTLD
        if (host == "ir" || host.endsWith(".ir")) return true

        // Known non-.ir Iranian domains & subdomains
        for (domain in IRANIAN_EXACT_OR_SUFFIX_DOMAINS) {
            if (host == domain || host.endsWith(".$domain")) return true
        }
        return false
    }

    fun isPrivateOrLocalIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val a = parts[0].toIntOrNull() ?: return false
        val b = parts[1].toIntOrNull() ?: return false
        val c = parts[2].toIntOrNull() ?: return false
        val d = parts[3].toIntOrNull() ?: return false
        if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
        return a == 10 ||
            a == 127 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) ||
            (a == 169 && b == 254)
    }

    fun isIranianApp(packageName: String, appLabel: String = ""): Boolean {
        val pkg = packageName.trim().lowercase()
        if (pkg.isEmpty()) return false
        if (IRANIAN_APP_PACKAGE_PREFIXES.any { pkg.startsWith(it) }) return true
        val lbl = appLabel.trim().lowercase()
        if (lbl.isNotEmpty() && IRANIAN_APP_LABEL_KEYWORDS.any { lbl.contains(it) }) return true
        return false
    }

    fun openDirectSocket(
        host: String,
        port: Int,
        socketProtector: (Socket) -> Boolean = { WorkerVpnService.protectSocket(it) },
        timeoutMs: Int = 5_000
    ): Socket {
        val sock = Socket()
        try {
            sock.tcpNoDelay = true
            sock.keepAlive = true
            socketProtector(sock)
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            return sock
        } catch (e: Exception) {
            runCatching { sock.close() }
            throw e
        }
    }
}
