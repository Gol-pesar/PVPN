<div align="center">

<p align="center">
  <img src="app/src/main/res/drawable/ic_palang_logo_fg.png" alt="PalaNG Logo" width="136" />
</p>

# ⚡ PalaNG (PVPN)

### کلاینت امن، سریع و هوشمند اندروید برای پروتکل‌های **AMIR**، **AMIR2** و **AMIR2.1**
### Fast, Secure & Smart Android VPN Client for **AMIR**, **AMIR2** & **AMIR2.1**

<p align="center">
  <a href="#-نسخه-فارسی-persian">
    <img src="https://img.shields.io/badge/🏳️_راهنمای_فارسی-F59E0B?style=for-the-badge&logoColor=white" alt="Persian Guide" />
  </a>
  <a href="#-english-version">
    <img src="https://img.shields.io/badge/🇬🇧_English_Guide-2563EB?style=for-the-badge&logoColor=white" alt="English Guide" />
  </a>
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=com.golpesar.pvpn">
    <img src="https://img.shields.io/badge/Google_Play-Install_App-34A853?style=for-the-badge&logo=google-play&logoColor=white" alt="Get it on Google Play" />
  </a>
  <a href="https://github.com/Gol-pesar/PVPN/releases">
    <img src="https://img.shields.io/badge/GitHub_Releases-Download_APK-181717?style=for-the-badge&logo=github&logoColor=white" alt="Download APK" />
  </a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Android-7.0%2B_(API_24)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin Jetpack Compose" />
  <img src="https://img.shields.io/badge/Core-Native_Rust_+_BoringSSL-DEA584?style=flat-square&logo=rust&logoColor=black" alt="Rust Core" />
  <img src="https://img.shields.io/badge/Cloudflare_Workers-Azure_Placement-F38020?style=flat-square&logo=cloudflare&logoColor=white" alt="Cloudflare Workers" />
  <img src="https://img.shields.io/badge/Protocols-AMIR_%7C_AMIR2_%7C_AMIR2.1-0EA5E9?style=flat-square" alt="Protocols" />
</p>

---

</div>

<a id="-نسخه-فارسی-persian"></a>

<div dir="rtl">

# 🏳️ معرفی و راهنمای کامل فارسی

**PalaNG (PVPN)** یک اپلیکیشن مدرن و پرسرعت اندروید (طراحی‌شده با **Jetpack Compose / Material 3** و هسته ترکیبی **Native Rust + BoringSSL**) است که برای اتصال پایدار، کم‌تأخیر و رمزنگاری‌شده روی پروتکل‌های اختصاصی **AMIR**، **AMIR2** و **AMIR2.1** (بر بستر Cloudflare Workers) ساخته شده است.

> 💡 **ویژگی منحصربه‌فرد:** بدون نیاز به کامپیوتر، ترمینال یا کدنویسی، می‌توانید همین داخل خود برنامه تنها با چند کلیک **ورکر اختصاصی و رایگان کلودفلر** خودتان را با مکان **Microsoft Azure** (۵۵ منطقه جهان) بسازید و بلافاصله متصل شوید!

---

## 📥 دانلود و نصب

