use futures_util::{SinkExt, StreamExt};
use hmac::{Hmac, Mac};
use rand::RngCore;
use serde::Deserialize;
use sha2::Sha256;
use std::collections::{BTreeMap, HashSet};
use std::io::{self, BufRead, Write};
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::mpsc;
use tokio::task::JoinSet;
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::{connect_async, MaybeTlsStream, WebSocketStream};
use url::Url;

type HmacSha256 = Hmac<Sha256>;
type Ws = WebSocketStream<MaybeTlsStream<TcpStream>>;

const SECRET: &str = "1234";
const WORKER_HOST: &str = "irib3music.aliahmadipisc1.workers.dev";
const WORKER_URL: &str = "wss://irib3music.aliahmadipisc1.workers.dev/";
const DOMAIN: &str = "Bpb.yousef.isegaro.com";
const GEOIP_URL: &str = "https://api.ip.sb/geoip";
const CLEAN_IP: &str = "";
const LISTEN: &str = "127.0.0.1:40446";
const SUBPROTO: &str = "chat.v2";

const CHUNK_SIZE: usize = 65536; // 64KB
const WS_POOL_SIZE: usize = 4;
const CONNECT_TIMEOUT: Duration = Duration::from_secs(6);
const ACK_TIMEOUT: Duration = Duration::from_secs(6);
const SOCKS_TIMEOUT: Duration = Duration::from_secs(3);
const RESOLVE_TIMEOUT: Duration = Duration::from_secs(3);
const TCP_PROBE_TIMEOUT: Duration = Duration::from_millis(1200);
const TCP_PROBE_PORT: u16 = 443;

#[derive(Clone, Copy)]
struct Nat64Option {
    label: &'static str,
    prefix: Ipv6Addr,
}

const NAT64_OPTIONS: &[Nat64Option] = &[
    Nat64Option {
        label: "USA NAT64 #1 (/96)",
        prefix: Ipv6Addr::new(0x2602, 0xfc59, 0x00b0, 0x0064, 0, 0, 0, 0),
    },
    Nat64Option {
        label: "USA NAT64 #2 (/96)",
        prefix: Ipv6Addr::new(0x2602, 0xfc59, 0x0011, 0x0064, 0, 0, 0, 0),
    },
    Nat64Option {
        label: "Netherland NAT64 (/96)",
        prefix: Ipv6Addr::new(0x2a02, 0x0898, 0x0146, 0x0064, 0, 0, 0, 0),
    },
];

#[derive(Deserialize)]
struct DohAnswer {
    data: Option<String>,
}

#[derive(Deserialize)]
struct DohResponse {
    #[serde(rename = "Answer")]
    answer: Option<Vec<DohAnswer>>,
}

#[derive(Deserialize)]
struct GeoSbResponse {
    country_code: Option<String>,
    country: Option<String>,
}

#[derive(Clone)]
struct CountryGroup {
    country: String,
    ips: Vec<String>,
}

fn install_crypto_provider() {
    let _ = rustls::crypto::ring::default_provider().install_default();
}

#[inline(always)]
fn xor_in_place(data: &mut [u8], key: &[u8; 16]) {
    let k = u128::from_ne_bytes(*key);
    let mut chunks = data.chunks_exact_mut(16);

    for chunk in &mut chunks {
        let block = u128::from_ne_bytes(chunk.as_ref().try_into().unwrap()) ^ k;
        chunk.copy_from_slice(&block.to_ne_bytes());
    }

    for (i, b) in chunks.into_remainder().iter_mut().enumerate() {
        *b ^= key[i];
    }
}

fn derive_key(nonce: &[u8; 16]) -> [u8; 16] {
    let tb = SECRET.as_bytes();
    assert!(!tb.is_empty(), "SECRET must not be empty");
    let mut k = [0u8; 16];
    for i in 0..16 {
        k[i] = tb[i % tb.len()] ^ nonce[i];
    }
    k
}

fn ipv4_to_nat64(prefix_96: Ipv6Addr, v4: Ipv4Addr) -> Ipv6Addr {
    let mut octets = prefix_96.octets();
    octets[12..16].copy_from_slice(&v4.octets());
    Ipv6Addr::from(octets)
}

