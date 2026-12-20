mod amir;
mod packet;
mod sni_spoof;
mod socks5;
mod tun;

use crate::amir::{AmirConfig, AmirDialer, CoreStats, WsPool};
use crate::tun::TunEngine;
use jni::objects::{GlobalRef, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jlong, jlongArray, jstring, JNI_FALSE};
use jni::{JNIEnv, JavaVM};
use std::os::unix::io::RawFd;
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex, OnceLock};
use tokio::runtime::{Builder, Runtime};
use tokio::sync::watch;

struct ActiveCore {
    shutdown_tx: watch::Sender<bool>,
    tun_engine: Option<Arc<TunEngine>>,
}

static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static DIALER: OnceLock<Arc<AmirDialer>> = OnceLock::new();
static STATS: OnceLock<Arc<CoreStats>> = OnceLock::new();
static JVM_BRIDGE: OnceLock<Mutex<Option<Arc<(JavaVM, GlobalRef)>>>> = OnceLock::new();
static ACTIVE_CORE: OnceLock<Mutex<Option<ActiveCore>>> = OnceLock::new();

fn runtime() -> &'static Runtime {
    RUNTIME.get_or_init(|| {
        Builder::new_multi_thread()
            .worker_threads(12)
            .max_blocking_threads(64)
            .enable_all()
            .thread_name("palang-rust-tokio")
            .build()
            .expect("Failed to create Tokio runtime")
    })
}

fn dialer() -> Arc<AmirDialer> {
    Arc::clone(DIALER.get_or_init(|| Arc::new(AmirDialer::new())))
}

fn stats() -> Arc<CoreStats> {
    Arc::clone(STATS.get_or_init(|| Arc::new(CoreStats::default())))
}

fn jvm_bridge() -> &'static Mutex<Option<Arc<(JavaVM, GlobalRef)>>> {
    JVM_BRIDGE.get_or_init(|| Mutex::new(None))
}

fn active_core() -> &'static Mutex<Option<ActiveCore>> {
    ACTIVE_CORE.get_or_init(|| Mutex::new(None))
}

pub fn protect_fd(fd: RawFd) -> bool {
    let bridge = { jvm_bridge().lock().unwrap().clone() };
    let Some(pair) = bridge else {
        return true;
    };
    let Ok(mut env) = pair.0.attach_current_thread() else {
        return false;
    };
    env.call_method(pair.1.as_obj(), "protect", "(I)Z", &[JValue::Int(fd)])
        .and_then(|v| v.z())
        .unwrap_or(false)
}

fn jstr_to_string(env: &mut JNIEnv, s: JString) -> String {
    if s.is_null() {
        return String::new();
    }
    env.get_string(&s).map(|v| v.into()).unwrap_or_default()
}

fn register_vpn_service(env: &mut JNIEnv, vpn_service: &JObject) {
    if vpn_service.is_null() {
        return;
    }
    if let (Ok(vm), Ok(gref)) = (env.get_java_vm(), env.new_global_ref(vpn_service)) {
        *jvm_bridge().lock().unwrap() = Some(Arc::new((vm, gref)));
    }
}