| روش نصب | لینک مستقیم | توضیح |
| :--- | :--- | :--- |
| 🟢 **گوگل پلی (پیشنهادی)** | [نصب از Google Play](https://play.google.com/store/apps/details?id=com.golpesar.pvpn) | دریافت نسخه رسمی و به‌روزرسانی خودکار |
| 📦 **گیت‌هاب (فایل APK)** | [دانلود از GitHub Releases](https://github.com/Gol-pesar/PVPN/releases) | دانلود مستقیم فایل نصبی برای اندروید ۷ به بالا |

---

## ✨ امکانات کلیدی نرم‌افزار

<table>
  <tr>
    <td width="50%">
      <strong>🚀 پشتیبانی کامل از ۳ نسل پروتکل</strong><br/>
      پشتیبانی بومی از <code>AMIR</code>، <code>AMIR2</code> و <code>AMIR2.1</code> با WebSocket Pool پیش‌گرم‌شده برای باز شدن آنی صفحات و استریم روان.
    </td>
    <td width="50%">
      <strong>☁️ ساخت و دیپلوی خودکار ورکر در برنامه</strong><br/>
      ساخت سرور اختصاصی روی کلودفلر با انتخاب ۵۵ لوکیشن <strong>Microsoft Azure</strong>، تزریق خودکار رمز/UUID و تنظیم NAT64 ورکر (در AMIR2.1).
    </td>
  </tr>
  <tr>
    <td width="50%">
      <strong>🌐 انتخابگر کشور و Proxy IP (AMIR2 / 2.1)</strong><br/>
      دریافت هوشمند آی‌پی‌ها از DoH، دسته‌بندی خودکار بر اساس کشور و تست پینگ TCP پورت ۴۴۳ برای انتخاب سریع‌ترین آی‌پی پروکسی.
    </td>
    <td width="50%">
      <strong>⚡ اسکنر داخلی آی‌پی تمیز (Clean IP)</strong><br/>
      اسکن و تست تأخیر واقعی TLS روی رنج‌های کلودفلر متناسب با اپراتور شما و اعمال روی کانفیگ فعال یا کل کانفیگ‌ها با یک لمس.
    </td>
  </tr>
  <tr>
    <td width="50%">
      <strong>📊 تست تأخیر واقعی و اتصال به سریع‌ترین</strong><br/>
      اندازه‌گیری تأخیر واقعی عبور ترافیک HTTPS (<code>gstatic/generate_204</code>)، مرتب‌سازی خودکار، حذف کانفیگ‌های ازکارافتاده و اتصال به سریع‌ترین کانفیگ.
    </td>
    <td width="50%">
      <strong>🗺️ نمایش دوگانه موقعیت اتصال (GeoIP)</strong><br/>
      نمایش هم‌زمان کشور و آی‌پی خروجی اصلی به همراه <strong>Cloudflare Trace</strong> (مرکز داده Colo) با قابلیت کش هوشمند.
    </td>
  </tr>
  <tr>
    <td width="50%">
      <strong>🏳️ بایپس هوشمند سایت‌ها و اپ‌های داخلی</strong><br/>
      عبور مستقیم دامنه‌های <code>.ir</code> و سرویس‌های داخلی، به همراه <strong>پروکسی هوشمند برنامه‌ها (Per-App)</strong> و انتخاب خودکار اپ‌های بانکی و داخلی.
    </td>
    <td width="50%">
      <strong>🔌 پروکسی محلی، اشتراک LAN و بالادست</strong><br/>
      خروجی هم‌زمان <code>SOCKS5 :40446</code> و <code>HTTP :40445</code>، اتصال تک‌کلیکی پروکسی تلگرام، اشتراک‌گذاری روی Wi-Fi/Hotspot و پشتیبانی از <strong>Upstream Proxy</strong> (مشابه سایفون).
    </td>
  </tr>
  <tr>
    <td width="50%">
      <strong>🛡️ پایداری بالا و مدیریت حرفه‌ای</strong><br/>
      اتصال مجدد خودکار هنگام تغییر Wi-Fi/دیتا، جابه‌جایی خودکار در صورت قطعی (Failover)، دسته‌بندی اشتراک‌ها (Subscription)، کد QR و بکاپ/بازیابی JSON.
    </td>
    <td width="50%">
      <strong>🎨 طراحی مدرن Material 3</strong><br/>
      پشتیبانی کامل از زبان فارسی (RTL) و انگلیسی (LTR)، حالت روشن/تاریک/سیستم و ۵ تم رنگی اختصاصی.
    </td>
  </tr>
</table>

---

## 🔀 مقایسه پروتکل‌ها و لینک ورکرهای رسمی

| پروتکل | فرمت لینک | احراز هویت | ویژگی اصلی | لینک ورکر رسمی |
| :--- | :--- | :--- | :--- | :--- |
| **AMIR (v1)** | `amir://...` | `UUID` | سبک، پایدار و مناسب استفاده عمومی با Clean IP | [AmirProtocol/worker.js](https://github.com/Gol-pesar/AmirProtocol/blob/main/worker.js) |
| **AMIR2** | `amir2://...` | کلید رمز (`Secret`) | پروتکل نسل ۲ با انتخاب **کشور و Proxy IP** و تأخیر کمتر | [AMIR2/worker.js](https://github.com/Gol-pesar/AMIR2/blob/main/worker.js) |
| **AMIR2.1** | `amir2.1://...` | کلید رمز (`Secret`) | ورکر اختصاصی با **NAT64 (`/96`) سمت ورکر** (انتخاب پیشوند در زمان ثبت‌نام برای بیشترین سازگاری و بدون اختلال در کلاینت) | [AMIR2.1/worker.js](https://github.com/Gol-pesar/AMIR2.1/blob/main/worker.js) |

---

## ☁️ آموزش ساخت سرور رایگان کلودفلر (بخش ثبت‌نام)

اگر هنوز کانفیگ ندارید، می‌توانید در کمتر از ۲ دقیقه سرور شخصی خودتان را بسازید:

1. وارد تب **ثبت‌نام (Signup)** در نوار پایین برنامه شوید.
   > ⚠️ **توصیه مهم:** بهتر است برای ساخت ورکر از یک اکانت **جدید کلودفلر** استفاده کنید.
2. **مرحله ۱ — ساخت API Token:**
   - دکمه **«ورود و ساخت Token درون برنامه»** (یا «باز کردن در مرورگر») را لمس کنید.
   - وارد اکانت Cloudflare شوید؛ صفحه ساخت توکن `PalaNG-Deployer-Token` به‌صورت خودکار با تمام دسترسی‌های لازم باز می‌شود.
   - دکمه ساخت توکن را بزنید، توکن را **Copy** کنید و سپس دکمه **«توکن را کپی کردم • ادامه»** را لمس کنید.
3. **مرحله ۲ — تایید Token:**
   - توکن را در کادر مربوطه پیست کنید و روی **«تایید Token و اتصال»** بزنید تا Account ID شما شناسایی شود.
4. **مرحله ۳ — تنظیمات ورکر و دیپلوی:**
   - پروتکل دلخواه را انتخاب کنید:
     - **`AMIR2.1 (NAT64)`** *(پیشنهادی)*: رمز دلخواه (مثلاً یک عدد چندرقمی)، آی‌پی پروکسی و **پیشوند NAT64 ورکر (`/96`)** (هلند `2a02:898:146:64::`، آمریکا ۱ `2602:fc59:b0:64::`، آمریکا ۲ `2602:fc59:11:64::`، پیش‌فرض ورکر یا دستی) را انتخاب کنید. این پیشوند فقط داخل خود ورکر تنظیم می‌شود.
     - **`AMIR2 (رمز)`**: رمز دلخواه و Proxy IP را تعیین کنید.
     - **`AMIR1 (UUID)`**: UUID به‌صورت خودکار ساخته می‌شود (یا می‌توانید دستی وارد کنید).
   - **نام ورکر** و **مکان Microsoft Azure** (مثلاً آلمان غربی مرکزی - فرانکفورت) را انتخاب کنید.
   - دکمه **«ساخت و دیپلوی ورکر + Key و QR»** را بزنید.
5. پس از چند ثانیه ورکر شما ساخته می‌شود، لینک کانفیگ و کد QR نمایش داده می‌شود و به‌طور **خودکار در یک دسته‌بندی (Subscription) جدید** ذخیره و آماده اتصال می‌شود!

---

## 🔗 نحوه افزودن کانفیگ و اتصال

### ۱. افزودن کانفیگ در تب «کانفیگ‌ها»
می‌توانید از هر یک از روش‌های زیر کانفیگ اضافه کنید:
- 📋 **ایمپورت کلیپ‌بورد:** لینک `amir://`، `amir2://` یا `amir2.1://` (یا چند لینک هم‌زمان) را کپی کرده و دکمه ایمپورت را بزنید.
- 📷 **اسکن کد QR:** اسکن مستقیم با دوربین یا انتخاب تصویر QR از گالری گوشی.
- ➕ **افزودن دستی:** انتخاب نوع پروتکل (`AMIR` / `AMIR2` / `AMIR2.1`) و وارد کردن آدرس ورکر و رمز/UUID.
- 📂 **اشتراک (Subscription):** ساخت دسته‌بندی جدید (دستی یا با لینک HTTPS) و بروزرسانی خودکار کانفیگ‌ها.

### ۲. اتصال در تب «اتصال (Home)»
1. کانفیگ مورد نظر را از تب **کانفیگ‌ها** انتخاب کنید (یا دکمه **«اتصال به سریع‌ترین»** را بزنید).
2. در صفحه اصلی روی دکمه بزرگ **اتصال** لمس کنید و در اولین بار مجوز VPN اندروید را تایید نمایید.
3. پس از سبز شدن وضعیت (**متصل و ایمن**):
   - با لمس دکمه **تست تأخیر** می‌توانید پینگ واقعی اتصال را ببینید.
   - با لمس آیکون کره زمین 🌐 می‌توانید موقعیت مکانی و سرور Cloudflare Trace را بررسی کنید.
   - برای تلگرام می‌توانید روی **«اتصال مستقیم پروکسی تلگرام»** بزنید تا پروکسی محلی `127.0.0.1:40446` مستقیم در تلگرام ست شود.

---

## ⚙️ راهنمای بخش‌های تنظیمات (Settings)

| بخش | کاربرد |
| :--- | :--- |
| **حالت اتصال (Tunnel Mode)** | انتخاب بین **VPN کامل سیستم + SOCKS5** یا **فقط پروکسی محلی SOCKS5** (مناسب زمانی که فقط برای تلگرام یا مرورگر پروکسی می‌خواهید). |
| **اشتراک شبکه محلی (Allow LAN)** | باز کردن پورت‌های محلی روی `0.0.0.0` (پورت **HTTP: `40445`** و **SOCKS5: `40446`**) برای اشتراک اینترنت فیلترشکن گوشی با لپ‌تاپ یا گوشی‌های دیگر روی Wi-Fi / Hotspot. |
| **پروکسی بالادست (Upstream Proxy)** | مشابه سایفون؛ عبور ترافیک PalaNG از طریق یک پروکسی HTTP یا SOCKS5 دیگر (با پشتیبانی از نام کاربری و رمز عبور). |
| **بایپس دامنه‌های داخلی (`.ir`)** | باز شدن مستقیم سایت‌ها، درگاه‌های بانکی و سرویس‌های داخلی بدون عبور از VPN. |
| **پروکسی هوشمند برنامه‌ها (Per-App)** | انتخاب اینکه کدام اپ‌ها از VPN عبور کنند یا بای‌پس شوند + دکمه **انتخاب خودکار اپ‌های بانکی و داخلی**. |
| **پایداری و اتصال هوشمند** | فعال‌سازی **اتصال مجدد خودکار** با تغییر اینترنت (Wi-Fi ↔ دیتا) و **جابه‌جایی خودکار (Failover)** هنگام خطای کانفیگ. |
| **پشتیبان‌گیری و بازیابی (Backup)** | گرفتن فایل خروجی JSON از تمام کانفیگ‌ها، دسته‌ها و تنظیمات و بازیابی آسان روی گوشی جدید. |
| **گزارش‌های زنده هسته (Logs)** | مشاهده و کپی لاگ‌های فنی اتصال برای عیب‌یابی سریع. |

---

## 🛠️ نکات طلایی برای افزایش سرعت و رفع مشکلات

- **اگر سرعت پایین است یا سایت‌ها دیر باز می‌شوند:**
  1. در صفحه اصلی گزینه **«استفاده از آی‌پی تمیز (Clean IP)»** را یک بار خاموش یا روشن کنید و تست بگیرید.
  2. از **اسکنر آی‌پی تمیز** استفاده کنید تا سریع‌ترین آی‌پی کلودفلر برای اپراتور فعلی شما پیدا و اعمال شود.
  3. در پروتکل‌های **AMIR2 / AMIR2.1** روی دکمه **«انتخاب کشور و Proxy IP»** بزنید و آی‌پی با کمترین پینگ را انتخاب کنید.
- **اگر با قفل شدن صفحه گوشی اتصال قطع می‌شود:**
  - در صفحه اصلی گزینه **«معافیت بهینه‌سازی باتری»** را فعال کنید تا اندروید هسته VPN را در پس‌زمینه نبندد.
- **نکته درباره AMIR2.1:**
  - پیشوند NAT64 فقط هنگام ساخت ورکر در بخش **ثبت‌نام** داخل ورکر ثبت می‌شود تا کلاینت بدون تداخل DNS و با بالاترین پایداری متصل شود.

</div>

---

<a id="-english-version"></a>

# 🇬🇧 English Documentation

**PalaNG (PVPN)** is a fast, modern Android VPN & SOCKS5/HTTP proxy client built with **Jetpack Compose (Material 3)** and a dual **Native Rust + BoringSSL** engine. It natively supports the **AMIR**, **AMIR2**, and **AMIR2.1** WebSocket tunnel protocols powered by **Cloudflare Workers**.

> 💡 **Zero-Server Setup:** You don't need a PC, CLI, or VPS. Deploy your own private Cloudflare Worker directly inside the app in under 2 minutes with **55 Microsoft Azure Placement regions**, automatic auth patching, and worker-side NAT64 (`/96`) configuration for **AMIR2.1**.

---

## 📥 Download & Install

| Source | Link | Notes |
| :--- | :--- | :--- |
| 🟢 **Google Play (Recommended)** | [Install on Google Play](https://play.google.com/store/apps/details?id=com.golpesar.pvpn) | Official signed build with automatic updates (`com.golpesar.pvpn`) |
| 📦 **GitHub Releases (APK)** | [Download from Releases](https://github.com/Gol-pesar/PVPN/releases) | Direct APK for Android 7.0+ (API 24+) — `arm64-v8a`, `armeabi-v7a`, `x86_64` |

---

## ✨ Key Features

- **⚡ Three Protocol Generations:** Full support for **AMIR (v1)**, **AMIR2**, and **AMIR2.1** with pre-warmed WebSocket pools for instant connection startup.
- **☁️ Built-In Cloudflare Worker Deployer:** In-app Cloudflare login & token helper, one-tap deployment to `workers.dev` with **55 Microsoft Azure Placement regions**, automatic secret/UUID & worker-side NAT64 injection, plus instant Config Key, QR Code, and Subscription auto-import.
- **🌍 AMIR2 / AMIR2.1 Proxy IP Country Picker:** Resolves proxy domains via DoH, groups IPs by country, and benchmarks TCP `:443` latency to pick the fastest exit IP.
- **🔍 Cloudflare Clean IP Scanner:** Scans Cloudflare ranges with real TLS latency measurements for your current ISP and applies the best IP to the active config or all configs.
- **📈 Real Delay Testing & Fastest Auto-Connect:** Measures true end-to-end HTTPS tunnel delay (`https://www.gstatic.com/generate_204`), sorts configs by speed, cleans up dead configs, and connects to the fastest healthy server.
- **🧭 Dual Connection Location Check:** Displays both primary exit GeoIP and **Cloudflare Trace** (`colo` datacenter) with smart IP-based caching.
- **🏳️ Smart Routing & Per-App Proxy:** Bypass `.ir` / domestic sites, configure **All Apps / Bypass Selected / Only Selected** per-app routing, and auto-detect domestic banking apps in one tap.
- **🔌 Local SOCKS5 & HTTP Proxies + LAN Sharing:** Local `SOCKS5 (:40446)` and `HTTP (:40445)` endpoints, one-tap **Telegram SOCKS5** shortcut, **Allow LAN (`0.0.0.0`)** sharing over Wi-Fi/Hotspot, and **Upstream Proxy (HTTP / SOCKS5)** chaining.
- **🛡️ Reliability & Customization:** Auto-Reconnect on network switches, Auto-Failover to the next healthy config, Subscription groups, JSON Backup & Restore, Live Engine Logs, Bilingual UI (Persian RTL & English LTR), and 5 Material 3 color palettes.

---

## 🔀 Supported Protocols & Official Workers

| Protocol | URI Scheme | Auth | Highlights | Official Worker Script |
| :--- | :--- | :--- | :--- | :--- |
| **AMIR (v1)** | `amir://` | `UUID` | Lightweight, fast tunneling with Clean IP support | [AmirProtocol/worker.js](https://github.com/Gol-pesar/AmirProtocol/blob/main/worker.js) |
| **AMIR2** | `amir2://` | `Secret` | Next-gen wire format with DoH Country & Proxy IP selector | [AMIR2/worker.js](https://github.com/Gol-pesar/AMIR2/blob/main/worker.js) |
| **AMIR2.1** | `amir2.1://` | `Secret` | Dedicated worker with **worker-side NAT64 (`/96`)** configured during deploy for clean, interference-free client routing | [AMIR2.1/worker.js](https://github.com/Gol-pesar/AMIR2.1/blob/main/worker.js) |

---

## ☁️ Quick Start: Deploy Your Own Free Cloudflare Worker

1. Open the **Signup** tab in the bottom navigation bar. *(Tip: using a fresh Cloudflare account is recommended.)*
2. **Step 1 — Create API Token:** Tap **Open Cloudflare In-App** (or **Open in Browser**), sign in, create the pre-scoped `PalaNG-Deployer-Token`, copy it, and tap **Token Copied • Continue**.
3. **Step 2 — Verify Token:** Paste your token and tap **Verify Token & Load Account**.
4. **Step 3 — Configure & Deploy:**
   - Choose a preset: **`AMIR2.1 (NAT64)`** *(recommended)*, **`AMIR2 (Secret)`**, **`AMIR1 (UUID)`**, or **Custom URL**.
   - Set your **Worker Name**, **Secret / UUID**, optional **Proxy IP**, **Worker NAT64 Prefix (`/96`)** *(for AMIR2.1: Netherlands `2a02:898:146:64::`, USA #1 `2602:fc59:b0:64::`, USA #2 `2602:fc59:11:64::`, Worker Default, or custom `/96`)*, and **Microsoft Azure Region**.
   - Tap **Deploy Worker + Key & QR**.
5. Once deployed, PalaNG automatically generates your config URI & QR code and saves it into a new Subscription group so you can tap **Go to Connect** immediately.

---

## 🔗 Importing Configs & Connecting

1. **Import in Configs Tab:**
   - **Paste Clipboard:** Supports single or multi-line `amir://`, `amir2://`, and `amir2.1://` links.
   - **Scan QR Code:** Scan with your camera or pick a QR image from your gallery.
   - **Add Manual / Subscriptions:** Enter details manually or organize configs into manual/HTTPS subscription groups.
2. **Connect in Home Tab:**
   - Select any config (or tap **Connect Fastest** in Configs).
   - Tap the main **Connect** button and approve Android's VPN prompt.
   - Use **Test Delay** for real HTTPS latency, tap the globe icon 🌐 for dual GeoIP + Cloudflare Trace, or tap **Connect Telegram SOCKS5** for instant Telegram proxy setup (`127.0.0.1:40446`).

---

## ⚙️ Settings Overview

- **Tunnel Mode:** Switch between **System VPN + SOCKS5** (full device tunnel) and **SOCKS5 Proxy Only** (local proxy without Android VPN interface).
- **Allow Connections from the LAN:** Exposes local `HTTP (:40445)` and `SOCKS5 (:40446)` on `0.0.0.0` so laptops or other devices on your Wi-Fi/Hotspot can share the encrypted tunnel.
- **Upstream Proxy:** Route PalaNG through an external HTTP or SOCKS5 proxy (with optional username/password).
- **Routing & Per-App Proxy:** Bypass `.ir` domains and domestic/banking apps with one tap.
- **Reliability:** Toggle **Auto-Reconnect** on Wi-Fi/Cellular changes and **Auto-Failover** on connection errors.
- **Backup & Logs:** Export/import all configs, subscriptions, and settings as JSON, and inspect live engine logs.

---

## 🛠️ Troubleshooting Tips

- **Slow speed or timeouts?** Toggle **Use Clean IP** on/off from the Home screen, run the **Clean IP Scanner**, or pick a lower-ping **Proxy IP** (for AMIR2 / AMIR2.1).
- **Disconnects when screen locks?** Grant **Battery Optimization Exemption** from the Home screen banner so Android keeps the tunnel alive in the background.
- **AMIR2.1 NAT64:** NAT64 `/96` is applied exclusively inside the AMIR2.1 worker at deploy time so the Android client never encounters local DNS/NAT64 interference.

---

<div align="center">

Made with ❤️ for a fast, open, and private internet • **[PalaNG on Google Play](https://play.google.com/store/apps/details?id=com.golpesar.pvpn)** • **[GitHub Releases](https://github.com/Gol-pesar/PVPN/releases)**

</div>