async fn resolve_ipv4_via_doh(domain: &str) -> Option<Ipv4Addr> {
    let http = reqwest::Client::builder()
        .timeout(RESOLVE_TIMEOUT)
        .build()
        .ok()?;

    let urls = [
        format!("https://cloudflare-dns.com/dns-query?name={}&type=A", domain),
        format!("https://dns.google/resolve?name={}&type=A", domain),
    ];

    for url in &urls {
        if let Ok(resp) = http
            .get(url)
            .header("accept", "application/dns-json")
            .send()
            .await
        {
            if let Ok(parsed) = resp.json::<DohResponse>().await {
                if let Some(answers) = parsed.answer {
                    for ans in answers {
                        if let Some(d) = ans.data {
                            if let Ok(v4) = d.trim().parse::<Ipv4Addr>() {
                                return Some(v4);
                            }
                        }
                    }
                }
            }
        }
    }
    None
}

async fn resolve_target_for_nat64(
    host: &str,
    port: u16,
    nat64_prefix: Option<Ipv6Addr>,
) -> (String, Option<Ipv6Addr>) {
    let Some(prefix) = nat64_prefix else {
        return (host.to_string(), None);
    };

    if let Ok(v4) = host.parse::<Ipv4Addr>() {
        return (host.to_string(), Some(ipv4_to_nat64(prefix, v4)));
    }

    if host.parse::<Ipv6Addr>().is_ok() {
        return (host.to_string(), None);
    }

    if let Some(v4) = resolve_ipv4_via_doh(host).await {
        return (host.to_string(), Some(ipv4_to_nat64(prefix, v4)));
    }

    let lookup_res = tokio::time::timeout(
        RESOLVE_TIMEOUT,
        tokio::net::lookup_host((host, port)),
    )
    .await;

    if let Ok(Ok(addrs)) = lookup_res {
        for addr in addrs {
            if let IpAddr::V4(v4) = addr.ip() {
                return (host.to_string(), Some(ipv4_to_nat64(prefix, v4)));
            }
        }
    }

    (host.to_string(), None)
}

fn build_init(
    host: &str,
    port: u16,
    proxy_ip: &str,
    nat64_v6: Option<Ipv6Addr>,
    payload: &[u8],
) -> (Vec<u8>, [u8; 16]) {
    let mut nonce = [0u8; 16];
    rand::thread_rng().fill_bytes(&mut nonce);
    let key = derive_key(&nonce);

    let proxy_trimmed = proxy_ip.trim();
    let pb = proxy_trimmed.as_bytes();
    let proxy_len = u16::try_from(pb.len()).unwrap_or(0);
    let pb_slice = &pb[..proxy_len as usize];

    let mut body = Vec::with_capacity(64 + pb_slice.len() + payload.len());
    body.push(1u8);
    body.extend_from_slice(&port.to_be_bytes());

    if let Some(v6) = nat64_v6 {
        body.push(3);
        body.extend_from_slice(&v6.octets());
    } else if let Ok(v4) = host.parse::<Ipv4Addr>() {
        body.push(1);
        body.extend_from_slice(&v4.octets());
    } else if let Ok(v6) = host.parse::<Ipv6Addr>() {
        body.push(3);
        body.extend_from_slice(&v6.octets());
    } else {
        let hb = host.as_bytes();
        let hlen = hb.len().min(255) as u8;
        body.push(2);
        body.push(hlen);
        body.extend_from_slice(&hb[..hlen as usize]);
    }

    body.extend_from_slice(&proxy_len.to_be_bytes());
    body.extend_from_slice(pb_slice);
    body.extend_from_slice(payload);

    xor_in_place(&mut body, &key);

    let mut out = Vec::with_capacity(16 + body.len());
    out.extend_from_slice(&nonce);
    out.extend_from_slice(&body);
    (out, key)
}

