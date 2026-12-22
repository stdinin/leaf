//! Initiating side of LanLobby, LanSync and LanBlocks. The invitation pins
//! this connection's certificate. It is not an out-of-band device identity.
use anyhow::{ensure, Context, Result};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD as BASE64, Engine};
use rustls::{
    client::danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier},
    crypto::{self, WebPkiSupportedAlgorithms},
    pki_types::{CertificateDer, ServerName, UnixTime},
    ClientConfig, DigitallySignedStruct, Error as TlsError, SignatureScheme,
};
use sha2::{Digest, Sha256};
use std::{
    collections::HashMap,
    net::Ipv4Addr,
    path::{Path, PathBuf},
    sync::Arc,
    time::{Duration, Instant},
};
use tempfile::{NamedTempFile, TempPath};
use tokio::{
    fs::{self, File},
    io::{AsyncRead, AsyncReadExt, AsyncSeekExt, AsyncWrite, AsyncWriteExt, SeekFrom},
    net::TcpStream,
    time::timeout,
};
use tokio_rustls::{client::TlsStream, TlsConnector};

const PORT: u16 = 39871;
const LOBBY: u32 = 0x4c464c32;
const HELLO: u32 = 0x4c535934;
const BLOCKS: u32 = 0x4c423034;
const READY: u8 = 1;
const MIN: usize = 128 << 10;
const MAX: usize = 512 << 10;
const LIMIT: usize = 65537;
const MAX_SNAPSHOT: u64 = 8 << 30;
const WAIT: Duration = Duration::from_secs(300);
type Hash = [u8; 32];

pub trait Events: Sync {
    fn progress(&self, phase: &str, done: u64, total: u64, detail: &str);
    fn prepare(&self) -> Result<()>;
    fn apply(&self) -> Result<String>;
}

fn local(ip: Ipv4Addr) -> bool {
    ip.is_private()
        || ip.is_link_local()
        || matches!(ip.octets(), [100, 64..=127, _, _])
        || (cfg!(test) && ip.is_loopback())
}

// DataOutputStream.writeUTF encodes UTF-16 units independently, including
// surrogate pairs, and represents NUL by the two-byte sequence C0 80.
async fn write_utf(out: &mut (impl AsyncWrite + Unpin), text: &str) -> Result<()> {
    let mut data = vec![0, 0];
    for c in text.encode_utf16() {
        match c {
            1..=127 => data.push(c as u8),
            0..=2047 => data.extend([0xc0 | (c >> 6) as u8, 0x80 | (c & 63) as u8]),
            _ => data.extend([
                0xe0 | (c >> 12) as u8,
                0x80 | ((c >> 6) & 63) as u8,
                0x80 | (c & 63) as u8,
            ]),
        }
        ensure!(data.len() <= 65537, "同步消息过长");
    }
    let len = (data.len() - 2) as u16;
    data[..2].copy_from_slice(&len.to_be_bytes());
    out.write_all(&data).await?;
    out.flush().await?;
    Ok(())
}

async fn read_utf(input: &mut (impl AsyncRead + Unpin)) -> Result<String> {
    let mut data = vec![0; input.read_u16().await? as usize];
    input.read_exact(&mut data).await?;
    let mut units = Vec::new();
    let mut bytes = data.into_iter();
    while let Some(first) = bytes.next() {
        let (mut unit, count) = match first {
            1..=127 => (first as u16, 0),
            0xc0..=0xdf => ((first & 31) as u16, 1),
            0xe0..=0xef => ((first & 15) as u16, 2),
            _ => anyhow::bail!("同步消息编码错误"),
        };
        for _ in 0..count {
            let next = bytes.next().context("同步消息不完整")?;
            ensure!(next & 0xc0 == 0x80, "同步消息编码错误");
            unit = (unit << 6) | (next & 63) as u16;
        }
        ensure!(
            count == 0 || (count == 1 && (unit == 0 || unit >= 128)) || unit >= 2048,
            "同步消息编码错误"
        );
        units.push(unit);
    }
    Ok(String::from_utf16(&units)?)
}

