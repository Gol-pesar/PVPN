use std::net::Ipv4Addr;
use std::sync::atomic::{AtomicU16, Ordering};

pub const PROTO_ICMP: u8 = 1;
pub const PROTO_TCP: u8 = 6;
pub const PROTO_UDP: u8 = 17;

pub const TCP_FIN: u8 = 0x01;
pub const TCP_SYN: u8 = 0x02;
pub const TCP_RST: u8 = 0x04;
pub const TCP_PSH: u8 = 0x08;
pub const TCP_ACK: u8 = 0x10;

static IP_ID: AtomicU16 = AtomicU16::new(1);

#[derive(Clone, Copy, Debug)]
pub struct Ipv4Header {
    pub ihl_bytes: usize,
    pub total_len: usize,
    pub protocol: u8,
    pub src_ip: u32,
    pub dst_ip: u32,
}

#[derive(Clone, Copy, Debug)]
pub struct TcpPacket {
    pub ip: Ipv4Header,
    pub src_port: u16,
    pub dst_port: u16,
    pub seq_num: u32,
    pub ack_num: u32,
    pub flags: u8,
    pub window: u16,
    pub wscale_option: Option<u8>,
    pub payload_offset: usize,
    pub payload_len: usize,
}

#[derive(Clone, Copy, Debug)]
pub struct UdpPacket {
    pub ip: Ipv4Header,
    pub src_port: u16,
    pub dst_port: u16,
    pub payload_offset: usize,
    pub payload_len: usize,
}

#[inline]
pub fn read_u16(b: &[u8], off: usize) -> u16 {
    u16::from_be_bytes([b[off], b[off + 1]])
}

#[inline]
pub fn read_u32(b: &[u8], off: usize) -> u32 {
    u32::from_be_bytes([b[off], b[off + 1], b[off + 2], b[off + 3]])
}

#[inline]
pub fn ip_to_string(ip: u32) -> String {
    Ipv4Addr::from(ip).to_string()
}

#[inline]
pub fn seq_diff(a: u32, b: u32) -> i32 {
    a.wrapping_sub(b) as i32
}

pub fn parse_ipv4(buf: &[u8]) -> Option<Ipv4Header> {
    if buf.len() < 20 {
        return None;
    }
    let ver_ihl = buf[0];
    if (ver_ihl >> 4) != 4 {
        return None;
    }
    let ihl_bytes = ((ver_ihl & 0x0F) as usize) * 4;
    if ihl_bytes < 20 || buf.len() < ihl_bytes {
        return None;
    }
    let total_len = read_u16(buf, 2) as usize;
    if total_len < ihl_bytes || total_len > buf.len() {
        return None;
    }
    Some(Ipv4Header {
        ihl_bytes,
        total_len,
        protocol: buf[9],
        src_ip: read_u32(buf, 12),
        dst_ip: read_u32(buf, 16),
    })
}

pub fn parse_tcp(buf: &[u8], ip: Ipv4Header) -> Option<TcpPacket> {
    let off = ip.ihl_bytes;
    if ip.total_len < off + 20 {
        return None;
    }
    let data_off = ((buf[off + 12] >> 4) as usize) * 4;
    if data_off < 20 || ip.total_len < off + data_off {
        return None;
    }
    let flags = buf[off + 13];
    let wscale_option = if (flags & TCP_SYN) != 0 && data_off > 20 {
        parse_wscale(&buf[off + 20..off + data_off])
    } else {
        None
    };
    let payload_offset = off + data_off;
    Some(TcpPacket {
        ip,
        src_port: read_u16(buf, off),
        dst_port: read_u16(buf, off + 2),
        seq_num: read_u32(buf, off + 4),
        ack_num: read_u32(buf, off + 8),
        flags,
        window: read_u16(buf, off + 14),
        wscale_option,
        payload_offset,
        payload_len: ip.total_len - payload_offset,
    })
}

fn parse_wscale(opts: &[u8]) -> Option<u8> {
    let mut i = 0;
    while i < opts.len() {
        let kind = opts[i];
        if kind == 0 {
            break;
        }
        if kind == 1 {
            i += 1;
            continue;
        }
        if i + 1 >= opts.len() {
            break;
        }
        let len = opts[i + 1] as usize;
        if len < 2 || i + len > opts.len() {
            break;
        }
        if kind == 3 && len == 3 {
            return Some(opts[i + 2].min(14));
        }
        i += len;
    }
    None
}

