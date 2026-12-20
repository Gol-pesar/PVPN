use crate::sni_spoof::{
    derive_same_zone_spoof_host, is_valid_sni_host, normalize_sni_host, spawn_decoy_client_hello,
    DualHostCertVerifier, SniSplitTcpStream,
};
use hmac::{Hmac, Mac};
use rand::{Rng, RngCore};
use rustls::pki_types::ServerName;
use sha2::Sha256;
use std::collections::HashMap;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};
use std::os::unix::io::AsRawFd;
use std::pin::Pin;
use std::sync::atomic::{AtomicI64, AtomicU64, Ordering};
use std::sync::{Arc, Mutex as StdMutex};
use std::task::{Context, Poll};
use std::time::{Duration, Instant};
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt, BufReader, ReadBuf, ReadHalf, WriteHalf};
use tokio::net::{TcpSocket, TcpStream};
use tokio::sync::{mpsc, watch, Mutex};
use tokio::task::JoinSet;
use tokio_rustls::client::TlsStream;
use tokio_rustls::TlsConnector;
use url::Url;

pub type HmacSha256 = Hmac<Sha256>;
pub type RawWsStream = (BufReader<ReadHalf<TransportStream>>, Arc<Mutex<WriteHalf<TransportStream>>>);

pub const DEFAULT_CLEAN_IPS: &[&str] = &[
    "172.67.70.244",
    "104.16.132.229",
    "104.17.70.14",
    "188.114.96.1",
];
pub const DEFAULT_SUBPROTOS: &[&str] = &["chat.v2", "chat", "superchat", "echo"];
pub const CHUNK_SIZE: usize = 65_536; // 64 KB
pub const READER_BUF_SIZE: usize = CHUNK_SIZE * 2; // 128 KB
pub const SOCKET_BUFFER_BYTES: u32 = 512 * 1024; // 512 KB high-BDP socket buffers
pub const WS_POOL_SIZE: usize = 16;
pub const AMIR2_WS_POOL_SIZE: usize = 20;
pub const WS_POOL_MAX_AGE: Duration = Duration::from_secs(45);
pub const MAX_PARALLEL_RACE_CLEAN_IPS: usize = 6;
pub const MAX_PARALLEL_RACE_DIRECT_IPS: usize = 4;
pub const RACE_STAGGER_MS: u64 = 30;
pub const CONNECT_TIMEOUT: Duration = Duration::from_secs(6);
pub const AMIR2_CONNECT_TIMEOUT: Duration = Duration::from_secs(5);
pub const ACK_TIMEOUT: Duration = Duration::from_secs(6);
pub const AMIR2_ACK_TIMEOUT: Duration = Duration::from_secs(5);
pub const POOL_WAIT_TIMEOUT: Duration = Duration::from_millis(60);
pub const AMIR2_POOL_WAIT_TIMEOUT: Duration = Duration::from_millis(50);
pub const POOL_RETRY_BACKOFF: Duration = Duration::from_millis(40);
pub const AMIR2_POOL_RETRY_BACKOFF: Duration = Duration::from_millis(35);
pub const WORKER_DNS_CACHE_TTL: Duration = Duration::from_secs(60);
pub const SNI_REJECT_CACHE_TTL: Duration = Duration::from_secs(600);
pub const DECOY_CLIENT_HELLO_COOLDOWN: Duration = Duration::from_secs(15);
pub const DEFAULT_SNI_SPOOF_HOST: &str = "www.speedtest.net";
pub const AMIR2_SUBPROTO: &str = "chat.v2";

#[derive(Clone, Debug)]
pub struct AmirConfig {
    pub uuid: String,
    pub worker_host: String,
    pub worker_url: String,
    pub clean_ip: String,
    pub use_clean_ip: bool,
    pub socks_port: u16,
    pub subprotocol: String,
    pub is_amir2: bool,
    pub proxy_ip: String,
    pub nat64_prefix: String,
    pub allow_lan: bool,
    pub upstream_enabled: bool,
    pub upstream_type: String,
    pub upstream_host: String,
    pub upstream_port: u16,
    pub upstream_user: String,
    pub upstream_pass: String,
    pub sni_spoof_enabled: bool,
    pub sni_spoof_host: String,
}

impl AmirConfig {
    pub fn upstream_usable(&self) -> bool {
        self.upstream_enabled && !self.upstream_host.trim().is_empty() && self.upstream_port > 0
    }

    pub fn resolved_sni_spoof_host(&self) -> String {
        let normalized = normalize_sni_host(&self.sni_spoof_host);
        if is_valid_sni_host(&normalized) {
            normalized
        } else {
            DEFAULT_SNI_SPOOF_HOST.to_string()
        }
    }

    pub fn sni_spoof_usable(&self) -> bool {
        self.sni_spoof_enabled && is_valid_sni_host(&self.resolved_sni_spoof_host())
    }
    pub fn clean_ips(&self) -> Vec<IpAddr> {
        let parsed: Vec<IpAddr> = self
            .clean_ip
            .split(|c: char| c == ',' || c == ';' || c.is_whitespace())
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .filter_map(|s| s.parse::<IpAddr>().ok())
            .collect();
        if parsed.is_empty() && !self.clean_ip.trim().is_empty() {
            DEFAULT_CLEAN_IPS
                .iter()
                .filter_map(|s| s.parse::<IpAddr>().ok())
                .collect()
        } else {
            parsed
        }
    }

    pub fn subprotocols(&self) -> Vec<String> {
        let list: Vec<String> = self
            .subprotocol
            .split(|c: char| c == ',' || c == ';' || c == '\n' || c == '\r')
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .map(|s| s.to_string())
            .collect();
        if list.is_empty() {
            DEFAULT_SUBPROTOS.iter().map(|s| (*s).to_string()).collect()
        } else {
            list
        }
    }

    pub fn pool_size(&self) -> usize {
        if self.is_amir2 {
            AMIR2_WS_POOL_SIZE
        } else {
            WS_POOL_SIZE
        }
    }

    pub fn connect_timeout(&self) -> Duration {
        if self.is_amir2 {
            AMIR2_CONNECT_TIMEOUT
        } else {
            CONNECT_TIMEOUT
        }
    }

    pub fn ack_timeout(&self) -> Duration {
        if self.is_amir2 {
            AMIR2_ACK_TIMEOUT
        } else {
            ACK_TIMEOUT
        }
    }

    pub fn pool_wait_timeout(&self) -> Duration {
        if self.is_amir2 {
            AMIR2_POOL_WAIT_TIMEOUT
        } else {
            POOL_WAIT_TIMEOUT
        }
    }

    pub fn pool_retry_backoff(&self) -> Duration {
        if self.is_amir2 {
            AMIR2_POOL_RETRY_BACKOFF
        } else {
            POOL_RETRY_BACKOFF
        }
    }

