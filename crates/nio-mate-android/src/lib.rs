//! JNI entry for the standalone Android app.
//!
//! The phone runs the same daemon as Docker/desktop, in-process: Android
//! forbids executing binaries from the app data dir, so the daemon is a
//! cdylib the Kotlin/Java side loads and starts once. It binds loopback
//! only; the WebView talks to http://127.0.0.1:17861.

use jni::objects::{JClass, JString};
use jni::sys::jboolean;
use jni::JNIEnv;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};

static STARTED: AtomicBool = AtomicBool::new(false);

/// Same defaults the desktop shell writes: auto welfare features off.
const DEFAULT_CONFIG: &str = "# 蔚来看板配置（安卓独立版）\n\
NIO_VEHICLE_API_URL=\n\
NIO_VEHICLE_POLL_DRIVING_SEC=900\n\
NIO_VEHICLE_POLL_DAY_SEC=1800\n\
NIO_VEHICLE_POLL_NIGHT_SEC=3600\n\
NIO_CHANGE_POLL_INTERVAL=86400\n\
NIO_CHECKIN_AUTO=1\n\
NIO_CHECKIN_RANDOM=0\n\
NIO_RADIO_CHECKIN_AUTO=0\n\
NIO_WELFARE_AUTO_COMPENSATE=0\n\
NIO_WELFARE_AUTO_CLAIM=0\n\
NIO_WELFARE_AUTO_CLAIM_CENTER=0\n\
NIO_WELFARE_AUTO_BROWSE=0\n\
NIO_MYSTERY_BOX_AUTO_OPEN=0\n\
NIO_LANDING_BOX_AUTO_OPEN=0\n\
NIO_GROUP_BOX_AUTO_RECEIVE=0\n\
NIO_ACTIVITY_AUTO_CHECKIN=0\n\
NIO_VEHICLE_ACCESS_TOKEN=\n\
NIO_CHANGE_ACCESS_TOKEN=\n";

fn start(files_dir: PathBuf) -> Result<(), String> {
    if STARTED.swap(true, Ordering::SeqCst) {
        return Ok(());
    }
    let data_dir = files_dir.join("data");
    let keys_dir = files_dir.join("keys");
    let web_dir = files_dir.join("web");
    for dir in [&data_dir, &keys_dir, &web_dir] {
        std::fs::create_dir_all(dir).map_err(|e| format!("create {}: {e}", dir.display()))?;
    }
    let config_env = files_dir.join("config.env");
    if !config_env.exists() {
        let _ = std::fs::write(&config_env, DEFAULT_CONFIG);
    }
    // The daemon reads these from the environment; set them before it starts.
    std::env::set_var("NIO_BIND_HOST", "127.0.0.1");
    std::env::set_var("NIO_DESKTOP_NOTIFY_FILE", files_dir.join("notices.json"));
    std::env::set_var("NIO_ENV_FILE", &config_env);

    let config = nio_mated::DaemonConfig {
        port: 17861,
        data_dir,
        keys_dir,
        web_dir,
        web_password: String::new(),
        profile: "default".to_string(),
        vehicle_id: "default".to_string(),
        login_gateway: nio_mated::login::gateway_of(nio_auth_brand()).to_string(),
        brand: nio_auth_brand(),
    };
    std::thread::Builder::new()
        .name("nio-mated".to_string())
        .spawn(move || {
            let runtime = match tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .build()
            {
                Ok(runtime) => runtime,
                Err(err) => {
                    eprintln!("[nio-mate-android] runtime: {err}");
                    return;
                }
            };
            if let Err(err) = runtime.block_on(nio_mated::run(config)) {
                eprintln!("[nio-mate-android] daemon stopped: {err}");
            }
        })
        .map_err(|e| format!("spawn daemon thread: {e}"))?;
    Ok(())
}

fn nio_auth_brand() -> nio_mated::Brand {
    nio_mated::Brand::Nio
}

/// Called from `local.niomate.standalone.Daemon.nativeStart(filesDir)`.
/// Returns true when the daemon thread is running (or already was).
#[no_mangle]
pub extern "system" fn Java_local_niomate_standalone_Daemon_nativeStart(
    mut env: JNIEnv,
    _class: JClass,
    files_dir: JString,
) -> jboolean {
    let dir: String = match env.get_string(&files_dir) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    match start(PathBuf::from(dir)) {
        Ok(()) => 1,
        Err(err) => {
            eprintln!("[nio-mate-android] start failed: {err}");
            STARTED.store(false, Ordering::SeqCst);
            0
        }
    }
}
