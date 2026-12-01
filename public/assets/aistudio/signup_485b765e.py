import base64, io, json, re, uuid
from urllib.parse import quote, urlparse
import qrcode, requests
from flask import Flask, render_template_string, request

app = Flask(__name__)
CF_API = "https://api.cloudflare.com/client/v4"
CF_TOKEN_URL = (
    "https://dash.cloudflare.com/profile/api-tokens?permissionGroupKeys="
    "%5B%7B%22key%22%3A%22workers_scripts%22%2C%22type%22%3A%22edit%22%7D%2C"
    "%7B%22key%22%3A%22workers_kv_storage%22%2C%22type%22%3A%22edit%22%7D%2C"
    "%7B%22key%22%3A%22account_settings%22%2C%22type%22%3A%22read%22%7D%2C"
    "%7B%22key%22%3A%22workers_subdomain%22%2C%22type%22%3A%22edit%22%7D%2C"
    "%7B%22key%22%3A%22account_analytics%22%2C%22type%22%3A%22read%22%7D%2C"
    "%7B%22key%22%3A%22user_details%22%2C%22type%22%3A%22read%22%7D%2C"
    "%7B%22key%22%3A%22page%22%2C%22type%22%3A%22edit%22%7D%5D"
    "&accountId=*&zoneId=all&name=PalaNG-Deployer-Token"
)
PRESETS = {
    "AMIR1": "https://github.com/Gol-pesar/AmirProtocol/blob/main/worker.js",
    "AMIR2": "https://github.com/Gol-pesar/AMIR2/blob/main/worker.js",
}
AZURE_REGIONS = [
    ("australiacentral", "استرالیا مرکزی (کانبرا)", "Australia Central (Canberra)"),
    ("australiacentral2", "استرالیا مرکزی ۲ (کانبرا)", "Australia Central 2 (Canberra)"),
    ("australiaeast", "استرالیا شرقی (سیدنی)", "Australia East (New South Wales)"),
    ("australiasoutheast", "استرالیا جنوب‌شرقی (ملبورن)", "Australia Southeast (Victoria)"),
    ("austriaeast", "اتریش شرقی (وین)", "Austria East (Vienna)"),
    ("belgiumcentral", "بلژیک مرکزی (بروکسل)", "Belgium Central (Brussels)"),
    ("brazilsouth", "برزیل جنوبی (سائوپائولو)", "Brazil South (Sao Paulo State)"),
    ("brazilsoutheast", "برزیل جنوب‌شرقی (ریو)", "Brazil Southeast (Rio)"),
    ("canadacentral", "کانادا مرکزی (تورنتو)", "Canada Central (Toronto)"),
    ("canadaeast", "کانادا شرقی (کبک)", "Canada East (Quebec)"),
    ("centralindia", "هند مرکزی (پونا)", "Central India (Pune)"),
    ("centralus", "آمریکا مرکزی (آیووا)", "Central US (Iowa)"),
    ("chilecentral", "شیلی مرکزی (سانتیاگو)", "Chile Central (Santiago)"),
    ("eastasia", "آسیای شرقی (هنگ‌کنگ)", "East Asia (Hong Kong)"),
    ("eastus", "آمریکا شرقی (ویرجینیا)", "East US (Virginia)"),
    ("eastus2", "آمریکا شرقی ۲ (ویرجینیا)", "East US 2 (Virginia)"),
    ("francecentral", "فرانسه مرکزی (پاریس)", "France Central (Paris)"),
    ("francesouth", "فرانسه جنوبی (مارسی)", "France South (Marseille)"),
    ("germanynorth", "آلمان شمالی (برلین)", "Germany North (Berlin)"),
    ("germanywestcentral", "آلمان غربی مرکزی (فرانکفورت)", "Germany West Central (Frankfurt)"),
    ("indonesiacentral", "اندونزی مرکزی (جاکارتا)", "Indonesia Central (Jakarta)"),
    ("israelcentral", "اسرائیل مرکزی (تل‌آویو)", "Israel Central (Tel Aviv)"),
    ("italynorth", "ایتالیای شمالی (میلان)", "Italy North (Milan)"),
    ("japaneast", "ژاپن شرقی (توکیو)", "Japan East (Tokyo, Saitama)"),
    ("japanwest", "ژاپن غربی (اوساکا)", "Japan West (Osaka)"),
    ("koreacentral", "کره مرکزی (سئول)", "Korea Central (Seoul)"),
    ("koreasouth", "کره جنوبی (بوسان)", "Korea South (Busan)"),
    ("malaysiawest", "مالزی غربی (کوالالامپور)", "Malaysia West (Kuala Lumpur)"),
    ("mexicocentral", "مکزیک مرکزی (کرتارو)", "Mexico Central (Queretaro)"),
    ("newzealandnorth", "نیوزیلند شمالی (اوکلند)", "New Zealand North (Auckland)"),
    ("northcentralus", "آمریکا شمال مرکزی (ایلینوی)", "North Central US (Illinois)"),
    ("northeurope", "اروپای شمالی (ایرلند)", "North Europe (Ireland)"),
    ("norwayeast", "نروژ شرقی (اسلو)", "Norway East (Norway)"),
    ("norwaywest", "نروژ غربی (استاوانگر)", "Norway West (Norway)"),
    ("polandcentral", "لهستان مرکزی (ورشو)", "Poland Central (Warsaw)"),
    ("qatarcentral", "قطر مرکزی (دوحه)", "Qatar Central (Doha)"),
    ("southafricanorth", "آفریقای جنوبی شمالی (ژوهانسبورگ)", "South Africa North (Johannesburg)"),
    ("southafricawest", "آفریقای جنوبی غربی (کیپ‌تاون)", "South Africa West (Cape Town)"),
    ("southcentralus", "آمریکا جنوب مرکزی (تگزاس)", "South Central US (Texas)"),
    ("southeastasia", "آسیای جنوب‌شرقی (سنگاپور)", "Southeast Asia (Singapore)"),
    ("southindia", "هند جنوبی (چنای)", "South India (Chennai)"),
    ("spaincentral", "اسپانیا مرکزی (مادرید)", "Spain Central (Madrid)"),
    ("swedencentral", "سوئد مرکزی (یوله)", "Sweden Central (Gavle)"),
    ("switzerlandnorth", "سوئیس شمالی (زوریخ)", "Switzerland North (Zurich)"),
    ("switzerlandwest", "سوئیس غربی (ژنو)", "Switzerland West (Geneva)"),
    ("uaecentral", "امارات مرکزی (ابوظبی)", "UAE Central (Abu Dhabi)"),
    ("uaenorth", "امارات شمالی (دبی)", "UAE North (Dubai)"),
    ("uksouth", "بریتانیا جنوبی (لندن)", "UK South (London)"),
    ("ukwest", "بریتانیا غربی (کاردیف)", "UK West (Cardiff)"),
    ("westcentralus", "آمریکا غرب مرکزی (وایومینگ)", "West Central US (Wyoming)"),
    ("westeurope", "اروپای غربی (هلند)", "West Europe (Netherlands)"),
    ("westindia", "هند غربی (بمبئی)", "West India (Mumbai)"),
    ("westus", "آمریکا غربی (کالیفرنیا)", "West US (California)"),
    ("westus2", "آمریکا غربی ۲ (واشینگتن)", "West US 2 (Washington)"),
    ("westus3", "آمریکا غربی ۳ (آریزونا)", "West US 3 (Arizona)"),
]
I18N = {
    "fa": {
        "dir": "rtl", "sw": "EN", "sub": "CLOUDFLARE WORKER DEPLOYER",
        "badge": "آماده دیپلوی • AZURE PLACEMENT",
        "s1": "۱. ورود به Cloudflare و ساخت Token",
        "s1_h": "با دکمه زیر وارد کلودفلر شوید و توکن PalaNG-Deployer-Token را بسازید، سپس در مرحله ۲ وارد کنید.",
        "s1_b": "ورود به Cloudflare و ساخت Token",
        "s2": "۲. ثبت و تایید Token", "tok_l": "API Token کلودفلر", "tok_p": "توکن را وارد کنید",
        "ver_b": "تایید Token و اتصال", "ver_ok": "متصل شد", "acc_id": "Account ID", "acc_n": "نام اکانت",
        "s3": "۳. تنظیمات ورکر و مکان Microsoft Azure", "pr_l": "پروتکل / ورکر",
        "pr_1": "AMIR1 (UUID)", "pr_2": "AMIR2 (رمز یک تا چند رقمی)", "pr_c": "لینک دلخواه GitHub",
        "wn_l": "نام ورکر", "wn_p": "مثلاً my-worker", "wu_l": "لینک فایل ورکر در GitHub",
        "u_l": "UUID (برای AMIR1)", "u_p": "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
        "u_h": "برای AMIR1 یک UUID وارد کنید (خالی بماند خودکار ساخته می‌شود).",
        "p_l": "رمز یک تا چند رقمی (برای AMIR2)", "p_p": "مثلاً 1234",
        "p_h": "برای AMIR2 رمز یک تا چند رقمی وارد کنید (فقط SECRET_DEFAULT تغییر می‌کند).",
        "px_l": "Proxy IP (اختیاری برای AMIR2)", "px_p": "140.82.34.205",
        "az_l": "مکان Microsoft Azure", "caz_l": "منطقه Azure دلخواه (اختیاری)", "caz_p": "germanywestcentral",
        "dep_b": "ساخت و دیپلوی ورکر + Key و QR", "err": "خطا", "ok": "ورکر با موفقیت دیپلوی شد",
        "r_pr": "پروتکل", "r_nm": "نام ورکر", "r_lk": "لینک ورکر", "r_ac": "Account ID",
        "r_pl": "Placement", "r_u": "UUID", "r_p": "رمز", "r_k": "کانفیگ (Key)", "r_q": "QR Code",
        "n_st": "وضعیت", "n_cf": "کانفیگ و QR", "n_dp": "دیپلوی",
    },
    "en": {
        "dir": "ltr", "sw": "FA", "sub": "CLOUDFLARE WORKER DEPLOYER",
        "badge": "READY • AZURE PLACEMENT",
        "s1": "1. Cloudflare Login & Create Token",
        "s1_h": "Open Cloudflare below to create PalaNG-Deployer-Token, then paste it in Step 2.",
        "s1_b": "Login to Cloudflare & Create Token",
        "s2": "2. Verify & Register Token", "tok_l": "Cloudflare API Token", "tok_p": "Paste API Token",
        "ver_b": "Verify Token & Load Account", "ver_ok": "Verified", "acc_id": "Account ID", "acc_n": "Account Name",
        "s3": "3. Worker Setup & Microsoft Azure Region", "pr_l": "Protocol / Worker",
        "pr_1": "AMIR1 (UUID)", "pr_2": "AMIR2 (1+ digit Secret)", "pr_c": "Custom GitHub URL",
        "wn_l": "Worker Name", "wn_p": "e.g. my-worker", "wu_l": "GitHub Worker URL",
        "u_l": "UUID (for AMIR1)", "u_p": "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd",
        "u_h": "Enter a valid UUID for AMIR1 (blank generates one automatically).",
        "p_l": "1+ digit Secret (for AMIR2)", "p_p": "e.g. 1234",
        "p_h": "Enter a 1-to-multi-digit secret for AMIR2 (only SECRET_DEFAULT is updated).",
        "px_l": "Proxy IP (optional for AMIR2)", "px_p": "140.82.34.205",
        "az_l": "Microsoft Azure Location", "caz_l": "Custom Azure Region (optional)", "caz_p": "germanywestcentral",
        "dep_b": "Deploy Worker + Key & QR", "err": "Error", "ok": "Worker Deployed Successfully",
        "r_pr": "Protocol", "r_nm": "Worker Name", "r_lk": "Worker URL", "r_ac": "Account ID",
        "r_pl": "Placement", "r_u": "UUID", "r_p": "Secret", "r_k": "Config Key", "r_q": "QR Code",
        "n_st": "Status", "n_cf": "Key & QR", "n_dp": "Deploy",
    },
}