pub fn parse_udp(buf: &[u8], ip: Ipv4Header) -> Option<UdpPacket> {
    let off = ip.ihl_bytes;
    if ip.total_len < off + 8 {
        return None;
    }
    let udp_len = read_u16(buf, off + 4) as usize;
    if udp_len < 8 || off + udp_len > ip.total_len {
        return None;
    }
    Some(UdpPacket {
        ip,
        src_port: read_u16(buf, off),
        dst_port: read_u16(buf, off + 2),
        payload_offset: off + 8,
        payload_len: udp_len - 8,
    })
}

fn checksum(data: &[u8]) -> u16 {
    let mut sum: u32 = 0;
    let mut chunks = data.chunks_exact(2);
    for c in &mut chunks {
        sum += u16::from_be_bytes([c[0], c[1]]) as u32;
    }
    if let Some(&b) = chunks.remainder().first() {
        sum += (b as u32) << 8;
    }
    while (sum >> 16) != 0 {
        sum = (sum & 0xFFFF) + (sum >> 16);
    }
    !(sum as u16)
}

fn transport_checksum(src_ip: u32, dst_ip: u32, proto: u8, seg: &[u8]) -> u16 {
    let mut sum: u32 = 0;
    sum += (src_ip >> 16) & 0xFFFF;
    sum += src_ip & 0xFFFF;
    sum += (dst_ip >> 16) & 0xFFFF;
    sum += dst_ip & 0xFFFF;
    sum += proto as u32;
    sum += seg.len() as u32;

    let mut chunks = seg.chunks_exact(2);
    for c in &mut chunks {
        sum += u16::from_be_bytes([c[0], c[1]]) as u32;
    }
    if let Some(&b) = chunks.remainder().first() {
        sum += (b as u32) << 8;
    }
    while (sum >> 16) != 0 {
        sum = (sum & 0xFFFF) + (sum >> 16);
    }
    !(sum as u16)
}

fn write_ipv4_header(out: &mut [u8], total_len: usize, proto: u8, src_ip: u32, dst_ip: u32) {
    out[0] = 0x45;
    out[1] = 0x00;
    out[2..4].copy_from_slice(&(total_len as u16).to_be_bytes());
    let id = IP_ID.fetch_add(1, Ordering::Relaxed);
    out[4..6].copy_from_slice(&id.to_be_bytes());
    out[6] = 0x40; // DF
    out[7] = 0x00;
    out[8] = 64; // TTL
    out[9] = proto;
    out[10] = 0;
    out[11] = 0;
    out[12..16].copy_from_slice(&src_ip.to_be_bytes());
    out[16..20].copy_from_slice(&dst_ip.to_be_bytes());
    let csum = checksum(&out[0..20]);
    out[10..12].copy_from_slice(&csum.to_be_bytes());
}

#[allow(clippy::too_many_arguments)]
pub fn build_tcp_packet(
    src_ip: u32,
    dst_ip: u32,
    src_port: u16,
    dst_port: u16,
    seq_num: u32,
    ack_num: u32,
    flags: u8,
    window: u16,
    payload: &[u8],
    mss_opt: Option<u16>,
    wscale_opt: Option<u8>,
) -> Vec<u8> {
    let opt_len = (if mss_opt.is_some() { 4 } else { 0 }) + (if wscale_opt.is_some() { 4 } else { 0 });
    let tcp_len = 20 + opt_len;
    let total_len = 20 + tcp_len + payload.len();
    let mut out = vec![0u8; total_len];

    write_ipv4_header(&mut out, total_len, PROTO_TCP, src_ip, dst_ip);

    let off = 20;
    out[off..off + 2].copy_from_slice(&src_port.to_be_bytes());
    out[off + 2..off + 4].copy_from_slice(&dst_port.to_be_bytes());
    out[off + 4..off + 8].copy_from_slice(&seq_num.to_be_bytes());
    out[off + 8..off + 12].copy_from_slice(&ack_num.to_be_bytes());
    out[off + 12] = ((tcp_len / 4) as u8) << 4;
    out[off + 13] = flags;
    out[off + 14..off + 16].copy_from_slice(&window.to_be_bytes());

    let mut p = off + 20;
    if let Some(mss) = mss_opt {
        out[p] = 2;
        out[p + 1] = 4;
        out[p + 2..p + 4].copy_from_slice(&mss.to_be_bytes());
        p += 4;
    }
    if let Some(ws) = wscale_opt {
        out[p] = 1;
        out[p + 1] = 3;
        out[p + 2] = 3;
        out[p + 3] = ws.min(14);
    }

    if !payload.is_empty() {
        out[off + tcp_len..total_len].copy_from_slice(payload);
    }
    let csum = transport_checksum(src_ip, dst_ip, PROTO_TCP, &out[off..total_len]);
    out[off + 16..off + 18].copy_from_slice(&csum.to_be_bytes());
    out
}

