use crate::amir::{xor_in_place, AmirConfig, AmirDialer, CoreStats, TunnelGuard, MAX_CHUNK};
use crate::packet::{
    self, build_dns_empty_noerror, build_dns_fake_ip_response, build_icmp_port_unreachable,
    build_tcp_packet, build_udp_packet, ip_to_string, parse_dns_question, parse_ipv4, parse_tcp,
    parse_udp, seq_diff, TcpPacket, UdpPacket, PROTO_TCP, PROTO_UDP, TCP_ACK, TCP_FIN, TCP_PSH,
    TCP_RST, TCP_SYN,
};
use futures_util::{SinkExt, StreamExt};
use rand::RngCore;
use std::collections::{BTreeMap, HashMap, VecDeque};
use std::os::unix::io::RawFd;
use std::sync::atomic::{AtomicBool, AtomicI32, AtomicU32, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::time::{Duration, Instant};
use tokio::runtime::Handle;
use tokio::sync::{mpsc as tokio_mpsc, watch, Notify};
use tokio_tungstenite::tungstenite::Message;

const TCP_MSS: u16 = 1460;
const LOCAL_WSCALE: u8 = 7;
const UPSTREAM_WINDOW_TARGET: usize = 2 * 1024 * 1024; // 2 MB
const MAX_IN_FLIGHT_BYTES: usize = 2 * 1024 * 1024; // 2 MB
const SEND_QUEUE_PAUSE_SEGS: usize = 512;
const SEND_QUEUE_RESUME_SEGS: usize = 256;
const SEND_QUEUE_WAKE_SEGS: usize = 384;
const MAX_OOO_SEGMENTS: usize = 256;
const SESSION_IDLE_TIMEOUT: Duration = Duration::from_secs(120);
const BASE_RTO_MS: u64 = 40;
const MAX_RTO_MS: u64 = 1_500;
const MAX_RETRANSMITS: u8 = 10;

// RFC 2544 Fake-IP pool: 198.18.0.10 .. 198.19.254.254
const FAKE_IP_BASE: u32 = (198 << 24) | (18 << 16) | 10;
const FAKE_IP_SPAN: u32 = 130_000;
const FAKE_IP_MASK: u32 = 0xFFFE_0000;
const FAKE_IP_NET: u32 = (198 << 24) | (18 << 16);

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
    target_host: String,
    inner: Mutex<TcpSessionInner>,
    window_notify: Notify,
    close_notify: Notify,
}

struct FakeIpTable {
    domain_to_ip: HashMap<String, u32>,
    ip_to_domain: HashMap<u32, String>,
    next_offset: u32,
}

impl FakeIpTable {
    fn new() -> Self {
        Self {
            domain_to_ip: HashMap::new(),
            ip_to_domain: HashMap::new(),
            next_offset: 0,
        }
    }

    fn allocate(&mut self, domain: &str) -> u32 {
        if let Some(&ip) = self.domain_to_ip.get(domain) {
            return ip;
        }
        let off = self.next_offset % FAKE_IP_SPAN;
        self.next_offset = self.next_offset.wrapping_add(1);
        let ip = FAKE_IP_BASE + off;
        if let Some(old) = self.ip_to_domain.insert(ip, domain.to_string()) {
            self.domain_to_ip.remove(&old);
        }
        self.domain_to_ip.insert(domain.to_string(), ip);
        ip
    }

    fn lookup(&self, ip: u32) -> Option<String> {
        self.ip_to_domain.get(&ip).cloned()
    }
}

#[inline]
fn is_fake_ip(ip: u32) -> bool {
    (ip & FAKE_IP_MASK) == FAKE_IP_NET
}

pub struct TunEngine {
    cfg: Arc<AmirConfig>,
    dialer: Arc<AmirDialer>,
    stats: Arc<CoreStats>,
    rt: Handle,
    running: AtomicBool,
    tun_fd: AtomicI32,
    tun_tx: mpsc::SyncSender<Vec<u8>>,
    sessions: Mutex<HashMap<FlowKey, Arc<TcpSession>>>,
    fake_ips: Mutex<FakeIpTable>,
    seq_seed: AtomicU32,
}