PAGE_HTML = r"""<!doctype html>
<html lang="{{ lang }}" dir="{{ t.dir }}">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>PalaNG Deployer</title>
<style>
*{box-sizing:border-box}
body{margin:0;padding:16px 12px 82px;font-family:Tahoma,sans-serif;background:radial-gradient(circle at top,#0d1e33,#060b12 65%);color:#eef5ff;min-height:100vh}
.wrap{max-width:820px;margin:0 auto}
.top{display:flex;align-items:center;justify-content:space-between;background:#0d1622;border:1px solid #1e2f44;border-radius:16px;padding:12px 16px;margin-bottom:12px}
.brand{display:flex;align-items:center;gap:10px}
.logo{width:38px;height:38px;border-radius:11px;background:#10263f;border:1px solid rgba(34,229,132,.5);display:flex;align-items:center;justify-content:center;color:#22e584;font-weight:800;font-size:18px}
.btitle{font-weight:800;font-size:17px}.bsub{font-size:10px;color:#2589ff;letter-spacing:1px}
.lbtn{background:#122236;color:#eef5ff;border:1px solid #2b4463;border-radius:10px;padding:7px 12px;font-weight:700;cursor:pointer}
.hero{background:linear-gradient(180deg,#0d1d2d,#09131f);border:1.5px solid rgba(34,229,132,.55);border-radius:18px;padding:14px 16px;margin-bottom:12px;display:flex;justify-content:space-between;align-items:center}
.hstat{color:#22e584;font-weight:700;font-size:14px}.hmeta{color:#8fa4bd;font-size:11px;margin-top:4px}
.pill{padding:7px 11px;border-radius:11px;background:rgba(34,229,132,.12);border:1px solid rgba(34,229,132,.35);color:#22e584;font-size:11px;font-weight:700}
.card{background:#0d1622;border:1px solid #1e2f44;border-radius:18px;padding:15px;margin-bottom:12px}
.ctitle{font-weight:700;font-size:14px;margin-bottom:8px;display:flex;align-items:center;gap:8px}
.dot{width:8px;height:8px;border-radius:50%;background:#2589ff;display:inline-block}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:12px}@media(max-width:640px){.grid{grid-template-columns:1fr}}
label{display:block;margin:10px 0 5px;font-size:12px;color:#8fa4bd}
input,select{width:100%;padding:10px 12px;border-radius:11px;border:1px solid #1e2f44;background:#08101a;color:#eef5ff;font-size:13px}
.hint{font-size:11px;color:#8fa4bd;margin-top:5px;line-height:1.6}
.btn,.alink{display:inline-block;margin-top:11px;padding:10px 15px;border-radius:12px;border:none;font-weight:700;font-size:13px;cursor:pointer;text-decoration:none;color:#fff}
.bblue{background:#2589ff}.bgreen{background:#16a34a}
.bprim{width:100%;padding:13px;font-size:14px;background:linear-gradient(90deg,#16a34a,#2589ff);margin-top:15px}
.box{border-radius:16px;padding:15px;margin-top:12px;border:1px solid #1e2f44;background:#09121e;line-height:1.9;font-size:13px}
.ok{border-color:rgba(34,229,132,.55)}.err{border-color:rgba(248,113,113,.65);color:#fca5a5}
code{background:#102033;padding:2px 6px;border-radius:6px;color:#7dd3fc;user-select:all;word-break:break-all}
.kbox{margin-top:8px;padding:12px;border-radius:12px;background:#050a11;border:1px dashed rgba(34,229,132,.5);color:#22e584;font-family:monospace;font-size:12px;word-break:break-all;user-select:all;direction:ltr;text-align:left}
.qr{margin-top:10px;display:inline-block;background:#fff;padding:12px;border-radius:14px}.qr img{width:200px;height:200px;display:block}
.dock{position:fixed;bottom:10px;left:50%;transform:translateX(-50%);width:calc(100% - 24px);max-width:500px;background:rgba(11,20,32,.95);border:1px solid #1e2f44;border-radius:18px;padding:8px 12px;display:flex;justify-content:space-around}
.ditem{color:#8fa4bd;text-decoration:none;font-size:11px;font-weight:700;padding:6px 12px;border-radius:12px}.ditem.on{background:rgba(37,137,255,.18);color:#2589ff}
</style>
</head>
<body>
<div class="wrap">
<form method="post" id="f">
<input type="hidden" name="lang" id="lang" value="{{ lang }}">
<div class="top">
  <div class="brand"><div class="logo">P</div><div><div class="btitle">PalaNG</div><div class="bsub">{{ t.sub }}</div></div></div>
  <button type="button" class="lbtn" onclick="swLang()">{{ t.sw }}</button>
</div>
<div class="hero" id="st">
  <div><div class="hstat">● {{ t.badge }}</div><div class="hmeta">{{ t.r_pr }}: <code>{{ form.preset }}</code> • {{ t.r_pl }}: <code>azure:{{ form.custom_az or form.az }}</code></div></div>
  <div class="pill">AZURE</div>
</div>
<div class="card">
  <div class="ctitle"><span class="dot"></span>{{ t.s1 }}</div>
  <div class="hint">{{ t.s1_h }}</div>
  <a href="{{ cf_url }}" target="_blank" rel="noopener" class="alink bblue">{{ t.s1_b }}</a>
</div>
<div class="card">
  <div class="ctitle"><span class="dot"></span>{{ t.s2 }}</div>
  <label>{{ t.tok_l }}</label>
  <input type="password" name="token" value="{{ form.token }}" placeholder="{{ t.tok_p }}">
  <input type="hidden" name="acc_id" value="{{ form.acc_id }}">
  <button type="submit" name="act" value="verify" class="btn bgreen">{{ t.ver_b }}</button>
  {% if info %}<div class="box ok" style="margin-top:10px">{{ t.ver_ok }} (<code>{{ info.st }}</code>) | {{ t.acc_id }}: <code>{{ info.id }}</code> | {{ t.acc_n }}: <code>{{ info.nm }}</code></div>{% endif %}
</div>
<div class="card" id="dp">
  <div class="ctitle"><span class="dot"></span>{{ t.s3 }}</div>
  <div class="grid">
    <div><label>{{ t.pr_l }}</label>
      <select id="preset" name="preset" onchange="onPr()">
        <option value="AMIR1" {% if form.preset=='AMIR1' %}selected{% endif %}>{{ t.pr_1 }}</option>
        <option value="AMIR2" {% if form.preset=='AMIR2' %}selected{% endif %}>{{ t.pr_2 }}</option>
        <option value="CUSTOM" {% if form.preset=='CUSTOM' %}selected{% endif %}>{{ t.pr_c }}</option>
      </select>
    </div>
    <div><label>{{ t.wn_l }}</label><input type="text" name="wname" value="{{ form.wname }}" placeholder="{{ t.wn_p }}"></div>
  </div>
  <label>{{ t.wu_l }}</label><input type="text" id="wurl" name="wurl" value="{{ form.wurl }}">
  <label id="albl">{{ t.u_l if form.preset!='AMIR2' else t.p_l }}</label>
  <input type="text" id="aval" name="aval" value="{{ form.aval }}" placeholder="{{ t.u_p if form.preset!='AMIR2' else t.p_p }}">
  <div id="ahnt" class="hint">{{ t.u_h if form.preset!='AMIR2' else t.p_h }}</div>
  <div id="pxbox"><label>{{ t.px_l }}</label><input type="text" name="proxy_ip" value="{{ form.proxy_ip }}" placeholder="{{ t.px_p }}"></div>
  <div class="grid">
    <div><label>{{ t.az_l }}</label>
      <select name="az">
        {% for c, fa_n, en_n in regions %}
          <option value="{{ c }}" {% if form.az==c %}selected{% endif %}>{{ (fa_n + " (" + c + ")") if lang=="fa" else (en_n + " [" + c + "]") }}</option>
        {% endfor %}
      </select>
    </div>
    <div><label>{{ t.caz_l }}</label><input type="text" name="custom_az" value="{{ form.custom_az }}" placeholder="{{ t.caz_p }}"></div>
  </div>
  <button type="submit" name="act" value="deploy" class="btn bprim">{{ t.dep_b }}</button>
</div>
</form>
{% if err %}<div class="box err"><strong>{{ t.err }}:</strong><br>{{ err }}</div>{% endif %}
{% if res %}
<div class="box ok" id="cf">
  <strong>{{ t.ok }}</strong><br>
  {{ t.r_pr }}: <code>{{ res.pr }}</code><br>
  {{ t.r_nm }}: <code>{{ res.nm }}</code><br>
  {{ t.r_lk }}: <code>{{ res.lk }}</code><br>
  {{ t.r_ac }}: <code>{{ res.ac }}</code><br>
  {{ t.r_pl }}: <code>{{ res.pl }}</code><br>
  {{ res.al }}: <code>{{ res.av }}</code><br>
  <div style="margin-top:10px"><strong>{{ t.r_k }}:</strong></div>
  <div class="kbox">{{ res.ck }}</div>
  <div style="margin-top:10px"><strong>{{ t.r_q }}:</strong></div>
  <div class="qr"><img src="data:image/png;base64,{{ res.qr }}" alt="QR"></div>
</div>
{% endif %}
</div>
<div class="dock">
  <a href="#st" class="ditem">{{ t.n_st }}</a>
  <a href="#cf" class="ditem">{{ t.n_cf }}</a>
  <a href="#dp" class="ditem on">{{ t.n_dp }}</a>
</div>
<script>
const PR={{ presets_j|safe }}, LD={{ i18n_j|safe }};
function swLang(){
  const l=document.getElementById("lang");
  l.value=(l.value==="fa")?"en":"fa";
  const a=document.createElement("input");a.type="hidden";a.name="act";a.value="lang";
  document.getElementById("f").appendChild(a);document.getElementById("f").submit();
}
function onPr(){
  const d=LD[document.getElementById("lang").value]||LD.fa, v=document.getElementById("preset").value;
  const u=document.getElementById("wurl"), al=document.getElementById("albl"), ai=document.getElementById("aval"), ah=document.getElementById("ahnt"), px=document.getElementById("pxbox");
  if(PR[v])u.value=PR[v];
  if(v==="AMIR2"){
    al.textContent=d.p_l;ai.placeholder=d.p_p;
    if(!ai.value||ai.value.includes("-"))ai.value="1234";
    ah.textContent=d.p_h;px.style.display="block";
  }else{
    al.textContent=d.u_l;ai.placeholder=d.u_p;
    if(/^[0-9]+$/.test(ai.value.trim()))ai.value="";
    ah.textContent=d.u_h;px.style.display="none";
  }
}
window.addEventListener("DOMContentLoaded",onPr);
</script>
</body></html>"""


