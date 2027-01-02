pub mod backup;
pub mod categories;
pub mod crypto;
pub mod jellyfin;
pub mod qr;
pub mod server;
pub mod state;
pub mod store;

use jni::objects::{GlobalRef, JClass, JIntArray, JString, JValue};
use jni::sys::{jint, jlong};
use jni::{JNIEnv, JavaVM};
use serde_json::{json, Value};
use std::fs;
use std::net::{SocketAddr, TcpStream, ToSocketAddrs};
use std::path::{Path, PathBuf};
use std::sync::{Arc, OnceLock};
use std::time::{Duration, Instant};

use crate::crypto::now_ms;
use crate::qr::render_qr_argb;
use crate::server::{global_engine, set_global_engine, ServerEngine};
use crate::state::RuntimeState;
use crate::store::{stat_fs, NasStore, StorePaths};

static JAVA_VM: OnceLock<JavaVM> = OnceLock::new();
static BRIDGE_CLASS: OnceLock<GlobalRef> = OnceLock::new();

fn jstr_to_rust(env: &mut JNIEnv, s: &JString) -> String {
    if s.is_null() {
        return String::new();
    }
    env.get_string(s)
        .map(|js| js.to_string_lossy().into_owned())
        .unwrap_or_default()
}

fn rust_to_jstr<'a>(env: &mut JNIEnv<'a>, s: &str) -> JString<'a> {
    env.new_string(s)
        .unwrap_or_else(|_| env.new_string("{}").unwrap())
}