fn invitation(ip: Ipv4Addr, text: &str) -> Result<([u8; 16], Hash)> {
    ensure!(!text.is_empty(), "对方未接受同步");
    let fields: Vec<_> = text.trim().split(':').collect();
    ensure!(
        fields.len() == 5
            && fields[0] == "leaf1"
            && fields[1] == ip.to_string()
            && fields[2].parse::<u16>()? == PORT,
        "配对信息与连接不符"
    );
    let token = BASE64
        .decode(fields[3])?
        .try_into()
        .ok()
        .context("配对令牌长度异常")?;
    let pin = BASE64
        .decode(fields[4])?
        .try_into()
        .ok()
        .context("证书指纹长度异常")?;
    Ok((token, pin))
}

#[derive(Debug)]
struct Pinned {
    pin: Hash,
    algorithms: WebPkiSupportedAlgorithms,
}

impl Pinned {
    // LanIdentity emits X.509 v1. webpki's end-entity parser accepts only
    // v3, but its trust-anchor parser can extract a v1 SPKI. Use the latter
    // only to parse the already pinned leaf, never to trust a chain.
    fn verify_p256(
        &self,
        msg: &[u8],
        cert: &CertificateDer<'_>,
        sig: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, TlsError> {
        let mut parsed = rustls::RootCertStore::empty();
        parsed.add(cert.clone())?;
        let key = &parsed.roots[0].subject_public_key_info;
        // TrustAnchor omits the outer DER SEQUENCE.
        let der = rustls::DistinguishedName::in_sequence(key.as_ref());
        let spki = rustls::pki_types::SubjectPublicKeyInfoDer::from(der.as_ref());
        // Both TLS versions use the same ECDSA/SHA-256 verification for
        // this scheme. rustls supplies the version-specific signed message.
        crypto::verify_tls13_signature_with_raw_key(msg, &spki, sig, &self.algorithms)
    }
}

impl ServerCertVerifier for Pinned {
    fn verify_server_cert(
        &self,
        leaf: &CertificateDer<'_>,
        _: &[CertificateDer<'_>],
        _: &ServerName<'_>,
        _: &[u8],
        _: UnixTime,
    ) -> Result<ServerCertVerified, TlsError> {
        if Hash::from(Sha256::digest(leaf.as_ref())) != self.pin {
            return Err(TlsError::General("配对证书不匹配".into()));
        }
        Ok(ServerCertVerified::assertion())
    }

    fn verify_tls12_signature(
        &self,
        msg: &[u8],
        cert: &CertificateDer<'_>,
        sig: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, TlsError> {
        if sig.scheme == SignatureScheme::ECDSA_NISTP256_SHA256 {
            return self.verify_p256(msg, cert, sig);
        }
        crypto::verify_tls12_signature(msg, cert, sig, &self.algorithms)
    }

    fn verify_tls13_signature(
        &self,
        msg: &[u8],
        cert: &CertificateDer<'_>,
        sig: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, TlsError> {
        if sig.scheme == SignatureScheme::ECDSA_NISTP256_SHA256 {
            return self.verify_p256(msg, cert, sig);
        }
        crypto::verify_tls13_signature(msg, cert, sig, &self.algorithms)
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.algorithms.supported_schemes()
    }
}

async fn connect(ip: Ipv4Addr, events: &dyn Events) -> Result<TlsStream<TcpStream>> {
    ensure!(local(ip), "仅支持局域网 IPv4 地址");
    events.progress("连接对方设备", 0, 1, &ip.to_string());
    let mut tcp = timeout(Duration::from_secs(5), TcpStream::connect((ip, PORT)))
        .await
        .context("连接超时")??;
    tcp.set_nodelay(true)?;
    events.progress("等待对方接受同步", 0, 1, "");
    let offer = timeout(Duration::from_secs(45), async {
        tcp.write_u32(LOBBY).await?;
        write_utf(&mut tcp, "Leaf Desktop").await?;
        read_utf(&mut tcp).await
    })
    .await
    .context("等待接收超时")??;
    let (token, pin) = invitation(ip, &offer)?;
    events.progress("TLS 握手", 0, 1, "");
    #[allow(deprecated)] // LanIdentity uses P-256 and this build selects ring.
    let provider = crypto::ring::default_provider();
    let verifier = Pinned {
        pin,
        algorithms: provider.signature_verification_algorithms,
    };
    let config = ClientConfig::builder_with_provider(Arc::new(provider))
        .with_safe_default_protocol_versions()?
        .dangerous()
        .with_custom_certificate_verifier(Arc::new(verifier))
        .with_no_client_auth();
    let connector = TlsConnector::from(Arc::new(config));
    timeout(Duration::from_secs(20), async {
        let mut tls = connector
            .connect(ServerName::IpAddress(ip.into()), tcp)
            .await?;
        tls.write_u32(HELLO).await?;
        tls.write_all(&token).await?;
        tls.flush().await?;
        ensure!(tls.read_u32().await? == HELLO, "连接校验失败");
        Ok(tls)
    })
    .await
    .context("加密连接超时")?
}

#[derive(Clone, Copy, Debug)]
struct Block {
    offset: u64,
    len: usize,
    hash: Hash,
}

impl Block {
    fn path(&self, cache: &Path) -> PathBuf {
        cache.join(BASE64.encode(self.hash))
    }

    fn matches(&self, data: &[u8]) -> bool {
        data.len() == self.len && Hash::from(Sha256::digest(data)) == self.hash
    }
}

// java.util.Random(712894).nextInt(), including the initial seed scramble.
const GEAR: [u32; 256] = {
    let mut table = [0; 256];
    let mut seed = 712894u64 ^ 0x5deece66d;
    let mut i = 0;
    while i < 256 {
        seed = seed.wrapping_mul(0x5deece66d).wrapping_add(11) & ((1 << 48) - 1);
        table[i] = (seed >> 16) as u32;
        i += 1;
    }
    table
};

fn size(n: u64) -> String {
    match n {
        0..=1023 => format!("{n} B"),
        1024..=1048575 => format!("{:.1} KB", n as f64 / 1024.0),
        _ => format!("{:.1} MB", n as f64 / 1048576.0),
    }
}

struct Meter<'a> {
    events: &'a dyn Events,
    last: Option<Instant>,
}

impl Meter<'_> {
    fn show(&mut self, phase: &str, done: u64, total: u64, detail: impl FnOnce() -> String) {
        if done < total
            && self
                .last
                .is_some_and(|t| t.elapsed() < Duration::from_millis(200))
        {
            return;
        }
        self.last = (done < total).then(Instant::now);
        self.events.progress(phase, done, total, &detail());
    }
}

async fn index(file: &mut File, meter: &mut Meter<'_>) -> Result<Vec<Block>> {
    let meta = file.metadata().await?;
    let total = meta.len();
    ensure!(
        meta.is_file() && (1..=MAX_SNAPSHOT).contains(&total),
        "快照大小异常"
    );
    let mut blocks = Vec::new();
    let mut buf = vec![0; 65536];
    let mut sha = Sha256::new();
    let (mut offset, mut len, mut gear) = (0u64, 0usize, 0u32);
    loop {
        let n = file.read(&mut buf).await?;
        if n == 0 {
            break;
        }
        let done = offset + (len + n) as u64;
        ensure!(done <= total, "快照已变化");
        let mut from = 0;
        for (i, &b) in buf[..n].iter().enumerate() {
            gear = (gear << 1).wrapping_add(GEAR[b as usize]);
            len += 1;
            if len == MAX || (len >= MIN && gear & 0x3ffff == 0) {
                sha.update(&buf[from..=i]);
                blocks.push(Block {
                    offset,
                    len,
                    hash: sha.finalize_reset().into(),
                });
                offset += len as u64;
                len = 0;
                gear = 0;
                from = i + 1;
            }
        }
        sha.update(&buf[from..n]);
        meter.show("2/5  比对文件", done, total, || {
            format!("{} / {}", size(done), size(total))
        });
    }
    ensure!(offset + len as u64 == total, "快照已变化");
    if len > 0 {
        blocks.push(Block {
            offset,
            len,
            hash: sha.finalize().into(),
        });
    }
    Ok(blocks)
}

async fn announce(out: &mut (impl AsyncWrite + Unpin), mine: &[Block]) -> Result<()> {
    let mut data = Vec::with_capacity(8 + mine.len() * 36);
    data.extend(BLOCKS.to_be_bytes());
    data.extend((mine.len() as u32).to_be_bytes());
    for b in mine {
        data.extend((b.len as u32).to_be_bytes());
        data.extend(b.hash);
    }
    out.write_all(&data).await?;
    out.flush().await?;
    Ok(())
}

async fn manifest(input: &mut (impl AsyncRead + Unpin)) -> Result<Vec<Block>> {
    ensure!(input.read_u32().await? == BLOCKS, "传输协议不一致");
    let count = input.read_u32().await? as usize;
    ensure!((1..=LIMIT).contains(&count), "分块数量异常");
    let mut blocks = Vec::with_capacity(count);
    let mut offset = 0;
    for i in 0..count {
        let len = input.read_u32().await? as usize;
        ensure!(
            (1..=MAX).contains(&len)
                && (len >= MIN || i + 1 == count)
                && offset + len as u64 <= MAX_SNAPSHOT,
            "分块长度异常"
        );
        let mut hash = [0; 32];
        input.read_exact(&mut hash).await?;
        blocks.push(Block { offset, len, hash });
        offset += len as u64;
    }
    Ok(blocks)
}

// Java BitSet.toByteArray is little-endian, without high zero bytes.
fn request_bits(need: &[usize]) -> Vec<u8> {
    let mut bits = vec![0; need.last().map_or(0, |&i| i / 8 + 1)];
    for &i in need {
        bits[i / 8] |= 1 << (i % 8);
    }
    bits
}

async fn requests(
    io: &mut (impl AsyncRead + AsyncWrite + Unpin),
    need: &[usize],
    count: usize,
) -> Result<Vec<usize>> {
    let bits = request_bits(need);
    io.write_u32(bits.len() as u32).await?;
    io.write_all(&bits).await?;
    io.flush().await?;
    let n = io.read_u32().await? as usize;
    ensure!(n <= count.div_ceil(8), "请求长度异常");
    let mut bits = vec![0; n];
    io.read_exact(&mut bits).await?;
    let mut wanted = Vec::new();
    for i in 0..n * 8 {
        if bits[i / 8] & (1 << (i % 8)) != 0 {
            ensure!(i < count, "请求超出范围");
            wanted.push(i);
        }
    }
    Ok(wanted)
}

async fn read_part(cache: &Path, b: &Block, buf: &mut [u8]) -> Result<()> {
    let path = b.path(cache);
    let meta = fs::symlink_metadata(&path).await?;
    ensure!(
        meta.is_file() && meta.len() == b.len as u64,
        "缓存分块大小异常"
    );
    File::open(path).await?.read_exact(buf).await?;
    ensure!(b.matches(buf), "缓存分块校验失败");
    Ok(())
}

async fn read_source(file: &mut File, b: &Block, buf: &mut [u8]) -> Result<()> {
    file.seek(SeekFrom::Start(b.offset)).await?;
    file.read_exact(buf).await?;
    ensure!(b.matches(buf), "本机快照已变化");
    Ok(())
}

// Drop before persist removes the unfinished file. Only publish after all
// bytes have been checked and tokio's pending filesystem write has finished.
fn staging(dir: &Path) -> Result<(File, TempPath)> {
    let (file, path) = NamedTempFile::new_in(dir)?.into_parts();
    Ok((File::from_std(file), path))
}

async fn publish(mut file: File, temp: TempPath, target: &Path) -> Result<()> {
    file.flush().await?;
    drop(file);
    temp.persist(target)?;
    Ok(())
}

async fn prune(cache: &Path, keep: &HashMap<Hash, usize>) -> Result<()> {
    let mut files = fs::read_dir(cache).await?;
    while let Some(entry) = files.next_entry().await? {
        let name = entry.file_name();
        let Some(name) = name.to_str() else { continue };
        if name.len() != 43 {
            continue;
        }
        let Some(hash) = BASE64
            .decode(name)
            .ok()
            .and_then(|v| Hash::try_from(v).ok())
        else {
            continue;
        };
        if !keep.contains_key(&hash) && entry.file_type().await?.is_file() {
            fs::remove_file(entry.path()).await?;
        }
    }
    Ok(())
}

async fn needs(
    cache: &Path,
    own: &HashMap<Hash, Block>,
    list: &[Block],
    meter: &mut Meter<'_>,
) -> Result<(Vec<usize>, u64)> {
    fs::create_dir_all(cache).await?;
    let mut keep = HashMap::new();
    let mut need = Vec::new();
    let mut reused = 0;
    let mut buf = vec![0; MAX];
    for (i, b) in list.iter().enumerate() {
        if let Some(len) = keep.insert(b.hash, b.len) {
            ensure!(len == b.len, "分块描述不一致");
            reused += b.len as u64;
        } else if let Some(local) = own.get(&b.hash) {
            ensure!(local.len == b.len, "分块描述不一致");
            reused += b.len as u64;
        } else if read_part(cache, b, &mut buf[..b.len]).await.is_ok() {
            reused += b.len as u64;
        } else {
            need.push(i);
        }
        meter.show(
            "2/5  检查续传记录",
            (i + 1) as u64,
            list.len() as u64,
            || format!("已复用 {}", size(reused)),
        );
    }
    prune(cache, &keep).await?;
    Ok((need, reused))
}

async fn assemble(
    file: &mut File,
    cache: &Path,
    remote: &Path,
    own: &HashMap<Hash, Block>,
    list: &[Block],
    meter: &mut Meter<'_>,
) -> Result<()> {
    let (mut out, temp) = staging(remote.parent().context("快照路径异常")?)?;
    let mut buf = vec![0; MAX];
    for (i, b) in list.iter().enumerate() {
        let data = &mut buf[..b.len];
        if let Some(local) = own.get(&b.hash) {
            read_source(file, local, data).await?;
        } else {
            read_part(cache, b, data).await?;
        }
        out.write_all(data).await?;
        meter.show(
            "4/5  重建并校验快照",
            (i + 1) as u64,
            list.len() as u64,
            || format!("分块 {} / {}", i + 1, list.len()),
        );
    }
    publish(out, temp, remote).await
}

struct Transfer<'a> {
    blocks: &'a [Block],
    indices: &'a [usize],
}

impl Transfer<'_> {
    fn selected(&self) -> impl Iterator<Item = &Block> {
        self.indices.iter().map(|&i| &self.blocks[i])
    }