def to_raw_url(u: str) -> str:
    u = u.strip()
    p = urlparse(u)
    if p.netloc == "github.com":
        parts = [x for x in p.path.split("/") if x]
        if len(parts) >= 5 and parts[2] == "blob":
            return f"https://raw.githubusercontent.com/{parts[0]}/{parts[1]}/{parts[3]}/{'/'.join(parts[4:])}"
    return u


def inject_auth(code: str, pr: str, val: str) -> str:
    if not val:
        return code
    if pr == "AMIR2":
        # فقط مقدار SECRET_DEFAULT در worker.js تغییر می‌کند؛ هیچ خط یا کاراکتر دیگری اضافه یا کم نمی‌شود
        updated, count = re.subn(
            r"(?m)^(\s*const\s+SECRET_DEFAULT\s*=\s*)(['\"])(.*?)(\2\s*;)",
            lambda m: f"{m.group(1)}{m.group(2)}{val}{m.group(4)}",
            code,
            count=1,
        )
        if count == 0:
            raise RuntimeError("SECRET_DEFAULT not found in AMIR2 worker script.")
        return updated

    pats = [r'(?i)((?:const|let|var)\s+(?:uuid|user_?id|id)\s*=\s*["\'])([^"\']+)(["\'])']
    fb = f'const UUID = "{val}";\n'
    out = code
    hit = False
    for pat in pats:
        out, n = re.subn(pat, rf"\g<1>{val}\g<3>", out, count=1)
        if n > 0:
            hit = True
    return out if hit else fb + out


