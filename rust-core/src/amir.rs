use futures_util::{SinkExt, StreamExt};
use hmac::{Hmac, Mac};
use rand::RngCore;
use sha2::Sha256;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::os::unix::io::AsRawFd;
use std::sync::atomic::{AtomicI64, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::net::{TcpSocket, TcpStream};
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::{client_async_tls_with_config, Connector, MaybeTlsStream, WebSocketStream};
use url::Url;

pub type HmacSha256 = Hmac<Sha256>;
pub type WsStream = WebSocketStream<MaybeTlsStream<TcpStream>>;

pub const MAX_CHUNK: usize = 262_144; // 256 KB
pub const CONNECT_TIMEOUT: Duration = Duration::from_secs(10);
pub const CLEAN_TIMEOUT: Duration = Duration::from_secs(6);
pub const ACK_TIMEOUT: Duration = Duration::from_secs(10);

#[derive(Clone, Debug)]
pub struct AmirConfig {
    pub uuid: String,
    pub worker_host: String,
    pub worker_url: String,
    pub clean_ip: String,
    pub use_clean_ip: bool,
    pub socks_port: u16,
    pub subprotocol: String,
}

#[derive(Default)]
pub struct CoreStats {
    pub rx_bytes: AtomicU64,
    pub tx_bytes: AtomicU64,
    pub active_tunnels: AtomicI64,
    pub total_tunnels: AtomicU64,
}

impl CoreStats {
    pub fn reset(&self) {
        self.rx_bytes.store(0, Ordering::Relaxed);
        self.tx_bytes.store(0, Ordering::Relaxed);
        self.active_tunnels.store(0, Ordering::Relaxed);
        self.total_tunnels.store(0, Ordering::Relaxed);
    }

    pub fn add_rx(&self, n: u64) {
        self.rx_bytes.fetch_add(n, Ordering::Relaxed);
    }

    pub fn add_tx(&self, n: u64) {
        self.tx_bytes.fetch_add(n, Ordering::Relaxed);
    }

    pub fn on_open(&self) {
        self.active_tunnels.fetch_add(1, Ordering::Relaxed);
        self.total_tunnels.fetch_add(1, Ordering::Relaxed);
    }

    pub fn on_close(&self) {
        let prev = self.active_tunnels.fetch_sub(1, Ordering::Relaxed);
        if prev <= 0 {
            self.active_tunnels.store(0, Ordering::Relaxed);
        }
    }
}

pub struct TunnelGuard {
    stats: Arc<CoreStats>,
}

impl TunnelGuard {
    pub fn new(stats: Arc<CoreStats>) -> Self {
        stats.on_open();
        Self { stats }
    }
}

impl Drop for TunnelGuard {
    fn drop(&mut self) {
        self.stats.on_close();
    }
}

#[inline]
pub fn derive_key(uuid: &str, nonce: &[u8; 16]) -> [u8; 16] {
    let tb = uuid.as_bytes();
    let mut k = [0u8; 16];
    if tb.is_empty() {
        return *nonce;
    }
    for i in 0..16 {
        k[i] = tb[i % tb.len()] ^ nonce[i];
    }
    k
}

#[inline]
pub fn xor_in_place(buf: &mut [u8], key: &[u8; 16]) {
    let chunks = buf.chunks_exact_mut(16);
    for chunk in chunks {
        for i in 0..16 {
            chunk[i] ^= key[i];
        }
    }
    let rem_start = buf.len() & !15;
    for (i, b) in buf[rem_start..].iter_mut().enumerate() {
        *b ^= key[i];
    }
}

pub fn build_init(uuid: &str, host: &str, port: u16) -> (Vec<u8>, [u8; 16]) {
    let mut nonce = [0u8; 16];
    rand::thread_rng().fill_bytes(&mut nonce);
    let key = derive_key(uuid, &nonce);

    let mut body = Vec::with_capacity(64);
    body.push(1u8); // TCP
    body.extend_from_slice(&port.to_be_bytes());

    if let Ok(v4) = host.parse::<Ipv4Addr>() {
        body.push(1);
        body.extend_from_slice(&v4.octets());
    } else if let Ok(v6) = host.parse::<Ipv6Addr>() {
        body.push(3);
        body.extend_from_slice(&v6.octets());
    } else {
        let hb = host.as_bytes();
        let len = hb.len().min(255);
        body.push(2);
        body.push(len as u8);
        body.extend_from_slice(&hb[..len]);
    }

    let mut enc = body;
    xor_in_place(&mut enc, &key);

    let mut mac = HmacSha256::new_from_slice(&key).expect("HMAC-SHA256 accepts 16-byte key");
    mac.update(&enc);
    let tag = mac.finalize().into_bytes();

    let mut out = Vec::with_capacity(16 + enc.len() + 8);
    out.extend_from_slice(&nonce);
    out.extend_from_slice(&enc);
    out.extend_from_slice(&tag[..8]);
    (out, key)
}

pub fn verify_ack(ack: &[u8], key: &[u8; 16]) -> bool {
    if ack.len() < 16 {
        return false;
    }
    let mut mac = HmacSha256::new_from_slice(key).expect("HMAC-SHA256 accepts 16-byte key");
    mac.update(b"OK");
    let expect = mac.finalize().into_bytes();
    let mut diff = 0u8;
    for i in 0..16 {
        diff |= (ack[i] ^ key[i]) ^ expect[i];
    }
    diff == 0
}

pub struct AmirDialer {
    tls_config: Arc<rustls::ClientConfig>,
}

impl AmirDialer {
    pub fn new() -> Self {
        let _ = rustls::crypto::ring::default_provider().install_default();
        let mut root_store = rustls::RootCertStore::empty();
        root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
        let tls_config = rustls::ClientConfig::builder()
            .with_root_certificates(root_store)
            .with_no_client_auth();
        Self {
            tls_config: Arc::new(tls_config),
        }
    }

    async fn connect_protected_tcp(addr: SocketAddr) -> std::io::Result<TcpStream> {
        let socket = if addr.is_ipv4() {
            TcpSocket::new_v4()?
        } else {
            TcpSocket::new_v6()?
        };
        crate::protect_fd(socket.as_raw_fd());
        let stream = socket.connect(addr).await?;
        let _ = stream.set_nodelay(true);
        Ok(stream)
    }

    async fn dial_ws_addr(
        &self,
        addr: SocketAddr,
        ws_url: &str,
        worker_host: &str,
        subprotocol: &str,
        is_tls: bool,
    ) -> Result<WsStream, String> {
        let tcp = Self::connect_protected_tcp(addr)
            .await
            .map_err(|e| format!("TCP connect failed: {e}"))?;

        let mut req = ws_url
            .into_client_request()
            .map_err(|e| format!("WS request error: {e}"))?;
        if let Ok(hv) = worker_host.parse() {
            req.headers_mut().insert("Host", hv);
        }
        if let Ok(sp) = subprotocol.parse() {
            req.headers_mut().insert("Sec-WebSocket-Protocol", sp);
        }

        let connector = if is_tls {
            Connector::Rustls(Arc::clone(&self.tls_config))
        } else {
            Connector::Plain
        };

        let (ws, _) = client_async_tls_with_config(req, tcp, None, Some(connector))
            .await
            .map_err(|e| format!("TLS/WS handshake failed: {e}"))?;
        Ok(ws)
    }

    async fn ws_connect(&self, cfg: &AmirConfig) -> Result<WsStream, String> {
        let normalized_url = if cfg.worker_url.starts_with("ws://")
            || cfg.worker_url.starts_with("wss://")
        {
            cfg.worker_url.clone()
        } else {
            format!("wss://{}/", cfg.worker_host.trim())
        };

        let parsed = Url::parse(&normalized_url).map_err(|e| format!("Invalid worker URL: {e}"))?;
        let is_tls = parsed.scheme().eq_ignore_ascii_case("wss")
            || parsed.scheme().eq_ignore_ascii_case("https");
        let port = parsed.port_or_known_default().unwrap_or(if is_tls { 443 } else { 80 });
        let host = if cfg.worker_host.trim().is_empty() {
            parsed.host_str().unwrap_or("").to_string()
        } else {
            cfg.worker_host.trim().to_string()
        };
        let subproto = if cfg.subprotocol.trim().is_empty() {
            "chat.v2"
        } else {
            cfg.subprotocol.trim()
        };

        // 1. Try Clean IP first (exact SNI & Host = worker_host, TCP connects to clean_ip)
        let mut clean_err: Option<String> = None;
        if cfg.use_clean_ip && !cfg.clean_ip.trim().is_empty() {
            let clean = cfg.clean_ip.trim();
            if let Ok(ip) = clean.parse::<IpAddr>() {
                let addr = SocketAddr::new(ip, port);
                match tokio::time::timeout(
                    CLEAN_TIMEOUT,
                    self.dial_ws_addr(addr, &normalized_url, &host, subproto, is_tls),
                )
                .await
                {
                    Ok(Ok(ws)) => return Ok(ws),
                    Ok(Err(e)) => clean_err = Some(e),
                    Err(_) => clean_err = Some("Clean IP timeout".to_string()),
                }
            }
        }

        // 2. Fallback to direct Worker host
        let addrs: Vec<SocketAddr> = tokio::time::timeout(
            CONNECT_TIMEOUT,
            tokio::net::lookup_host((host.as_str(), port)),
        )
        .await
        .map_err(|_| "DNS resolve timeout for worker host".to_string())?
        .map_err(|e| format!("Worker DNS failed: {e}"))?
        .collect();

        let mut last_err = clean_err.unwrap_or_else(|| "No addresses resolved for worker".to_string());
        for addr in addrs {
            match tokio::time::timeout(
                CONNECT_TIMEOUT,
                self.dial_ws_addr(addr, &normalized_url, &host, subproto, is_tls),
            )
            .await
            {
                Ok(Ok(ws)) => return Ok(ws),
                Ok(Err(e)) => last_err = e,
                Err(_) => last_err = "Direct worker timeout".to_string(),
            }
        }
        Err(last_err)
    }

    pub async fn open_tunnel(
        &self,
        cfg: &AmirConfig,
        target_host: &str,
        target_port: u16,
    ) -> Result<(WsStream, [u8; 16]), String> {
        let mut ws = self.ws_connect(cfg).await?;
        let (init, key) = build_init(cfg.uuid.trim(), target_host, target_port);
        ws.send(Message::Binary(init))
            .await
            .map_err(|e| format!("AMIR init send failed: {e}"))?;

        let ack = match tokio::time::timeout(ACK_TIMEOUT, ws.next()).await {
            Ok(Some(Ok(Message::Binary(b)))) => b,
            Ok(Some(Ok(_))) => return Err("Unexpected non-binary ACK frame".to_string()),
            Ok(Some(Err(e))) => return Err(format!("ACK read error: {e}")),
            Ok(None) => return Err("Worker closed before ACK".to_string()),
            Err(_) => return Err("AMIR ACK timeout".to_string()),
        };

        if !verify_ack(&ack, &key) {
            return Err("Invalid AMIR HMAC ACK".to_string());
        }
        Ok((ws, key))
    }

    pub async fn measure_latency(&self, cfg: &AmirConfig) -> Result<i64, String> {
        let start = Instant::now();
        let (mut ws, _) = self.open_tunnel(cfg, "8.8.8.8", 443).await?;
        let elapsed = start.elapsed().as_millis().max(1) as i64;
        let _ = ws.close(None).await;
        Ok(elapsed)
    }
}
