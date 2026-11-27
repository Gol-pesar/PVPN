use futures_util::{SinkExt, StreamExt};
use hmac::{Hmac, Mac};
use rand::RngCore;
use sha2::Sha256;
use std::collections::HashMap;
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
const CLEAN_IP: &str = "172.67.70.244";
const LISTEN: &str = "127.0.0.1:40446";
const SUBPROTO: &str = "chat.v2";
const MAX_CHUNK: usize = 131072; // 128KB
const CONNECT_TIMEOUT: Duration = Duration::from_secs(15);
const ACK_TIMEOUT: Duration = Duration::from_secs(10);
const SOCKS_TIMEOUT: Duration = Duration::from_secs(5);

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

    let enc: Vec<u8> = body.iter().enumerate().map(|(i, b)| b ^ key[i % key.len()]).collect();

    let mut mac = HmacSha256::new_from_slice(&key).unwrap();
    mac.update(&enc);
    let tag = &mac.finalize().into_bytes()[..8];

    let mut out = Vec::with_capacity(16 + enc.len() + 8);
    out.extend_from_slice(&nonce);
    out.extend_from_slice(&enc);
    out.extend_from_slice(tag);
    (out, key)
}

fn build_ws_url() -> Url {
    let mut u = Url::parse(WORKER_URL).unwrap();
    u.set_host(Some(CLEAN_IP)).ok();
    u
}

async fn do_ws_connect(url: Url, host: &str) -> Result<Ws, Box<dyn std::error::Error + Send + Sync>> {
    let mut req = url.as_str().into_client_request()?;
    req.headers_mut().insert("Host", host.parse()?);
    req.headers_mut().insert("Sec-WebSocket-Protocol", SUBPROTO.parse()?);
    let (ws, _) = connect_async(req).await?;
    
    if let MaybeTlsStream::Plain(s) = ws.get_ref() {
        let _ = s.set_nodelay(true);
    } else if let MaybeTlsStream::Rustls(s) = ws.get_ref() {
        let _ = s.get_ref().0.set_nodelay(true);
    }
    
    Ok(ws)
}

async fn ws_connect() -> Result<Ws, Box<dyn std::error::Error + Send + Sync>> {
    let url_clean = build_ws_url();
    match tokio::time::timeout(CONNECT_TIMEOUT, do_ws_connect(url_clean, WORKER_HOST)).await {
        Ok(Ok(ws)) => return Ok(ws),
        _ => {}
    }

    let url_direct = Url::parse(WORKER_URL).unwrap();
    match tokio::time::timeout(CONNECT_TIMEOUT, do_ws_connect(url_direct, WORKER_HOST)).await {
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
        Ok(v) => v, Err(_) => return Ok(None),
    };
    if h[0] != 5 { return Ok(None); }
    let _ = read_exact_t(s, h[1] as usize, SOCKS_TIMEOUT).await?;
    s.write_all(&[5, 0]).await?;

    let q = match read_exact_t(s, 4, SOCKS_TIMEOUT).await {
        Ok(v) => v, Err(_) => return Ok(None),
    };
    if q[0] != 5 || q[1] != 1 { return Ok(None); }

    let host = match q[3] {
        1 => {
            let a = read_exact_t(s, 4, SOCKS_TIMEOUT).await?;
            format!("{}.{}.{}.{}", a[0], a[1], a[2], a[3])
        }
        3 => {
            let l = read_exact_t(s, 1, SOCKS_TIMEOUT).await?[0] as usize;
            let hb = read_exact_t(s, l, SOCKS_TIMEOUT).await?;
            String::from_utf8(hb).map_err(|_| std::io::Error::new(std::io::ErrorKind::InvalidData, "invalid utf8"))?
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
        _ => { let _ = local.shutdown().await; return; }
    };
    let _ = local.set_nodelay(true);
    let (host, port) = addr;

    let mut ws = match ws_connect().await {
        Ok(w) => w,
        Err(_) => { let _ = local.shutdown().await; return; }
    };

    let (init, key) = build_init(&host, port);
    if ws.send(Message::Binary(init)).await.is_err() {
        let _ = local.shutdown().await; return;
    }

    let ack = match tokio::time::timeout(ACK_TIMEOUT, ws.next()).await {
        Ok(Some(Ok(Message::Binary(b)))) => b,
        _ => { let _ = local.shutdown().await; return; }
    };
    if ack.len() < 16 { let _ = local.shutdown().await; return; }
    let mut mac = HmacSha256::new_from_slice(&key).unwrap();
    mac.update(b"OK");
    let expect = &mac.finalize().into_bytes()[..16];
    if ack.iter().enumerate().map(|(i, b)| b ^ key[i % key.len()]).collect::<Vec<_>>() != expect {
        let _ = local.shutdown().await; return;
    }

    let _ = local.write_all(&[5, 0, 0, 1, 0, 0, 0, 0, 0, 0]).await;

    let key_c = key;
    let (mut ws_sink, mut ws_stream) = ws.split();
    let (lr, lw) = local.into_split();
    let mut buf_lr = BufReader::with_capacity(MAX_CHUNK, lr);
    let mut buf_lw = BufWriter::with_capacity(MAX_CHUNK, lw);

    let kc1 = key_c;
    let up = tokio::spawn(async move {
        let mut buf = vec![0u8; MAX_CHUNK];
        let mut key_cache: HashMap<usize, Vec<u8>> = HashMap::new();
        loop {
            match buf_lr.read(&mut buf).await {
                Ok(0) => break,
                Ok(n) => {
                    let k = key_cache.entry(n).or_insert_with(|| kc1.iter().cycle().take(n).cloned().collect());
                    let enc: Vec<u8> = buf[..n].iter().zip(k.iter()).map(|(a, b)| a ^ b).collect();
                    if ws_sink.send(Message::Binary(enc)).await.is_err() { break; }
                }
                Err(_) => break,
            }
        }
        let _ = ws_sink.close().await;
    });

    let kc2 = key_c;
    let down = tokio::spawn(async move {
        let mut key_cache: HashMap<usize, Vec<u8>> = HashMap::new();
        loop {
            match ws_stream.next().await {
                Some(Ok(Message::Binary(b))) => {
                    if b.is_empty() { continue; }
                    let n = b.len();
                    let k = key_cache.entry(n).or_insert_with(|| kc2.iter().cycle().take(n).cloned().collect());
                    let dec: Vec<u8> = b.iter().zip(k.iter()).map(|(a, b)| a ^ b).collect();
                    if buf_lw.write_all(&dec).await.is_err() { break; }
                    if buf_lw.flush().await.is_err() { break; } // ضروری برای جلوگیری از تایم اوت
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