def make_key(pr: str, av: str, host: str, name: str, px: str) -> str:
    if pr == "AMIR2":
        ip = px.strip() or "140.82.34.205"
        return f"amir2://{av}?wss://{host}/&&proxy={ip}#{quote(f'{name} Config', safe='')}"
    return f"amir://{av}?wss://{host}/&#{name}"


def make_qr(text: str) -> str:
    q = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, box_size=6, border=2)
    q.add_data(text)
    q.make(fit=True)
    im = q.make_image(fill_color="black", back_color="white")
    buf = io.BytesIO()
    im.save(buf, format="PNG")
    return base64.b64encode(buf.getvalue()).decode("ascii")


def verify_cf(tok: str, lang: str) -> tuple[str, str, str]:
    tok = tok.strip()
    if not tok:
        raise RuntimeError("توکن را وارد کنید." if lang == "fa" else "Enter an API Token.")
    h = {"Authorization": f"Bearer {tok}", "Content-Type": "application/json"}
    vr = requests.get(f"{CF_API}/user/tokens/verify", headers=h, timeout=20).json()
    if not vr.get("success"):
        raise RuntimeError(f"Token invalid: {vr.get('errors')}")
    ar = requests.get(f"{CF_API}/accounts", headers=h, timeout=20).json()
    if not ar.get("success") or not ar.get("result"):
        raise RuntimeError(f"Account error: {ar.get('errors')}")
    acc = ar["result"][0]
    return acc["id"], acc.get("name") or "Cloudflare", (vr.get("result") or {}).get("status") or "active"


