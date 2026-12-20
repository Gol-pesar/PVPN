use rand::RngCore;
use rustls::client::danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier};
use rustls::client::WebPkiServerVerifier;
use rustls::pki_types::{CertificateDer, ServerName, UnixTime};
use rustls::{DigitallySignedStruct, Error as RustlsError, RootCertStore, SignatureScheme};
use std::collections::VecDeque;
use std::future::Future;
use std::net::{IpAddr, SocketAddr};
use std::os::unix::io::AsRawFd;
use std::pin::Pin;
use std::sync::Arc;
use std::task::{Context, Poll};
use std::time::Duration;
use tokio::io::{AsyncRead, AsyncWrite, AsyncWriteExt, ReadBuf};
use tokio::net::{TcpSocket, TcpStream};
use tokio::time::Sleep;

/// Exact static segments ported from ClientHelloMaker (517-byte TLS 1.3 ClientHello template).
/// Layout (total 517 bytes for sni_len <= 219):
///   [0..11)              static1 (TLS Record hdr 0x16 0x03 0x01 len=512 + CH hdr len=508 + ver 0x03 0x03)
///   [11..43)             32-byte random
///   [43..44)             0x20 (32-byte session_id length)
///   [44..76)             32-byte session_id
///   [76..120)            static3 (ciphers + compression + ext_len + SNI ext type 0x0000)
///   [120..127+sni_len)   SNI extension value (u16 ext_len, u16 list_len, 0x00, u16 name_len, sni)
///   [..+135)             static4 (TLS 1.3 extensions up to X25519 key_share length 0x0020)
///   [..+32)              32-byte X25519 key_share
///   [..+2)               0x0015 (padding extension type)
///   [..+2+(219-sni_len)) u16 pad_len + zero padding
const CH_STATIC1: &[u8] = &[
    0x16, 0x03, 0x01, 0x02, 0x00, 0x01, 0x00, 0x01, 0xfc, 0x03, 0x03,
];

const CH_STATIC2: u8 = 0x20;

const CH_STATIC3: &[u8] = &[
    0x00, 0x24, 0x13, 0x02, 0x13, 0x03, 0x13, 0x01, 0xc0, 0x2c, 0xc0, 0x30, 0xc0, 0x2b, 0xc0, 0x2f,
    0xcc, 0xa9, 0xcc, 0xa8, 0xc0, 0x24, 0xc0, 0x28, 0xc0, 0x23, 0xc0, 0x27, 0x00, 0x9f, 0x00, 0x9e,
    0x00, 0x6b, 0x00, 0x67, 0x00, 0xff, 0x01, 0x00, 0x01, 0x8f, 0x00, 0x00,
];

const CH_STATIC4: &[u8] = &[
    0x00, 0x0b, 0x00, 0x04, 0x03, 0x00, 0x01, 0x02, 0x00, 0x0a, 0x00, 0x16, 0x00, 0x14, 0x00, 0x1d,
    0x00, 0x17, 0x00, 0x1e, 0x00, 0x19, 0x00, 0x18, 0x01, 0x00, 0x01, 0x01, 0x01, 0x02, 0x01, 0x03,
    0x01, 0x04, 0x00, 0x23, 0x00, 0x00, 0x00, 0x10, 0x00, 0x0e, 0x00, 0x0c, 0x02, 0x68, 0x32, 0x08,
    0x68, 0x74, 0x74, 0x70, 0x2f, 0x31, 0x2e, 0x31, 0x00, 0x16, 0x00, 0x00, 0x00, 0x17, 0x00, 0x00,
    0x00, 0x0d, 0x00, 0x2a, 0x00, 0x28, 0x04, 0x03, 0x05, 0x03, 0x06, 0x03, 0x08, 0x07, 0x08, 0x08,
    0x08, 0x09, 0x08, 0x0a, 0x08, 0x0b, 0x08, 0x04, 0x08, 0x05, 0x08, 0x06, 0x04, 0x01, 0x05, 0x01,
    0x06, 0x01, 0x03, 0x03, 0x03, 0x01, 0x03, 0x02, 0x04, 0x02, 0x05, 0x02, 0x06, 0x02, 0x00, 0x2b,
    0x00, 0x05, 0x04, 0x03, 0x04, 0x03, 0x03, 0x00, 0x2d, 0x00, 0x02, 0x01, 0x01, 0x00, 0x33, 0x00,
    0x26, 0x00, 0x24, 0x00, 0x1d, 0x00, 0x20,
];