    fn bytes(&self) -> u64 {
        self.selected().map(|b| b.len as u64).sum()
    }
}

async fn transfer(
    io: &mut (impl AsyncRead + AsyncWrite + Unpin),
    file: &mut File,
    cache: &Path,
    upload: Transfer<'_>,
    download: Transfer<'_>,
    reused: u64,
    meter: &mut Meter<'_>,
) -> Result<()> {
    let (up, down) = (upload.bytes(), download.bytes());
    let stats = std::sync::Mutex::new((meter, 0u64, 0u64));
    let show = |tx: u64, rx: u64| {
        let mut guard = stats.lock().unwrap();
        let (meter, sent, received) = &mut *guard;
        *sent += tx;
        *received += rx;
        let done = if up + down == 0 { 1 } else { *sent + *received };
        meter.show("3/5  双向传输", done, (up + down).max(1), || {
            format!(
                "上传 {} / {}\n下载 {} / {}\n已复用 {}",
                size(*sent),
                size(up),
                size(*received),
                size(down),
                size(reused)
            )
        });
    };
    show(0, 0);
    // Keep both halves inside this future. Dropping it (or failing either
    // direction) drops all socket ownership, with no detached upload task.
    let (mut read, mut write) = tokio::io::split(io);
    let tx = async {
        let mut buf = vec![0; MAX];
        for b in upload.selected() {
            let data = &mut buf[..b.len];
            read_source(file, b, data).await?;
            timeout(WAIT, write.write_all(data))
                .await
                .context("上传超时")??;
            show(b.len as u64, 0);
        }
        timeout(WAIT, write.flush()).await.context("上传超时")??;
        Ok::<_, anyhow::Error>(())
    };
    let rx = async {
        let mut buf = vec![0; MAX];
        for b in download.selected() {
            let data = &mut buf[..b.len];
            timeout(WAIT, read.read_exact(data))
                .await
                .context("下载超时")??;
            ensure!(b.matches(data), "收到的分块校验失败");
            let (mut part, temp) = staging(cache)?;
            part.write_all(data).await?;
            publish(part, temp, &b.path(cache)).await?;
            show(0, b.len as u64);
        }
        Ok::<_, anyhow::Error>(())
    };
    tokio::try_join!(tx, rx)?;
    Ok(())
}

