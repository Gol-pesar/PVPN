use crate::amir::{xor_in_place, AmirConfig, AmirDialer, CoreStats, TunnelGuard, MAX_CHUNK};
use futures_util::{SinkExt, StreamExt};
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt, BufReader, BufWriter};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::watch;
use tokio_tungstenite::tungstenite::Message;

const SOCKS_TIMEOUT: Duration = Duration::from_secs(5);

async fn read_exact_t(s: &mut TcpStream, n: usize) -> std::io::Result<Vec<u8>> {
    let mut b = vec![0u8; n];
    tokio::time::timeout(SOCKS_TIMEOUT, s.read_exact(&mut b)).await??;
    Ok(b)
}

async fn socks5_handshake(s: &mut TcpStream) -> std::io::Result<Option<(String, u16)>> {
    let h = match read_exact_t(s, 2).await {
        Ok(v) => v,
        Err(_) => return Ok(None),
    };
    if h[0] != 5 {
        return Ok(None);
    }
    let _ = read_exact_t(s, h[1] as usize).await?;
    s.write_all(&[5, 0]).await?;

    let q = match read_exact_t(s, 4).await {
        Ok(v) => v,
        Err(_) => return Ok(None),
    };
    if q[0] != 5 || q[1] != 1 {
        return Ok(None);
    }

    let host = match q[3] {
        1 => {
            let a = read_exact_t(s, 4).await?;
            Ipv4Addr::new(a[0], a[1], a[2], a[3]).to_string()
        }
        3 => {
            let l = read_exact_t(s, 1).await?[0] as usize;
            let hb = read_exact_t(s, l).await?;
            String::from_utf8(hb)
                .map_err(|_| std::io::Error::new(std::io::ErrorKind::InvalidData, "invalid utf8"))?
        }
        4 => {
            let a = read_exact_t(s, 16).await?;
            let mut arr = [0u8; 16];
            arr.copy_from_slice(&a);
            Ipv6Addr::from(arr).to_string()
        }
        _ => return Ok(None),
    };
    let pb = read_exact_t(s, 2).await?;
    let port = u16::from_be_bytes([pb[0], pb[1]]);
    Ok(Some((host, port)))
}

async fn handle_client(
    mut local: TcpStream,
    cfg: Arc<AmirConfig>,
    dialer: Arc<AmirDialer>,
    stats: Arc<CoreStats>,
) {
    let _ = local.set_nodelay(true);
    let (host, port) = match socks5_handshake(&mut local).await {
        Ok(Some(v)) => v,
        _ => {
            let _ = local.shutdown().await;
            return;
        }
    };

    let (ws, key) = match dialer.open_tunnel(&cfg, &host, port).await {
        Ok(v) => v,
        Err(_) => {
            let _ = local.shutdown().await;
            return;
        }
    };

    let _guard = TunnelGuard::new(Arc::clone(&stats));
    if local.write_all(&[5, 0, 0, 1, 0, 0, 0, 0, 0, 0]).await.is_err() {
        return;
    }

    let (mut ws_sink, mut ws_stream) = ws.split();
    let (lr, lw) = local.into_split();
    let mut buf_lr = BufReader::with_capacity(MAX_CHUNK, lr);
    let mut buf_lw = BufWriter::with_capacity(MAX_CHUNK, lw);

    let stats_up = Arc::clone(&stats);
    let up = tokio::spawn(async move {
        let mut buf = vec![0u8; MAX_CHUNK];
        loop {
            match buf_lr.read(&mut buf).await {
                Ok(0) => break,
                Ok(n) => {
                    let mut enc = buf[..n].to_vec();
                    xor_in_place(&mut enc, &key);
                    stats_up.add_tx(n as u64);
                    if ws_sink.send(Message::Binary(enc)).await.is_err() {
                        break;
                    }
                }
                Err(_) => break,
            }
        }
        let _ = ws_sink.close().await;
    });

    let stats_down = Arc::clone(&stats);
    let down = tokio::spawn(async move {
        loop {
            match ws_stream.next().await {
                Some(Ok(Message::Binary(mut b))) => {
                    if b.is_empty() {
                        continue;
                    }
                    let n = b.len();
                    xor_in_place(&mut b, &key);
                    stats_down.add_rx(n as u64);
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

pub async fn run_socks5_server(
    cfg: Arc<AmirConfig>,
    dialer: Arc<AmirDialer>,
    stats: Arc<CoreStats>,
    mut shutdown_rx: watch::Receiver<bool>,
) -> Result<(), String> {
    let bind_addr = SocketAddr::from(([127, 0, 0, 1], cfg.socks_port));
    let listener = TcpListener::bind(bind_addr)
        .await
        .map_err(|e| format!("SOCKS5 bind {bind_addr} failed: {e}"))?;

    tokio::spawn(async move {
        loop {
            tokio::select! {
                _ = shutdown_rx.changed() => {
                    if *shutdown_rx.borrow() {
                        break;
                    }
                }
                res = listener.accept() => {
                    match res {
                        Ok((stream, _)) => {
                            let cfg_c = Arc::clone(&cfg);
                            let dialer_c = Arc::clone(&dialer);
                            let stats_c = Arc::clone(&stats);
                            tokio::spawn(async move {
                                handle_client(stream, cfg_c, dialer_c, stats_c).await;
                            });
                        }
                        Err(_) => {
                            if *shutdown_rx.borrow() {
                                break;
                            }
                        }
                    }
                }
            }
        }
    });

    Ok(())
}
