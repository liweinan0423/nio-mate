//! Single-instance guard: the second launch connects to the first instance and
//! asks it to reveal the main window, then exits. Unix uses a socket in the data
//! directory; Windows uses a loopback TCP port whose address is left in the same
//! file, since named pipes would need another crate.

use std::io::{Read, Write};
use std::path::{Path, PathBuf};
use std::thread;
use std::time::Duration;

#[cfg(unix)]
pub type Listener = std::os::unix::net::UnixListener;
#[cfg(not(unix))]
pub type Listener = std::net::TcpListener;

pub fn socket_path(data_dir: &Path) -> PathBuf {
    data_dir.join("instance.sock")
}

/// Returns `Ok(None)` when another instance is already running (and has been notified).
#[cfg(unix)]
pub fn try_acquire(data_dir: &Path) -> Result<Option<Listener>, String> {
    use std::os::unix::net::UnixStream;
    let path = socket_path(data_dir);
    if let Ok(mut stream) = UnixStream::connect(&path) {
        let _ = stream.set_write_timeout(Some(Duration::from_millis(500)));
        let _ = stream.write_all(b"show\n");
        return Ok(None);
    }
    if path.exists() {
        let _ = std::fs::remove_file(&path);
    }
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    let listener = Listener::bind(&path).map_err(|e| format!("无法创建单实例锁: {e}"))?;
    Ok(Some(listener))
}

#[cfg(not(unix))]
pub fn try_acquire(data_dir: &Path) -> Result<Option<Listener>, String> {
    use std::net::TcpStream;
    let path = socket_path(data_dir);
    if let Ok(address) = std::fs::read_to_string(&path) {
        let address = address.trim();
        if let Ok(mut stream) = address
            .parse::<std::net::SocketAddr>()
            .map_err(|_| ())
            .and_then(|addr| {
                TcpStream::connect_timeout(&addr, Duration::from_millis(500)).map_err(|_| ())
            })
        {
            let _ = stream.set_write_timeout(Some(Duration::from_millis(500)));
            let _ = stream.write_all(b"show\n");
            return Ok(None);
        }
    }
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(|e| e.to_string())?;
    }
    let listener =
        Listener::bind(("127.0.0.1", 0)).map_err(|e| format!("无法创建单实例锁: {e}"))?;
    let address = listener
        .local_addr()
        .map_err(|e| format!("无法创建单实例锁: {e}"))?;
    std::fs::write(&path, address.to_string()).map_err(|e| format!("无法创建单实例锁: {e}"))?;
    Ok(Some(listener))
}

pub fn listen(listener: Listener, on_show: impl Fn() + Send + 'static) {
    thread::spawn(move || {
        for stream in listener.incoming() {
            let Ok(mut stream) = stream else { continue };
            let mut buf = [0u8; 32];
            let _ = stream.set_read_timeout(Some(Duration::from_millis(500)));
            let command = stream
                .read(&mut buf)
                .map(|n| String::from_utf8_lossy(&buf[..n]).trim().to_string())
                .unwrap_or_default();
            if command == "show" {
                on_show();
            }
        }
    });
}
