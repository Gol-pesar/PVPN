use crate::amir::{AmirConfig, AmirDialer, CoreStats, TunnelGuard, WsPool, CHUNK_SIZE};
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt, BufReader, BufWriter};
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::watch;

const SOCKS_TIMEOUT: Duration = Duration::from_secs(3);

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
    pool: Arc<WsPool>,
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

    let session = match dialer
        .open_tunnel_with_pool(Some(&pool), &cfg, &host, port)
        .await
    {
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

    let (mut ws_reader, mut ws_writer) = session.split();
    let (lr, lw) = local.into_split();
    let mut buf_lr = BufReader::with_capacity(CHUNK_SIZE * 2, lr);
    let mut buf_lw = BufWriter::with_capacity(CHUNK_SIZE * 2, lw);

    let stats_up = Arc::clone(&stats);
    let mut up = tokio::spawn(async move {
        let mut buf = vec![0u8; CHUNK_SIZE];
        loop {
            match buf_lr.read(&mut buf).await {
                Ok(0) => {
                    // Client TCP half-closed (FIN) — keep WS open so server response arrives
                    break;
                }
                Ok(n) => {
                    stats_up.add_tx(n as u64);
                    if ws_writer.send_plaintext(&buf[..n]).await.is_err() {
                        break;
                    }
                }
                Err(_) => break,
            }
        }
    });

    let stats_down = Arc::clone(&stats);
    let mut down = tokio::spawn(async move {
        loop {
            match ws_reader.read_plaintext().await {
                Ok(Some(data)) => {
                    if data.is_empty() {
                        continue;
                    }
                    stats_down.add_rx(data.len() as u64);
                    if buf_lw.write_all(&data).await.is_err() {
                        break;
                    }
                    if buf_lw.flush().await.is_err() {
                        break;
                    }
                }
                Ok(None) | Err(_) => break,
            }
        }
        let _ = buf_lw.flush().await;
        let _ = buf_lw.shutdown().await;
    });

    tokio::select! {
        _ = &mut down => {
            up.abort();
        }
        _ = &mut up => {
            let _ = down.await;
        }
    }
}

pub async fn run_socks5_server(
    cfg: Arc<AmirConfig>,
    dialer: Arc<AmirDialer>,
    pool: Arc<WsPool>,
    stats: Arc<CoreStats>,
    mut shutdown_rx: watch::Receiver<bool>,
) -> Result<(), String> {
    let bind_ip = if cfg.allow_lan { [0, 0, 0, 0] } else { [127, 0, 0, 1] };
    let bind_addr = SocketAddr::from((bind_ip, cfg.socks_port));
    let mut listener_opt = None;
    let mut last_err = None;
    for attempt in 0..10 {
        match TcpListener::bind(bind_addr).await {
            Ok(l) => {
                listener_opt = Some(l);
                break;
            }
            Err(e) if e.kind() == std::io::ErrorKind::AddrInUse && attempt < 9 => {
                last_err = Some(e);
                tokio::time::sleep(Duration::from_millis(80)).await;
            }
            Err(e) => {
                last_err = Some(e);
                break;
            }
        }
    }
    let listener = match listener_opt {
        Some(l) => l,
        None => {
            let e = last_err
                .map(|err| err.to_string())
                .unwrap_or_else(|| "unknown bind error".to_string());
            return Err(format!("SOCKS5 bind {bind_addr} failed: {e}"));
        }
    };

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
                            let pool_c = Arc::clone(&pool);
                            let stats_c = Arc::clone(&stats);
                            tokio::spawn(async move {
                                handle_client(stream, cfg_c, dialer_c, pool_c, stats_c).await;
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