const CH_STATIC5: &[u8] = &[0x00, 0x15];

const MULTI_TENANT_WORKER_SUFFIXES: &[&str] = &[
    ".workers.dev",
    ".pages.dev",
    ".trycloudflare.com",
    ".cfargotunnel.com",
    ".vercel.app",
    ".netlify.app",
    ".herokuapp.com",
    ".onrender.com",
    ".azurewebsites.net",
    ".amazonaws.com",
    ".googleusercontent.com",
    ".github.io",
    ".gitlab.io",
    ".fly.dev",
    ".railway.app",
];

const TWO_LABEL_PUBLIC_SUFFIXES: &[&str] = &[
    "co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au", "co.nz", "co.jp",
    "ne.jp", "or.jp", "co.kr", "com.br", "com.mx", "com.tr", "com.cn", "com.hk", "com.tw",
    "com.sg", "com.my", "com.ar", "co.in", "co.id", "co.il", "co.za", "co.ir", "ac.ir",
    "org.ir", "net.ir", "gov.ir",
];

/// Builds a realistic 517-byte TLS 1.3 ClientHello carrying `target_sni` (exact ClientHelloMaker format).
pub fn build_fake_client_hello(target_sni: &str) -> Option<Vec<u8>> {
    let sni = normalize_sni_host(target_sni);
    let sni_bytes = sni.as_bytes();
    if sni_bytes.is_empty() || sni_bytes.len() > 219 {
        return None;
    }

    let mut rnd = [0u8; 32];
    let mut sess_id = [0u8; 32];
    let mut key_share = [0u8; 32];
    let mut rng = rand::thread_rng();
    rng.fill_bytes(&mut rnd);
    rng.fill_bytes(&mut sess_id);
    rng.fill_bytes(&mut key_share);

    let sni_len = sni_bytes.len() as u16;
    let pad_len = (219 - sni_bytes.len()) as u16;

    let mut out = Vec::with_capacity(517);
    out.extend_from_slice(CH_STATIC1);
    out.extend_from_slice(&rnd);
    out.push(CH_STATIC2);
    out.extend_from_slice(&sess_id);
    out.extend_from_slice(CH_STATIC3);
    out.extend_from_slice(&(sni_len + 5).to_be_bytes());
    out.extend_from_slice(&(sni_len + 3).to_be_bytes());
    out.push(0x00);
    out.extend_from_slice(&sni_len.to_be_bytes());
    out.extend_from_slice(sni_bytes);
    out.extend_from_slice(CH_STATIC4);
    out.extend_from_slice(&key_share);
    out.extend_from_slice(CH_STATIC5);
    out.extend_from_slice(&pad_len.to_be_bytes());
    out.resize(out.len() + pad_len as usize, 0u8);
    Some(out)
}

/// Normalizes a user-supplied SNI hostname (strips scheme, path, port, trailing dots, lowercases).
pub fn normalize_sni_host(raw: &str) -> String {
    let mut s = raw.trim();
    for prefix in ["https://", "http://", "wss://", "ws://"] {
        if s.len() >= prefix.len() && s[..prefix.len()].eq_ignore_ascii_case(prefix) {
            s = &s[prefix.len()..];
            break;
        }
    }
    if let Some(idx) = s.find('/') {
        s = &s[..idx];
    }
    if let Some(idx) = s.find('?') {
        s = &s[..idx];
    }
    if let Some(idx) = s.find('#') {
        s = &s[..idx];
    }
    if let Some(idx) = s.find(':') {
        s = &s[..idx];
    }
    s.trim().trim_end_matches('.').to_ascii_lowercase()
}

