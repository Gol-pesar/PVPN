use futures_util::{SinkExt, StreamExt};
use hmac::{Hmac, Mac};
use rand::Rng;
use rand::RngCore;
use sha2::Sha256;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt, BufReader, BufWriter};
use tokio::net::{TcpListener, TcpStream};
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::Message;
use tokio_tungstenite::{connect_async, MaybeTlsStream, WebSocketStream};
use url::Url;

type HmacSha256 = Hmac<Sha256>;
type Ws = WebSocketStream<MaybeTlsStream<TcpStream>>;

const UUID: &str = "63ae8279-fafa-4dd0-b2ef-9d6a4ec3ffdd";
const WORKER_HOST: &str = "twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev";
const WORKER_URL: &str = "wss://twilight-dream-9e3c.aliahmadiphotoofficial.workers.dev/";
const CLEAN_IPS: &[&str] = &[
    "172.67.70.244",
    "104.16.132.229",
    "104.17.70.14",
    "188.114.96.1",
];
const SUBPROTOS: &[&str] = &["chat.v2", "chat", "superchat", "echo"];
const LISTEN: &str = "127.0.0.1:40446";
const MIN_CHUNK: usize = 32768; // 32KB
const MAX_CHUNK: usize = 65536; // 64KB
const CONNECT_TIMEOUT: Duration = Duration::from_secs(15);
const ACK_TIMEOUT: Duration = Duration::from_secs(10);
const SOCKS_TIMEOUT: Duration = Duration::from_secs(5);

#[inline(always)]
fn xor_in_place(data: &mut [u8], key: &[u8; 16]) {
    let k0 = u64::from_ne_bytes(key[0..8].try_into().unwrap());
    let k1 = u64::from_ne_bytes(key[8..16].try_into().unwrap());

    let mut chunks = data.chunks_exact_mut(16);
    for chunk in &mut chunks {
        let p0 = u64::from_ne_bytes(chunk[0..8].try_into().unwrap()) ^ k0;
        let p1 = u64::from_ne_bytes(chunk[8..16].try_into().unwrap()) ^ k1;
        chunk[0..8].copy_from_slice(&p0.to_ne_bytes());
        chunk[8..16].copy_from_slice(&p1.to_ne_bytes());
    }

    for (i, b) in chunks.into_remainder().iter_mut().enumerate() {
        *b ^= key[i];
    }
}

fn derive_key(nonce: &[u8; 16]) -> [u8; 16] {
    let tb = UUID.as_bytes();
    let mut k = [0u8; 16];
    for i in 0..16 {
        k[i] = tb[i % tb.len()] ^ nonce[i];
    }
    k
}

fn build_init(host: &str, port: u16) -> (Vec<u8>, [u8; 16]) {
    let mut nonce = [0u8; 16];
    rand::thread_rng().fill_bytes(&mut nonce);
    let key = derive_key(&nonce);

    let mut body = Vec::new();
    body.push(1u8);
    body.extend_from_slice(&port.to_be_bytes());

    if let Ok(v4) = host.parse::<std::net::Ipv4Addr>() {
        body.push(1);
        body.extend_from_slice(&v4.octets());
    } else if let Ok(v6) = host.parse::<std::net::Ipv6Addr>() {
        body.push(3);
        body.extend_from_slice(&v6.octets());
    } else {
        let hb = host.as_bytes();
        body.push(2);
        body.push(hb.len() as u8);
        body.extend_from_slice(hb);
    }

    xor_in_place(&mut body, &key);

    let mut mac = HmacSha256::new_from_slice(&key).unwrap();
    mac.update(&body);
    let tag = &mac.finalize().into_bytes()[..8];

    let mut out = Vec::with_capacity(16 + body.len() + 8);
    out.extend_from_slice(&nonce);
    out.extend_from_slice(&body);
    out.extend_from_slice(tag);
    (out, key)
}

fn build_ws_url_with_ip(ip: &str) -> Url {
    let mut u = Url::parse(WORKER_URL).unwrap();
    u.set_host(Some(ip)).ok();
    u
}

async fn do_ws_connect(
    url: Url,
    host: &str,
    subproto: &str,
) -> Result<Ws, Box<dyn std::error::Error + Send + Sync>> {
    let mut req = url.as_str().into_client_request()?;
    req.headers_mut().insert("Host", host.parse()?);
    req.headers_mut()
        .insert("Sec-WebSocket-Protocol", subproto.parse()?);
    let (ws, _) = connect_async(req).await?;

    if let MaybeTlsStream::Plain(s) = ws.get_ref() {
        let _ = s.set_nodelay(true);
    } else if let MaybeTlsStream::Rustls(s) = ws.get_ref() {
        let _ = s.get_ref().0.set_nodelay(true);
    }

    Ok(ws)
}

