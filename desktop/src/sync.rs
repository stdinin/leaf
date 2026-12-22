use crate::{archive, merge, wire};
use anyhow::{ensure, Context, Result};
use rusqlite::Connection;
use serde_json::{json, Value};
use std::{
    fs,
    net::{IpAddr, Ipv4Addr, UdpSocket},
    path::{Path, PathBuf},
    sync::Mutex,
    time::{Duration, Instant},
};

fn lan(ip: Ipv4Addr) -> bool {
    ip.is_private() || ip.is_link_local() || matches!(ip.octets(), [100, 64..=127, _, _])
}
fn beacon(b: &[u8]) -> Option<String> {
    if b.len() < 14
        || b[..4] != [0x4c, 0x46, 0x4c, 0x32]
        || b.len() != 14 + u16::from_be_bytes([b[12], b[13]]) as usize
    {
        return None;
    }
    Some(
        String::from_utf8_lossy(&b[14..])
            .chars()
            .filter(|c| !c.is_control())
            .take(40)
            .collect(),
    )
}
pub fn discover() -> Result<Value> {
    let ips: Vec<_> = if_addrs::get_if_addrs()?
        .into_iter()
        .filter_map(|a| match a.ip() {
            IpAddr::V4(ip) if lan(ip) => Some(ip),
            _ => None,
        })
        .collect();
    let mut peers = std::collections::BTreeMap::new();
    let s = UdpSocket::bind(("0.0.0.0", 39871)).context("无法监听 UDP 39871，可手动填写手机 IP")?;
    s.set_read_timeout(Some(Duration::from_millis(200)))?;
    for ip in &ips {
        let _ = s.join_multicast_v4(&Ipv4Addr::new(239, 255, 76, 71), ip);
    }
    let start = Instant::now();
    let mut buf = [0; 512];
    while start.elapsed() < Duration::from_millis(2500) {
        match s.recv_from(&mut buf) {
            Ok((n, a)) => {
                if let IpAddr::V4(ip) = a.ip() {
                    if lan(ip) && !ips.contains(&ip) && peers.len() < 128 {
                        if let Some(name) = beacon(&buf[..n]) {
                            peers.insert(ip.to_string(), name);
                        }
                    }
                }
            }
            Err(e)
                if matches!(
                    e.kind(),
                    std::io::ErrorKind::TimedOut | std::io::ErrorKind::WouldBlock
                ) =>
            {
                ()
            }
            Err(e) => return Err(e.into()),
        }
    }
    Ok(json!({"ips":ips,"peers":peers}))
}

#[derive(Default)]
struct State {
    busy: bool,
    applying: bool,
    cancel: bool,
    status: Value,
}
#[derive(Default)]
pub struct Job(Mutex<State>);
impl Job {
    pub fn busy(&self) -> bool {
        self.0.lock().unwrap().busy
    }
    pub fn begin(&self) -> Result<()> {
        let mut s = self.0.lock().unwrap();
        ensure!(!s.busy, "同步进行中");
        *s = State {
            busy: true,
            status: json!({"phase":"准备本地快照"}),
            ..Default::default()
        };
        Ok(())
    }
    pub fn cancel(&self) -> Result<()> {
        let mut s = self.0.lock().unwrap();
        ensure!(!s.applying, "已进入提交阶段，请等待确认");
        s.cancel = true;
        Ok(())
    }
    pub fn status(&self) -> Value {
        let s = self.0.lock().unwrap();
        let mut v = s.status.clone();
        v["running"] = json!(s.busy);
        v["applying"] = json!(s.applying);
        v
    }
    pub fn finish(&self, result: Result<String>) {
        let mut s = self.0.lock().unwrap();
        *s = State {
            status: match result {
                Ok(detail) => json!({"phase":"同步完成","ok":true,"detail":detail}),
                Err(e) => json!({"phase":"同步未完成","detail":format!("{e:#}")}),
            },
            ..Default::default()
        };
    }
}