pub fn is_valid_sni_host(raw: &str) -> bool {
    let host = normalize_sni_host(raw);
    if host.len() < 3 || host.len() > 253 || !host.contains('.') {
        return false;
    }
    if host.parse::<IpAddr>().is_ok() {
        return false;
    }
    for label in host.split('.') {
        if label.is_empty() || label.len() > 63 {
            return false;
        }
        let bytes = label.as_bytes();
        if bytes[0] == b'-' || bytes[bytes.len() - 1] == b'-' {
            return false;
        }
        if !bytes
            .iter()
            .all(|b| b.is_ascii_alphanumeric() || *b == b'-')
        {
            return false;
        }
    }
    true
}

/// Derives a Cloudflare same-zone wildcard sibling hostname (e.g. `api.example.com` -> `www.example.com`).
/// Returns `None` for multi-tenant PaaS hosts like `*.workers.dev` where sibling subdomains belong to other accounts.
pub fn derive_same_zone_spoof_host(worker_host: &str) -> Option<String> {
    let lower = normalize_sni_host(worker_host);
    if !is_valid_sni_host(&lower) {
        return None;
    }
    for suffix in MULTI_TENANT_WORKER_SUFFIXES {
        if lower.ends_with(suffix) {
            return None;
        }
    }
    let labels: Vec<&str> = lower.split('.').collect();
    if labels.len() < 3 {
        return None;
    }
    let last_two = format!("{}.{}", labels[labels.len() - 2], labels[labels.len() - 1]);
    let root_labels = if TWO_LABEL_PUBLIC_SUFFIXES.contains(&last_two.as_str()) {
        3
    } else {
        2
    };
    if labels.len() <= root_labels {
        return None;
    }
    let parent = labels[labels.len() - root_labels..].join(".");
    let candidate = if labels[0] == "www" {
        format!("cdn.{parent}")
    } else {
        format!("www.{parent}")
    };
    if candidate == lower {
        None
    } else {
        Some(candidate)
    }
}

/// Fires a best-effort non-blocking decoy TLS 1.3 ClientHello (517B ClientHelloMaker template)
/// to the same edge socket address on a separate protected TCP socket without delaying the real tunnel.
pub fn spawn_decoy_client_hello(addr: SocketAddr, fake_sni: String) {
    let Some(decoy_pkt) = build_fake_client_hello(&fake_sni) else {
        return;
    };
    tokio::spawn(async move {
        let _ = tokio::time::timeout(Duration::from_millis(1_500), async move {
            let socket = if addr.is_ipv4() {
                TcpSocket::new_v4().ok()?
            } else {
                TcpSocket::new_v6().ok()?
            };
            crate::protect_fd(socket.as_raw_fd());
            let mut stream = socket.connect(addr).await.ok()?;
            let _ = stream.set_nodelay(true);
            let _ = stream.write_all(&decoy_pkt).await;
            let _ = stream.flush().await;
            tokio::time::sleep(Duration::from_millis(40)).await;
            let _ = stream.shutdown().await;
            Some(())
        })
        .await;
    });
}