async fn ws_connect() -> Result<Ws, Box<dyn std::error::Error + Send + Sync>> {
    let (ip, subproto) = {
        let mut rng = rand::thread_rng();
        let ip_idx = rng.gen_range(0..CLEAN_IPS.len());
        let sp_idx = rng.gen_range(0..SUBPROTOS.len());
        (CLEAN_IPS[ip_idx], SUBPROTOS[sp_idx])
    };

    let url_clean = build_ws_url_with_ip(ip);
    if let Ok(Ok(ws)) =
        tokio::time::timeout(CONNECT_TIMEOUT, do_ws_connect(url_clean, WORKER_HOST, subproto)).await
    {
        return Ok(ws);
    }

    let url_direct = Url::parse(WORKER_URL).unwrap();
    match tokio::time::timeout(
        CONNECT_TIMEOUT,
        do_ws_connect(url_direct, WORKER_HOST, subproto),
    )
    .await
    {
        Ok(Ok(ws)) => Ok(ws),
        Ok(Err(e)) => Err(e),
        Err(_) => Err("timeout".into()),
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
            std::net::Ipv6Addr::from(arr).to_string()
        }
        _ => return Ok(None),
    };
    let pb = read_exact_t(s, 2, SOCKS_TIMEOUT).await?;
    let port = u16::from_be_bytes([pb[0], pb[1]]);
    Ok(Some((host, port)))
}

async fn handle(mut local: TcpStream) {
    let addr = match socks5_handshake(&mut local).await {
        Ok(Some(v)) => v,
        _ => {
            let _ = local.shutdown().await;
            return;
        }
    };
    let _ = local.set_nodelay(true);
    let (host, port) = addr;

    let mut ws = match ws_connect().await {
        Ok(w) => w,
        Err(_) => {
            let _ = local.shutdown().await;
            return;
        }
    };

    let (init, key) = build_init(&host, port);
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

    let _ = local.write_all(&[5, 0, 0, 1, 0, 0, 0, 0, 0, 0]).await;

    let key_c = key;
    let (mut ws_sink, mut ws_stream) = ws.split();
    let (lr, lw) = local.into_split();
    let mut buf_lr = BufReader::with_capacity(MAX_CHUNK * 2, lr);
    let mut buf_lw = BufWriter::with_capacity(MAX_CHUNK * 2, lw);

    let kc1 = key_c;
    let up = tokio::spawn(async move {
        let mut buf = vec![0u8; MAX_CHUNK];
        let mut pending_bytes: usize = 0;
        loop {
            let target_len = {
                let mut rng = rand::thread_rng();
                rng.gen_range(MIN_CHUNK..=MAX_CHUNK)
            };
            match buf_lr.read(&mut buf[..target_len]).await {
                Ok(0) => {
                    let _ = ws_sink.flush().await;
                    break;
                }
                Ok(n) => {
                    let mut enc = buf[..n].to_vec();
                    xor_in_place(&mut enc, &kc1);
                    if ws_sink.feed(Message::Binary(enc)).await.is_err() {
                        break;
                    }
                    pending_bytes += n;

                    if pending_bytes >= MAX_CHUNK * 2 || n < MIN_CHUNK {
                        if ws_sink.flush().await.is_err() {
                            break;
                        }
                        pending_bytes = 0;
                    }
                }
                Err(_) => break,
            }
        }
        let _ = ws_sink.close().await;
    });

    let kc2 = key_c;
    let down = tokio::spawn(async move {
        loop {
            match ws_stream.next().await {
                Some(Ok(Message::Binary(mut b))) => {
                    if b.is_empty() {
                        continue;
                    }
                    xor_in_place(&mut b, &kc2);
                    if buf_lw.write_all(&b).await.is_err() {
                        break;
                    }
                    if buf_lw.flush().await.is_err() {
                        break;
                    }
                }
                Some(Ok(Message::Close(_))) | None => break,
                Some(Ok(_)) => {}
                Some(Err(_)) => break,
            }
        }
        let _ = buf_lw.flush().await;
        let _ = buf_lw.shutdown().await;
    });

    let _ = tokio::join!(up, down);
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    println!("[*] SOCKS5 {} -> {}", LISTEN, WORKER_HOST);
    let listener = TcpListener::bind(LISTEN).await?;
    loop {
        let (local, _) = listener.accept().await?;
        tokio::spawn(async move {
            handle(local).await;
        });
    }
}