pub fn backups(dir: &Path) -> Result<Vec<PathBuf>> {
    if !dir.exists() {
        return Ok(vec![]);
    }
    let mut list = vec![];
    for e in fs::read_dir(dir)? {
        let e = e?;
        let n = e.file_name();
        if e.file_type()?.is_file()
            && n.to_str()
                .and_then(|s| s.strip_prefix("before-")?.strip_suffix(".zip"))
                .is_some_and(|d| d.len() == 13 && d.bytes().all(|c| c.is_ascii_digit()))
        {
            list.push(e.path());
        }
    }
    list.sort_unstable_by(|a, b| b.cmp(a));
    Ok(list)
}
struct Session<'a> {
    job: &'a Job,
    local: Mutex<&'a mut Connection>,
    dir: &'a Path,
    source: PathBuf,
    incoming: PathBuf,
    staged: PathBuf,
    committed: Mutex<Option<String>>,
}
impl wire::Events for Session<'_> {
    fn progress(&self, phase: &str, done: u64, total: u64, detail: &str) {
        self.job.0.lock().unwrap().status =
            json!({"phase":phase,"done":done,"total":total,"detail":detail});
    }
    fn prepare(&self) -> Result<()> {
        let mut remote = Connection::open(&self.staged)?;
        crate::schema(&remote)?;
        archive::import(&mut remote, &self.incoming)?;
        merge::validate(&remote)?;
        let path = self.dir.join(format!(
            "before-{}.zip",
            chrono::Utc::now().timestamp_millis()
        ));
        if fs::hard_link(&self.source, &path).is_err() {
            let mut tmp = tempfile::NamedTempFile::new_in(self.dir)?;
            std::io::copy(&mut fs::File::open(&self.source)?, &mut tmp)?;
            tmp.as_file().sync_all()?;
            tmp.persist_noclobber(path)?;
        }
        let mut s = self.job.0.lock().unwrap();
        ensure!(!s.cancel, "同步已暂停");
        s.applying = true;
        Ok(())
    }
    fn apply(&self) -> Result<String> {
        let remote = Connection::open(&self.staged)?;
        let report = merge::merge(&mut self.local.lock().unwrap(), &remote)?;
        *self.committed.lock().unwrap() = Some(report.clone());
        Ok(report)
    }
}
pub fn exchange(job: &Job, db: &mut Connection, dir: &Path, ip: Ipv4Addr) -> Result<String> {
    ensure!(
        lan(ip) || (cfg!(test) && ip.is_loopback()),
        "请输入同一局域网的 IPv4 地址"
    );
    fs::create_dir_all(dir)?;
    let stage = tempfile::tempdir_in(dir)?;
    let source = stage.path().join("send.zip");
    archive::export(db, &source)?;
    let session = Session {
        job,
        local: Mutex::new(db),
        dir,
        source,
        incoming: stage.path().join("received.zip"),
        staged: stage.path().join("incoming.sqlite"),
        committed: Mutex::new(None),
    };
    let cache = dir.join("resume");
    let result=tokio::runtime::Builder::new_current_thread().enable_all().build()?.block_on(async {
        tokio::select!{
            biased;
            _=async{
                while !job.0.lock().unwrap().cancel{tokio::time::sleep(Duration::from_millis(100)).await;}
            }=>anyhow::bail!("同步已暂停，重新连接同一设备可复用已校验的数据块"),
            result=wire::sync(ip,&session.source,&cache,&session.incoming,&session)=>result
        }
    });
    if let Ok(list) = backups(dir) {
        for old in list.into_iter().skip(2) {
            let _ = fs::remove_file(old);
        }
    }
    if let Some(report) = session.committed.into_inner().unwrap() {
        return Ok(
            result.unwrap_or_else(|e| format!("{report}。本机已提交，对端未确认，可重试。{e:#}"))
        );
    }
    result
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn job_lifecycle() {
        let j = Job::default();
        j.begin().unwrap();
        assert!(j.begin().is_err());
        j.cancel().unwrap();
        j.finish(Err(anyhow::anyhow!("已暂停")));
        assert!(!j.busy());
        j.begin().unwrap();
        assert!(!j.0.lock().unwrap().cancel);
        assert!(beacon(&[0; 14]).is_none());
        assert!(!lan(Ipv4Addr::new(8, 8, 8, 8)));
    }
    #[test]
    #[ignore = "Requires JDK, JSON_JAR and free loopback port 39871"]
    fn android_interop() -> Result<()> {
        use std::{
            io::{BufRead, BufReader},
            process::{Command, Stdio},
        };
        let dir = tempfile::tempdir()?;
        let jar = std::env::var("JSON_JAR")?;
        let ok = Command::new("java")
            .args([
                "-m",
                "jdk.compiler/com.sun.tools.javac.Main",
                "-encoding",
                "UTF-8",
                "-cp",
                &jar,
                "-d",
            ])
            .arg(dir.path())
            .args([
                "../Archive.java",
                "../ShelfMerge.java",
                "../LanBlocks.java",
                "../LanSync.java",
                "../LanLobby.java",
                "../LanIdentity.java",
                "../tests/ShelfMergeTest.java",
                "tests/LanPeer.java",
            ])
            .status()?;
        ensure!(ok.success(), "javac");
        let cp = std::env::join_paths([dir.path(), Path::new(&jar)])?;
        let mut peer = Command::new("java")
            .arg("-cp")
            .arg(cp)
            .arg("studio.leaf.reader.LanPeer")
            .arg(dir.path())
            .stdout(Stdio::piped())
            .spawn()?;
        let mut ready = String::new();
        BufReader::new(peer.stdout.take().unwrap()).read_line(&mut ready)?;
        ensure!(ready.trim() == "READY", "Android peer startup");
        let mut db = Connection::open_in_memory()?;
        crate::schema(&db)?;
        crate::create(&mut db, "电脑", "桌面正文", false)?;
        let job = Job::default();
        job.begin()?;
        let result = exchange(&job, &mut db, dir.path(), Ipv4Addr::LOCALHOST);
        if result.is_err() {
            let _ = peer.kill();
        }
        let status = peer.wait()?;
        println!("{}", result?);
        assert!(status.success());
        assert_eq!(crate::shelf(&db, "")?.len(), 2);
        assert_eq!(crate::shelf(&db, "移动端标注")?.len(), 1);
        assert_eq!(crate::image(&db, "100", "i0")?.len(), 2 << 20);
        assert_eq!(backups(dir.path())?.len(), 1);
        Ok(())
    }
}