async fn exchange(
    io: &mut (impl AsyncRead + AsyncWrite + Unpin),
    source: &Path,
    cache: &Path,
    remote: &Path,
    events: &dyn Events,
) -> Result<String> {
    let mut meter = Meter { events, last: None };
    let mut file = File::open(source).await?;
    let mine = index(&mut file, &mut meter).await?;
    events.progress("2/5  等待对方的文件清单", 0, 1, "");
    timeout(WAIT, announce(io, &mine))
        .await
        .context("发送清单超时")??;
    let list = timeout(WAIT, manifest(io))
        .await
        .context("等待文件清单超时")??;
    let own = mine.iter().map(|&b| (b.hash, b)).collect();
    let (need, reused) = needs(cache, &own, &list, &mut meter).await?;
    let wanted = timeout(WAIT, requests(io, &need, mine.len()))
        .await
        .context("等待分块请求超时")??;
    let upload = Transfer {
        blocks: &mine,
        indices: &wanted,
    };
    let download = Transfer {
        blocks: &list,
        indices: &need,
    };
    let (up, down) = (upload.bytes(), download.bytes());
    transfer(io, &mut file, cache, upload, download, reused, &mut meter).await?;
    assemble(&mut file, cache, remote, &own, &list, &mut meter).await?;
    drop(file);

    events.progress("4/5  校验书架", 0, 1, "");
    events.prepare()?;
    events.progress("4/5  等待对方校验完成", 0, 1, "");
    tokio::task::yield_now().await;
    ensure!(
        timeout(WAIT, io.read_u8())
            .await
            .context("等待对方校验超时")??
            == READY,
        "对方未完成校验"
    );
    timeout(WAIT, async {
        io.write_u8(READY).await?;
        io.flush().await
    })
    .await
    .context("发送确认超时")??;
    // No suspension point between acknowledging readiness and local apply.
    events.progress("5/5  保存备份并合并书架", 0, 1, "");
    let local = events.apply()?;
    events.progress("5/5  等待对方确认", 1, 1, "");
    let receipt = timeout(WAIT, async {
        write_utf(io, &local).await?;
        read_utf(io).await
    })
    .await;
    // Cleanup and receipt failures cannot roll back a committed merge.
    let _ = prune(cache, &HashMap::new()).await;
    let _ = fs::remove_dir(cache).await;
    Ok(match receipt {
        Ok(Ok(other)) => format!(
            "本机{local}\n对方{other}\n上传 {}，下载 {}，复用 {}",
            size(up),
            size(down),
            size(reused)
        ),
        _ => format!("本机{local}\n对方结果待确认，可重新同步"),
    })
}

