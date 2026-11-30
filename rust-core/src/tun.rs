use crate::amir::{AmirConfig, AmirDialer, CoreStats, TunnelGuard, WsPool, CHUNK_SIZE};
use crate::packet::{
    self, build_empty_dns_noerror, build_icmp_port_unreachable, build_tcp_packet,
    build_udp_packet, ip_to_string, is_private_or_poisoned_ip, parse_dns_question, parse_ipv4,
    parse_tcp, parse_udp, patch_dns_txid, seq_diff, TcpPacket, UdpPacket, PROTO_TCP, PROTO_UDP,
    TCP_ACK, TCP_FIN, TCP_PSH, TCP_RST, TCP_SYN,
};
use rand::RngCore;
use std::collections::{BTreeMap, HashMap, VecDeque};
use std::os::unix::io::RawFd;
use std::sync::atomic::{AtomicBool, AtomicI32, AtomicU32, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::time::{Duration, Instant};
use tokio::runtime::Handle;
use tokio::sync::{mpsc as tokio_mpsc, watch, Notify};

const TCP_MSS: u16 = 1460;
const LOCAL_WSCALE: u8 = 7;
// Tight 256 KB end-to-end TCP windows: eliminates loopback bufferbloat & /dev/tun kernel drops!
const UPSTREAM_WINDOW_TARGET: usize = 256 * 1024;
const MAX_IN_FLIGHT_BYTES: usize = 256 * 1024;
const MAX_BURST_SEGS: usize = 48;
const SEND_QUEUE_PAUSE_SEGS: usize = 256;
const SEND_QUEUE_RESUME_SEGS: usize = 128;
const SEND_QUEUE_WAKE_SEGS: usize = 192;
const MAX_OOO_SEGMENTS: usize = 256;
const SESSION_IDLE_TIMEOUT: Duration = Duration::from_secs(120);
const BASE_RTO_MS: u64 = 30;
const MAX_RTO_MS: u64 = 1_500;
const MAX_RETRANSMITS: u8 = 10;
const DNS_CACHE_TTL: Duration = Duration::from_secs(120);
const DNS_CACHE_MAX_ENTRIES: usize = 1024;
const DNS_TCP_TIMEOUT: Duration = Duration::from_secs(4);
const DNS_UPSTREAMS: &[&str] = &["8.8.8.8", "8.8.4.4", "9.9.9.9"];

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
struct FlowKey {
    client_ip: u32,
    client_port: u16,
    remote_ip: u32,
    remote_port: u16,
}

#[derive(Clone, Copy, PartialEq, Eq)]
enum TcpState {
    SynSent,
    Established,
    Closing,
    Closed,
}

struct SentSeg {
    seq: u32,
    flags: u8,
    data: Vec<u8>,
    mss_opt: Option<u16>,
    wscale_opt: Option<u8>,
    sent_at: Instant,
    retries: u8,
}

impl SentSeg {
    fn seq_len(&self) -> u32 {
        let mut n = self.data.len() as u32;
        if (self.flags & TCP_SYN) != 0 {
            n += 1;
        }
        if (self.flags & TCP_FIN) != 0 {
            n += 1;
        }
        n
    }
}

struct TcpSessionInner {
    state: TcpState,
    server_seq: u32,
    peer_ack: u32,
    peer_window: usize,
    peer_wscale: u8,
    local_wscale: u8,
    client_next_seq: u32,
    last_activity: Instant,
    client_fin_received: bool,
    server_fin_queued: bool,
    dup_ack_count: u32,
    in_fast_recovery: bool,
    recovery_seq: u32,
    unacked_rx_pkts: u32,
    unacked: VecDeque<SentSeg>,
    unacked_bytes: usize,
    send_queue: VecDeque<Vec<u8>>,
    ooo_buffer: BTreeMap<u32, Vec<u8>>,
    upstream_queued_bytes: usize,
    last_advertised_win: usize,
    upstream_tx: Option<tokio_mpsc::UnboundedSender<Vec<u8>>>,
}

struct TcpSession {
    key: FlowKey,
    inner: Mutex<TcpSessionInner>,
    window_notify: Notify,
    close_notify: Notify,
}

/// High-speed Zero-DNS Rust TUN engine wired directly into the shared full-duplex AmirDialer:
/// - True end-to-end TCP backpressure (256 KB window, 32 KB WS upload frames, zero loopback double-hop!)
/// - Paced /dev/tun emission (max 48 segments/drain, 256 KB in-flight) -> zero kernel ring drops
/// - TLS SNI / HTTP Host sniffing upgrades HTTPS/HTTP & ISP-poisoned IPs to domain connect with zero VPN DNS
/// - Half-close safe upload: never aborts WebSocket when client finishes uploading an HTTP POST body
pub struct TunEngine {
    cfg: Arc<AmirConfig>,
    dialer: Arc<AmirDialer>,
    pool: Arc<WsPool>,
    stats: Arc<CoreStats>,
    rt: Handle,
    running: AtomicBool,
    tun_fd: AtomicI32,
    tun_tx: mpsc::SyncSender<Vec<u8>>,
    sessions: Mutex<HashMap<FlowKey, Arc<TcpSession>>>,
    dns_cache: Mutex<HashMap<(String, u16), (Vec<u8>, Instant)>>,
    seq_seed: AtomicU32,
}

impl TunEngine {
    pub fn start(
        tun_fd: RawFd,
        cfg: Arc<AmirConfig>,
        dialer: Arc<AmirDialer>,
        pool: Arc<WsPool>,
        stats: Arc<CoreStats>,
        rt: Handle,
        mut shutdown_rx: watch::Receiver<bool>,
    ) -> Arc<Self> {
        let (tun_tx, tun_rx) = mpsc::sync_channel::<Vec<u8>>(16384);
        let mut seed_bytes = [0u8; 4];
        rand::thread_rng().fill_bytes(&mut seed_bytes);
        let seed = (u32::from_be_bytes(seed_bytes) & 0x7FFF_FFFF).saturating_add(1000);

        let engine = Arc::new(Self {
            cfg,
            dialer,
            pool,
            stats,
            rt: rt.clone(),
            running: AtomicBool::new(true),
            tun_fd: AtomicI32::new(tun_fd),
            tun_tx,
            sessions: Mutex::new(HashMap::new()),
            dns_cache: Mutex::new(HashMap::new()),
            seq_seed: AtomicU32::new(seed),
        });

        let eng_w = Arc::clone(&engine);
        std::thread::Builder::new()
            .name("palang-rust-tun-tx".to_string())
            .spawn(move || {
                while eng_w.running.load(Ordering::Relaxed) {
                    match tun_rx.recv_timeout(Duration::from_millis(200)) {
                        Ok(pkt) => {
                            let fd = eng_w.tun_fd.load(Ordering::Relaxed);
                            if fd < 0 {
                                break;
                            }
                            let _ = unsafe {
                                libc::write(fd, pkt.as_ptr() as *const libc::c_void, pkt.len())
                            };
                        }
                        Err(mpsc::RecvTimeoutError::Timeout) => continue,
                        Err(mpsc::RecvTimeoutError::Disconnected) => break,
                    }
                }
            })
            .ok();

        let eng_r = Arc::clone(&engine);
        std::thread::Builder::new()
            .name("palang-rust-tun-rx".to_string())
            .spawn(move || {
                let mut buf = vec![0u8; 32_768];
                while eng_r.running.load(Ordering::Relaxed) {
                    let fd = eng_r.tun_fd.load(Ordering::Relaxed);
                    if fd < 0 {
                        break;
                    }
                    let n = unsafe {
                        libc::read(fd, buf.as_mut_ptr() as *mut libc::c_void, buf.len())
                    };
                    if n <= 0 {
                        if !eng_r.running.load(Ordering::Relaxed) {
                            break;
                        }
                        let err = std::io::Error::last_os_error();
                        if err.kind() == std::io::ErrorKind::Interrupted
                            || err.kind() == std::io::ErrorKind::WouldBlock
                        {
                            continue;
                        }
                        break;
                    }
                    eng_r.on_raw_packet(&buf[..n as usize]);
                }
            })
            .ok();

        let eng_t = Arc::clone(&engine);
        rt.spawn(async move {
            let mut interval = tokio::time::interval(Duration::from_millis(12));
            loop {
                tokio::select! {
                    _ = shutdown_rx.changed() => {
                        if *shutdown_rx.borrow() {
                            eng_t.stop();
                            break;
                        }
                    }
                    _ = interval.tick() => {
                        if !eng_t.running.load(Ordering::Relaxed) {
                            break;
                        }
                        eng_t.tick_timers();
                    }
                }
            }
        });

        engine
    }

    pub fn stop(&self) {
        if !self.running.swap(false, Ordering::SeqCst) {
            return;
        }
        let old_fd = self.tun_fd.swap(-1, Ordering::SeqCst);
        if old_fd >= 0 {
            unsafe {
                libc::close(old_fd);
            }
        }
        let all: Vec<Arc<TcpSession>> = {
            let mut map = self.sessions.lock().unwrap();
            map.drain().map(|(_, v)| v).collect()
        };
        self.dns_cache.lock().unwrap().clear();
        for s in all {
            {
                let mut inn = s.inner.lock().unwrap();
                inn.state = TcpState::Closed;
                inn.upstream_tx = None;
                inn.send_queue.clear();
                inn.unacked.clear();
                inn.ooo_buffer.clear();
            }
            s.window_notify.notify_waiters();
            s.close_notify.notify_waiters();
        }
    }

    #[inline]
    fn enqueue_tun(&self, pkt: Vec<u8>) {
        if self.running.load(Ordering::Relaxed) {
            let _ = self.tun_tx.try_send(pkt);
        }
    }

    fn on_raw_packet(self: &Arc<Self>, buf: &[u8]) {
        let Some(ip) = parse_ipv4(buf) else { return };
        match ip.protocol {
            PROTO_TCP => {
                if let Some(tcp) = parse_tcp(buf, ip) {
                    self.on_tcp_packet(buf, tcp);
                }
            }
            PROTO_UDP => {
                if let Some(udp) = parse_udp(buf, ip) {
                    if udp.dst_port == 53 && udp.payload_len > 0 {
                        let query = buf[udp.payload_offset..udp.payload_offset + udp.payload_len].to_vec();
                        let eng = Arc::clone(self);
                        self.rt.spawn(async move {
                            eng.resolve_udp_dns_via_tunnel(udp, query).await;
                        });
                    } else {
                        self.enqueue_tun(build_icmp_port_unreachable(buf, ip));
                    }
                }
            }
            _ => {}
        }
    }

    /// Resolves UDP:53 DNS queries via RFC 1035 DNS-over-TCP through the encrypted AMIR/AMIR2 tunnel
    /// to non-Cloudflare public DNS servers (8.8.8.8 -> 8.8.4.4 -> 9.9.9.9).
    /// Eliminates ISP DNS poisoning (10.10.34.x) and Chrome's Local Network Access prompt.
    async fn resolve_udp_dns_via_tunnel(self: Arc<Self>, udp: UdpPacket, query: Vec<u8>) {
        let question = parse_dns_question(&query);
        if let Some(ref q) = question {
            // Suppress IPv6 AAAA (28) and HTTPS/SVCB (65) records immediately (IPv4 TCP TUN)
            // to prevent carrier IPv6 hints and QUIC/HTTP3 UDP fallback delays in Chrome.
            if q.qtype == 28 || q.qtype == 65 {
                let empty = build_empty_dns_noerror(&query, q.question_end);
                self.enqueue_tun(build_udp_packet(
                    udp.ip.dst_ip,
                    udp.ip.src_ip,
                    udp.dst_port,
                    udp.src_port,
                    &empty,
                ));
                return;
            }

            let cache_key = (q.qname.clone(), q.qtype);
            let cached_hit = {
                let mut cache = self.dns_cache.lock().unwrap();
                if let Some((resp, expires)) = cache.get(&cache_key) {
                    if Instant::now() < *expires {
                        Some(patch_dns_txid(resp, q.tx_id))
                    } else {
                        cache.remove(&cache_key);
                        None
                    }
                } else {
                    None
                }
            };
            if let Some(resp) = cached_hit {
                self.enqueue_tun(build_udp_packet(
                    udp.ip.dst_ip,
                    udp.ip.src_ip,
                    udp.dst_port,
                    udp.src_port,
                    &resp,
                ));
                return;
            }
        }

        let mut tcp_frame = Vec::with_capacity(2 + query.len());
        tcp_frame.extend_from_slice(&(query.len() as u16).to_be_bytes());
        tcp_frame.extend_from_slice(&query);

        let mut resolved: Option<Vec<u8>> = None;
        for &dns_host in DNS_UPSTREAMS {
            if !self.running.load(Ordering::Relaxed) {
                return;
            }
            let Ok((mut amir_sess, piggybacked)) = self
                .dialer
                .open_tunnel_with_pool_and_payload(Some(&self.pool), &self.cfg, dns_host, 53, &tcp_frame)
                .await
            else {
                continue;
            };

            let read_res = tokio::time::timeout(DNS_TCP_TIMEOUT, async {
                if !piggybacked {
                    amir_sess.writer.send_plaintext(&tcp_frame).await.ok()?;
                }
                let mut acc = Vec::with_capacity(512);
                let mut expected_len: Option<usize> = None;
                while acc.len() < 8192 {
                    match amir_sess.reader.read_plaintext().await {
                        Ok(Some(chunk)) => {
                            if chunk.is_empty() {
                                continue;
                            }
                            acc.extend_from_slice(&chunk);
                            if expected_len.is_none() && acc.len() >= 2 {
                                let l = u16::from_be_bytes([acc[0], acc[1]]) as usize;
                                if l == 0 || l > 4096 {
                                    return None;
                                }
                                expected_len = Some(l);
                            }
                            if let Some(l) = expected_len {
                                if acc.len() >= 2 + l {
                                    return Some(acc[2..2 + l].to_vec());
                                }
                            }
                        }
                        _ => break,
                    }
                }
                None
            })
            .await;

            amir_sess.writer.close_clean().await;

            if let Ok(Some(resp)) = read_res {
                resolved = Some(resp);
                break;
            }
        }

        let Some(final_resp) = resolved else {
            return;
        };

        const MAX_UDP_DNS_PAYLOAD: usize = 1472;
        if final_resp.len() > MAX_UDP_DNS_PAYLOAD {
            let q_end = question
                .as_ref()
                .map(|q| q.question_end)
                .unwrap_or_else(|| query.len().min(512));
            let mut truncated = build_empty_dns_noerror(&query, q_end);
            if truncated.len() >= 12 {
                truncated[2] |= 0x02; // TC=1 so Android netd retries over TCP:53
            }
            self.enqueue_tun(build_udp_packet(
                udp.ip.dst_ip,
                udp.ip.src_ip,
                udp.dst_port,
                udp.src_port,
                &truncated,
            ));
            return;
        }

        if let Some(ref q) = question {
            if final_resp.len() >= 12
                && (final_resp[2] & 0x02) == 0
                && (final_resp[3] & 0x0F) == 0
            {
                let mut cache = self.dns_cache.lock().unwrap();
                if cache.len() >= DNS_CACHE_MAX_ENTRIES {
                    cache.clear();
                }
                cache.insert(
                    (q.qname.clone(), q.qtype),
                    (final_resp.clone(), Instant::now() + DNS_CACHE_TTL),
                );
            }
        }

        self.enqueue_tun(build_udp_packet(
            udp.ip.dst_ip,
            udp.ip.src_ip,
            udp.dst_port,
            udp.src_port,
            &final_resp,
        ));
    }

    fn on_tcp_packet(self: &Arc<Self>, raw: &[u8], tcp: TcpPacket) {
        let key = FlowKey {
            client_ip: tcp.ip.src_ip,
            client_port: tcp.src_port,
            remote_ip: tcp.ip.dst_ip,
            remote_port: tcp.dst_port,
        };
        let is_syn = (tcp.flags & TCP_SYN) != 0;
        let is_ack = (tcp.flags & TCP_ACK) != 0;
        let is_fin = (tcp.flags & TCP_FIN) != 0;
        let is_rst = (tcp.flags & TCP_RST) != 0;
        let is_psh = (tcp.flags & TCP_PSH) != 0;

        if is_rst {
            let existing = self.sessions.lock().unwrap().get(&key).cloned();
            if let Some(s) = existing {
                self.close_session(&s, false);
            }
            return;
        }

        if is_syn && !is_ack {
            let existing = self.sessions.lock().unwrap().get(&key).cloned();
            if let Some(s) = existing {
                let mut inn = s.inner.lock().unwrap();
                if inn.state == TcpState::SynSent {
                    let head_copy = inn
                        .unacked
                        .front()
                        .map(|h| (h.seq, h.flags, h.data.clone(), h.mss_opt, h.wscale_opt));
                    if let Some((seq, flags, data, mss, ws)) = head_copy {
                        let pkt = Self::build_raw_seg_pkt(&s.key, seq, flags, &data, mss, ws, &mut inn);
                        self.enqueue_tun(pkt);
                    }
                }
                return;
            }

            let (up_tx, up_rx) = tokio_mpsc::unbounded_channel::<Vec<u8>>();
            let init_seq = self.seq_seed.fetch_add(64_000, Ordering::Relaxed);
            let local_wscale = if tcp.wscale_option.is_some() { LOCAL_WSCALE } else { 0 };
            let peer_wscale = tcp.wscale_option.unwrap_or(0);

            let syn_ack = SentSeg {
                seq: init_seq,
                flags: TCP_SYN | TCP_ACK,
                data: Vec::new(),
                mss_opt: Some(TCP_MSS),
                wscale_opt: if tcp.wscale_option.is_some() {
                    Some(LOCAL_WSCALE)
                } else {
                    None
                },
                sent_at: Instant::now(),
                retries: 0,
            };

            let mut unacked = VecDeque::new();
            let mut inner = TcpSessionInner {
                state: TcpState::SynSent,
                server_seq: init_seq.wrapping_add(1),
                peer_ack: init_seq,
                peer_window: (tcp.window as usize).max(TCP_MSS as usize),
                peer_wscale,
                local_wscale,
                client_next_seq: tcp.seq_num.wrapping_add(1),
                last_activity: Instant::now(),
                client_fin_received: false,
                server_fin_queued: false,
                dup_ack_count: 0,
                in_fast_recovery: false,
                recovery_seq: init_seq.wrapping_add(1),
                unacked_rx_pkts: 0,
                unacked: VecDeque::new(),
                unacked_bytes: 0,
                send_queue: VecDeque::new(),
                ooo_buffer: BTreeMap::new(),
                upstream_queued_bytes: 0,
                last_advertised_win: UPSTREAM_WINDOW_TARGET,
                upstream_tx: Some(up_tx),
            };
            let syn_pkt = Self::build_raw_seg_pkt(
                &key,
                syn_ack.seq,
                syn_ack.flags,
                &syn_ack.data,
                syn_ack.mss_opt,
                syn_ack.wscale_opt,
                &mut inner,
            );
            unacked.push_back(syn_ack);
            inner.unacked = unacked;

            let session = Arc::new(TcpSession {
                key,
                inner: Mutex::new(inner),
                window_notify: Notify::new(),
                close_notify: Notify::new(),
            });

            {
                let mut map = self.sessions.lock().unwrap();
                if map.contains_key(&key) {
                    return;
                }
                map.insert(key, Arc::clone(&session));
            }
            self.enqueue_tun(syn_pkt);

            let eng = Arc::clone(self);
            self.rt.spawn(async move {
                eng.run_tcp_session(session, up_rx).await;
            });
            return;
        }

        let session = match self.sessions.lock().unwrap().get(&key).cloned() {
            Some(s) => s,
            None => {
                let fin_inc = if is_fin { 1u32 } else { 0u32 };
                self.enqueue_tun(build_tcp_packet(
                    key.remote_ip,
                    key.client_ip,
                    key.remote_port,
                    key.client_port,
                    tcp.ack_num,
                    tcp.seq_num.wrapping_add(tcp.payload_len as u32 + fin_inc),
                    TCP_RST | TCP_ACK,
                    0,
                    &[],
                    None,
                    None,
                ));
                return;
            }
        };

        let mut packets_to_send: Vec<Vec<u8>> = Vec::new();
        let mut wake_down = false;
        let mut close_now = false;

        {
            let mut inn = session.inner.lock().unwrap();
            if inn.state == TcpState::Closed {
                return;
            }
            inn.last_activity = Instant::now();

            // 1. ACK / Window Update / NewReno Fast Recovery
            if is_ack {
                let prev_win = inn.peer_window;
                let scaled_win = ((tcp.window as usize) << (inn.peer_wscale as usize))
                    .min(MAX_IN_FLIGHT_BYTES);
                inn.peer_window = scaled_win;
                let adv = seq_diff(tcp.ack_num, inn.peer_ack);
                if adv > 0 {
                    inn.peer_ack = tcp.ack_num;
                    inn.dup_ack_count = 0;
                    if inn.state == TcpState::SynSent {
                        inn.state = TcpState::Established;
                    }
                    while let Some(head) = inn.unacked.front() {
                        let end_seq = head.seq.wrapping_add(head.seq_len());
                        if seq_diff(inn.peer_ack, end_seq) >= 0 {
                            let popped = inn.unacked.pop_front().unwrap();
                            inn.unacked_bytes = inn.unacked_bytes.saturating_sub(popped.data.len());
                        } else {
                            break;
                        }
                    }
                    if inn.in_fast_recovery {
                        if seq_diff(inn.peer_ack, inn.recovery_seq) >= 0 {
                            inn.in_fast_recovery = false;
                        } else {
                            let head_copy = inn.unacked.front_mut().map(|h| {
                                h.sent_at = Instant::now();
                                (h.seq, h.flags, h.data.clone(), h.mss_opt, h.wscale_opt)
                            });
                            if let Some((seq, flags, data, mss, ws)) = head_copy {
                                let pkt = Self::build_raw_seg_pkt(
                                    &session.key,
                                    seq,
                                    flags,
                                    &data,
                                    mss,
                                    ws,
                                    &mut inn,
                                );
                                packets_to_send.push(pkt);
                            }
                        }
                    }
                    Self::drain_downstream_locked(&session.key, &mut inn, &mut packets_to_send);
                    if inn.send_queue.len() < SEND_QUEUE_WAKE_SEGS {
                        wake_down = true;
                    }
                    if inn.server_fin_queued && inn.unacked.is_empty() && inn.client_fin_received {
                        close_now = true;
                    }
                } else if adv == 0 && scaled_win > prev_win {
                    inn.dup_ack_count = 0;
                    Self::drain_downstream_locked(&session.key, &mut inn, &mut packets_to_send);
                    if inn.send_queue.len() < SEND_QUEUE_WAKE_SEGS {
                        wake_down = true;
                    }
                } else if adv == 0
                    && scaled_win == prev_win
                    && tcp.payload_len == 0
                    && !is_fin
                    && !inn.unacked.is_empty()
                {
                    inn.dup_ack_count += 1;
                    if inn.dup_ack_count == 3 {
                        inn.in_fast_recovery = true;
                        inn.recovery_seq = inn.server_seq;
                        let head_copy = inn.unacked.front_mut().map(|h| {
                            h.sent_at = Instant::now();
                            (h.seq, h.flags, h.data.clone(), h.mss_opt, h.wscale_opt)
                        });
                        if let Some((seq, flags, data, mss, ws)) = head_copy {
                            let pkt = Self::build_raw_seg_pkt(
                                &session.key,
                                seq,
                                flags,
                                &data,
                                mss,
                                ws,
                                &mut inn,
                            );
                            packets_to_send.push(pkt);
                        }
                    }
                }
            }

            // 2. Incoming upstream payload (RFC 5681 ACK coalescing)
            if tcp.payload_len > 0 && !inn.client_fin_received && !close_now {
                let mut ordered: Vec<Vec<u8>> = Vec::with_capacity(2);
                let mut must_ack = false;
                let diff = seq_diff(tcp.seq_num, inn.client_next_seq);
                if diff == 0 {
                    ordered.push(raw[tcp.payload_offset..tcp.payload_offset + tcp.payload_len].to_vec());
                    inn.client_next_seq = inn.client_next_seq.wrapping_add(tcp.payload_len as u32);
                    Self::flush_ooo_locked(&mut inn, &mut ordered);
                    inn.unacked_rx_pkts += 1;
                    if is_psh
                        || tcp.payload_len < TCP_MSS as usize
                        || inn.unacked_rx_pkts >= 2
                        || !inn.ooo_buffer.is_empty()
                    {
                        must_ack = true;
                        inn.unacked_rx_pkts = 0;
                    }
                } else if diff < 0 && (diff as i64 + tcp.payload_len as i64) > 0 {
                    let skip = (-diff) as usize;
                    let fresh = tcp.payload_len - skip;
                    ordered.push(
                        raw[tcp.payload_offset + skip..tcp.payload_offset + tcp.payload_len].to_vec(),
                    );
                    inn.client_next_seq = inn.client_next_seq.wrapping_add(fresh as u32);
                    Self::flush_ooo_locked(&mut inn, &mut ordered);
                    must_ack = true;
                    inn.unacked_rx_pkts = 0;
                } else if diff > 0 && inn.ooo_buffer.len() < MAX_OOO_SEGMENTS {
                    inn.ooo_buffer.insert(
                        tcp.seq_num,
                        raw[tcp.payload_offset..tcp.payload_offset + tcp.payload_len].to_vec(),
                    );
                    must_ack = true;
                    inn.unacked_rx_pkts = 0;
                } else {
                    must_ack = true;
                }

                for chunk in ordered {
                    inn.upstream_queued_bytes += chunk.len();
                    if let Some(ref tx) = inn.upstream_tx {
                        let _ = tx.send(chunk);
                    }
                }
                if must_ack {
                    packets_to_send.push(Self::build_ack_pkt(&session.key, &mut inn));
                }
            }

            // 3. Client FIN (half-close: close upstream_tx only, keep downstream open for HTTP 200 OK!)
            if is_fin && !close_now {
                let end = tcp.seq_num.wrapping_add(tcp.payload_len as u32 + 1);
                if seq_diff(end, inn.client_next_seq) > 0 {
                    inn.client_next_seq = end;
                }
                inn.client_fin_received = true;
                inn.unacked_rx_pkts = 0;
                inn.upstream_tx = None;
                packets_to_send.push(Self::build_ack_pkt(&session.key, &mut inn));
                if inn.server_fin_queued && inn.unacked.is_empty() {
                    close_now = true;
                }
            }
        }

        for p in packets_to_send {
            self.enqueue_tun(p);
        }
        if wake_down {
            session.window_notify.notify_one();
        }
        if close_now {
            self.close_session(&session, false);
        }
    }

    fn flush_ooo_locked(inn: &mut TcpSessionInner, out: &mut Vec<Vec<u8>>) {
        while let Some(next) = inn.ooo_buffer.remove(&inn.client_next_seq) {
            inn.client_next_seq = inn.client_next_seq.wrapping_add(next.len() as u32);
            out.push(next);
        }
    }

    async fn run_tcp_session(
        self: Arc<Self>,
        session: Arc<TcpSession>,
        mut up_rx: tokio_mpsc::UnboundedReceiver<Vec<u8>>,
    ) {
        let remote_ip = session.key.remote_ip;
        let remote_port = session.key.remote_port;
        let poisoned_ip = is_private_or_poisoned_ip(remote_ip);
        let should_sniff = poisoned_ip
            || remote_port == 443
            || remote_port == 80
            || remote_port == 8080
            || remote_port == 8443;

        let mut target_host = ip_to_string(remote_ip);
        let mut initial_payload: Option<Vec<u8>> = None;

        if should_sniff {
            let sniff_wait = if poisoned_ip {
                Duration::from_millis(120)
            } else {
                Duration::from_millis(12)
            };
            match tokio::time::timeout(sniff_wait, up_rx.recv()).await {
                Ok(Some(first)) => {
                    if let Some(domain) =
                        packet::extract_tls_sni(&first).or_else(|| packet::extract_http_host(&first))
                    {
                        target_host = domain;
                    }
                    initial_payload = Some(first);
                }
                Ok(None) => {
                    self.close_session(&session, false);
                    return;
                }
                Err(_) => {}
            }
        }

        let early_slice: &[u8] = initial_payload.as_deref().unwrap_or(&[]);
        let (amir_sess, piggybacked) = match self
            .dialer
            .open_tunnel_with_pool_and_payload(
                Some(&self.pool),
                &self.cfg,
                &target_host,
                remote_port,
                early_slice,
            )
            .await
        {
            Ok(s) => s,
            Err(_) => {
                self.close_session(&session, true);
                return;
            }
        };

        if piggybacked {
            if let Some(sent) = initial_payload.take() {
                let sent_len = sent.len();
                self.stats.add_tx(sent_len as u64);
                self.account_upstream_drained(&session, sent_len);
            }
        }

        {
            let inn = session.inner.lock().unwrap();
            if inn.state == TcpState::Closed || !self.running.load(Ordering::Relaxed) {
                return;
            }
        }

        let _guard = TunnelGuard::new(Arc::clone(&self.stats));
        let (mut ws_reader, mut ws_writer) = amir_sess.split();

        // Upstream task: coalesce up to 64 KB -> direct AMIR WS write -> true TCP window backpressure
        let eng_up = Arc::clone(&self);
        let sess_up = Arc::clone(&session);
        let mut up = tokio::spawn(async move {
            if let Some(first) = initial_payload {
                let mut batch = first;
                while batch.len() < CHUNK_SIZE {
                    match up_rx.try_recv() {
                        Ok(more) => batch.extend_from_slice(&more),
                        Err(_) => break,
                    }
                }
                let sent_len = batch.len();
                eng_up.stats.add_tx(sent_len as u64);
                if ws_writer.send_plaintext(&batch).await.is_err() {
                    eng_up.close_session(&sess_up, true);
                    return;
                }
                eng_up.account_upstream_drained(&sess_up, sent_len);
            }

            while let Some(mut batch) = up_rx.recv().await {
                if !eng_up.running.load(Ordering::Relaxed) {
                    break;
                }
                while batch.len() < CHUNK_SIZE {
                    match up_rx.try_recv() {
                        Ok(more) => batch.extend_from_slice(&more),
                        Err(_) => break,
                    }
                }
                let sent_len = batch.len();
                eng_up.stats.add_tx(sent_len as u64);
                if ws_writer.send_plaintext(&batch).await.is_err() {
                    eng_up.close_session(&sess_up, true);
                    break;
                }
                eng_up.account_upstream_drained(&sess_up, sent_len);
            }
            // Do NOT send WS Close on client FIN — keep downstream open so server's HTTP response arrives!
        });

        // Downstream task: direct AMIR WS read -> 1460-byte TCP segments -> paced TUN emission
        let eng_down = Arc::clone(&self);
        let sess_down = Arc::clone(&session);
        let mut down = tokio::spawn(async move {
            loop {
                let next_msg = tokio::select! {
                    _ = sess_down.close_notify.notified() => break,
                    res = ws_reader.read_plaintext() => res,
                };
                match next_msg {
                    Ok(Some(b)) => {
                        if b.is_empty() {
                            continue;
                        }
                        let blen = b.len();
                        eng_down.stats.add_rx(blen as u64);

                        let mut packets = Vec::new();
                        let must_wait = {
                            let mut inn = sess_down.inner.lock().unwrap();
                            if inn.state == TcpState::Closed {
                                break;
                            }
                            inn.last_activity = Instant::now();
                            let mss = TCP_MSS as usize;
                            let mut off = 0;
                            while off < blen {
                                let end = (off + mss).min(blen);
                                inn.send_queue.push_back(b[off..end].to_vec());
                                off = end;
                            }
                            Self::drain_downstream_locked(&sess_down.key, &mut inn, &mut packets);
                            inn.send_queue.len() >= SEND_QUEUE_PAUSE_SEGS
                        };
                        for p in packets {
                            eng_down.enqueue_tun(p);
                        }
                        if must_wait {
                            loop {
                                let (closed, qlen) = {
                                    let inn = sess_down.inner.lock().unwrap();
                                    (inn.state == TcpState::Closed, inn.send_queue.len())
                                };
                                if closed
                                    || qlen < SEND_QUEUE_RESUME_SEGS
                                    || !eng_down.running.load(Ordering::Relaxed)
                                {
                                    break;
                                }
                                let _ = tokio::time::timeout(
                                    Duration::from_millis(100),
                                    sess_down.window_notify.notified(),
                                )
                                .await;
                            }
                        }
                    }
                    Ok(None) => break,
                    Err(_) => {
                        eng_down.close_session(&sess_down, true);
                        return;
                    }
                }
            }

            let mut fin_pkts = Vec::new();
            {
                let mut inn = sess_down.inner.lock().unwrap();
                if eng_down.running.load(Ordering::Relaxed)
                    && inn.state != TcpState::Closed
                    && !inn.server_fin_queued
                {
                    inn.server_fin_queued = true;
                    inn.state = TcpState::Closing;
                    Self::drain_downstream_locked(&sess_down.key, &mut inn, &mut fin_pkts);
                }
            }
            for p in fin_pkts {
                eng_down.enqueue_tun(p);
            }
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

    fn account_upstream_drained(&self, session: &Arc<TcpSession>, drained: usize) {
        let win_update = {
            let mut inn = session.inner.lock().unwrap();
            inn.upstream_queued_bytes = inn.upstream_queued_bytes.saturating_sub(drained);
            inn.last_activity = Instant::now();
            if inn.state == TcpState::Established && !inn.client_fin_received {
                let prev = inn.last_advertised_win;
                let avail = UPSTREAM_WINDOW_TARGET.saturating_sub(inn.upstream_queued_bytes);
                if (prev < (TCP_MSS as usize) * 8 && avail >= (TCP_MSS as usize) * 16)
                    || avail.saturating_sub(prev) >= 32 * 1024
                {
                    Some(Self::build_ack_pkt(&session.key, &mut inn))
                } else {
                    None
                }
            } else {
                None
            }
        };
        if let Some(pkt) = win_update {
            self.enqueue_tun(pkt);
        }
    }

    fn drain_downstream_locked(
        key: &FlowKey,
        inn: &mut TcpSessionInner,
        out: &mut Vec<Vec<u8>>,
    ) {
        if inn.state == TcpState::Closed || inn.state == TcpState::SynSent {
            return;
        }
        let win_limit = inn.peer_window.min(MAX_IN_FLIGHT_BYTES);
        let mut emitted = 0usize;
        while inn.unacked_bytes < win_limit && emitted < MAX_BURST_SEGS {
            let Some(payload) = inn.send_queue.pop_front() else {
                break;
            };
            emitted += 1;
            let is_end = inn.send_queue.is_empty()
                || emitted >= MAX_BURST_SEGS
                || (inn.unacked_bytes + payload.len()) >= win_limit;
            let flags = if is_end { TCP_PSH | TCP_ACK } else { TCP_ACK };
            let seq = inn.server_seq;
            inn.server_seq = inn.server_seq.wrapping_add(payload.len() as u32);
            inn.unacked_bytes += payload.len();
            let pkt = Self::build_raw_seg_pkt(key, seq, flags, &payload, None, None, inn);
            inn.unacked.push_back(SentSeg {
                seq,
                flags,
                data: payload,
                mss_opt: None,
                wscale_opt: None,
                sent_at: Instant::now(),
                retries: 0,
            });
            out.push(pkt);
        }
        if inn.server_fin_queued && inn.send_queue.is_empty() {
            let has_fin = inn.unacked.iter().any(|s| (s.flags & TCP_FIN) != 0);
            if !has_fin {
                let seq = inn.server_seq;
                inn.server_seq = inn.server_seq.wrapping_add(1);
                let flags = TCP_FIN | TCP_ACK;
                let pkt = Self::build_raw_seg_pkt(key, seq, flags, &[], None, None, inn);
                inn.unacked.push_back(SentSeg {
                    seq,
                    flags,
                    data: Vec::new(),
                    mss_opt: None,
                    wscale_opt: None,
                    sent_at: Instant::now(),
                    retries: 0,
                });
                out.push(pkt);
            }
        }
    }

    fn tick_timers(&self) {
        let all: Vec<Arc<TcpSession>> = {
            let map = self.sessions.lock().unwrap();
            map.values().cloned().collect()
        };
        let now = Instant::now();
        for s in all {
            let mut abort = false;
            let mut wake_down = false;
            let mut pkts: Vec<Vec<u8>> = Vec::new();
            {
                let mut inn = s.inner.lock().unwrap();
                if inn.state == TcpState::Closed {
                    continue;
                }
                if now.duration_since(inn.last_activity) > SESSION_IDLE_TIMEOUT {
                    abort = true;
                } else {
                    if inn.unacked_rx_pkts > 0 {
                        inn.unacked_rx_pkts = 0;
                        pkts.push(Self::build_ack_pkt(&s.key, &mut inn));
                    }
                    // Also drain any paced downstream segments waiting for peer window
                    if !inn.send_queue.is_empty() && inn.unacked_bytes < inn.peer_window.min(MAX_IN_FLIGHT_BYTES) {
                        Self::drain_downstream_locked(&s.key, &mut inn, &mut pkts);
                        if inn.send_queue.len() < SEND_QUEUE_WAKE_SEGS {
                            wake_down = true;
                        }
                    }
                    let rto_action = if let Some(head) = inn.unacked.front_mut() {
                        let rto_ms = (BASE_RTO_MS << head.retries.min(5)).min(MAX_RTO_MS);
                        if now.duration_since(head.sent_at) >= Duration::from_millis(rto_ms) {
                            if head.retries >= MAX_RETRANSMITS {
                                Some(Err(()))
                            } else {
                                head.retries += 1;
                                head.sent_at = now;
                                Some(Ok((
                                    head.seq,
                                    head.flags,
                                    head.data.clone(),
                                    head.mss_opt,
                                    head.wscale_opt,
                                )))
                            }
                        } else {
                            None
                        }
                    } else {
                        None
                    };
                    match rto_action {
                        Some(Err(())) => abort = true,
                        Some(Ok((c_seq, c_flags, c_data, c_mss, c_ws))) => {
                            pkts.push(Self::build_raw_seg_pkt(
                                &s.key, c_seq, c_flags, &c_data, c_mss, c_ws, &mut inn,
                            ));
                        }
                        None => {
                            if inn.unacked.is_empty()
                                && !inn.send_queue.is_empty()
                                && inn.peer_window == 0
                                && now.duration_since(inn.last_activity) >= Duration::from_millis(250)
                            {
                                inn.last_activity = now;
                                pkts.push(Self::build_ack_pkt(&s.key, &mut inn));
                            }
                        }
                    }
                }
            }
            if abort {
                self.close_session(&s, false);
            } else {
                for p in pkts {
                    self.enqueue_tun(p);
                }
                if wake_down {
                    s.window_notify.notify_one();
                }
            }
        }
    }

    fn compute_window(inn: &mut TcpSessionInner, is_syn_ack: bool) -> u16 {
        if is_syn_ack {
            return 65535;
        }
        let avail = UPSTREAM_WINDOW_TARGET.saturating_sub(inn.upstream_queued_bytes);
        inn.last_advertised_win = avail;
        (avail >> (inn.local_wscale as usize)).min(65535) as u16
    }

    fn build_raw_seg_pkt(
        key: &FlowKey,
        seq: u32,
        flags: u8,
        data: &[u8],
        mss_opt: Option<u16>,
        wscale_opt: Option<u8>,
        inn: &mut TcpSessionInner,
    ) -> Vec<u8> {
        let win = Self::compute_window(inn, (flags & TCP_SYN) != 0);
        build_tcp_packet(
            key.remote_ip,
            key.client_ip,
            key.remote_port,
            key.client_port,
            seq,
            inn.client_next_seq,
            flags,
            win,
            data,
            mss_opt,
            wscale_opt,
        )
    }

    fn build_ack_pkt(key: &FlowKey, inn: &mut TcpSessionInner) -> Vec<u8> {
        let win = Self::compute_window(inn, false);
        build_tcp_packet(
            key.remote_ip,
            key.client_ip,
            key.remote_port,
            key.client_port,
            inn.server_seq,
            inn.client_next_seq,
            TCP_ACK,
            win,
            &[],
            None,
            None,
        )
    }

    fn close_session(&self, session: &Arc<TcpSession>, send_rst: bool) {
        let rst = {
            let mut inn = session.inner.lock().unwrap();
            if inn.state == TcpState::Closed {
                return;
            }
            inn.state = TcpState::Closed;
            inn.upstream_tx = None;
            inn.send_queue.clear();
            inn.unacked.clear();
            inn.ooo_buffer.clear();
            if send_rst && self.running.load(Ordering::Relaxed) {
                Some(build_tcp_packet(
                    session.key.remote_ip,
                    session.key.client_ip,
                    session.key.remote_port,
                    session.key.client_port,
                    inn.server_seq,
                    inn.client_next_seq,
                    TCP_RST | TCP_ACK,
                    0,
                    &[],
                    None,
                    None,
                ))
            } else {
                None
            }
        };
        self.sessions.lock().unwrap().remove(&session.key);
        session.window_notify.notify_waiters();
        session.close_notify.notify_waiters();
        if let Some(p) = rst {
            self.enqueue_tun(p);
        }
    }
}