def get_sub(acc_id: str, tok: str) -> str:
    h = {"Authorization": f"Bearer {tok}", "Content-Type": "application/json"}
    r = requests.get(f"{CF_API}/accounts/{acc_id}/workers/subdomain", headers=h, timeout=20).json()
    if r.get("success") and (r.get("result") or {}).get("subdomain"):
        return r["result"]["subdomain"]
    sub = re.sub(r"[^a-z0-9-]", "", f"w-{acc_id[:10].lower()}")
    pr = requests.put(f"{CF_API}/accounts/{acc_id}/workers/subdomain", headers=h, json={"subdomain": sub}, timeout=20).json()
    return ((pr.get("result") or {}).get("subdomain")) or sub


def deploy_cf(acc_id: str, tok: str, name: str, code: str, az: str) -> None:
    meta = {"main_module": "worker.js", "compatibility_date": "2025-05-01", "placement": {"region": f"azure:{az.strip()}"}}
    h = {"Authorization": f"Bearer {tok}"}
    files = {
        "metadata": (None, json.dumps(meta), "application/json"),
        "worker.js": ("worker.js", code.encode("utf-8"), "application/javascript+module"),
    }
    r = requests.put(f"{CF_API}/accounts/{acc_id}/workers/scripts/{name}", headers=h, files=files, timeout=30).json()
    if not r.get("success"):
        raise RuntimeError(f"Deploy failed: {r.get('errors')}")
    requests.post(f"{CF_API}/accounts/{acc_id}/workers/scripts/{name}/subdomain", headers={**h, "Content-Type": "application/json"}, json={"enabled": True}, timeout=20)