fn stop_active_core() {
    let prev = active_core().lock().unwrap().take();
    if let Some(core) = prev {
        let _ = core.shutdown_tx.send(true);
        if let Some(tun) = core.tun_engine {
            tun.stop();
        }
    }
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_example_vpn_RustCoreBridge_nativeStart<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    vpn_service: JObject<'local>,
    tun_fd: jint,
    uuid: JString<'local>,
    worker_host: JString<'local>,
    worker_url: JString<'local>,
    clean_ip: JString<'local>,
    use_clean_ip: jboolean,
    socks_port: jint,
    subprotocol: JString<'local>,
    is_amir2: jboolean,
    proxy_ip: JString<'local>,
    nat64_prefix: JString<'local>,
    allow_lan: jboolean,
    upstream_enabled: jboolean,
    upstream_type: JString<'local>,
    upstream_host: JString<'local>,
    upstream_port: jint,
    upstream_user: JString<'local>,
    upstream_pass: JString<'local>,
    sni_spoof_enabled: jboolean,
    sni_spoof_host: JString<'local>,
) -> jstring {
    stop_active_core();
    register_vpn_service(&mut env, &vpn_service);

    let cfg = Arc::new(AmirConfig {
        uuid: jstr_to_string(&mut env, uuid),
        worker_host: jstr_to_string(&mut env, worker_host),
        worker_url: jstr_to_string(&mut env, worker_url),
        clean_ip: jstr_to_string(&mut env, clean_ip),
        use_clean_ip: use_clean_ip != JNI_FALSE,
        socks_port: socks_port.clamp(1024, 65535) as u16,
        subprotocol: jstr_to_string(&mut env, subprotocol),
        is_amir2: is_amir2 != JNI_FALSE,
        proxy_ip: jstr_to_string(&mut env, proxy_ip),
        nat64_prefix: jstr_to_string(&mut env, nat64_prefix),
        allow_lan: allow_lan != JNI_FALSE,
        upstream_enabled: upstream_enabled != JNI_FALSE,
        upstream_type: jstr_to_string(&mut env, upstream_type),
        upstream_host: jstr_to_string(&mut env, upstream_host),
        upstream_port: upstream_port.clamp(0, 65535) as u16,
        upstream_user: jstr_to_string(&mut env, upstream_user),
        upstream_pass: jstr_to_string(&mut env, upstream_pass),
        sni_spoof_enabled: sni_spoof_enabled != JNI_FALSE,
        sni_spoof_host: jstr_to_string(&mut env, sni_spoof_host),
    });

    let rt = runtime();
    let d = dialer();
    let st = stats();
    st.reset();

    let (shutdown_tx, shutdown_rx) = watch::channel(false);
    let pool = WsPool::start(
        Arc::clone(&cfg),
        Arc::clone(&d),
        cfg.pool_size(),
        rt.handle(),
        shutdown_rx.clone(),
    );

    let socks_res = rt.block_on(socks5::run_socks5_server(
        Arc::clone(&cfg),
        Arc::clone(&d),
        Arc::clone(&pool),
        Arc::clone(&st),
        shutdown_rx.clone(),
    ));

    if let Err(err) = socks_res {
        let _ = shutdown_tx.send(true);
        if tun_fd >= 0 {
            unsafe {
                libc::close(tun_fd);
            }
        }
        return env
            .new_string(format!("ERR:{err}"))
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut());
    }

    let tun_engine = if tun_fd >= 0 {
        Some(TunEngine::start(
            tun_fd,
            Arc::clone(&cfg),
            Arc::clone(&d),
            Arc::clone(&pool),
            Arc::clone(&st),
            rt.handle().clone(),
            shutdown_rx,
        ))
    } else {
        None
    };

    *active_core().lock().unwrap() = Some(ActiveCore {
        shutdown_tx,
        tun_engine,
    });

    env.new_string("OK")
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_vpn_RustCoreBridge_nativeStop<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
) {
    stop_active_core();
    *jvm_bridge().lock().unwrap() = None;
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_com_example_vpn_RustCoreBridge_nativePing<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    vpn_service: JObject<'local>,
    uuid: JString<'local>,
    worker_host: JString<'local>,
    worker_url: JString<'local>,
    clean_ip: JString<'local>,
    use_clean_ip: jboolean,
    subprotocol: JString<'local>,
    is_amir2: jboolean,
    proxy_ip: JString<'local>,
    nat64_prefix: JString<'local>,
    upstream_enabled: jboolean,
    upstream_type: JString<'local>,
    upstream_host: JString<'local>,
    upstream_port: jint,
    upstream_user: JString<'local>,
    upstream_pass: JString<'local>,
    sni_spoof_enabled: jboolean,
    sni_spoof_host: JString<'local>,
) -> jlong {
    register_vpn_service(&mut env, &vpn_service);
    let cfg = AmirConfig {
        uuid: jstr_to_string(&mut env, uuid),
        worker_host: jstr_to_string(&mut env, worker_host),
        worker_url: jstr_to_string(&mut env, worker_url),
        clean_ip: jstr_to_string(&mut env, clean_ip),
        use_clean_ip: use_clean_ip != JNI_FALSE,
        socks_port: 40446,
        subprotocol: jstr_to_string(&mut env, subprotocol),
        is_amir2: is_amir2 != JNI_FALSE,
        proxy_ip: jstr_to_string(&mut env, proxy_ip),
        nat64_prefix: jstr_to_string(&mut env, nat64_prefix),
        allow_lan: false,
        upstream_enabled: upstream_enabled != JNI_FALSE,
        upstream_type: jstr_to_string(&mut env, upstream_type),
        upstream_host: jstr_to_string(&mut env, upstream_host),
        upstream_port: upstream_port.clamp(0, 65535) as u16,
        upstream_user: jstr_to_string(&mut env, upstream_user),
        upstream_pass: jstr_to_string(&mut env, upstream_pass),
        sni_spoof_enabled: sni_spoof_enabled != JNI_FALSE,
        sni_spoof_host: jstr_to_string(&mut env, sni_spoof_host),
    };
    let rt = runtime();
    let d = dialer();
    match rt.block_on(d.measure_latency(&cfg)) {
        Ok(ms) => ms,
        Err(_) => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_vpn_RustCoreBridge_nativeClearSniCache<'local>(
    _env: JNIEnv<'local>,
    _class: JClass<'local>,
) {
    dialer().clear_sni_spoof_cache();
}

#[no_mangle]
pub extern "system" fn Java_com_example_vpn_RustCoreBridge_nativeGetStats<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jlongArray {
    let st = stats();
    let vals = [
        st.rx_bytes.load(Ordering::Relaxed) as jlong,
        st.tx_bytes.load(Ordering::Relaxed) as jlong,
        st.active_tunnels.load(Ordering::Relaxed) as jlong,
        st.total_tunnels.load(Ordering::Relaxed) as jlong,
    ];
    match env.new_long_array(4) {
        Ok(arr) => {
            let _ = env.set_long_array_region(&arr, 0, &vals);
            arr.into_raw()
        }
        Err(_) => std::ptr::null_mut(),
    }
}