/// Parses a TLS ClientHello handshake payload (after the 5-byte TLS record header) and returns
/// the byte range `[start, end)` of the first `host_name` inside the SNI extension (0x0000).
pub fn find_sni_hostname_range(payload: &[u8]) -> Option<(usize, usize)> {
    let total = payload.len();
    // HandshakeType(1) == 0x01 (ClientHello), Length(3), LegacyVersion(2), Random(32), SessionIdLen(1)
    if total < 39 || payload[0] != 0x01 {
        return None;
    }
    let mut pos = 38; // session_id_len byte
    let session_id_len = payload[pos] as usize;
    pos += 1 + session_id_len;
    if pos + 2 > total {
        return None;
    }
    let cipher_suites_len = u16::from_be_bytes([payload[pos], payload[pos + 1]]) as usize;
    pos += 2 + cipher_suites_len;
    if pos + 1 > total {
        return None;
    }
    let comp_methods_len = payload[pos] as usize;
    pos += 1 + comp_methods_len;
    if pos + 2 > total {
        return None;
    }
    let extensions_len = u16::from_be_bytes([payload[pos], payload[pos + 1]]) as usize;
    pos += 2;
    let extensions_end = (pos + extensions_len).min(total);

    while pos + 4 <= extensions_end {
        let ext_type = u16::from_be_bytes([payload[pos], payload[pos + 1]]);
        let ext_len = u16::from_be_bytes([payload[pos + 2], payload[pos + 3]]) as usize;
        let ext_data_start = pos + 4;
        let ext_data_end = (ext_data_start + ext_len).min(extensions_end);
        if ext_type == 0x0000 && ext_data_start + 5 <= ext_data_end {
            let list_len =
                u16::from_be_bytes([payload[ext_data_start], payload[ext_data_start + 1]]) as usize;
            let mut list_pos = ext_data_start + 2;
            let list_end = (list_pos + list_len).min(ext_data_end);
            while list_pos + 3 <= list_end {
                let name_type = payload[list_pos];
                let name_len =
                    u16::from_be_bytes([payload[list_pos + 1], payload[list_pos + 2]]) as usize;
                let name_start = list_pos + 3;
                let name_end = (name_start + name_len).min(list_end);
                if name_type == 0x00 && name_end > name_start {
                    return Some((name_start, name_end));
                }
                list_pos = name_end;
            }
        }
        pos = ext_data_end;
    }
    None
}

/// Splits a TLS Handshake ClientHello record (`0x16 0x03 ...`) into 3 valid TLS Handshake records
/// sliced directly through the SNI hostname bytes. Preserves the exact TLS handshake transcript
/// (TLS 1.2 & TLS 1.3 hash only handshake message bytes, never record headers).
pub fn split_client_hello_records(buf: &[u8]) -> Option<Vec<Vec<u8>>> {
    if buf.len() < 17 || buf[0] != 0x16 || buf[1] != 0x03 {
        return None;
    }
    let ver_major = buf[1];
    let ver_minor = buf[2];
    let record_len = u16::from_be_bytes([buf[3], buf[4]]) as usize;
    if record_len < 12 || 5 + record_len > buf.len() {
        return None;
    }
    let payload = &buf[5..5 + record_len];

    let cut_points: Vec<usize> = if let Some((sni_start, sni_end)) = find_sni_hostname_range(payload)
    {
        let sni_len = sni_end - sni_start;
        if sni_len >= 4 {
            let cut1 = (sni_start + (sni_len / 3).max(1)).clamp(1, record_len - 2);
            let cut2 = (sni_start + ((sni_len * 2) / 3).max(2)).clamp(cut1 + 1, record_len - 1);
            vec![cut1, cut2, record_len]
        } else {
            let cut1 = (sni_start + 1).clamp(1, record_len - 1);
            vec![cut1, record_len]
        }
    } else {
        let cut1 = (record_len / 4).max(1).min(record_len - 2);
        let cut2 = (record_len / 2).max(cut1 + 1).min(record_len - 1);
        vec![cut1, cut2, record_len]
    };

    let mut records = Vec::with_capacity(cut_points.len() + 1);
    let mut cursor = 0usize;
    for end in cut_points {
        if end <= cursor {
            continue;
        }
        let slice = &payload[cursor..end];
        let mut rec = Vec::with_capacity(5 + slice.len());
        rec.push(0x16);
        rec.push(ver_major);
        rec.push(ver_minor);
        rec.extend_from_slice(&(slice.len() as u16).to_be_bytes());
        rec.extend_from_slice(slice);
        records.push(rec);
        cursor = end;
    }

    let consumed = 5 + record_len;
    if consumed < buf.len() {
        records.push(buf[consumed..].to_vec());
    }
    Some(records)
}