    pub fn pick_subprotocol(&self) -> String {
        let list = self.subprotocols();
        if self.is_amir2 {
            if list.len() == 1 {
                list[0].clone()
            } else {
                AMIR2_SUBPROTO.to_string()
            }
        } else {
            let mut rng = rand::thread_rng();
            list[rng.gen_range(0..list.len())].clone()
        }
    }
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

pub enum TransportStream {
    Tls(TlsStream<SniSplitTcpStream>),
    Plain(TcpStream),
}

impl AsyncRead for TransportStream {
    fn poll_read(
        self: Pin<&mut Self>,
        cx: &mut Context<'_>,
        buf: &mut ReadBuf<'_>,
    ) -> Poll<std::io::Result<()>> {
        match self.get_mut() {
            TransportStream::Tls(s) => Pin::new(s).poll_read(cx, buf),
            TransportStream::Plain(s) => Pin::new(s).poll_read(cx, buf),
        }
    }
}

impl AsyncWrite for TransportStream {
    fn poll_write(
        self: Pin<&mut Self>,
        cx: &mut Context<'_>,
        buf: &[u8],
    ) -> Poll<std::io::Result<usize>> {
        match self.get_mut() {
            TransportStream::Tls(s) => Pin::new(s).poll_write(cx, buf),
            TransportStream::Plain(s) => Pin::new(s).poll_write(cx, buf),
        }
    }

    fn poll_flush(self: Pin<&mut Self>, cx: &mut Context<'_>) -> Poll<std::io::Result<()>> {
        match self.get_mut() {
            TransportStream::Tls(s) => Pin::new(s).poll_flush(cx),
            TransportStream::Plain(s) => Pin::new(s).poll_flush(cx),
        }
    }