pub fn build_udp_packet(
    src_ip: u32,
    dst_ip: u32,
    src_port: u16,
    dst_port: u16,
    payload: &[u8],
) -> Vec<u8> {
    let udp_len = 8 + payload.len();
    let total_len = 20 + udp_len;
    let mut out = vec![0u8; total_len];
    write_ipv4_header(&mut out, total_len, PROTO_UDP, src_ip, dst_ip);
    let off = 20;
    out[off..off + 2].copy_from_slice(&src_port.to_be_bytes());
    out[off + 2..off + 4].copy_from_slice(&dst_port.to_be_bytes());
    out[off + 4..off + 6].copy_from_slice(&(udp_len as u16).to_be_bytes());
    out[off + 8..total_len].copy_from_slice(payload);
    let csum = transport_checksum(src_ip, dst_ip, PROTO_UDP, &out[off..total_len]);
    let csum_final = if csum == 0 { 0xFFFF } else { csum };
    out[off + 6..off + 8].copy_from_slice(&csum_final.to_be_bytes());
    out
}

pub fn build_icmp_port_unreachable(original: &[u8], ip: Ipv4Header) -> Vec<u8> {
    let quoted = (ip.ihl_bytes + 8).min(ip.total_len).min(original.len());
    let icmp_len = 8 + quoted;
    let total_len = 20 + icmp_len;
    let mut out = vec![0u8; total_len];
    write_ipv4_header(&mut out, total_len, PROTO_ICMP, ip.dst_ip, ip.src_ip);
    let off = 20;
    out[off] = 3; // Destination Unreachable
    out[off + 1] = 3; // Port Unreachable
    out[off + 8..off + 8 + quoted].copy_from_slice(&original[..quoted]);
    let csum = checksum(&out[off..total_len]);
    out[off + 2..off + 4].copy_from_slice(&csum.to_be_bytes());
    out
}

#[inline]
pub fn is_private_or_poisoned_ip(ip: u32) -> bool {
    let b0 = (ip >> 24) & 0xFF;
    let b1 = (ip >> 16) & 0xFF;
    // 10.0.0.0/8 (includes Iranian ISP poisoned DNS 10.10.34.x),
    // 127.0.0.0/8, 172.16.0.0/12, 192.168.0.0/16, 198.18.0.0/15, 100.64.0.0/10
    b0 == 10
        || b0 == 127
        || (b0 == 172 && (16..=31).contains(&b1))
        || (b0 == 192 && b1 == 168)
        || (b0 == 198 && (b1 == 18 || b1 == 19))
        || (b0 == 100 && (64..=127).contains(&b1))
}

fn is_valid_hostname(host: &str) -> bool {
    if host.is_empty() || host.len() > 253 || !host.contains('.') {
        return false;
    }
    if host.parse::<Ipv4Addr>().is_ok() {
        return false;
    }
    host.bytes()
        .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'.')
}

pub fn extract_tls_sni(data: &[u8]) -> Option<String> {
    if data.len() < 43 || data[0] != 0x16 || data[1] != 0x03 {
        return None;
    }
    let rec_len = read_u16(data, 3) as usize;
    let end = (5 + rec_len).min(data.len());
    if end < 43 || data[5] != 0x01 {
        return None;
    }
    // Skip record header (5) + handshake header (4) + client version (2) + random (32)
    let mut pos = 43usize;
    if pos >= end {
        return None;
    }
    // Session ID
    let sid_len = data[pos] as usize;
    pos += 1 + sid_len;
    if pos + 2 > end {
        return None;
    }
    // Cipher suites
    let cs_len = read_u16(data, pos) as usize;
    pos += 2 + cs_len;
    if pos + 1 > end {
        return None;
    }
    // Compression methods
    let cm_len = data[pos] as usize;
    pos += 1 + cm_len;
    if pos + 2 > end {
        return None;
    }
    // Extensions
    let ext_total = read_u16(data, pos) as usize;
    pos += 2;
    let ext_end = (pos + ext_total).min(end);
    while pos + 4 <= ext_end {
        let ext_type = read_u16(data, pos);
        let ext_len = read_u16(data, pos + 2) as usize;
        pos += 4;
        if pos + ext_len > ext_end {
            break;
        }
        if ext_type == 0x0000 && ext_len >= 5 {
            let mut p = pos + 2; // skip server_name_list length
            let sni_end = pos + ext_len;
            while p + 3 <= sni_end {
                let name_type = data[p];
                let name_len = read_u16(data, p + 1) as usize;
                p += 3;
                if p + name_len > sni_end {
                    break;
                }
                if name_type == 0x00 {
                    if let Ok(s) = std::str::from_utf8(&data[p..p + name_len]) {
                        let host = s.trim().trim_end_matches('.').to_ascii_lowercase();
                        if is_valid_hostname(&host) {
                            return Some(host);
                        }
                    }
                }
                p += name_len;
            }
        }
        pos += ext_len;
    }
    None
}