async fn get_ips_from_doh(domain: &str) -> Vec<String> {
    let mut ips = HashSet::new();
    let http = match reqwest::Client::builder()
        .timeout(Duration::from_secs(6))
        .build()
    {
        Ok(c) => c,
        Err(_) => return Vec::new(),
    };

    let urls = [
        format!("https://cloudflare-dns.com/dns-query?name={}&type=A", domain),
        format!("https://dns.google/resolve?name={}&type=A", domain),
    ];

    for url in &urls {
        if let Ok(resp) = http
            .get(url)
            .header("accept", "application/dns-json")
            .send()
            .await
        {
            if let Ok(parsed) = resp.json::<DohResponse>().await {
                if let Some(answers) = parsed.answer {
                    for ans in answers {
                        if let Some(d) = ans.data {
                            let d = d.trim();
                            if d.parse::<IpAddr>().is_ok() {
                                ips.insert(d.to_string());
                            }
                        }
                    }
                }
            }
        }
    }

    if ips.is_empty() {
        if let Ok(addrs) = tokio::net::lookup_host((domain, 443)).await {
            for addr in addrs {
                ips.insert(addr.ip().to_string());
            }
        }
    }

    ips.into_iter().collect()
}

async fn get_country_ip_sb(http: &reqwest::Client, ip: String) -> (String, String, String) {
    let url = format!("{}/{}", GEOIP_URL, ip);
    if let Ok(resp) = http
        .get(&url)
        .header("User-Agent", "Mozilla/5.0")
        .header("Accept", "application/json")
        .send()
        .await
    {
        if resp.status().is_success() {
            if let Ok(data) = resp.json::<GeoSbResponse>().await {
                let code = data
                    .country_code
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or_else(|| "UNKNOWN".to_string())
                    .to_uppercase();
                let country = data
                    .country
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or_else(|| "Unknown".to_string());
                return (ip, code, country);
            }
        }
    }
    (ip, "UNKNOWN".to_string(), "Unknown".to_string())
}

async fn group_ips_by_country(ips: Vec<String>) -> Vec<(String, CountryGroup)> {
    if ips.is_empty() {
        return Vec::new();
    }

    let http = match reqwest::Client::builder()
        .timeout(Duration::from_secs(5))
        .build()
    {
        Ok(c) => c,
        Err(_) => return Vec::new(),
    };

    let mut map: BTreeMap<String, CountryGroup> = BTreeMap::new();
    let mut set = JoinSet::new();
    for ip in ips {
        let client = http.clone();
        set.spawn(async move { get_country_ip_sb(&client, ip).await });
    }

    while let Some(res) = set.join_next().await {
        if let Ok((ip, code, country)) = res {
            let entry = map.entry(code).or_insert_with(|| CountryGroup {
                country,
                ips: Vec::new(),
            });
            entry.ips.push(ip);
        }
    }

    let mut list: Vec<(String, CountryGroup)> = map.into_iter().collect();
    list.sort_by(|a, b| b.1.ips.len().cmp(&a.1.ips.len()));
    list
}

async fn probe_tcp_ping(ip: String, port: u16, timeout: Duration) -> (String, Option<f64>) {
    let Ok(addr_ip) = ip.parse::<IpAddr>() else {
        return (ip, None);
    };
    let addr = SocketAddr::from((addr_ip, port));
    let start = Instant::now();
    match tokio::time::timeout(timeout, TcpStream::connect(addr)).await {
        Ok(Ok(stream)) => {
            let _ = stream.set_nodelay(true);
            drop(stream);
            let ms = start.elapsed().as_secs_f64() * 1000.0;
            (ip, Some(ms))
        }
        _ => (ip, None),
    }
}

async fn ping_ips_last_priority(ips: Vec<String>) -> Vec<(String, Option<f64>)> {
    if ips.is_empty() {
        return Vec::new();
    }
    let mut set = JoinSet::new();
    for ip in ips {
        set.spawn(async move { probe_tcp_ping(ip, TCP_PROBE_PORT, TCP_PROBE_TIMEOUT).await });
    }

    let mut results = Vec::new();
    while let Some(res) = set.join_next().await {
        if let Ok(item) = res {
            results.push(item);
        }
    }

    results.sort_by(|a, b| match (a.1, b.1) {
        (Some(x), Some(y)) => x.partial_cmp(&y).unwrap_or(std::cmp::Ordering::Equal),
        (Some(_), None) => std::cmp::Ordering::Less,
        (None, Some(_)) => std::cmp::Ordering::Greater,
        (None, None) => std::cmp::Ordering::Equal,
    });
    results
}

fn read_line_blocking(prompt_msg: &str) -> String {
    print!("{}", prompt_msg);
    let _ = io::stdout().flush();
    let mut line = String::new();
    let stdin = io::stdin();
    let _ = stdin.lock().read_line(&mut line);
    line.trim().to_string()
}