fn ensure_engine_or_err() -> Result<&'static Arc<ServerEngine>, String> {
    global_engine().ok_or_else(|| "Engine not initialized".to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeInit<'a>(
    mut env: JNIEnv<'a>,
    cls: JClass<'a>,
    config_json: JString<'a>,
) -> JString<'a> {
    if let Ok(vm) = env.get_java_vm() {
        let _ = JAVA_VM.set(vm);
    }
    if let Ok(gref) = env.new_global_ref(&cls) {
        let _ = BRIDGE_CLASS.set(gref);
    }

    let cfg_raw = jstr_to_rust(&mut env, &config_json);
    let cfg: Value = serde_json::from_str(&cfg_raw).unwrap_or_else(|_| json!({}));

    let db_path = PathBuf::from(cfg.get("db_path").and_then(|v| v.as_str()).unwrap_or(""));
    let files_dir = PathBuf::from(cfg.get("files_dir").and_then(|v| v.as_str()).unwrap_or(""));
    let storage_root = PathBuf::from(
        cfg.get("storage_root")
            .and_then(|v| v.as_str())
            .unwrap_or(""),
    );
    let app_storage_root = PathBuf::from(
        cfg.get("app_storage_root")
            .and_then(|v| v.as_str())
            .unwrap_or(""),
    );
    let visible_root = PathBuf::from(
        cfg.get("visible_root")
            .and_then(|v| v.as_str())
            .unwrap_or("/storage/emulated/0/PocketNode"),
    );
    let webapp_dir = PathBuf::from(
        cfg.get("webapp_dir")
            .and_then(|v| v.as_str())
            .unwrap_or(""),
    );
    let server_id = cfg
        .get("server_id")
        .and_then(|v| v.as_str())
        .unwrap_or("pn-rust")
        .to_string();

    if let Some(eng) = global_engine() {
        eng.set_server_id(server_id);
        eng.store
            .update_roots(storage_root, app_storage_root, visible_root);
        let snap = eng.runtime.server_snapshot();
        return rust_to_jstr(&mut env, &json!({"ok": true, "state": snap}).to_string());
    }

    let paths = StorePaths {
        db_path,
        files_dir,
        storage_root,
        app_storage_root,
        visible_root,
        webapp_dir,
    };
    let store = match NasStore::open(paths) {
        Ok(s) => Arc::new(s),
        Err(e) => {
            return rust_to_jstr(&mut env, &json!({"ok": false, "error": e}).to_string());
        }
    };
    let runtime = Arc::new(RuntimeState::new());
    let eng = Arc::new(ServerEngine::new(store, runtime, server_id));
    eng.set_thumb_extractor(Arc::new(|video_path: &Path, out_path: &Path| {
        let Some(vm) = JAVA_VM.get() else {
            return false;
        };
        let Some(cls_ref) = BRIDGE_CLASS.get() else {
            return false;
        };
        let Ok(mut env) = vm.attach_current_thread() else {
            return false;
        };
        let Ok(v_str) = env.new_string(video_path.to_string_lossy().as_ref()) else {
            return false;
        };
        let Ok(o_str) = env.new_string(out_path.to_string_lossy().as_ref()) else {
            return false;
        };
        let cls_obj: &JClass = cls_ref.as_obj().into();
        let res = env.call_static_method(
            cls_obj,
            "extractMovieThumb",
            "(Ljava/lang/String;Ljava/lang/String;)Z",
            &[JValue::Object(&v_str), JValue::Object(&o_str)],
        );
        res.map(|v| v.z().unwrap_or(false)).unwrap_or(false)
    }));

    let registered = set_global_engine(eng);
    let snap = registered.runtime.server_snapshot();
    rust_to_jstr(&mut env, &json!({"ok": true, "state": snap}).to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeUpdateRoots<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    storage_root: JString<'a>,
    app_storage_root: JString<'a>,
    visible_root: JString<'a>,
) -> JString<'a> {
    let sr = PathBuf::from(jstr_to_rust(&mut env, &storage_root));
    let ar = PathBuf::from(jstr_to_rust(&mut env, &app_storage_root));
    let vr = PathBuf::from(jstr_to_rust(&mut env, &visible_root));
    match ensure_engine_or_err() {
        Ok(eng) => {
            eng.store.update_roots(sr, ar, vr);
            rust_to_jstr(&mut env, r#"{"ok":true}"#)
        }
        Err(e) => rust_to_jstr(&mut env, &json!({"ok": false, "error": e}).to_string()),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeSetLanIp<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    lan_ip: JString<'a>,
) {
    let ip = jstr_to_rust(&mut env, &lan_ip);
    if let Ok(eng) = ensure_engine_or_err() {
        eng.set_lan_ip(if ip.trim().is_empty() { None } else { Some(ip) });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeStartServer<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    port: jint,
) -> JString<'a> {
    match ensure_engine_or_err() {
        Ok(eng) => {
            let snap = eng.start(port);
            rust_to_jstr(&mut env, &serde_json::to_string(&snap).unwrap_or_default())
        }
        Err(e) => rust_to_jstr(
            &mut env,
            &json!({"running": false, "port": port, "error": e, "started_at_ms": 0}).to_string(),
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeStopServer<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    match ensure_engine_or_err() {
        Ok(eng) => {
            let snap = eng.stop();
            rust_to_jstr(&mut env, &serde_json::to_string(&snap).unwrap_or_default())
        }
        Err(e) => rust_to_jstr(
            &mut env,
            &json!({"running": false, "port": 8443, "error": e, "started_at_ms": 0}).to_string(),
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeRestartServer<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    port: jint,
) -> JString<'a> {
    match ensure_engine_or_err() {
        Ok(eng) => {
            let snap = eng.restart(port);
            rust_to_jstr(&mut env, &serde_json::to_string(&snap).unwrap_or_default())
        }
        Err(e) => rust_to_jstr(
            &mut env,
            &json!({"running": false, "port": port, "error": e, "started_at_ms": 0}).to_string(),
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeGetServerState<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    match ensure_engine_or_err() {
        Ok(eng) => {
            let snap = eng.runtime.server_snapshot();
            rust_to_jstr(&mut env, &serde_json::to_string(&snap).unwrap_or_default())
        }
        Err(_) => rust_to_jstr(
            &mut env,
            r#"{"running":false,"port":8443,"error":null,"started_at_ms":0}"#,
        ),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeDispatchApi<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    method: JString<'a>,
    path: JString<'a>,
    query: JString<'a>,
    token: JString<'a>,
    body_json: JString<'a>,
) -> JString<'a> {
    let m = jstr_to_rust(&mut env, &method);
    let p = jstr_to_rust(&mut env, &path);
    let q = jstr_to_rust(&mut env, &query);
    let t = jstr_to_rust(&mut env, &token);
    let b = jstr_to_rust(&mut env, &body_json);

    let res = match ensure_engine_or_err() {
        Ok(eng) => {
            let (status, body) = eng.dispatch_local_api(
                &m,
                &p,
                &q,
                if t.is_empty() { None } else { Some(&t) },
                if b.is_empty() { None } else { Some(&b) },
            );
            let parsed: Value = serde_json::from_str(&body).unwrap_or_else(|_| json!(body));
            json!({"status": status, "body": parsed}).to_string()
        }
        Err(e) => {
            json!({"status": 500, "body": {"detail": {"code": "INIT_ERROR", "message": e}}})
                .to_string()
        }
    };
    rust_to_jstr(&mut env, &res)
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeGetRecoveryAccounts<
    'a,
>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    let out = match ensure_engine_or_err() {
        Ok(eng) => {
            let now = now_ms();
            let list: Vec<Value> = eng
                .store
                .list_users()
                .into_iter()
                .map(|u| {
                    let locked = eng.store.locked_until_ms(&u.id) > now;
                    json!({
                        "username": u.username,
                        "display_name": u.display_name,
                        "role": u.role,
                        "is_active": u.is_active,
                        "is_locked": locked
                    })
                })
                .collect();
            json!({"ok": true, "accounts": list}).to_string()
        }
        Err(e) => json!({"ok": false, "error": e}).to_string(),
    };
    rust_to_jstr(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeLocalResetCredentials<
    'a,
>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    current_username: JString<'a>,
    new_username: JString<'a>,
    new_password: JString<'a>,
) -> JString<'a> {
    let cur = jstr_to_rust(&mut env, &current_username);
    let nu = jstr_to_rust(&mut env, &new_username);
    let np = jstr_to_rust(&mut env, &new_password);
    let out = match ensure_engine_or_err() {
        Ok(eng) => match eng.store.reset_credentials_local(
            &cur,
            if nu.trim().is_empty() { None } else { Some(&nu) },
            &np,
            "Agent app on server phone",
        ) {
            Ok(Some(u)) => json!({"ok": true, "username": u.username}).to_string(),
            Ok(None) => json!({"ok": false, "not_found": true}).to_string(),
            Err(e) => json!({"ok": false, "error": e}).to_string(),
        },
        Err(e) => json!({"ok": false, "error": e}).to_string(),
    };
    rust_to_jstr(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeLocalFactoryReset<
    'a,
>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    new_username: JString<'a>,
    display_name: JString<'a>,
    new_password: JString<'a>,
) -> JString<'a> {
    let nu = jstr_to_rust(&mut env, &new_username);
    let dn = jstr_to_rust(&mut env, &display_name);
    let np = jstr_to_rust(&mut env, &new_password);
    let out = match ensure_engine_or_err() {
        Ok(eng) => match eng.store.factory_reset_local(&nu, &dn, &np) {
            Ok(u) => json!({"ok": true, "username": u.username}).to_string(),
            Err(e) => json!({"ok": false, "error": e}).to_string(),
        },
        Err(e) => json!({"ok": false, "error": e}).to_string(),
    };
    rust_to_jstr(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeCollectTelemetry<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    ram_total: jlong,
    ram_avail: jlong,
    cpu_cores: jint,
    uptime_sec: f64,
    sd_path: JString<'a>,
) -> JString<'a> {
    let sd = jstr_to_rust(&mut env, &sd_path);
    if let Ok(eng) = ensure_engine_or_err() {
        eng.set_ram_stats(ram_total, ram_avail, cpu_cores, uptime_sec);
    }
    let used = (ram_total - ram_avail).max(0);
    let ram_pct = if ram_total > 0 {
        ((used as f64 / ram_total as f64) * 100.0) as f32
    } else {
        0.0
    };
    let data_dir = Path::new("/data");
    let (int_total, int_free) = stat_fs(data_dir);
    let int_used = (int_total - int_free).max(0);
    let mut volumes = vec![json!({
        "id": "internal",
        "label": "Internal Storage",
        "path": "/data",
        "mounted": true,
        "total_bytes": int_total,
        "free_bytes": int_free,
        "used_bytes": int_used
    })];
    if !sd.trim().is_empty() {
        let p = Path::new(&sd);
        let mounted = p.exists();
        let (st, sf) = if mounted { stat_fs(p) } else { (0, 0) };
        volumes.push(json!({
            "id": "sd_card",
            "label": "SD Card",
            "path": sd,
            "mounted": mounted && st > 0,
            "total_bytes": st,
            "free_bytes": sf,
            "used_bytes": (st - sf).max(0)
        }));
    } else {
        volumes.push(json!({
            "id": "sd_card",
            "label": "SD Card",
            "path": "Not detected",
            "mounted": false,
            "total_bytes": 0,
            "free_bytes": 0,
            "used_bytes": 0
        }));
    }
    let out = json!({
        "device_uptime_seconds": uptime_sec,
        "ram_total_bytes": ram_total,
        "ram_avail_bytes": ram_avail,
        "ram_used_bytes": used,
        "ram_used_percent": ram_pct,
        "cpu_cores": cpu_cores,
        "volumes": volumes
    })
    .to_string();
    rust_to_jstr(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeGetLiveTransfers<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    let out = match ensure_engine_or_err() {
        Ok(eng) => serde_json::to_string(&eng.runtime.live_transfers_snapshot()).unwrap_or_default(),
        Err(_) => "{}".to_string(),
    };
    rust_to_jstr(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeClearRecentTransfers<
    'a,
>(
    _env: JNIEnv<'a>,
    _cls: JClass<'a>,
) {
    if let Ok(eng) = ensure_engine_or_err() {
        eng.runtime.clear_recent_transfers();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeLog<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    level: JString<'a>,
    message: JString<'a>,
) {
    let lvl = jstr_to_rust(&mut env, &level);
    let msg = jstr_to_rust(&mut env, &message);
    if let Ok(eng) = ensure_engine_or_err() {
        eng.runtime.log(&lvl, &msg);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeGetLogs<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
) -> JString<'a> {
    let out = match ensure_engine_or_err() {
        Ok(eng) => serde_json::to_string(&eng.runtime.logs_snapshot()).unwrap_or_else(|_| "[]".to_string()),
        Err(_) => "[]".to_string(),
    };
    rust_to_jstr(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeGenerateQrPixels<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    content: JString<'a>,
    size_px: jint,
) -> JIntArray<'a> {
    let text = jstr_to_rust(&mut env, &content);
    let px = render_qr_argb(&text, size_px.max(64) as usize);
    let arr = env.new_int_array(px.len() as i32).unwrap();
    let _ = env.set_int_array_region(&arr, 0, &px);
    arr
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeDiagnoseTcp<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    host: JString<'a>,
    port: jint,
    timeout_ms: jint,
) -> JString<'a> {
    let h = jstr_to_rust(&mut env, &host);
    let start = Instant::now();
    let ok = format!("{h}:{port}")
        .to_socket_addrs()
        .ok()
        .and_then(|mut it| it.next())
        .and_then(|addr: SocketAddr| {
            TcpStream::connect_timeout(&addr, Duration::from_millis(timeout_ms.max(200) as u64)).ok()
        })
        .is_some();
    let latency = start.elapsed().as_millis() as i64;
    rust_to_jstr(
        &mut env,
        &json!({"ok": ok, "latency_ms": latency}).to_string(),
    )
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeEnsureCategoryDirs<
    'a,
>(
    _env: JNIEnv<'a>,
    _cls: JClass<'a>,
) {
    if let Ok(eng) = ensure_engine_or_err() {
        eng.store.ensure_category_dirs();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketnode_agent_rust_NativeAgentBridge_nativeRootCopyFile<'a>(
    mut env: JNIEnv<'a>,
    _cls: JClass<'a>,
    src_path: JString<'a>,
    dest_path: JString<'a>,
) -> JString<'a> {
    let src = jstr_to_rust(&mut env, &src_path);
    let dst = jstr_to_rust(&mut env, &dest_path);
    let res = match ensure_engine_or_err() {
        Ok(eng) => {
            let canonical = match fs::canonicalize(&src) {
                Ok(c) => c,
                Err(_) => {
                    return rust_to_jstr(&mut env, r#"{"ok":false,"error":"File not found"}"#);
                }
            };
            let anchor = fs::canonicalize(&eng.root_browse_anchor)
                .unwrap_or_else(|_| eng.root_browse_anchor.clone());
            if canonical != anchor && !canonical.starts_with(&anchor) {
                return rust_to_jstr(
                    &mut env,
                    r#"{"ok":false,"error":"Path is outside phone storage"}"#,
                );
            }
            match fs::copy(&canonical, &dst) {
                Ok(_) => r#"{"ok":true}"#.to_string(),
                Err(e) => json!({"ok": false, "error": format!("{e}")}).to_string(),
            }
        }
        Err(e) => json!({"ok": false, "error": e}).to_string(),
    };
    rust_to_jstr(&mut env, &res)
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::TempDir;

    fn test_engine() -> (TempDir, Arc<ServerEngine>) {
        let dir = TempDir::new().unwrap();
        let root = dir.path().join("PocketNode");
        let webapp = dir.path().join("webapp");
        fs::create_dir_all(&webapp).unwrap();
        fs::write(webapp.join("index.html"), "<html>POCK</html>").unwrap();
        let paths = StorePaths {
            db_path: dir.path().join("pocketnode_nas.db"),
            files_dir: dir.path().to_path_buf(),
            storage_root: root.clone(),
            app_storage_root: root.clone(),
            visible_root: root,
            webapp_dir: webapp,
        };
        let store = Arc::new(NasStore::open(paths).unwrap());
        let runtime = Arc::new(RuntimeState::new());
        let eng = Arc::new(ServerEngine::new(store, runtime, "test-srv".to_string()));
        (dir, eng)
    }

    #[test]
    fn test_full_agent_flow_in_rust() {
        let (_dir, eng) = test_engine();

        // 1. Setup status -> needs_bootstrap = true
        let (st, body) = eng.dispatch_local_api("GET", "/api/v1/auth/setup-status", "", None, None);
        assert_eq!(st, 200);
        let v: Value = serde_json::from_str(&body).unwrap();
        assert_eq!(v["needs_bootstrap"], true);

        // 2. Bootstrap owner
        let (st, body) = eng.dispatch_local_api(
            "POST",
            "/api/v1/auth/bootstrap",
            "",
            None,
            Some(r#"{"username":"owner","password":"password123","display_name":"Admin"}"#),
        );
        assert_eq!(st, 201);
        let v: Value = serde_json::from_str(&body).unwrap();
        let token = v["access_token"].as_str().unwrap().to_string();
        assert_eq!(v["user"]["role"], "owner");

        // 3. Create folder & user & QR pairing
        let (st, body) = eng.dispatch_local_api(
            "POST",
            "/api/v1/folders",
            "",
            Some(&token),
            Some(r#"{"name":"Photos"}"#),
        );
        assert_eq!(st, 201);
        let folder: Value = serde_json::from_str(&body).unwrap();
        assert_eq!(folder["name"], "Photos");

        let (st, body) = eng.dispatch_local_api(
            "POST",
            "/api/v1/auth/qr-pairing",
            "",
            Some(&token),
            Some(r#"{"server_url":"http://192.168.1.10:8443"}"#),
        );
        assert_eq!(st, 200);
        let qr: Value = serde_json::from_str(&body).unwrap();
        let code = qr["pairing_code"].as_str().unwrap().to_string();

        let (st, _) = eng.dispatch_local_api(
            "POST",
            "/api/v1/auth/qr-exchange",
            "",
            None,
            Some(&format!(r#"{{"pairing_code":"{code}","device_name":"TestPhone"}}"#)),
        );
        assert_eq!(st, 200);

        // 4. Chunked transfer upload & backup
        let (st, body) = eng.dispatch_local_api(
            "POST",
            "/api/v1/transfers/upload/init",
            "",
            Some(&token),
            Some(r#"{"filename":"note.txt","total_bytes":5}"#),
        );
        assert_eq!(st, 201);
        let tr: Value = serde_json::from_str(&body).unwrap();
        let tid = tr["id"].as_str().unwrap().to_string();

        let (st, _) = eng.dispatch_local_api(
            "PUT",
            &format!("/api/v1/transfers/{tid}/chunk"),
            "offset=0",
            Some(&token),
            Some("hello"),
        );
        assert_eq!(st, 200);

        let (st, body) = eng.dispatch_local_api(
            "POST",
            &format!("/api/v1/transfers/{tid}/complete"),
            "",
            Some(&token),
            None,
        );
        assert_eq!(st, 200);
        let file: Value = serde_json::from_str(&body).unwrap();
        assert_eq!(file["name"], "note.txt");

        // 5. Admin monitor, storage, and backup
        let (st, _) = eng.dispatch_local_api("GET", "/api/v1/admin/monitor", "", Some(&token), None);
        assert_eq!(st, 200);
        let (st, _) = eng.dispatch_local_api("GET", "/api/v1/admin/storage", "", Some(&token), None);
        assert_eq!(st, 200);
        let (st, body) = eng.dispatch_local_api(
            "POST",
            "/api/v1/admin/backups",
            "include_files=true",
            Some(&token),
            None,
        );
        assert_eq!(st, 201);
        let bkp: Value = serde_json::from_str(&body).unwrap();
        assert!(bkp["filename"].as_str().unwrap().ends_with(".zip"));
    }
}