impl TunEngine {
    pub fn start(
        tun_fd: RawFd,
        cfg: Arc<AmirConfig>,
        dialer: Arc<AmirDialer>,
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
            stats,
            rt: rt.clone(),
            running: AtomicBool::new(true),
            tun_fd: AtomicI32::new(tun_fd),
            tun_tx,
            sessions: Mutex::new(HashMap::new()),
            fake_ips: Mutex::new(FakeIpTable::new()),
            seq_seed: AtomicU32::new(seed),
        });

        // Writer OS thread -> libc::write(tun_fd)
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

        // Reader OS thread -> libc::read(tun_fd)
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

        // 25ms Tokio TCP retransmit + delayed-ACK timer + shutdown listener
        let eng_t = Arc::clone(&engine);
        rt.spawn(async move {
            let mut interval = tokio::time::interval(Duration::from_millis(25));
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
                        let query = &buf[udp.payload_offset..udp.payload_offset + udp.payload_len];
                        self.handle_dns_fast(udp, query);
                    } else {
                        self.enqueue_tun(build_icmp_port_unreachable(buf, ip));
                    }
                }
            }
            _ => {}
        }
    }

    fn handle_dns_fast(self: &Arc<Self>, udp: UdpPacket, query: &[u8]) {
        if let Some(q) = parse_dns_question(query) {
            match q.q_type {
                1 => {
                    let domain = q.q_name.trim().trim_end_matches('.').to_lowercase();
                    if !domain.is_empty() {
                        let fake_ip = self.fake_ips.lock().unwrap().allocate(&domain);
                        let resp = build_dns_fake_ip_response(query, q.question_end, fake_ip, 1);
                        self.send_dns_reply(udp, &resp);
                        return;
                    }
                }
                28 | 64 | 65 => {
                    let resp = build_dns_empty_noerror(query, q.question_end);
                    self.send_dns_reply(udp, &resp);
                    return;
                }
                _ => {}
            }
        }

        // Rare non-A DNS record (TXT/SRV/MX/PTR) -> resolve asynchronously over Worker TCP DNS
        let query_vec = query.to_vec();
        let eng = Arc::clone(self);
        self.rt.spawn(async move {
            if let Some(resp) = eng.resolve_dns_over_tcp(&query_vec).await {
                eng.send_dns_reply(udp, &resp);
            }
        });
    }

    async fn resolve_dns_over_tcp(&self, query: &[u8]) -> Option<Vec<u8>> {
        let (mut ws, key) = self.dialer.open_tunnel(&self.cfg, "8.8.8.8", 53).await.ok()?;
        let mut framed = Vec::with_capacity(2 + query.len());
        framed.extend_from_slice(&(query.len() as u16).to_be_bytes());
        framed.extend_from_slice(query);
        xor_in_place(&mut framed, &key);
        ws.send(Message::Binary(framed)).await.ok()?;

        let mut acc = Vec::with_capacity(512);
        let mut expected: Option<usize> = None;
        while let Ok(Some(Ok(Message::Binary(mut b)))) =
            tokio::time::timeout(Duration::from_secs(6), ws.next()).await
        {
            if b.is_empty() {
                continue;
            }
            xor_in_place(&mut b, &key);
            acc.extend_from_slice(&b);
            if expected.is_none() && acc.len() >= 2 {
                expected = Some(packet::read_u16(&acc, 0) as usize);
            }
            if let Some(exp) = expected {
                if acc.len() >= exp + 2 {
                    let _ = ws.close(None).await;
                    return Some(acc[2..2 + exp].to_vec());
                }
            }
        }
        let _ = ws.close(None).await;
        None
    }

    fn send_dns_reply(&self, udp: UdpPacket, dns_resp: &[u8]) {
        self.enqueue_tun(build_udp_packet(
            udp.ip.dst_ip,
            udp.ip.src_ip,
            udp.dst_port,
            udp.src_port,
            dns_resp,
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

            let target_host = if is_fake_ip(key.remote_ip) {
                match self.fake_ips.lock().unwrap().lookup(key.remote_ip) {
                    Some(domain) => domain,
                    None => {
                        self.enqueue_tun(build_tcp_packet(
                            key.remote_ip,
                            key.client_ip,
                            key.remote_port,
                            key.client_port,
                            0,
                            tcp.seq_num.wrapping_add(1),
                            TCP_RST | TCP_ACK,
                            0,
                            &[],
                            None,
                            None,
                        ));
                        return;
                    }
                }
            } else {
                ip_to_string(key.remote_ip)
            };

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
                target_host,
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

            // 3. Client FIN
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
        let (ws, key) = match self
            .dialer
            .open_tunnel(&self.cfg, &session.target_host, session.key.remote_port)
            .await
        {
            Ok(v) => v,
            Err(_) => {
                self.close_session(&session, true);
                return;
            }
        };

        {
            let inn = session.inner.lock().unwrap();
            if inn.state == TcpState::Closed || !self.running.load(Ordering::Relaxed) {
                return;
            }
        }

        let _guard = TunnelGuard::new(Arc::clone(&self.stats));
        let (mut ws_sink, mut ws_stream) = ws.split();

        // Upstream task: coalesce bursts up to 256 KB, XOR in-place, send directly over Rustls WS
        let eng_up = Arc::clone(&self);
        let sess_up = Arc::clone(&session);
        let up = tokio::spawn(async move {
            while let Some(mut batch) = up_rx.recv().await {
                if !eng_up.running.load(Ordering::Relaxed) {
                    break;
                }
                while batch.len() < MAX_CHUNK {
                    match up_rx.try_recv() {
                        Ok(more) => batch.extend_from_slice(&more),
                        Err(_) => break,
                    }
                }
                let sent_len = batch.len();
                let mut pos = 0usize;
                let mut failed = false;
                while pos < sent_len {
                    let end = (pos + MAX_CHUNK).min(sent_len);
                    let mut frame = if pos == 0 && end == sent_len {
                        std::mem::take(&mut batch)
                    } else {
                        batch[pos..end].to_vec()
                    };
                    let flen = frame.len();
                    xor_in_place(&mut frame, &key);
                    eng_up.stats.add_tx(flen as u64);
                    if ws_sink.send(Message::Binary(frame)).await.is_err() {
                        failed = true;
                        break;
                    }
                    pos = end;
                }
                if failed {
                    eng_up.close_session(&sess_up, true);
                    break;
                }
                let win_update = {
                    let mut inn = sess_up.inner.lock().unwrap();
                    inn.upstream_queued_bytes = inn.upstream_queued_bytes.saturating_sub(sent_len);
                    inn.last_activity = Instant::now();
                    if inn.state == TcpState::Established && !inn.client_fin_received {
                        let prev = inn.last_advertised_win;
                        let avail = UPSTREAM_WINDOW_TARGET.saturating_sub(inn.upstream_queued_bytes);
                        if (prev < (TCP_MSS as usize) * 16 && avail >= (TCP_MSS as usize) * 64)
                            || avail.saturating_sub(prev) >= UPSTREAM_WINDOW_TARGET / 8
                        {
                            Some(Self::build_ack_pkt(&sess_up.key, &mut inn))
                        } else {
                            None
                        }
                    } else {
                        None
                    }
                };
                if let Some(pkt) = win_update {
                    eng_up.enqueue_tun(pkt);
                }
            }
            let _ = ws_sink.close().await;
        });

        // Downstream task: read WS frames -> XOR in-place -> segment into 1460-byte TCP packets
        let eng_down = Arc::clone(&self);
        let sess_down = Arc::clone(&session);
        let down = tokio::spawn(async move {
            loop {
                let next_msg = tokio::select! {
                    _ = sess_down.close_notify.notified() => break,
                    msg = ws_stream.next() => msg,
                };
                match next_msg {
                    Some(Ok(Message::Binary(mut b))) => {
                        if b.is_empty() {
                            continue;
                        }
                        let blen = b.len();
                        xor_in_place(&mut b, &key);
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
                                if off == 0 && end == blen {
                                    inn.send_queue.push_back(std::mem::take(&mut b));
                                    break;
                                } else {
                                    inn.send_queue.push_back(b[off..end].to_vec());
                                }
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
                                if closed || qlen < SEND_QUEUE_RESUME_SEGS || !eng_down.running.load(Ordering::Relaxed) {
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
                    Some(Ok(Message::Close(_))) | None => break,
                    Some(Ok(_)) => {}
                    Some(Err(_)) => {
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

        let _ = tokio::join!(up, down);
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
        while inn.unacked_bytes < win_limit {
            let Some(payload) = inn.send_queue.pop_front() else {
                break;
            };
            let is_end = inn.send_queue.is_empty()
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