async fn prompt_nat64_selection() -> Option<Nat64Option> {
    println!("\n=== NAT64 (/96) Prefix Selection ===");
    println!("  0. Disabled (let worker handle NAT64)");
    for (idx, opt) in NAT64_OPTIONS.iter().enumerate() {
        println!("  {}. {} - {}", idx + 1, opt.label, opt.prefix);
    }

    loop {
        let choice = tokio::task::spawn_blocking(|| read_line_blocking("\nSelect NAT64 option: "))
            .await
            .unwrap_or_default();

        if choice == "0" {
            return None;
        }
        if let Ok(num) = choice.parse::<usize>() {
            if num >= 1 && num <= NAT64_OPTIONS.len() {
                let selected = NAT64_OPTIONS[num - 1];
                println!("[+] Selected NAT64: {} ({})", selected.label, selected.prefix);
                return Some(selected);
            }
        }
        println!("[!] Invalid NAT64 selection.");
    }
}

async fn prompt_single_proxy_selection(countries: Vec<(String, CountryGroup)>) -> String {
    if countries.is_empty() {
        println!("[!] No valid IPs found; connecting without PROXY_IP.");
        return String::new();
    }

    println!("\n=== Grouped Countries ===");
    for (idx, (code, grp)) in countries.iter().enumerate() {
        println!(
            "  {}. {} ({}) - {} IPs: {}",
            idx + 1,
            grp.country,
            code,
            grp.ips.len(),
            grp.ips.join(", ")
        );
    }
    println!("  0. No PROXY_IP (direct worker dial)");

    let chosen_group = loop {
        let choice = tokio::task::spawn_blocking(|| read_line_blocking("\nSelect a country number: "))
            .await
            .unwrap_or_default();

        if choice == "0" {
            return String::new();
        }
        if let Ok(num) = choice.parse::<usize>() {
            if num >= 1 && num <= countries.len() {
                break countries[num - 1].clone();
            }
        }
        println!("[!] Invalid country number.");
    };

    let (code, grp) = chosen_group;
    println!(
        "\n[*] Running last-priority ping check for {} ({}) IPs...",
        grp.country, code
    );
    let pinged = ping_ips_last_priority(grp.ips).await;

    println!(
        "\n=== {} ({}) IPs (ping checked last, select one) ===",
        grp.country, code
    );
    for (idx, (ip, ms)) in pinged.iter().enumerate() {
        match ms {
            Some(v) => println!("  {}. {:<16} [ping: {:.1} ms]", idx + 1, ip, v),
            None => println!("  {}. {:<16} [ping: timeout]", idx + 1, ip),
        }
    }
    println!("  0. No PROXY_IP");

    loop {
        let ip_choice = tokio::task::spawn_blocking(|| read_line_blocking("\nSelect an IP number: "))
            .await
            .unwrap_or_default();

        if ip_choice == "0" {
            return String::new();
        }
        if let Ok(num) = ip_choice.parse::<usize>() {
            if num >= 1 && num <= pinged.len() {
                let (ref chosen_ip, ms) = pinged[num - 1];
                match ms {
                    Some(v) => println!("[+] Selected PROXY_IP: {} ({:.1} ms)", chosen_ip, v),
                    None => println!("[+] Selected PROXY_IP: {} (timeout)", chosen_ip),
                }
                return chosen_ip.clone();
            }
        }
        println!("[!] Invalid IP number. Enter a valid number from the list.");
    }
}

fn build_ws_url() -> Option<Url> {
    let clean = CLEAN_IP.trim();
    if clean.is_empty() {
        return None;
    }
    let mut u = Url::parse(WORKER_URL).ok()?;
    let formatted = if clean.contains(':') && !clean.starts_with('[') {
        format!("[{}]", clean)
    } else {
        clean.to_string()
    };
    u.set_host(Some(&formatted)).ok()?;
    Some(u)
}