/// Async TcpStream wrapper for `tokio-rustls` that surgically splits the outgoing TLS ClientHello
/// right across the SNI hostname into 3 flushed TLS Handshake records with micro-pacing,
/// then switches to zero-overhead direct passthrough for full Rust tunnel speed.
pub struct SniSplitTcpStream {
    inner: TcpStream,
    passthrough: bool,
    pending_chunks: VecDeque<Vec<u8>>,
    chunk_offset: usize,
    pacing_sleep: Option<Pin<Box<Sleep>>>,
}

impl SniSplitTcpStream {
    pub fn new(inner: TcpStream, surgical_split: bool) -> Self {
        Self {
            inner,
            passthrough: !surgical_split,
            pending_chunks: VecDeque::new(),
            chunk_offset: 0,
            pacing_sleep: None,
        }
    }

    fn poll_drain_pending(&mut self, cx: &mut Context<'_>) -> Poll<std::io::Result<()>> {
        loop {
            if let Some(sleep) = self.pacing_sleep.as_mut() {
                match Future::poll(sleep.as_mut(), cx) {
                    Poll::Pending => return Poll::Pending,
                    Poll::Ready(()) => {
                        self.pacing_sleep = None;
                    }
                }
            }

            let Some(front) = self.pending_chunks.front() else {
                return Poll::Ready(Ok(()));
            };

            let slice = &front[self.chunk_offset..];
            match Pin::new(&mut self.inner).poll_write(cx, slice) {
                Poll::Pending => return Poll::Pending,
                Poll::Ready(Err(e)) => return Poll::Ready(Err(e)),
                Poll::Ready(Ok(0)) => {
                    return Poll::Ready(Err(std::io::Error::new(
                        std::io::ErrorKind::WriteZero,
                        "write zero while sending split ClientHello",
                    )));
                }
                Poll::Ready(Ok(n)) => {
                    self.chunk_offset += n;
                    if self.chunk_offset >= front.len() {
                        self.pending_chunks.pop_front();
                        self.chunk_offset = 0;
                        // Flush after each split record and apply 2ms pacing so TCP emits distinct segments
                        let _ = Pin::new(&mut self.inner).poll_flush(cx);
                        if !self.pending_chunks.is_empty() {
                            self.pacing_sleep =
                                Some(Box::pin(tokio::time::sleep(Duration::from_millis(2))));
                        }
                    }
                }
            }
        }
    }
}

impl AsyncRead for SniSplitTcpStream {
    fn poll_read(
        self: Pin<&mut Self>,
        cx: &mut Context<'_>,
        buf: &mut ReadBuf<'_>,
    ) -> Poll<std::io::Result<()>> {
        let this = self.get_mut();
        if !this.pending_chunks.is_empty() || this.pacing_sleep.is_some() {
            match this.poll_drain_pending(cx) {
                Poll::Pending => return Poll::Pending,
                Poll::Ready(Err(e)) => return Poll::Ready(Err(e)),
                Poll::Ready(Ok(())) => {}
            }
        }
        Pin::new(&mut this.inner).poll_read(cx, buf)
    }
}

impl AsyncWrite for SniSplitTcpStream {
    fn poll_write(
        self: Pin<&mut Self>,
        cx: &mut Context<'_>,
        buf: &[u8],
    ) -> Poll<std::io::Result<usize>> {
        let this = self.get_mut();
        if !this.pending_chunks.is_empty() || this.pacing_sleep.is_some() {
            match this.poll_drain_pending(cx) {
                Poll::Pending => return Poll::Pending,
                Poll::Ready(Err(e)) => return Poll::Ready(Err(e)),
                Poll::Ready(Ok(())) => {}
            }
        }

        if this.passthrough {
            return Pin::new(&mut this.inner).poll_write(cx, buf);
        }

        if let Some(records) = split_client_hello_records(buf) {
            this.passthrough = true;
            for rec in records {
                this.pending_chunks.push_back(rec);
            }
            this.chunk_offset = 0;
            // Drive the first split record immediately; remaining chunks drain in poll_flush / poll_read
            match this.poll_drain_pending(cx) {
                Poll::Ready(Err(e)) => return Poll::Ready(Err(e)),
                Poll::Pending | Poll::Ready(Ok(())) => return Poll::Ready(Ok(buf.len())),
            }
        }

        // Non-ClientHello initial write: pass straight through
        this.passthrough = true;
        Pin::new(&mut this.inner).poll_write(cx, buf)
    }