/// The caller owns the outgoing file, dedicated resume directory and staged
/// remote path. Dropping the future cancels the session before apply.
pub async fn sync(
    ip: Ipv4Addr,
    source: &Path,
    cache: &Path,
    remote: &Path,
    events: &dyn Events,
) -> Result<String> {
    ensure!(source != remote, "收发快照路径重复");
    let mut tls = connect(ip, events).await?;
    let result = exchange(&mut tls, source, cache, remote, events).await?;
    let _ = timeout(Duration::from_secs(2), tls.shutdown()).await;
    Ok(result)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering::SeqCst};
    use tokio::io::duplex;

    #[test]
    fn addresses_invitation_and_exact_leaf() -> Result<()> {
        for good in [
            "127.0.0.1",
            "10.0.0.2",
            "172.16.3.1",
            "192.168.1.1",
            "169.254.1.2",
            "100.127.1.1",
        ] {
            assert!(local(good.parse()?));
        }
        for bad in [
            "0.0.0.0",
            "8.8.8.8",
            "224.0.0.1",
            "100.63.255.255",
            "100.128.0.0",
        ] {
            assert!(!local(bad.parse()?));
        }
        let ip = Ipv4Addr::LOCALHOST;
        let leaf = CertificateDer::from(vec![1, 2, 3]);
        let pin: Hash = Sha256::digest(leaf.as_ref()).into();
        let offer = format!(
            "leaf1:{ip}:{PORT}:{}:{}",
            BASE64.encode([9; 16]),
            BASE64.encode(pin)
        );
        assert_eq!(invitation(ip, &offer)?, ([9; 16], pin));
        assert!(invitation(ip, "").is_err());
        assert!(invitation(ip, &offer[..offer.len() - 1]).is_err());
        assert!(invitation(Ipv4Addr::new(10, 0, 0, 1), &offer).is_err());
        #[allow(deprecated)]
        let verifier = Pinned {
            pin,
            algorithms: crypto::ring::default_provider().signature_verification_algorithms,
        };
        let name = ServerName::from(ip);
        let other = CertificateDer::from(vec![1, 2, 4]);
        assert!(verifier
            .verify_server_cert(&leaf, &[], &name, &[], UnixTime::now())
            .is_ok());
        assert!(verifier
            .verify_server_cert(&other, &[leaf], &name, &[], UnixTime::now())
            .is_err());
        Ok(())
    }

    #[tokio::test]
    async fn java_frames_and_rejected_lengths() -> Result<()> {
        let mut bytes = Vec::new();
        write_utf(&mut bytes, "A\0📚").await?;
        assert_eq!(bytes, [0, 9, 65, 192, 128, 237, 160, 189, 237, 179, 154]);
        assert_eq!(read_utf(&mut &bytes[..]).await?, "A\0📚");
        assert!(read_utf(&mut &[0, 1, 0xc0][..]).await.is_err());
        assert_eq!(request_bits(&[0, 7, 8, 17]), [129, 1, 2]);
        assert!(request_bits(&[]).is_empty());
        let (mut a, mut b) = duplex(64);
        b.write_all(&[0, 0, 0, 1, 0x80]).await?;
        assert!(requests(&mut a, &[], 7).await.is_err());
        for (count, len) in [(0, 1), (LIMIT + 1, 1), (1, 0), (2, MIN - 1), (1, MAX + 1)] {
            let mut data = [BLOCKS, count as u32, len as u32]
                .map(u32::to_be_bytes)
                .concat();
            data.extend([0; 32]);
            assert!(manifest(&mut &data[..]).await.is_err());
        }
        Ok(())
    }

    struct Hooks {
        path: PathBuf,
        expected: Vec<u8>,
        calls: AtomicUsize,
        reject: bool,
    }

    impl Events for Hooks {
        fn progress(&self, _: &str, done: u64, total: u64, _: &str) {
            assert!(done <= total && total > 0);
        }
        fn prepare(&self) -> Result<()> {
            assert_eq!(self.calls.fetch_add(1, SeqCst), 0);
            assert_eq!(std::fs::read(&self.path)?, self.expected);
            ensure!(!self.reject, "preflight failed");
            Ok(())
        }
        fn apply(&self) -> Result<String> {
            assert_eq!(self.calls.fetch_add(1, SeqCst), 1);
            Ok("已合并".into())
        }
    }

    #[tokio::test]
    async fn gear_cuts_and_hashes_across_read_boundaries() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let path = dir.path().join("source");
        let data: Vec<u8> = (0u64..1_350_000).map(|i| ((i * i) >> 17) as u8).collect();
        fs::write(&path, &data).await?;
        let hooks = Hooks {
            path: path.clone(),
            expected: Vec::new(),
            calls: AtomicUsize::new(0),
            reject: false,
        };
        let mut meter = Meter {
            events: &hooks,
            last: None,
        };
        let blocks = index(&mut File::open(path).await?, &mut meter).await?;
        let lengths: Vec<_> = blocks.iter().map(|b| b.len).collect();
        assert_eq!(lengths, [524288, 145793, 196084, 483835]);
        for b in blocks {
            let start = b.offset as usize;
            assert!(b.matches(&data[start..start + b.len]));
        }
        Ok(())
    }

    fn block(bytes: &[u8]) -> Block {
        Block {
            offset: 0,
            len: bytes.len(),
            hash: Sha256::digest(bytes).into(),
        }
    }

    #[tokio::test]
    async fn interrupted_duplex_resumes_verified_parts_only() -> Result<()> {
        let tmp = tempfile::tempdir()?;
        let source = tmp.path().join("source");
        let cache = tmp.path().join("cache");
        let outgoing = vec![7; MIN];
        fs::write(&source, &outgoing).await?;
        let first = vec![1; MIN];
        let second = vec![2; MIN];
        let tail = vec![3; MIN];
        let list = [
            block(&first),
            block(&second),
            block(&tail),
            block(&first),
            block(&outgoing),
        ];
        let hooks = Hooks {
            path: tmp.path().join("remote"),
            expected: [&first[..], &second, &tail, &first, &outgoing].concat(),
            calls: AtomicUsize::new(0),
            reject: false,
        };
        // The peer writes before reading on a small socket. A sequential
        // upload/download implementation would deadlock here.
        for round in 0..3 {
            let (mut client, mut host) = duplex(1024);
            let peer = async {
                let mine = manifest(&mut host).await?;
                assert_eq!(mine.len(), 1);
                assert!(mine[0].matches(&outgoing));
                announce(&mut host, &list).await?;
                assert_eq!(host.read_u32().await?, 1);
                assert_eq!(host.read_u8().await?, [7, 6, 4][round]);
                host.write_all(&[0, 0, 0, 1, 1]).await?;
                if round == 0 {
                    host.write_all(&first).await?;
                    host.write_all(&second).await?;
                    host.write_all(&tail[..4096]).await?;
                    return Ok::<_, anyhow::Error>(());
                }
                if round == 1 {
                    host.write_all(&second).await?;
                    host.write_all(&first).await?; // invalid digest for tail
                    return Ok(());
                }
                host.write_all(&tail).await?;
                let mut data = vec![0; MIN];
                host.read_exact(&mut data).await?;
                assert_eq!(data, outgoing);
                host.write_u8(READY).await?;
                assert_eq!(host.read_u8().await?, READY);
                assert_eq!(read_utf(&mut host).await?, "已合并");
                write_utf(&mut host, "已完成📚").await
            };
            let session = exchange(&mut client, &source, &cache, &hooks.path, &hooks);
            timeout(Duration::from_secs(10), async {
                if round == 0 {
                    tokio::select! {
                        result = session => panic!("premature completion: {result:?}"),
                        result = peer => result?,
                    }
                    assert_eq!(fs::read(list[0].path(&cache)).await?, first);
                    assert_eq!(fs::read(list[1].path(&cache)).await?, second);
                    fs::write(list[1].path(&cache), &first).await?;
                } else {
                    let (result, server) = tokio::join!(session, peer);
                    server?;
                    if round == 1 {
                        assert!(result.unwrap_err().to_string().contains("分块校验失败"));
                    } else {
                        assert!(result?.contains("对方已完成📚"));
                    }
                }
                Ok::<_, anyhow::Error>(())
            })
            .await??;
            if round < 2 {
                assert!(!list[2].path(&cache).exists() && !hooks.path.exists());
                assert_eq!(hooks.calls.load(SeqCst), 0);
            }
        }
        assert_eq!(hooks.calls.load(SeqCst), 2);
        assert!(!cache.exists());
        Ok(())
    }

    #[tokio::test]
    async fn both_preflights_required_and_lost_receipt_is_not_rollback() -> Result<()> {
        let tmp = tempfile::tempdir()?;
        let source = tmp.path().join("source");
        let cache = tmp.path().join("cache");
        fs::write(&source, b"same").await?;
        for round in 0..3 {
            let hooks = Hooks {
                path: tmp.path().join("remote"),
                expected: b"same".to_vec(),
                calls: AtomicUsize::new(0),
                reject: round == 0,
            };
            let (mut client, mut host) = duplex(256);
            announce(&mut host, &[block(b"same")]).await?;
            host.write_u32(0).await?;
            host.write_u8(if round == 1 { 0 } else { READY }).await?;
            host.shutdown().await?;
            let result = exchange(&mut client, &source, &cache, &hooks.path, &hooks).await;
            drop(client);
            manifest(&mut host).await?;
            assert_eq!(host.read_u32().await?, 0);
            if round < 2 {
                assert!(result.is_err());
                assert_eq!(hooks.calls.load(SeqCst), 1);
                assert!(host.read_u8().await.is_err());
            } else {
                assert!(result?.contains("对方结果待确认"));
                assert_eq!(host.read_u8().await?, READY);
                assert_eq!(hooks.calls.load(SeqCst), 2);
            }
        }
        Ok(())
    }
}