pub fn extract_http_host(data: &[u8]) -> Option<String> {
    let head = &data[..data.len().min(2048)];
    let is_http = head.starts_with(b"GET ")
        || head.starts_with(b"POST ")
        || head.starts_with(b"HEAD ")
        || head.starts_with(b"PUT ")
        || head.starts_with(b"DELETE ")
        || head.starts_with(b"OPTIONS ")
        || head.starts_with(b"PATCH ")
        || head.starts_with(b"CONNECT ");
    if !is_http {
        return None;
    }
    let text = std::str::from_utf8(head).ok()?;
    for line in text.split("\r\n").skip(1) {
        if line.is_empty() {
            break;
        }
        if let Some((k, v)) = line.split_once(':') {
            if k.trim().eq_ignore_ascii_case("host") {
                let raw = v.trim();
                let host_only = raw.split(':').next().unwrap_or(raw).trim().to_ascii_lowercase();
                if is_valid_hostname(&host_only) {
                    return Some(host_only);
                }
            }
        }
    }
    None
}

#[derive(Clone, Debug)]
pub struct DnsQuestion {
    pub tx_id: u16,
    pub qname: String,
    pub qtype: u16,
    pub question_end: usize,
}

fn read_dns_name(dns: &[u8], pos: &mut usize) -> Option<String> {
    let mut name = String::new();
    let mut idx = *pos;
    let mut jumped = false;
    let mut guard = 0usize;
    while idx < dns.len() && guard < 64 {
        guard += 1;
        let len = dns[idx] as usize;
        if len == 0 {
            if !jumped {
                *pos = idx + 1;
            }
            return Some(name);
        }
        if (len & 0xC0) == 0xC0 {
            if idx + 1 >= dns.len() {
                return None;
            }
            let ptr = ((len & 0x3F) << 8) | (dns[idx + 1] as usize);
            if !jumped {
                *pos = idx + 2;
            }
            idx = ptr;
            jumped = true;
        } else {
            idx += 1;
            if idx + len > dns.len() {
                return None;
            }
            if !name.is_empty() {
                name.push('.');
            }
            if let Ok(label) = std::str::from_utf8(&dns[idx..idx + len]) {
                name.push_str(label);
            } else {
                return None;
            }
            idx += len;
        }
    }
    None
}

pub fn parse_dns_question(dns: &[u8]) -> Option<DnsQuestion> {
    if dns.len() < 12 || read_u16(dns, 4) < 1 {
        return None;
    }
    let mut pos = 12usize;
    let qname = read_dns_name(dns, &mut pos)?;
    if pos + 4 > dns.len() {
        return None;
    }
    Some(DnsQuestion {
        tx_id: read_u16(dns, 0),
        qname: qname.to_ascii_lowercase(),
        qtype: read_u16(dns, pos),
        question_end: pos + 4,
    })
}

pub fn build_empty_dns_noerror(query: &[u8], question_end: usize) -> Vec<u8> {
    let len = question_end.min(query.len());
    let mut out = query[..len].to_vec();
    if out.len() >= 12 {
        let rd = query[2] & 0x01;
        out[2] = 0x80 | rd;
        out[3] = 0x80;
        out[4..6].copy_from_slice(&1u16.to_be_bytes());
        out[6..8].copy_from_slice(&0u16.to_be_bytes());
        out[8..10].copy_from_slice(&0u16.to_be_bytes());
        out[10..12].copy_from_slice(&0u16.to_be_bytes());
    }
    out
}

pub fn patch_dns_txid(response: &[u8], tx_id: u16) -> Vec<u8> {
    let mut out = response.to_vec();
    if out.len() >= 2 {
        out[0..2].copy_from_slice(&tx_id.to_be_bytes());
    }
    out
}