    fn poll_shutdown(self: Pin<&mut Self>, cx: &mut Context<'_>) -> Poll<std::io::Result<()>> {
        match self.get_mut() {
            TransportStream::Tls(s) => Pin::new(s).poll_shutdown(cx),
            TransportStream::Plain(s) => Pin::new(s).poll_shutdown(cx),
        }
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

/// 128-bit SIMD-friendly in-place XOR matching latest AMIR core
#[inline(always)]
pub fn xor_in_place(data: &mut [u8], key: &[u8; 16]) {
    let k = u128::from_ne_bytes(*key);
    let mut chunks = data.chunks_exact_mut(16);

    for chunk in &mut chunks {
        let arr: [u8; 16] = (&*chunk).try_into().unwrap();
        let block = u128::from_ne_bytes(arr) ^ k;
        chunk.copy_from_slice(&block.to_ne_bytes());
    }

    for (i, b) in chunks.into_remainder().iter_mut().enumerate() {
        *b ^= key[i];
    }
}

#[inline(always)]
fn fused_xor_and_mask_copy(src: &[u8], dst: &mut [u8], amir_key: Option<&[u8; 16]>, mask: [u8; 4]) {
    match amir_key {
        Some(k) => {
            let mut combined = [0u8; 16];
            for i in 0..16 {
                combined[i] = k[i] ^ mask[i & 3];
            }
            let c128 = u128::from_ne_bytes(combined);
            let n = src.len();
            let fast_end = n & !15;
            let mut i = 0;
            while i < fast_end {
                let block = u128::from_ne_bytes(src[i..i + 16].try_into().unwrap()) ^ c128;
                dst[i..i + 16].copy_from_slice(&block.to_ne_bytes());
                i += 16;
            }
            for j in fast_end..n {
                dst[j] = src[j] ^ combined[j & 15];
            }
        }
        None => {
            for (i, &b) in src.iter().enumerate() {
                dst[i] = b ^ mask[i & 3];
            }
        }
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

pub fn parse_nat64_prefix96(prefix: &str) -> Option<Ipv6Addr> {
    let trimmed = prefix.trim();
    if trimmed.is_empty() {
        return None;
    }
    let clean = trimmed
        .strip_suffix("/96")
        .or_else(|| trimmed.strip_suffix("/96"))
        .unwrap_or(trimmed)
        .trim();
    clean.parse::<Ipv6Addr>().ok()
}

pub fn ipv4_to_nat64(prefix: Ipv6Addr, v4: Ipv4Addr) -> Ipv6Addr {
    let mut octets = prefix.octets();
    octets[12..16].copy_from_slice(&v4.octets());
    Ipv6Addr::from(octets)
}

pub async fn resolve_target_for_nat64(
    host: &str,
    port: u16,
    nat64_prefix: Option<Ipv6Addr>,
) -> Option<Ipv6Addr> {
    let prefix = nat64_prefix?;
    if let Ok(v4) = host.parse::<Ipv4Addr>() {
        return Some(ipv4_to_nat64(prefix, v4));
    }
    if host.parse::<Ipv6Addr>().is_ok() {
        return None;
    }
    match tokio::time::timeout(
        Duration::from_secs(3),
        tokio::net::lookup_host((host, port)),
    )
    .await
    {
        Ok(Ok(addrs)) => {
            for addr in addrs {
                if let IpAddr::V4(v4) = addr.ip() {
                    if !v4.is_private() && !v4.is_loopback() && !v4.is_link_local() && !v4.is_unspecified() {
                        return Some(ipv4_to_nat64(prefix, v4));
                    }
                }
            }
            None
        }
        _ => None,
    }
}

/// Exact AMIR2 / AMIR2.1 init frame builder (from AMIR2.1 core):
/// body = [1u8 (TCP)] [port: u16 BE] [atyp + addr] [proxy_len: u16 BE] [proxy_ip] [payload]
/// out  = [nonce: 16B] [XOR(body, key)] (no trailing 8-byte HMAC tag)
pub fn build_init_v2(
    secret: &str,
    host: &str,
    port: u16,
    proxy_ip: &str,
    payload: &[u8],
    nat64_v6: Option<Ipv6Addr>,
) -> (Vec<u8>, [u8; 16]) {
    let mut nonce = [0u8; 16];
    rand::thread_rng().fill_bytes(&mut nonce);
    let key = derive_key(secret, &nonce);

    let proxy_trimmed = proxy_ip.trim();
    let pb = proxy_trimmed.as_bytes();
    let proxy_len = u16::try_from(pb.len()).unwrap_or(0);
    let pb_slice = &pb[..proxy_len as usize];

    let mut body = Vec::with_capacity(64 + pb_slice.len() + payload.len());
    body.push(1u8); // TCP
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

fn base64_encode(input: &[u8]) -> String {
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(((input.len() + 2) / 3) * 4);
    let mut i = 0;
    while i < input.len() {
        let b0 = input[i] as u32;
        let has_b1 = i + 1 < input.len();
        let has_b2 = i + 2 < input.len();
        let b1 = if has_b1 { input[i + 1] as u32 } else { 0 };
        let b2 = if has_b2 { input[i + 2] as u32 } else { 0 };
        let n = (b0 << 16) | (b1 << 8) | b2;
        out.push(TABLE[((n >> 18) & 63) as usize] as char);
        out.push(TABLE[((n >> 12) & 63) as usize] as char);
        out.push(if has_b1 { TABLE[((n >> 6) & 63) as usize] as char } else { '=' });
        out.push(if has_b2 { TABLE[(n & 63) as usize] as char } else { '=' });
        i += 3;
    }
    out
}

fn base64_encode_16(input: &[u8; 16]) -> String {
    base64_encode(input)
}

/// Full-duplex RFC 6455 WebSocket writer with 128-bit fused AMIR XOR + WS mask and 64 KB chunks.
pub struct AmirWriter {
    writer: Arc<Mutex<WriteHalf<TransportStream>>>,
    key: [u8; 16],
    tx_buf: Vec<u8>,
}

impl AmirWriter {
    async fn write_frame(&mut self, opcode: u8, data: &[u8], encrypt: bool) -> std::io::Result<()> {
        let len = data.len();
        let header_len = if len < 126 {
            2 + 4
        } else if len <= 65_535 {
            4 + 4
        } else {
            10 + 4
        };
        let total = header_len + len;
        if self.tx_buf.len() < total {
            self.tx_buf.resize(total, 0);
        }

        self.tx_buf[0] = 0x80 | (opcode & 0x0F);
        let mut p = 1usize;
        if len < 126 {
            self.tx_buf[p] = 0x80 | (len as u8);
            p += 1;
        } else if len <= 65_535 {
            self.tx_buf[p] = 0x80 | 126;
            self.tx_buf[p + 1..p + 3].copy_from_slice(&(len as u16).to_be_bytes());
            p += 3;
        } else {
            self.tx_buf[p] = 0x80 | 127;
            self.tx_buf[p + 1..p + 9].copy_from_slice(&(len as u64).to_be_bytes());
            p += 9;
        }

        let mut mask = [0u8; 4];
        rand::thread_rng().fill_bytes(&mut mask);
        self.tx_buf[p..p + 4].copy_from_slice(&mask);
        p += 4;

        if len > 0 {
            let k_opt = if encrypt { Some(&self.key) } else { None };
            fused_xor_and_mask_copy(data, &mut self.tx_buf[p..total], k_opt, mask);
        }

        let mut guard = self.writer.lock().await;
        guard.write_all(&self.tx_buf[..total]).await?;
        guard.flush().await
    }

    pub async fn send_plaintext(&mut self, data: &[u8]) -> std::io::Result<()> {
        let mut pos = 0;
        while pos < data.len() {
            let end = (pos + CHUNK_SIZE).min(data.len());
            self.write_frame(0x2, &data[pos..end], true).await?;
            pos = end;
        }
        Ok(())
    }

    pub async fn close_clean(&mut self) {
        let _ = self.write_frame(0x8, &[], false).await;
    }
}

/// Full-duplex RFC 6455 WebSocket reader with 128-bit in-place AMIR XOR decryption.
pub struct AmirReader {
    reader: BufReader<ReadHalf<TransportStream>>,
    writer_for_pong: Arc<Mutex<WriteHalf<TransportStream>>>,
    key: [u8; 16],
}

impl AmirReader {
    async fn read_message(&mut self, decrypt: bool) -> std::io::Result<Option<Vec<u8>>> {
        let mut fragmented: Option<Vec<u8>> = None;
        loop {
            let mut h2 = [0u8; 2];
            match self.reader.read_exact(&mut h2).await {
                Ok(_) => {}
                Err(e) if e.kind() == std::io::ErrorKind::UnexpectedEof => return Ok(None),
                Err(e) => return Err(e),
            }

            let fin = (h2[0] & 0x80) != 0;
            let opcode = h2[0] & 0x0F;
            let masked = (h2[1] & 0x80) != 0;
            let mut len = (h2[1] & 0x7F) as u64;
            if len == 126 {
                let mut b = [0u8; 2];
                self.reader.read_exact(&mut b).await?;
                len = u16::from_be_bytes(b) as u64;
            } else if len == 127 {
                let mut b = [0u8; 8];
                self.reader.read_exact(&mut b).await?;
                len = u64::from_be_bytes(b);
            }
            if len > 16 * 1024 * 1024 {
                return Err(std::io::Error::new(
                    std::io::ErrorKind::InvalidData,
                    "ws frame too large",
                ));
            }
            let payload_len = len as usize;
            let mask = if masked {
                let mut m = [0u8; 4];
                self.reader.read_exact(&mut m).await?;
                Some(m)
            } else {
                None
            };

            let mut payload = vec![0u8; payload_len];
            if payload_len > 0 {
                self.reader.read_exact(&mut payload).await?;
                if let Some(m) = mask {
                    for (i, b) in payload.iter_mut().enumerate() {
                        *b ^= m[i & 3];
                    }
                }
            }

            match opcode {
                0x8 => return Ok(None),
                0x9 => {
                    let mut pong = Vec::with_capacity(6 + payload_len.min(125));
                    let plen = payload_len.min(125);
                    let mut pm = [0u8; 4];
                    rand::thread_rng().fill_bytes(&mut pm);
                    pong.push(0x8A);
                    pong.push(0x80 | (plen as u8));
                    pong.extend_from_slice(&pm);
                    for i in 0..plen {
                        pong.push(payload[i] ^ pm[i & 3]);
                    }
                    let mut guard = self.writer_for_pong.lock().await;
                    let _ = guard.write_all(&pong).await;
                    let _ = guard.flush().await;
                }
                0xA => {}
                0x2 | 0x0 => {
                    if fin && fragmented.is_none() {
                        if decrypt && !payload.is_empty() {
                            xor_in_place(&mut payload, &self.key);
                        }
                        return Ok(Some(payload));
                    } else {
                        let acc = fragmented.get_or_insert_with(|| Vec::with_capacity(payload_len * 2));
                        acc.extend_from_slice(&payload);
                        if fin {
                            let mut full = fragmented.take().unwrap();
                            if decrypt && !full.is_empty() {
                                xor_in_place(&mut full, &self.key);
                            }
                            return Ok(Some(full));
                        }
                    }
                }
                _ => {}
            }
        }
    }

    pub async fn read_plaintext(&mut self) -> std::io::Result<Option<Vec<u8>>> {
        self.read_message(true).await
    }
}

pub struct AmirSession {
    pub reader: AmirReader,
    pub writer: AmirWriter,
}

impl AmirSession {
    pub fn split(self) -> (AmirReader, AmirWriter) {
        (self.reader, self.writer)
    }
}

struct PooledWs {
    stream: RawWsStream,
    created_at: Instant,
}

/// High-concurrency pre-warmed WebSocket connection pool (`WS_POOL_SIZE = 16`, `AMIR2 = 20`).
/// Keeps TLS + WebSocket upgraded connections hot across parallel tasks for 0ms stream startup,
/// with automatic 45s stale connection eviction.
pub struct WsPool {
    rx: Arc<Mutex<mpsc::Receiver<PooledWs>>>,
    dialer: Arc<AmirDialer>,
    cfg: Arc<AmirConfig>,
}

impl WsPool {
    pub fn start(
        cfg: Arc<AmirConfig>,
        dialer: Arc<AmirDialer>,
        pool_size: usize,
        rt: &tokio::runtime::Handle,
        shutdown_rx: watch::Receiver<bool>,
    ) -> Arc<Self> {
        let size = pool_size.max(1);
        let (tx, rx) = mpsc::channel::<PooledWs>(size);

        for idx in 0..size {
            let tx_worker = tx.clone();
            let cfg_c = Arc::clone(&cfg);
            let dialer_c = Arc::clone(&dialer);
            let mut shut = shutdown_rx.clone();
            let initial_stagger = Duration::from_millis((idx as u64) * 18);
            rt.spawn(async move {
                if !initial_stagger.is_zero() {
                    tokio::select! {
                        _ = shut.changed() => return,
                        _ = tokio::time::sleep(initial_stagger) => {}
                    }
                }
                loop {
                    if *shut.borrow() {
                        break;
                    }
                    let conn_res = tokio::select! {
                        _ = shut.changed() => break,
                        res = dialer_c.ws_connect(&cfg_c) => res,
                    };
                    match conn_res {
                        Ok(ws) => {
                            let pooled = PooledWs {
                                stream: ws,
                                created_at: Instant::now(),
                            };
                            let sent = tokio::select! {
                                _ = shut.changed() => false,
                                res = tx_worker.send(pooled) => res.is_ok(),
                            };
                            if !sent {
                                break;
                            }
                        }
                        Err(_) => {
                            let backoff = cfg_c.pool_retry_backoff();
                            tokio::select! {
                                _ = shut.changed() => break,
                                _ = tokio::time::sleep(backoff) => {}
                            }
                        }
                    }
                }
            });
        }

        Arc::new(Self {
            rx: Arc::new(Mutex::new(rx)),
            dialer,
            cfg,
        })
    }

    pub async fn acquire(&self) -> Result<(RawWsStream, bool), String> {
        {
            let mut guard = self.rx.lock().await;
            while let Ok(pooled) = guard.try_recv() {
                if pooled.created_at.elapsed() < WS_POOL_MAX_AGE {
                    return Ok((pooled.stream, true));
                }
            }
            if let Ok(Some(pooled)) = tokio::time::timeout(self.cfg.pool_wait_timeout(), guard.recv()).await {
                if pooled.created_at.elapsed() < WS_POOL_MAX_AGE {
                    return Ok((pooled.stream, true));
                }
            }
        }
        let fresh = self.dialer.ws_connect(&self.cfg).await?;
        Ok((fresh, false))
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum SniAttemptKind {
    Direct,
    CustomSpoof,
    SameZoneSpoof,
    SplitWorkerSni,
}

struct SniAttempt {
    kind: SniAttemptKind,
    sni_host: String,
    surgical_split: bool,
    cache_key: Option<String>,
}

enum DialAttemptError {
    SniRejected(String),
    Fatal(String),
}

pub struct AmirDialer {
    tls_config: Arc<rustls::ClientConfig>,
    dns_cache: StdMutex<HashMap<(String, u16), (Vec<SocketAddr>, Instant)>>,
    clean_ip_rtt_ms: StdMutex<HashMap<IpAddr, u64>>,
    sni_rejected_cache: StdMutex<HashMap<String, Instant>>,
    decoy_last_sent: StdMutex<HashMap<(IpAddr, String), Instant>>,
}

impl AmirDialer {
    pub fn new() -> Self {
        let _ = rustls::crypto::ring::default_provider().install_default();
        let mut root_store = rustls::RootCertStore::empty();
        root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
        let mut tls_config = rustls::ClientConfig::builder()
            .with_root_certificates(root_store)
            .with_no_client_auth();
        tls_config.alpn_protocols = vec![b"http/1.1".to_vec()];
        Self {
            tls_config: Arc::new(tls_config),
            dns_cache: StdMutex::new(HashMap::new()),
            clean_ip_rtt_ms: StdMutex::new(HashMap::new()),
            sni_rejected_cache: StdMutex::new(HashMap::new()),
            decoy_last_sent: StdMutex::new(HashMap::new()),
        }
    }

    pub fn clear_sni_spoof_cache(&self) {
        if let Ok(mut cache) = self.sni_rejected_cache.lock() {
            cache.clear();
        }
        if let Ok(mut decoy) = self.decoy_last_sent.lock() {
            decoy.clear();
        }
    }

    fn is_sni_stage_rejected(&self, key: &str) -> bool {
        let mut cache = self.sni_rejected_cache.lock().unwrap();
        if let Some(&expires) = cache.get(key) {
            if Instant::now() < expires {
                return true;
            }
            cache.remove(key);
        }
        false
    }

    fn mark_sni_stage_rejected(&self, key: String) {
        let mut cache = self.sni_rejected_cache.lock().unwrap();
        if cache.len() > 128 {
            let now = Instant::now();
            cache.retain(|_, exp| *exp > now);
        }
        cache.insert(key, Instant::now() + SNI_REJECT_CACHE_TTL);
    }

    fn maybe_spawn_decoy(&self, addr: SocketAddr, fake_sni: &str) {
        let key = (addr.ip(), fake_sni.to_string());
        let should_fire = {
            let mut map = self.decoy_last_sent.lock().unwrap();
            let now = Instant::now();
            if let Some(&last) = map.get(&key) {
                if now.saturating_duration_since(last) < DECOY_CLIENT_HELLO_COOLDOWN {
                    false
                } else {
                    map.insert(key, now);
                    true
                }
            } else {
                if map.len() > 64 {
                    map.clear();
                }
                map.insert(key, now);
                true
            }
        };
        if should_fire {
            spawn_decoy_client_hello(addr, fake_sni.to_string());
        }
    }

    fn build_sni_attempt_plan(
        &self,
        cfg: &AmirConfig,
        worker_host: &str,
        is_tls: bool,
    ) -> Vec<SniAttempt> {
        let clean_worker = normalize_sni_host(worker_host);
        let fallback_host = if clean_worker.is_empty() {
            worker_host.trim().to_string()
        } else {
            clean_worker.clone()
        };
        if !is_tls || !cfg.sni_spoof_usable() {
            return vec![SniAttempt {
                kind: SniAttemptKind::Direct,
                sni_host: fallback_host,
                surgical_split: false,
                cache_key: None,
            }];
        }

        let mut attempts = Vec::with_capacity(3);
        let requested_sni = cfg.resolved_sni_spoof_host();

        // Stage 1: Custom spoofed SNI (same-zone custom domains / CF SaaS / CDN origins)
        if !requested_sni.is_empty() && requested_sni != clean_worker {
            let key1 = format!("custom|{clean_worker}|{requested_sni}");
            if !self.is_sni_stage_rejected(&key1) {
                attempts.push(SniAttempt {
                    kind: SniAttemptKind::CustomSpoof,
                    sni_host: requested_sni.clone(),
                    surgical_split: false,
                    cache_key: Some(key1),
                });
            }
        }

        // Stage 2: Same-zone wildcard sibling (e.g. www.<parent>) + surgical SNI record split
        if let Some(same_zone) = derive_same_zone_spoof_host(&clean_worker) {
            if same_zone != requested_sni && same_zone != clean_worker {
                let key2 = format!("zone|{clean_worker}|{same_zone}");
                if !self.is_sni_stage_rejected(&key2) {
                    attempts.push(SniAttempt {
                        kind: SniAttemptKind::SameZoneSpoof,
                        sni_host: same_zone,
                        surgical_split: true,
                        cache_key: Some(key2),
                    });
                }
            }
        }

        // Stage 3: Cloudflare-safe worker SNI sliced surgically across 3 TLS Handshake records (zero 421)
        attempts.push(SniAttempt {
            kind: SniAttemptKind::SplitWorkerSni,
            sni_host: fallback_host,
            surgical_split: true,
            cache_key: None,
        });
        attempts
    }

    fn order_clean_ips(&self, clean_ips: &[IpAddr]) -> Vec<IpAddr> {
        if clean_ips.len() <= 1 {
            return clean_ips.to_vec();
        }
        let scores = self.clean_ip_rtt_ms.lock().unwrap();
        let mut scored: Vec<(IpAddr, u64)> = clean_ips
            .iter()
            .map(|&ip| (ip, scores.get(&ip).copied().unwrap_or(200)))
            .collect();
        drop(scores);
        scored.sort_by_key(|&(_, ms)| ms);
        // 80% stick with the lowest-RTT Clean IP; 20% probe another candidate to adapt to network shifts
        let mut rng = rand::thread_rng();
        if rng.gen_range(0..5) == 0 && scored.len() > 1 {
            let pick = rng.gen_range(1..scored.len());
            scored.swap(0, pick);
        }
        scored.into_iter().map(|(ip, _)| ip).collect()
    }

    fn record_clean_ip_rtt(&self, ip: IpAddr, rtt_ms: u64) {
        let mut scores = self.clean_ip_rtt_ms.lock().unwrap();
        let next = match scores.get(&ip).copied() {
            Some(prev) => (prev * 3 + rtt_ms) / 4,
            None => rtt_ms,
        };
        scores.insert(ip, next.max(1));
    }

    fn penalize_clean_ip(&self, ip: IpAddr) {
        let mut scores = self.clean_ip_rtt_ms.lock().unwrap();
        let prev = scores.get(&ip).copied().unwrap_or(200);
        scores.insert(ip, prev.saturating_add(1_500).min(10_000));
    }

    async fn resolve_worker_addrs(&self, host: &str, port: u16, timeout: Duration) -> Result<Vec<SocketAddr>, String> {
        let cache_key = (host.to_string(), port);
        {
            let cache = self.dns_cache.lock().unwrap();
            if let Some((addrs, expires)) = cache.get(&cache_key) {
                if Instant::now() < *expires && !addrs.is_empty() {
                    return Ok(addrs.clone());
                }
            }
        }
        let addrs: Vec<SocketAddr> = tokio::time::timeout(
            timeout,
            tokio::net::lookup_host((host, port)),
        )
        .await
        .map_err(|_| "DNS resolve timeout for worker host".to_string())?
        .map_err(|e| format!("Worker DNS failed: {e}"))?
        .collect();
        if !addrs.is_empty() {
            let mut cache = self.dns_cache.lock().unwrap();
            if cache.len() > 64 {
                cache.clear();
            }
            cache.insert(cache_key, (addrs.clone(), Instant::now() + WORKER_DNS_CACHE_TTL));
        }
        Ok(addrs)
    }

    async fn connect_protected_tcp(addr: SocketAddr) -> std::io::Result<TcpStream> {
        let socket = if addr.is_ipv4() {
            TcpSocket::new_v4()?
        } else {
            TcpSocket::new_v6()?
        };
        crate::protect_fd(socket.as_raw_fd());
        let _ = socket.set_recv_buffer_size(SOCKET_BUFFER_BYTES);
        let _ = socket.set_send_buffer_size(SOCKET_BUFFER_BYTES);
        let stream = socket.connect(addr).await?;
        let _ = stream.set_nodelay(true);
        Ok(stream)
    }

    async fn read_http_line(reader: &mut BufReader<ReadHalf<TransportStream>>) -> std::io::Result<String> {
        let mut line = Vec::with_capacity(128);
        loop {
            let mut b = [0u8; 1];
            reader.read_exact(&mut b).await?;
            if b[0] == b'\n' {
                if line.last() == Some(&b'\r') {
                    line.pop();
                }
                return Ok(String::from_utf8_lossy(&line).into_owned());
            }
            if line.len() < 4096 {
                line.push(b[0]);
            }
        }
    }

    async fn read_tcp_ascii_line(stream: &mut TcpStream) -> std::io::Result<String> {
        let mut line = Vec::with_capacity(128);
        loop {
            let mut b = [0u8; 1];
            stream.read_exact(&mut b).await?;
            if b[0] == b'\n' {
                if line.last() == Some(&b'\r') {
                    line.pop();
                }
                return Ok(String::from_utf8_lossy(&line).into_owned());
            }
            if line.len() < 4096 {
                line.push(b[0]);
            }
        }
    }

    async fn connect_via_upstream(
        &self,
        cfg: &AmirConfig,
        target_host: &str,
        target_port: u16,
        timeout: Duration,
    ) -> Result<TcpStream, String> {
        let proxy_host = cfg.upstream_host.trim();
        let proxy_addrs = self
            .resolve_worker_addrs(proxy_host, cfg.upstream_port, timeout)
            .await
            .map_err(|e| format!("Upstream DNS failed: {e}"))?;
        let mut tcp = None;
        let mut last_err = "Upstream proxy unreachable".to_string();
        for pa in proxy_addrs {
            match Self::connect_protected_tcp(pa).await {
                Ok(s) => {
                    tcp = Some(s);
                    break;
                }
                Err(e) => last_err = format!("Upstream TCP connect failed: {e}"),
            }
        }
        let mut stream = tcp.ok_or(last_err)?;
        let clean_target = target_host.replace(['\r', '\n'], "").trim().to_string();

        if cfg.upstream_type.eq_ignore_ascii_case("socks5") {
            let has_auth = !cfg.upstream_user.is_empty() || !cfg.upstream_pass.is_empty();
            let greeting: &[u8] = if has_auth { &[5, 2, 0, 2] } else { &[5, 1, 0] };
            stream.write_all(greeting).await.map_err(|e| format!("Upstream SOCKS5 write failed: {e}"))?;
            let mut resp = [0u8; 2];
            stream.read_exact(&mut resp).await.map_err(|e| format!("Upstream SOCKS5 read failed: {e}"))?;
            if resp[0] != 5 {
                return Err("Upstream SOCKS5 invalid version".to_string());
            }
            match resp[1] {
                0 => {}
                2 => {
                    let ub = cfg.upstream_user.as_bytes();
                    let pb = cfg.upstream_pass.as_bytes();
                    if ub.len() > 255 || pb.len() > 255 {
                        return Err("Upstream SOCKS5 credentials too long".to_string());
                    }
                    let mut auth = Vec::with_capacity(3 + ub.len() + pb.len());
                    auth.push(1);
                    auth.push(ub.len() as u8);
                    auth.extend_from_slice(ub);
                    auth.push(pb.len() as u8);
                    auth.extend_from_slice(pb);
                    stream.write_all(&auth).await.map_err(|e| format!("Upstream SOCKS5 auth write failed: {e}"))?;
                    let mut aresp = [0u8; 2];
                    stream.read_exact(&mut aresp).await.map_err(|e| format!("Upstream SOCKS5 auth read failed: {e}"))?;
                    if aresp[0] != 1 || aresp[1] != 0 {
                        return Err("Upstream SOCKS5 authentication failed".to_string());
                    }
                }
                _ => return Err("Upstream SOCKS5 auth rejected".to_string()),
            }

            let mut req = Vec::with_capacity(32 + clean_target.len());
            req.extend_from_slice(&[5, 1, 0]);
            if let Ok(v4) = clean_target.parse::<Ipv4Addr>() {
                req.push(1);
                req.extend_from_slice(&v4.octets());
            } else if let Ok(v6) = clean_target.parse::<Ipv6Addr>() {
                req.push(4);
                req.extend_from_slice(&v6.octets());
            } else {
                let hb = clean_target.as_bytes();
                let len = hb.len().min(255);
                req.push(3);
                req.push(len as u8);
                req.extend_from_slice(&hb[..len]);
            }
            req.extend_from_slice(&target_port.to_be_bytes());
            stream.write_all(&req).await.map_err(|e| format!("Upstream SOCKS5 connect write failed: {e}"))?;

            let mut hdr = [0u8; 4];
            stream.read_exact(&mut hdr).await.map_err(|e| format!("Upstream SOCKS5 reply failed: {e}"))?;
            if hdr[0] != 5 || hdr[1] != 0 {
                return Err(format!("Upstream SOCKS5 CONNECT failed (rep={})", hdr[1]));
            }
            let skip = match hdr[3] {
                1 => 4usize,
                3 => {
                    let mut l = [0u8; 1];
                    stream.read_exact(&mut l).await.map_err(|e| format!("Upstream SOCKS5 atyp len failed: {e}"))?;
                    l[0] as usize
                }
                4 => 16usize,
                _ => return Err("Upstream SOCKS5 unknown reply ATYP".to_string()),
            };
            let mut discard = vec![0u8; skip + 2];
            stream.read_exact(&mut discard).await.map_err(|e| format!("Upstream SOCKS5 tail read failed: {e}"))?;
        } else {
            let authority = if clean_target.contains(':') && !clean_target.starts_with('[') {
                format!("[{clean_target}]:{target_port}")
            } else {
                format!("{clean_target}:{target_port}")
            };
            let mut req = format!(
                "CONNECT {authority} HTTP/1.1\r\nHost: {authority}\r\nProxy-Connection: Keep-Alive\r\n"
            );
            if !cfg.upstream_user.is_empty() || !cfg.upstream_pass.is_empty() {
                let cu = cfg.upstream_user.replace(['\r', '\n'], "");
                let cp = cfg.upstream_pass.replace(['\r', '\n'], "");
                let b64 = base64_encode(format!("{cu}:{cp}").as_bytes());
                req.push_str(&format!("Proxy-Authorization: Basic {b64}\r\n"));
            }
            req.push_str("\r\n");
            stream.write_all(req.as_bytes()).await.map_err(|e| format!("Upstream HTTP write failed: {e}"))?;
            stream.flush().await.map_err(|e| format!("Upstream HTTP flush failed: {e}"))?;

            let status = Self::read_tcp_ascii_line(&mut stream)
                .await
                .map_err(|e| format!("Upstream HTTP read failed: {e}"))?;
            if !status.contains(" 200") {
                return Err(format!("Upstream HTTP CONNECT rejected: {status}"));
            }
            for _ in 0..64 {
                let line = Self::read_tcp_ascii_line(&mut stream)
                    .await
                    .map_err(|e| format!("Upstream HTTP header read failed: {e}"))?;
                if line.is_empty() {
                    break;
                }
            }
        }
        Ok(stream)
    }

    async fn dial_ws_tcp_attempt(
        &self,
        tcp: TcpStream,
        path_and_query: &str,
        worker_host: &str,
        port: u16,
        subprotocol: &str,
        is_tls: bool,
        attempt: &SniAttempt,
    ) -> Result<RawWsStream, DialAttemptError> {
        let is_spoof_stage = match attempt.kind {
            SniAttemptKind::CustomSpoof | SniAttemptKind::SameZoneSpoof => true,
            SniAttemptKind::Direct | SniAttemptKind::SplitWorkerSni => false,
        };

        let stream = if is_tls {
            let effective_sni = attempt.sni_host.as_str();
            let sni = ServerName::try_from(effective_sni.to_string())
                .map_err(|_| DialAttemptError::Fatal(format!("Invalid SNI host: {effective_sni}")))?;
            let clean_worker = normalize_sni_host(worker_host);
            let tls_cfg = if !clean_worker.is_empty() && !effective_sni.eq_ignore_ascii_case(&clean_worker) {
                DualHostCertVerifier::build_tls_config(&clean_worker)
                    .map_err(DialAttemptError::Fatal)?
            } else {
                Arc::clone(&self.tls_config)
            };
            let connector = TlsConnector::from(tls_cfg);
            let split_tcp = SniSplitTcpStream::new(tcp, attempt.surgical_split);
            let tls = connector.connect(sni, split_tcp).await.map_err(|e| {
                let msg = format!("TLS handshake failed: {e}");
                if is_spoof_stage {
                    DialAttemptError::SniRejected(msg)
                } else {
                    DialAttemptError::Fatal(msg)
                }
            })?;
            TransportStream::Tls(tls)
        } else {
            TransportStream::Plain(tcp)
        };

        let (rh, wh) = tokio::io::split(stream);
        let mut reader = BufReader::with_capacity(READER_BUF_SIZE, rh);
        let writer = Arc::new(Mutex::new(wh));

        let mut ws_key_raw = [0u8; 16];
        rand::thread_rng().fill_bytes(&mut ws_key_raw);
        let ws_key = base64_encode_16(&ws_key_raw);

        let host_hdr = if (is_tls && port == 443) || (!is_tls && port == 80) {
            worker_host.to_string()
        } else {
            format!("{worker_host}:{port}")
        };
        let req = format!(
            "GET {path_and_query} HTTP/1.1\r\n\
             Host: {host_hdr}\r\n\
             User-Agent: Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36\r\n\
             Upgrade: websocket\r\n\
             Connection: Upgrade\r\n\
             Sec-WebSocket-Key: {ws_key}\r\n\
             Sec-WebSocket-Version: 13\r\n\
             Sec-WebSocket-Protocol: {subprotocol}\r\n\
             \r\n"
        );
        {
            let mut wg = writer.lock().await;
            wg.write_all(req.as_bytes())
                .await
                .map_err(|e| DialAttemptError::Fatal(format!("WS upgrade write failed: {e}")))?;
            wg.flush()
                .await
                .map_err(|e| DialAttemptError::Fatal(format!("WS upgrade flush failed: {e}")))?;
        }

        let status = Self::read_http_line(&mut reader)
            .await
            .map_err(|e| DialAttemptError::Fatal(format!("WS upgrade read failed: {e}")))?;
        if !status.contains(" 101") {
            let msg = format!("WS upgrade rejected: {status}");
            if is_spoof_stage && (status.contains(" 421") || status.contains(" 403")) {
                return Err(DialAttemptError::SniRejected(msg));
            }
            return Err(DialAttemptError::Fatal(msg));
        }
        loop {
            let line = Self::read_http_line(&mut reader)
                .await
                .map_err(|e| DialAttemptError::Fatal(format!("WS header read failed: {e}")))?;
            if line.is_empty() {
                break;
            }
        }

        Ok((reader, writer))
    }

    async fn dial_ws_addr_with_sni(
        &self,
        cfg: &AmirConfig,
        addr: Option<SocketAddr>,
        upstream_target: Option<&str>,
        path_and_query: &str,
        worker_host: &str,
        port: u16,
        subprotocol: &str,
        is_tls: bool,
        connect_timeout: Duration,
    ) -> Result<RawWsStream, String> {
        if is_tls && cfg.sni_spoof_usable() && !cfg.upstream_usable() {
            if let Some(peer) = addr {
                let fake_sni = cfg.resolved_sni_spoof_host();
                self.maybe_spawn_decoy(peer, &fake_sni);
            }
        }

        let attempts = self.build_sni_attempt_plan(cfg, worker_host, is_tls);
        let mut last_err = "WebSocket dial failed".to_string();

        for (idx, attempt) in attempts.iter().enumerate() {
            let has_next = idx + 1 < attempts.len();
            let tcp = if cfg.upstream_usable() {
                let target = upstream_target.unwrap_or(worker_host);
                self.connect_via_upstream(cfg, target, port, connect_timeout).await?
            } else if let Some(sock_addr) = addr {
                Self::connect_protected_tcp(sock_addr)
                    .await
                    .map_err(|e| format!("TCP connect failed: {e}"))?
            } else {
                return Err("No target address available".to_string());
            };

            match self
                .dial_ws_tcp_attempt(
                    tcp,
                    path_and_query,
                    worker_host,
                    port,
                    subprotocol,
                    is_tls,
                    attempt,
                )
                .await
            {
                Ok(ws) => return Ok(ws),
                Err(DialAttemptError::SniRejected(msg)) if has_next => {
                    if let Some(ref key) = attempt.cache_key {
                        self.mark_sni_stage_rejected(key.clone());
                    }
                    last_err = msg;
                    continue;
                }
                Err(DialAttemptError::SniRejected(msg)) | Err(DialAttemptError::Fatal(msg)) => {
                    return Err(msg);
                }
            }
        }
        Err(last_err)
    }

    async fn race_ws_addrs(
        self: &Arc<Self>,
        cfg: &AmirConfig,
        addrs: Vec<SocketAddr>,
        use_ip_as_upstream_target: bool,
        path_and_query: &str,
        host: &str,
        port: u16,
        subproto: &str,
        is_tls: bool,
        connect_timeout: Duration,
        record_rtt: bool,
    ) -> Result<RawWsStream, String> {
        if addrs.is_empty() {
            return Err("No target addresses to dial".to_string());
        }
        if addrs.len() == 1 {
            let addr = addrs[0];
            let dial_start = Instant::now();
            let ip_str = addr.ip().to_string();
            let upstream_opt = if use_ip_as_upstream_target {
                Some(ip_str.as_str())
            } else {
                None
            };
            let dial_future = self.dial_ws_addr_with_sni(
                cfg,
                Some(addr),
                upstream_opt,
                path_and_query,
                host,
                port,
                subproto,
                is_tls,
                connect_timeout,
            );
            return match tokio::time::timeout(connect_timeout, dial_future).await {
                Ok(Ok(pair)) => {
                    if record_rtt {
                        self.record_clean_ip_rtt(addr.ip(), dial_start.elapsed().as_millis() as u64);
                    }
                    Ok(pair)
                }
                Ok(Err(e)) => {
                    if record_rtt {
                        self.penalize_clean_ip(addr.ip());
                    }
                    Err(e)
                }
                Err(_) => {
                    if record_rtt {
                        self.penalize_clean_ip(addr.ip());
                    }
                    Err("Endpoint dial timeout".to_string())
                }
            };
        }

        let mut set: JoinSet<Result<(IpAddr, RawWsStream, u64), (IpAddr, String)>> = JoinSet::new();
        for (idx, addr) in addrs.into_iter().enumerate() {
            let dialer = Arc::clone(self);
            let cfg_owned = cfg.clone();
            let pq_owned = path_and_query.to_string();
            let host_owned = host.to_string();
            let sub_owned = subproto.to_string();
            let stagger = Duration::from_millis((idx as u64) * RACE_STAGGER_MS);

            set.spawn(async move {
                if !stagger.is_zero() {
                    tokio::time::sleep(stagger).await;
                }
                let dial_start = Instant::now();
                let ip = addr.ip();
                let ip_str = ip.to_string();
                let upstream_opt = if use_ip_as_upstream_target {
                    Some(ip_str.as_str())
                } else {
                    None
                };
                let dial_future = dialer.dial_ws_addr_with_sni(
                    &cfg_owned,
                    Some(addr),
                    upstream_opt,
                    &pq_owned,
                    &host_owned,
                    port,
                    &sub_owned,
                    is_tls,
                    connect_timeout,
                );
                match tokio::time::timeout(connect_timeout, dial_future).await {
                    Ok(Ok(pair)) => Ok((ip, pair, dial_start.elapsed().as_millis() as u64)),
                    Ok(Err(e)) => Err((ip, e)),
                    Err(_) => Err((ip, "Endpoint dial timeout".to_string())),
                }
            });
        }

        let mut last_err = "All parallel dial candidates failed".to_string();
        while let Some(joined) = set.join_next().await {
            match joined {
                Ok(Ok((ip, pair, rtt_ms))) => {
                    if record_rtt {
                        self.record_clean_ip_rtt(ip, rtt_ms);
                    }
                    set.abort_all();
                    return Ok(pair);
                }
                Ok(Err((ip, e))) => {
                    if record_rtt {
                        self.penalize_clean_ip(ip);
                    }
                    last_err = e;
                }
                Err(_) => {}
            }
        }
        Err(last_err)
    }

    pub async fn ws_connect(self: &Arc<Self>, cfg: &AmirConfig) -> Result<RawWsStream, String> {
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
        let path_and_query = match parsed.query() {
            Some(q) => format!("{}?{q}", parsed.path()),
            None => {
                if parsed.path().is_empty() {
                    "/".to_string()
                } else {
                    parsed.path().to_string()
                }
            }
        };
        let subproto = cfg.pick_subprotocol();
        let connect_timeout = cfg.connect_timeout();

        let mut clean_err: Option<String> = None;
        if cfg.use_clean_ip {
            let clean_ips = cfg.clean_ips();
            if !clean_ips.is_empty() {
                let ordered = self.order_clean_ips(&clean_ips);
                let race_addrs: Vec<SocketAddr> = ordered
                    .into_iter()
                    .take(MAX_PARALLEL_RACE_CLEAN_IPS)
                    .map(|ip| SocketAddr::new(ip, port))
                    .collect();
                match self
                    .race_ws_addrs(
                        cfg,
                        race_addrs,
                        true,
                        &path_and_query,
                        &host,
                        port,
                        &subproto,
                        is_tls,
                        connect_timeout,
                        true,
                    )
                    .await
                {
                    Ok(pair) => return Ok(pair),
                    Err(e) => clean_err = Some(e),
                }
            }
        }

        if cfg.upstream_usable() {
            let dial_future = self.dial_ws_addr_with_sni(
                cfg,
                None,
                Some(&host),
                &path_and_query,
                &host,
                port,
                &subproto,
                is_tls,
                connect_timeout,
            );
            return match tokio::time::timeout(connect_timeout, dial_future).await {
                Ok(res) => res,
                Err(_) => Err(clean_err.unwrap_or_else(|| "Upstream proxy worker timeout".to_string())),
            };
        }

        let addrs = self.resolve_worker_addrs(&host, port, connect_timeout).await?;
        let direct_ips: Vec<IpAddr> = addrs.iter().map(|a| a.ip()).collect();
        let ordered_direct = self.order_clean_ips(&direct_ips);
        let race_direct: Vec<SocketAddr> = ordered_direct
            .into_iter()
            .take(MAX_PARALLEL_RACE_DIRECT_IPS)
            .map(|ip| SocketAddr::new(ip, port))
            .collect();

        match self
            .race_ws_addrs(
                cfg,
                race_direct,
                false,
                &path_and_query,
                &host,
                port,
                &subproto,
                is_tls,
                connect_timeout,
                true,
            )
            .await
        {
            Ok(pair) => Ok(pair),
            Err(e) => Err(clean_err.unwrap_or(e)),
        }
    }

    async fn handshake_amir(
        raw_ws: RawWsStream,
        cfg: &AmirConfig,
        target_host: &str,
        target_port: u16,
    ) -> Result<AmirSession, String> {
        let (reader_half, writer_arc) = raw_ws;
        let secret = cfg.uuid.trim();
        let (init, key) = if cfg.is_amir2 {
            // Always send empty payload in AMIR2/AMIR2.1 init (exact main.rs wire behavior) so TLS ClientHello
            // is never dropped/corrupted on Worker proxy-IP fallback (prevents ERR_SSL_PROTOCOL_ERROR).
            let nat64_prefix = parse_nat64_prefix96(&cfg.nat64_prefix);
            let nat64_v6 = resolve_target_for_nat64(target_host, target_port, nat64_prefix).await;
            build_init_v2(secret, target_host, target_port, &cfg.proxy_ip, &[], nat64_v6)
        } else {
            build_init(secret, target_host, target_port)
        };

        let mut writer = AmirWriter {
            writer: Arc::clone(&writer_arc),
            key,
            tx_buf: Vec::with_capacity(16_384),
        };
        let mut reader = AmirReader {
            reader: reader_half,
            writer_for_pong: writer_arc,
            key,
        };

        writer
            .write_frame(0x2, &init, false)
            .await
            .map_err(|e| format!("AMIR init send failed: {e}"))?;

        let ack = match tokio::time::timeout(cfg.ack_timeout(), reader.read_message(false)).await {
            Ok(Ok(Some(b))) => b,
            Ok(Ok(None)) => return Err("Worker closed before ACK".to_string()),
            Ok(Err(e)) => return Err(format!("ACK read error: {e}")),
            Err(_) => return Err("AMIR ACK timeout".to_string()),
        };

        if !verify_ack(&ack, &key) {
            return Err("Invalid AMIR HMAC ACK".to_string());
        }

        Ok(AmirSession { reader, writer })
    }

    pub async fn open_tunnel_with_pool(
        self: &Arc<Self>,
        pool: Option<&WsPool>,
        cfg: &AmirConfig,
        target_host: &str,
        target_port: u16,
    ) -> Result<AmirSession, String> {
        if let Some(p) = pool {
            let (raw_ws, from_pool) = p.acquire().await?;
            match Self::handshake_amir(raw_ws, cfg, target_host, target_port).await {
                Ok(sess) => return Ok(sess),
                Err(err) if from_pool => {
                    // Pooled WS may have gone stale at Cloudflare edge — transparently redial once
                    let fresh = self.ws_connect(cfg).await.map_err(|_| err)?;
                    return Self::handshake_amir(fresh, cfg, target_host, target_port).await;
                }
                Err(err) => return Err(err),
            }
        }
        let raw_ws = self.ws_connect(cfg).await?;
        Self::handshake_amir(raw_ws, cfg, target_host, target_port).await
    }

    pub async fn open_tunnel(
        self: &Arc<Self>,
        cfg: &AmirConfig,
        target_host: &str,
        target_port: u16,
    ) -> Result<AmirSession, String> {
        self.open_tunnel_with_pool(None, cfg, target_host, target_port).await
    }

    pub async fn measure_latency(self: &Arc<Self>, cfg: &AmirConfig) -> Result<i64, String> {
        let start = Instant::now();
        let mut sess = self.open_tunnel(cfg, "8.8.8.8", 443).await?;
        let elapsed = start.elapsed().as_millis().max(1) as i64;
        sess.writer.close_clean().await;
        Ok(elapsed)
    }
}