    fn poll_flush(self: Pin<&mut Self>, cx: &mut Context<'_>) -> Poll<std::io::Result<()>> {
        let this = self.get_mut();
        if !this.pending_chunks.is_empty() || this.pacing_sleep.is_some() {
            match this.poll_drain_pending(cx) {
                Poll::Pending => return Poll::Pending,
                Poll::Ready(Err(e)) => return Poll::Ready(Err(e)),
                Poll::Ready(Ok(())) => {}
            }
        }
        Pin::new(&mut this.inner).poll_flush(cx)
    }

    fn poll_shutdown(self: Pin<&mut Self>, cx: &mut Context<'_>) -> Poll<std::io::Result<()>> {
        let this = self.get_mut();
        if !this.pending_chunks.is_empty() || this.pacing_sleep.is_some() {
            match this.poll_drain_pending(cx) {
                Poll::Pending => return Poll::Pending,
                Poll::Ready(Err(e)) => return Poll::Ready(Err(e)),
                Poll::Ready(Ok(())) => {}
            }
        }
        Pin::new(&mut this.inner).poll_shutdown(cx)
    }
}

/// CA-verified dual-hostname verifier for SNI Spoof:
/// Delegates full X.509 chain & signature verification to rustls WebPkiServerVerifier,
/// accepting a trusted CA-signed certificate matching either the spoofed SNI or the real Worker host.
#[derive(Debug)]
pub struct DualHostCertVerifier {
    inner: Arc<dyn ServerCertVerifier>,
    fallback_name: ServerName<'static>,
}

impl DualHostCertVerifier {
    pub fn build_tls_config(fallback_host: &str) -> Result<Arc<rustls::ClientConfig>, String> {
        let fallback_name = ServerName::try_from(fallback_host.to_string())
            .map_err(|_| format!("Invalid fallback verify host: {fallback_host}"))?;
        let mut root_store = RootCertStore::empty();
        root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
        let inner: Arc<dyn ServerCertVerifier> = WebPkiServerVerifier::builder(Arc::new(root_store))
            .build()
            .map_err(|e| format!("WebPki verifier build failed: {e}"))?;
        let verifier = Arc::new(Self {
            inner,
            fallback_name,
        });
        let mut cfg = rustls::ClientConfig::builder()
            .dangerous()
            .with_custom_certificate_verifier(verifier)
            .with_no_client_auth();
        cfg.alpn_protocols = vec![b"http/1.1".to_vec()];
        Ok(Arc::new(cfg))
    }
}

impl ServerCertVerifier for DualHostCertVerifier {
    fn verify_server_cert(
        &self,
        end_entity: &CertificateDer<'_>,
        intermediates: &[CertificateDer<'_>],
        server_name: &ServerName<'_>,
        ocsp_response: &[u8],
        now: UnixTime,
    ) -> Result<ServerCertVerified, RustlsError> {
        match self.inner.verify_server_cert(
            end_entity,
            intermediates,
            server_name,
            ocsp_response,
            now,
        ) {
            Ok(verified) => Ok(verified),
            Err(_) => self.inner.verify_server_cert(
                end_entity,
                intermediates,
                &self.fallback_name,
                ocsp_response,
                now,
            ),
        }
    }

    fn verify_tls12_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, RustlsError> {
        self.inner.verify_tls12_signature(message, cert, dss)
    }

    fn verify_tls13_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, RustlsError> {
        self.inner.verify_tls13_signature(message, cert, dss)
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.inner.supported_verify_schemes()
    }
}