async fn do_ws_connect(url: Url, host: &str) -> Result<Ws, Box<dyn std::error::Error + Send + Sync>> {
    let mut req = url.as_str().into_client_request()?;
    req.headers_mut().insert("Host", host.parse()?);
    req.headers_mut()
        .insert("Sec-WebSocket-Protocol", SUBPROTO.parse()?);
    let (ws, _) = connect_async(req).await?;

    if let MaybeTlsStream::Plain(s) = ws.get_ref() {
        let _ = s.set_nodelay(true);
    } else if let MaybeTlsStream::Rustls(s) = ws.get_ref() {
        let _ = s.get_ref().0.set_nodelay(true);
    }

    Ok(ws)
}

async fn ws_connect_now() -> Result<Ws, Box<dyn std::error::Error + Send + Sync>> {
    if let Some(url_clean) = build_ws_url() {
        if let Ok(Ok(ws)) =
            tokio::time::timeout(CONNECT_TIMEOUT, do_ws_connect(url_clean, WORKER_HOST)).await
        {
            return Ok(ws);
        }
    }

    let url_direct = Url::parse(WORKER_URL).unwrap();
    match tokio::time::timeout(CONNECT_TIMEOUT, do_ws_connect(url_direct, WORKER_HOST)).await {
        Ok(Ok(ws)) => Ok(ws),
        Ok(Err(e)) => Err(e),
        Err(_) => Err("timeout".into()),
    }
}

fn start_ws_pool(pool_size: usize) -> mpsc::Receiver<Ws> {
    let (tx, rx) = mpsc::channel::<Ws>(pool_size);
    for _ in 0..pool_size {
        let tx_worker = tx.clone();
        tokio::spawn(async move {
            loop {
                if let Ok(ws) = ws_connect_now().await {
                    if tx_worker.send(ws).await.is_err() {
                        break;
                    }
                } else {
                    tokio::time::sleep(Duration::from_millis(200)).await;
                }
            }
        });
    }
    drop(tx);
    rx
}

async fn get_pooled_ws(pool_rx: &mut mpsc::Receiver<Ws>) -> Ws {
    match pool_rx.try_recv() {
        Ok(ws) => ws,
        Err(_) => match tokio::time::timeout(Duration::from_millis(400), pool_rx.recv()).await {
            Ok(Some(ws)) => ws,
            _ => match ws_connect_now().await {
                Ok(ws) => ws,
                Err(_) => pool_rx.recv().await.expect("ws pool closed"),
            },
        },
    }
}

async fn read_exact_t(s: &mut TcpStream, n: usize, t: Duration) -> std::io::Result<Vec<u8>> {
    let mut b = vec![0u8; n];
    tokio::time::timeout(t, s.read_exact(&mut b)).await??;
    Ok(b)
}

async fn socks5_handshake(s: &mut TcpStream) -> std::io::Result<Option<(String, u16)>> {
    let h = match read_exact_t(s, 2, SOCKS_TIMEOUT).await {
        Ok(v) => v,
        Err(_) => return Ok(None),
    };
    if h[0] != 5 {
        return Ok(None);
    }
    let _ = read_exact_t(s, h[1] as usize, SOCKS_TIMEOUT).await?;
    s.write_all(&[5, 0]).await?;

    let q = match read_exact_t(s, 4, SOCKS_TIMEOUT).await {
        Ok(v) => v,
        Err(_) => return Ok(None),
    };
    if q[0] != 5 || q[1] != 1 {
        return Ok(None);
    }

    let host = match q[3] {
        1 => {
            let a = read_exact_t(s, 4, SOCKS_TIMEOUT).await?;
            format!("{}.{}.{}.{}", a[0], a[1], a[2], a[3])
        }
        3 => {
            let l = read_exact_t(s, 1, SOCKS_TIMEOUT).await?[0] as usize;
            let hb = read_exact_t(s, l, SOCKS_TIMEOUT).await?;
            String::from_utf8(hb)
                .map_err(|_| std::io::Error::new(std::io::ErrorKind::InvalidData, "invalid utf8"))?
        }
        4 => {
            let a = read_exact_t(s, 16, SOCKS_TIMEOUT).await?;
            let mut arr = [0u8; 16];
            arr.copy_from_slice(&a);
            Ipv6Addr::from(arr).to_string()
        }
        _ => return Ok(None),
    };
    let pb = read_exact_t(s, 2, SOCKS_TIMEOUT).await?;
    let port = u16::from_be_bytes([pb[0], pb[1]]);
    Ok(Some((host, port)))
}