@app.route("/", methods=["GET", "POST"])
def index():
    lang = "fa"
    form = {
        "token": "", "acc_id": "", "preset": "AMIR1", "wname": "my-worker",
        "wurl": PRESETS["AMIR1"], "aval": str(uuid.uuid4()), "proxy_ip": "140.82.34.205",
        "az": "germanywestcentral", "custom_az": "",
    }
    info = err = res = None
    if request.method == "POST":
        rl = request.form.get("lang", "fa").strip().lower()
        if rl in I18N:
            lang = rl
        for k in form:
            if k in request.form:
                form[k] = request.form[k].strip()
        act = request.form.get("act", "")
        try:
            if act == "verify":
                aid, nm, st = verify_cf(form["token"], lang)
                form["acc_id"] = aid
                info = {"id": aid, "nm": nm, "st": st}
            elif act == "deploy":
                aid, nm, st = verify_cf(form["token"], lang)
                form["acc_id"] = aid
                info = {"id": aid, "nm": nm, "st": st}
                wname = re.sub(r"[^a-zA-Z0-9_-]", "-", form["wname"]).strip("-")
                if not wname:
                    raise RuntimeError("نام ورکر معتبر نیست." if lang == "fa" else "Invalid worker name.")
                pr = form["preset"]
                av = form["aval"].strip()
                if pr == "AMIR2":
                    av = av or "1234"
                    if not re.fullmatch(r"[0-9A-Za-z_-]{1,64}", av):
                        raise RuntimeError("رمز یک تا چند رقمی معتبر وارد کنید." if lang == "fa" else "Invalid AMIR2 secret.")
                    al = I18N[lang]["r_p"]
                else:
                    av = str(uuid.UUID(av or str(uuid.uuid4())))
                    al = I18N[lang]["r_u"]
                form["aval"] = av
                raw_u = to_raw_url(form["wurl"])
                gr = requests.get(raw_u, timeout=20)
                if not gr.ok or not gr.text.strip():
                    raise RuntimeError(f"Fetch error ({gr.status_code})")
                scode = inject_auth(gr.text, pr, av)
                az = form["custom_az"] or form["az"]
                if not az:
                    raise RuntimeError("مکان Azure را انتخاب کنید." if lang == "fa" else "Select an Azure region.")
                sub = get_sub(aid, form["token"])
                host = f"{wname}.{sub}.workers.dev"
                deploy_cf(aid, form["token"], wname, scode, az)
                ck = make_key(pr, av, host, wname, form["proxy_ip"])
                res = {
                    "pr": pr, "nm": wname, "lk": f"https://{host}/", "ac": aid,
                    "pl": f"azure:{az}", "al": al, "av": av, "ck": ck, "qr": make_qr(ck),
                }
        except Exception as e:
            err = str(e)
    return render_template_string(
        PAGE_HTML, lang=lang, t=I18N[lang], i18n_j=json.dumps(I18N), form=form,
        cf_url=CF_TOKEN_URL, regions=AZURE_REGIONS, presets_j=json.dumps(PRESETS),
        info=info, err=err, res=res,
    )


if __name__ == "__main__":
    print("http://127.0.0.1:5000")
    app.run(host="127.0.0.1", port=5000, debug=False)