async fn handle(
    mut local: TcpStream,
    mut ws: Ws,
    proxy_ip: Arc<str>,
    nat64_prefix: Option<Ipv6Addr>,
) {
    let _ = local.set_nodelay(true);

    let addr = match socks5_handshake(&mut local).await {
        Ok(Some(v)) => v,
        _ => {
            let _ = ws.close(None).await;
            let _ = local.shutdown().await;
            return;
        }
    };
    let (host, port) = addr;
    let (resolved_host, nat64_v6) = resolve_target_for_nat64(&host, port, nat64_prefix).await;

    let (init, key) = build_init(&resolved_host, port, &proxy_ip, nat64_v6, &[]);
    if ws.send(Message::Binary(init)).await.is_err() {
        let _ = local.shutdown().await;
        return;
    }

    let mut ack = match tokio::time::timeout(ACK_TIMEOUT, ws.next()).await {
        Ok(Some(Ok(Message::Binary(b)))) => b,
        _ => {
            let _ = local.shutdown().await;
            return;
        }
    };
    if ack.len() < 16 {
        let _ = local.shutdown().await;
        return;
    }

    xor_in_place(&mut ack, &key);
    let mut mac = HmacSha256::new_from_slice(&key).unwrap();
    mac.update(b"OK");
    if ack[..16] != mac.finalize().into_bytes()[..16] {
        let _ = local.shutdown().await;
        return;
    }

    if local.write_all(&[5, 0, 0, 1, 0, 0, 0, 0, 0, 0]).await.is_err() {
        let _ = local.shutdown().await;
        return;
    }

    let (mut ws_sink, mut ws_stream) = ws.split();
    let (mut lr, mut lw) = local.into_split();

    let kc1 = key;
    let up = tokio::spawn(async move {
        let mut buf = vec![0u8; CHUNK_SIZE];
        loop {
            match lr.read(&mut buf).await {
                Ok(0) => {
                    let _ = ws_sink.flush().await;
                    break;
                }
                Ok(n) => {
                    let mut enc = buf[..n].to_vec();
                    xor_in_place(&mut enc, &kc1);
                    if ws_sink.send(Message::Binary(enc)).await.is_err() {
                        break;
                    }
                }
                Err(_) => break,
            }
        }
        let _ = ws_sink.close().await;
    });

    let kc2 = key;
    let down = tokio::spawn(async move {
        while let Some(msg) = ws_stream.next().await {
            match msg {
                Ok(Message::Binary(mut b)) => {
                    if b.is_empty() {
                        continue;
                    }
                    xor_in_place(&mut b, &kc2);
                    if lw.write_all(&b).await.is_err() {
                        break;
                    }
                }
                Ok(Message::Close(_)) | Err(_) => break,
                _ => {}
            }
        }
        let _ = lw.shutdown().await;
    });

    let _ = tokio::join!(up, down);
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    install_crypto_provider();

    let selected_nat64 = prompt_nat64_selection().await;
    let nat64_prefix = selected_nat64.map(|opt| opt.prefix);

    println!("[*] Fetching IPs from {}...", DOMAIN);
    let ips = get_ips_from_doh(DOMAIN).await;
    println!("[*] Found {} IPs. Detecting and grouping countries...", ips.len());

    let countries = group_ips_by_country(ips).await;
    let active_proxy_ip: Arc<str> = prompt_single_proxy_selection(countries).await.into();

    println!(
        "\n[*] SOCKS5 {} -> {} (secret={}, proxy_ip={}, nat64={})",
        LISTEN,
        WORKER_HOST,
        SECRET,
        if active_proxy_ip.is_empty() {
            "none"
        } else {
            active_proxy_ip.as_ref()
        },
        match selected_nat64 {
            Some(opt) => opt.prefix.to_string(),
            None => "none (worker-side)".to_string(),
        }
    );

    let listener = TcpListener::bind(LISTEN).await?;
    let mut pool_rx = start_ws_pool(WS_POOL_SIZE);

    loop {
        let (local, _) = listener.accept().await?;
        let ws = get_pooled_ws(&mut pool_rx).await;
        let proxy_for_conn = Arc::clone(&active_proxy_ip);
        tokio::spawn(async move {
            handle(local, ws, proxy_for_conn, nat64_prefix).await;
        });
    }
}
