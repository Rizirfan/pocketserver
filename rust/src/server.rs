use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::fs::{self, File, OpenOptions};
use std::io::{BufRead, BufReader, BufWriter, Read, Seek, SeekFrom, Write};
use std::net::{Shutdown, TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::thread;
use std::time::{Duration, UNIX_EPOCH};

use crate::backup::ZipBuilder;
use crate::categories::{category_for, file_ext_lower, is_movie_ext, mime_for};
use crate::crypto::{
    epoch_ms_to_iso, md5_hex, new_id, now_iso, now_ms, sha256_file, verify_password,
};
use crate::jellyfin::{self, JellyfinResult};
use crate::state::{LiveTransferStatus, RuntimeState, TransferDirection};
use crate::store::{stat_fs, FileRow, FolderRow, NasStore, Usage, UserRow};

pub type ThumbExtractorFn = Arc<dyn Fn(&Path, &Path) -> bool + Send + Sync>;

pub struct ServerEngine {
    pub store: Arc<NasStore>,
    pub runtime: Arc<RuntimeState>,
    pub server_id: Mutex<String>,
    pub lan_ip: Mutex<Option<String>>,
    pub root_browse_anchor: PathBuf,
    pub thumb_extractor: Mutex<Option<ThumbExtractorFn>>,
    stop_flag: Mutex<Option<Arc<AtomicBool>>>,
    listener_port: Mutex<Option<i32>>,
    msg_lock: Mutex<()>,
    thumb_lock: Mutex<()>,
    ram_override: Mutex<(i64, i64, i32, f64)>,
}

struct ApiErr {
    status: u16,
    code: &'static str,
    message: String,
}

impl ApiErr {
    fn new(status: u16, code: &'static str, message: impl Into<String>) -> Self {
        Self {
            status,
            code,
            message: message.into(),
        }
    }
}

struct HttpRequest {
    method: String,
    path: String,
    segments: Vec<String>,
    query: HashMap<String, String>,
    headers: HashMap<String, String>,
    body_file: Option<PathBuf>,
    remote_ip: String,
}

impl HttpRequest {
    fn header(&self, name: &str) -> Option<&str> {
        self.headers.get(&name.to_ascii_lowercase()).map(|s| s.as_str())
    }
    fn q(&self, name: &str) -> Option<&str> {
        self.query.get(name).map(|s| s.as_str())
    }
    fn q_or<'a>(&'a self, name: &str, default: &'a str) -> &'a str {
        self.query.get(name).map(|s| s.as_str()).unwrap_or(default)
    }
    fn user_agent(&self) -> Option<&str> {
        self.header("user-agent")
    }
    fn body_text(&self) -> String {
        match &self.body_file {
            Some(p) => fs::read_to_string(p).unwrap_or_default(),
            None => String::new(),
        }
    }
    fn body_json(&self) -> Value {
        let t = self.body_text();
        if t.trim().is_empty() {
            return json!({});
        }
        serde_json::from_str(&t).unwrap_or_else(|_| json!({}))
    }
}

impl Drop for HttpRequest {
    fn drop(&mut self) {
        if let Some(ref p) = self.body_file {
            let _ = fs::remove_file(p);
        }
    }
}

struct AuthCtx {
    user: UserRow,
    session_id: String,
    device_id: String,
}

enum RouteAction {
    Json(u16, Value),
    Raw(u16, &'static str, String, Vec<u8>),
    Empty(u16),
    StreamFile {
        path: PathBuf,
        mime: String,
        display_name: String,
        inline: bool,
        etag: Option<String>,
        username: String,
    },
    WebAsset(PathBuf, String),
}

impl ServerEngine {
    pub fn new(store: Arc<NasStore>, runtime: Arc<RuntimeState>, server_id: String) -> Self {
        Self {
            store,
            runtime,
            server_id: Mutex::new(server_id),
            lan_ip: Mutex::new(None),
            root_browse_anchor: PathBuf::from("/storage"),
            thumb_extractor: Mutex::new(None),
            stop_flag: Mutex::new(None),
            listener_port: Mutex::new(None),
            msg_lock: Mutex::new(()),
            thumb_lock: Mutex::new(()),
            ram_override: Mutex::new((0, 0, 4, 0.0)),
        }
    }

    pub fn set_ram_stats(&self, total: i64, avail: i64, cores: i32, uptime_sec: f64) {
        if let Ok(mut g) = self.ram_override.lock() {
            *g = (total, avail, cores, uptime_sec);
        }
    }

    pub fn set_lan_ip(&self, ip: Option<String>) {
        if let Ok(mut g) = self.lan_ip.lock() {
            *g = ip.filter(|s| !s.trim().is_empty());
        }
    }

    pub fn set_server_id(&self, id: String) {
        if !id.trim().is_empty() {
            if let Ok(mut g) = self.server_id.lock() {
                *g = id;
            }
        }
    }

    pub fn set_thumb_extractor(&self, f: ThumbExtractorFn) {
        if let Ok(mut g) = self.thumb_extractor.lock() {
            *g = Some(f);
        }
    }

    pub fn start(self: &Arc<Self>, port: i32) -> crate::state::ServerRuntimeSnapshot {
        if self.runtime.running.load(Ordering::SeqCst) {
            return self.runtime.server_snapshot();
        }
        self.store.ensure_category_dirs();
        let _ = fs::create_dir_all(self.movies_dir());

        let addr = format!("0.0.0.0:{port}");
        let listener = match TcpListener::bind(&addr) {
            Ok(l) => l,
            Err(e) => {
                let msg = format!("Failed to bind :{port} — {e}");
                self.runtime.log("ERROR", &msg);
                self.runtime.set_running(false, port, Some(msg));
                return self.runtime.server_snapshot();
            }
        };
        let _ = listener.set_nonblocking(true);

        let stop = Arc::new(AtomicBool::new(false));
        *self.stop_flag.lock().unwrap() = Some(stop.clone());
        *self.listener_port.lock().unwrap() = Some(port);
        self.runtime.set_running(true, port, None);
        self.runtime
            .log("INFO", &format!("Rust NAS server started on 0.0.0.0:{port}"));

        let engine = Arc::clone(self);
        thread::Builder::new()
            .name("pock-nas-accept".to_string())
            .spawn(move || {
                while !stop.load(Ordering::SeqCst) {
                    match listener.accept() {
                        Ok((stream, _peer)) => {
                            let eng = Arc::clone(&engine);
                            let stop_c = Arc::clone(&stop);
                            let _ = thread::Builder::new()
                                .name("pock-nas-http".to_string())
                                .spawn(move || {
                                    eng.handle_client(stream, stop_c);
                                });
                        }
                        Err(ref e) if e.kind() == std::io::ErrorKind::WouldBlock => {
                            thread::sleep(Duration::from_millis(25));
                        }
                        Err(_) => {
                            if stop.load(Ordering::SeqCst) {
                                break;
                            }
                            thread::sleep(Duration::from_millis(50));
                        }
                    }
                }
            })
            .ok();

        self.runtime.server_snapshot()
    }

    pub fn stop(&self) -> crate::state::ServerRuntimeSnapshot {
        if let Ok(mut g) = self.stop_flag.lock() {
            if let Some(flag) = g.take() {
                flag.store(true, Ordering::SeqCst);
            }
        }
        let port = self.runtime.port.load(Ordering::SeqCst);
        // Poke listener socket to unblock promptly
        let _ = TcpStream::connect_timeout(
            &format!("127.0.0.1:{port}").parse().unwrap(),
            Duration::from_millis(100),
        );
        self.runtime.set_running(false, port, None);
        self.runtime.log("INFO", "Rust NAS server stopped");
        self.runtime.server_snapshot()
    }

    pub fn restart(self: &Arc<Self>, port: i32) -> crate::state::ServerRuntimeSnapshot {
        self.stop();
        thread::sleep(Duration::from_millis(150));
        self.start(port)
    }

    /// Execute any `/api/v1/...` call locally in-process via JNI (no TCP overhead).
    pub fn dispatch_local_api(
        &self,
        method: &str,
        path: &str,
        query_str: &str,
        token: Option<&str>,
        body_json: Option<&str>,
    ) -> (u16, String) {
        let clean_path = if path.starts_with('/') {
            path.to_string()
        } else {
            format!("/{path}")
        };
        let segments: Vec<String> = clean_path
            .split('/')
            .filter(|s| !s.is_empty())
            .map(percent_decode)
            .collect();
        let query = parse_query(query_str);
        let mut headers = HashMap::new();
        if let Some(tok) = token {
            if !tok.trim().is_empty() {
                headers.insert("authorization".to_string(), format!("Bearer {}", tok.trim()));
            }
        }
        let body_file = body_json.filter(|b| !b.is_empty()).and_then(|b| {
            let tmp_dir = self.store.paths().tmp_dir();
            let _ = fs::create_dir_all(&tmp_dir);
            let p = tmp_dir.join(format!("local-{}.json", new_id()));
            fs::write(&p, b.as_bytes()).ok().map(|_| p)
        });

        let req = HttpRequest {
            method: method.to_ascii_uppercase(),
            path: clean_path,
            segments,
            query,
            headers,
            body_file,
            remote_ip: "127.0.0.1".to_string(),
        };

        match self.route(&req) {
            Ok(RouteAction::Json(status, val)) => (status, val.to_string()),
            Ok(RouteAction::Empty(status)) => (status, "{}".to_string()),
            Ok(RouteAction::Raw(status, _, _, bytes)) => {
                (status, String::from_utf8_lossy(&bytes).to_string())
            }
            Ok(RouteAction::StreamFile { .. }) | Ok(RouteAction::WebAsset(..)) => {
                (200, "{}".to_string())
            }
            Err(e) => (
                e.status,
                json!({"detail": {"code": e.code, "message": e.message}}).to_string(),
            ),
        }
    }

    fn handle_client(&self, stream: TcpStream, stop: Arc<AtomicBool>) {
        let _ = stream.set_read_timeout(Some(Duration::from_secs(30)));
        let _ = stream.set_write_timeout(Some(Duration::from_secs(120)));
        let remote_ip = stream
            .peer_addr()
            .map(|a| a.ip().to_string())
            .unwrap_or_else(|_| "127.0.0.1".to_string());

        let Ok(read_stream) = stream.try_clone() else {
            return;
        };
        let mut reader = BufReader::with_capacity(64 * 1024, read_stream);
        let mut writer = BufWriter::with_capacity(64 * 1024, stream);

        while !stop.load(Ordering::SeqCst) {
            let Some(req) = self.read_request(&mut reader, &remote_ip) else {
                break;
            };
            let close_conn = req
                .header("connection")
                .map(|v| v.eq_ignore_ascii_case("close"))
                .unwrap_or(false);

            match self.route(&req) {
                Ok(RouteAction::Json(status, val)) => {
                    let _ = write_json(&mut writer, status, &val, !close_conn);
                }
                Ok(RouteAction::Empty(status)) => {
                    let _ = write_empty(&mut writer, status);
                    break;
                }
                Ok(RouteAction::Raw(status, reason, ctype, bytes)) => {
                    let _ = write_raw(&mut writer, status, reason, &ctype, &bytes, !close_conn);
                }
                Ok(RouteAction::WebAsset(path, ctype)) => {
                    if let Ok(bytes) = fs::read(&path) {
                        let _ = write_raw(&mut writer, 200, "OK", &ctype, &bytes, !close_conn);
                    } else {
                        let _ = write_json(
                            &mut writer,
                            404,
                            &json!({"detail": {"code": "NOT_FOUND", "message": "Asset missing"}}),
                            false,
                        );
                        break;
                    }
                }
                Ok(RouteAction::StreamFile {
                    path,
                    mime,
                    display_name,
                    inline,
                    etag,
                    username,
                }) => {
                    let ok = self.stream_download(
                        &mut writer,
                        &req,
                        &path,
                        &mime,
                        &display_name,
                        inline,
                        etag.as_deref(),
                        &username,
                    );
                    if !ok || close_conn {
                        break;
                    }
                    continue;
                }
                Err(e) => {
                    let body = json!({"detail": {"code": e.code, "message": e.message}});
                    let _ = write_json(&mut writer, e.status, &body, false);
                    break;
                }
            }

            if close_conn {
                break;
            }
        }
        let _ = writer.flush();
        if let Ok(inner) = writer.into_inner() {
            let _ = inner.shutdown(Shutdown::Both);
        }
    }

    fn read_request(&self, reader: &mut BufReader<TcpStream>, remote_ip: &str) -> Option<HttpRequest> {
        let mut request_line = String::new();
        loop {
            request_line.clear();
            match reader.read_line(&mut request_line) {
                Ok(0) => return None,
                Ok(_) => {
                    if request_line.trim().is_empty() {
                        continue;
                    }
                    break;
                }
                Err(_) => return None,
            }
        }
        let parts: Vec<&str> = request_line.trim_end().splitn(3, ' ').collect();
        if parts.len() < 2 {
            return None;
        }
        let method = parts[0].to_ascii_uppercase();
        let target = parts[1];
        let (raw_path, qs) = match target.split_once('?') {
            Some((p, q)) => (p, q),
            None => (target, ""),
        };
        let path = if raw_path.is_empty() {
            "/".to_string()
        } else {
            raw_path.to_string()
        };
        let segments: Vec<String> = path
            .split('/')
            .filter(|s| !s.is_empty())
            .map(percent_decode)
            .collect();
        let query = parse_query(qs);

        let mut headers = HashMap::new();
        loop {
            let mut line = String::new();
            if reader.read_line(&mut line).unwrap_or(0) == 0 {
                break;
            }
            let trimmed = line.trim_end_matches(&['\r', '\n'][..]);
            if trimmed.is_empty() {
                break;
            }
            if let Some((k, v)) = trimmed.split_once(':') {
                headers.insert(k.trim().to_ascii_lowercase(), v.trim().to_string());
            }
        }

        let content_len = headers
            .get("content-length")
            .and_then(|v| v.parse::<u64>().ok())
            .unwrap_or(0);
        let body_file = if content_len > 0 {
            let tmp_dir = self.store.paths().tmp_dir();
            let _ = fs::create_dir_all(&tmp_dir);
            let tmp = tmp_dir.join(format!("req-{}.bin", new_id()));
            if spool_body(reader, &tmp, content_len).is_err() {
                let _ = fs::remove_file(&tmp);
                return None;
            }
            Some(tmp)
        } else {
            None
        };

        Some(HttpRequest {
            method,
            path,
            segments,
            query,
            headers,
            body_file,
            remote_ip: remote_ip.to_string(),
        })
    }

    fn route(&self, req: &HttpRequest) -> Result<RouteAction, ApiErr> {
        if req.method == "OPTIONS" {
            return Ok(RouteAction::Empty(204));
        }

        let seg = &req.segments;
        if req.method == "GET" && seg.len() == 1 && seg[0] == "health" {
            return Ok(RouteAction::Json(
                200,
                json!({"status": "ok", "service": "POCK", "api": "/api/v1/health"}),
            ));
        }

        if req.method == "GET" && seg.len() == 1 && seg[0] == "msg" {
            if !is_lan_or_loopback(&req.remote_ip) {
                return Err(ApiErr::new(403, "FORBIDDEN", "Quick Msg is LAN-only"));
            }
            if let Some(res) = self.serve_web_asset("/msg.html") {
                return Ok(res);
            }
            return Err(ApiErr::new(404, "NOT_FOUND", "msg.html missing"));
        }

        if req.method == "GET" && seg.len() == 1 && seg[0] == "movies" {
            if !is_lan_or_loopback(&req.remote_ip) {
                return Err(ApiErr::new(403, "FORBIDDEN", "Movies is LAN-only"));
            }
            if let Some(res) = self.serve_web_asset("/movies.html") {
                return Ok(res);
            }
            return Err(ApiErr::new(404, "NOT_FOUND", "movies.html missing"));
        }

        if jellyfin::matches(seg) {
            let sid = self.server_id.lock().unwrap().clone();
            let lan = self.lan_ip.lock().unwrap().clone();
            let port = self.runtime.port.load(Ordering::SeqCst);
            if let Some(jf_res) = jellyfin::handle(
                &req.method,
                seg,
                &req.query,
                &req.remote_ip,
                is_lan_or_loopback(&req.remote_ip),
                &sid,
                lan.as_deref(),
                port,
                &self.movies_dir(),
            ) {
                return Ok(match jf_res {
                    JellyfinResult::Json(st, v) => RouteAction::Json(st, v),
                    JellyfinResult::Raw(st, r, ct, body) => {
                        RouteAction::Raw(st, r, ct.to_string(), body.into_bytes())
                    }
                    JellyfinResult::Empty(st) => RouteAction::Empty(st),
                    JellyfinResult::StreamFile {
                        path,
                        mime,
                        display_name,
                        etag,
                    } => RouteAction::StreamFile {
                        path,
                        mime,
                        display_name,
                        inline: true,
                        etag: Some(etag),
                        username: "jellyfin".to_string(),
                    },
                });
            }
        }

        if req.method == "GET" && seg.first().map(|s| s.as_str()) != Some("api") {
            if let Some(res) = self.serve_web_asset(&req.path) {
                return Ok(res);
            }
            if let Some(res) = self.serve_web_asset("/index.html") {
                return Ok(res);
            }
            return Ok(RouteAction::Json(
                200,
                json!({
                    "status": "ok",
                    "service": "POCK",
                    "api": "/api/v1/health",
                    "embedded": true
                }),
            ));
        }

        if seg.first().map(|s| s.as_str()) != Some("api")
            || seg.get(1).map(|s| s.as_str()) != Some("v1")
        {
            return Err(ApiErr::new(404, "NOT_FOUND", "Not found"));
        }

        let rest: Vec<&str> = seg[2..].iter().map(|s| s.as_str()).collect();
        match rest.as_slice() {
            ["health"] if req.method == "GET" => self.handle_health(),
            ["msg", ..] => self.handle_quick_msg(req, &rest[1..]),
            ["movies", ..] => self.handle_movies(req, &rest[1..]),
            ["auth", ..] => self.handle_auth(req, &rest[1..]),
            ["users", ..] => self.handle_users(req, &rest[1..]),
            ["devices", ..] => self.handle_devices(req, &rest[1..]),
            ["folders", ..] => self.handle_folders(req, &rest[1..]),
            ["files", ..] => self.handle_files(req, &rest[1..]),
            ["transfers", ..] => self.handle_transfers(req, &rest[1..]),
            ["notifications"] => self.handle_notifications(req),
            ["shares", ..] => self.handle_shares(req, &rest[1..]),
            ["admin", ..] => self.handle_admin(req, &rest[1..]),
            _ => Err(ApiErr::new(
                404,
                "NOT_FOUND",
                format!("Endpoint not found: {} {}", req.method, req.path),
            )),
        }
    }

    fn serve_web_asset(&self, req_path: &str) -> Option<RouteAction> {
        let mut clean = req_path.trim_start_matches('/').to_string();
        if clean.is_empty() {
            clean = "index.html".to_string();
        }
        if clean.contains("..") {
            return None;
        }
        let webapp_dir = self.store.paths().webapp_dir;
        let candidate = webapp_dir.join(&clean);
        if candidate.is_file() {
            let ct = match file_ext_lower(&clean).as_str() {
                "html" => "text/html; charset=utf-8",
                "js" | "mjs" => "application/javascript; charset=utf-8",
                "css" => "text/css; charset=utf-8",
                "svg" => "image/svg+xml",
                "png" => "image/png",
                "jpg" | "jpeg" => "image/jpeg",
                "json" => "application/json",
                "ico" => "image/x-icon",
                "woff2" => "font/woff2",
                _ => "application/octet-stream",
            };
            return Some(RouteAction::WebAsset(candidate, ct.to_string()));
        }
        None
    }

    fn handle_health(&self) -> Result<RouteAction, ApiErr> {
        let sid = self.server_id.lock().unwrap().clone();
        let started = self.runtime.started_at_ms.load(Ordering::SeqCst);
        let uptime = if started > 0 {
            ((now_ms() - started).max(0) as f64) / 1000.0
        } else {
            0.0
        };
        let storage_ok = self.store.paths().storage_root.exists();
        Ok(RouteAction::Json(
            200,
            json!({
                "status": "healthy",
                "app_name": "POCK",
                "version": "embedded-rust-1.0",
                "server_id": sid,
                "uptime_seconds": uptime,
                "database_ok": true,
                "internal_storage_ok": storage_ok,
                "sd_card_mounted": false
            }),
        ))
    }

    fn require_auth(&self, req: &HttpRequest) -> Result<AuthCtx, ApiErr> {
        let header_tok = req
            .header("authorization")
            .map(|h| h.strip_prefix("Bearer ").unwrap_or(h).trim().to_string())
            .filter(|s| !s.is_empty());
        let query_tok = if req.method == "GET" && req.path.ends_with("/download") {
            req.q("token")
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
        } else {
            None
        };
        let token = header_tok
            .or(query_tok)
            .ok_or_else(|| ApiErr::new(401, "AUTH_REQUIRED", "Authentication required"))?;

        let session = self
            .store
            .session_by_access(&token)
            .ok_or_else(|| ApiErr::new(401, "INVALID_TOKEN", "Invalid or expired token"))?;
        let user = self
            .store
            .user_by_id(&session.user_id)
            .ok_or_else(|| ApiErr::new(401, "INVALID_TOKEN", "User not found"))?;
        if !user.is_active {
            return Err(ApiErr::new(
                403,
                "ACCOUNT_DISABLED",
                "User account is disabled",
            ));
        }
        let device = self
            .store
            .device_by_id(&session.device_id)
            .ok_or_else(|| ApiErr::new(401, "INVALID_TOKEN", "Device not found"))?;
        if !device.is_authorized || device.revoked_at.is_some() {
            return Err(ApiErr::new(
                403,
                "DEVICE_REVOKED",
                "Device access has been revoked",
            ));
        }
        Ok(AuthCtx {
            user,
            session_id: session.id,
            device_id: device.id,
        })
    }

    fn require_admin(&self, auth: &AuthCtx) -> Result<(), ApiErr> {
        if is_admin(&auth.user) {
            Ok(())
        } else {
            Err(ApiErr::new(
                403,
                "FORBIDDEN",
                "Owner or Admin role required",
            ))
        }
    }

    fn issue_for_user(
        &self,
        req: &HttpRequest,
        user: &UserRow,
        dev_name: &str,
        dev_type: &str,
        dev_id: &str,
    ) -> Result<Value, ApiErr> {
        let device = self
            .store
            .upsert_device(&user.id, dev_name, dev_type, dev_id, Some(&req.remote_ip))
            .map_err(|e| {
                if e == "DEVICE_REVOKED" {
                    ApiErr::new(
                        403,
                        "DEVICE_REVOKED",
                        "This device has been revoked by the server admin",
                    )
                } else {
                    ApiErr::new(500, "INTERNAL_ERROR", e)
                }
            })?;
        let tokens = self
            .store
            .issue_session(&user.id, &device.id, Some(&req.remote_ip), req.user_agent())
            .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
        let usage = self.store.usage_for_all_users();
        let u_use = usage.get(&user.id);
        Ok(json!({
            "access_token": tokens.access,
            "refresh_token": tokens.refresh,
            "token_type": "bearer",
            "expires_in": tokens.expires_in_seconds,
            "device_id": device.id,
            "session_id": tokens.session_id,
            "user": user_summary_json(user, u_use)
        }))
    }

    fn handle_auth(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        match (rest, req.method.as_str()) {
            (["setup-status"], "GET") => Ok(RouteAction::Json(
                200,
                json!({"needs_bootstrap": self.store.needs_bootstrap(), "app_name": "POCK"}),
            )),
            (["bootstrap"], "POST") => {
                if !self.store.needs_bootstrap() {
                    return Err(ApiErr::new(
                        409,
                        "ALREADY_INITIALIZED",
                        "PocketNode is already initialized",
                    ));
                }
                let body = req.body_json();
                let username = jstr(&body, "username").trim().to_string();
                if username.len() < 3 {
                    return Err(ApiErr::new(422, "VALIDATION_ERROR", "Username too short"));
                }
                let password = jstr(&body, "password");
                if password.len() < 8 {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Password must be at least 8 characters",
                    ));
                }
                let dname = jstr_or(&body, "display_name", &username);
                let email = jstr_opt(&body, "email");
                let user = self
                    .store
                    .insert_user(&username, &dname, email.as_deref(), &password, "owner", 0)
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                let resp = self.issue_for_user(
                    req,
                    &user,
                    &jstr_or(&body, "device_name", "POCK Device"),
                    &jstr_or(&body, "device_type", "agent"),
                    &jstr_or(&body, "device_identifier", "pn-bootstrap"),
                )?;
                self.store.log_audit(
                    Some(&user.id),
                    None,
                    "auth.bootstrap",
                    Some("user"),
                    Some(&user.id),
                    "success",
                    Some("Owner created (embedded Rust server)"),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(201, resp))
            }
            (["login"], "POST") => {
                let body = req.body_json();
                let username = jstr(&body, "username").trim().to_string();
                let user = self.store.user_by_username(&username).ok_or_else(|| {
                    ApiErr::new(401, "INVALID_CREDENTIALS", "Invalid username or password")
                })?;
                if !user.is_active {
                    return Err(ApiErr::new(
                        403,
                        "ACCOUNT_DISABLED",
                        "User account is disabled",
                    ));
                }
                let locked = self.store.locked_until_ms(&user.id);
                if locked > now_ms() {
                    return Err(ApiErr::new(
                        403,
                        "ACCOUNT_LOCKED",
                        "Account temporarily locked. Try again later.",
                    ));
                } else if locked > 0 {
                    self.store.clear_failed_logins(&user.id);
                    self.store.set_setting(&format!("__fail_{}", user.id), "0");
                }
                let password = jstr(&body, "password");
                if !verify_password(&password, &user.password_hash, &user.salt) {
                    let attempts = self
                        .store
                        .get_setting(&format!("__fail_{}", user.id), "0")
                        .parse::<i32>()
                        .unwrap_or(0)
                        + 1;
                    self.store
                        .set_setting(&format!("__fail_{}", user.id), &attempts.to_string());
                    if attempts >= 5 {
                        self.store
                            .record_failed_login(&user.id, attempts, now_ms() + 15 * 60 * 1000);
                    }
                    self.store.log_audit(
                        None,
                        None,
                        "auth.login",
                        Some("user"),
                        Some(&user.id),
                        "failure",
                        Some("Invalid password"),
                        Some(&req.remote_ip),
                    );
                    return Err(ApiErr::new(
                        401,
                        "INVALID_CREDENTIALS",
                        "Invalid username or password",
                    ));
                }
                self.store.set_setting(&format!("__fail_{}", user.id), "0");
                self.store.clear_failed_logins(&user.id);
                let resp = self.issue_for_user(
                    req,
                    &user,
                    &jstr_or(&body, "device_name", "POCK Device"),
                    &jstr_or(&body, "device_type", "android_client"),
                    &jstr_or(&body, "device_identifier", "pn-login"),
                )?;
                self.store.log_audit(
                    Some(&user.id),
                    None,
                    "auth.login",
                    Some("user"),
                    Some(&user.id),
                    "success",
                    Some("Login via embedded Rust server"),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(200, resp))
            }
            (["refresh"], "POST") => {
                let body = req.body_json();
                let session = self
                    .store
                    .session_by_refresh(&jstr(&body, "refresh_token"))
                    .ok_or_else(|| {
                        ApiErr::new(401, "INVALID_REFRESH_TOKEN", "Invalid refresh token")
                    })?;
                if session.revoked_at.is_some() {
                    self.store.revoke_session(&session.id);
                    return Err(ApiErr::new(
                        401,
                        "TOKEN_REUSE_DETECTED",
                        "Session invalidated due to token reuse",
                    ));
                }
                if session.refresh_expires_ms <= now_ms() {
                    self.store.revoke_session(&session.id);
                    return Err(ApiErr::new(
                        401,
                        "REFRESH_EXPIRED",
                        "Refresh token expired",
                    ));
                }
                let user = self.store.user_by_id(&session.user_id).ok_or_else(|| {
                    ApiErr::new(401, "INVALID_REFRESH_TOKEN", "User not found")
                })?;
                if !user.is_active {
                    return Err(ApiErr::new(
                        403,
                        "ACCOUNT_DISABLED",
                        "User account is disabled",
                    ));
                }
                self.store.revoke_session(&session.id);
                let tokens = self
                    .store
                    .issue_session(
                        &session.user_id,
                        &session.device_id,
                        Some(&req.remote_ip),
                        req.user_agent(),
                    )
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                let usage = self.store.usage_for_all_users();
                let u_use = usage.get(&user.id);
                Ok(RouteAction::Json(
                    200,
                    json!({
                        "access_token": tokens.access,
                        "refresh_token": tokens.refresh,
                        "token_type": "bearer",
                        "expires_in": tokens.expires_in_seconds,
                        "device_id": session.device_id,
                        "session_id": tokens.session_id,
                        "user": user_summary_json(&user, u_use)
                    }),
                ))
            }
            (["logout"], "POST") => {
                let auth = self.require_auth(req)?;
                self.store.revoke_session(&auth.session_id);
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "auth.logout",
                    Some("session"),
                    Some(&auth.session_id),
                    "success",
                    None,
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(204, json!({})))
            }
            (["me"], "GET") => {
                let auth = self.require_auth(req)?;
                let usage = self.store.usage_for_all_users();
                let u_use = usage.get(&auth.user.id);
                Ok(RouteAction::Json(200, user_summary_json(&auth.user, u_use)))
            }
            (["recovery", "accounts"], "GET") => {
                if !is_loopback(&req.remote_ip) {
                    return Err(ApiErr::new(
                        403,
                        "RECOVERY_LOCAL_ONLY",
                        "Account recovery is only available on the server device itself.",
                    ));
                }
                let now = now_ms();
                let arr: Vec<Value> = self
                    .store
                    .list_users()
                    .into_iter()
                    .map(|u| {
                        let locked = self.store.locked_until_ms(&u.id) > now;
                        json!({
                            "id": u.id,
                            "username": u.username,
                            "display_name": u.display_name,
                            "email": u.email,
                            "role": u.role,
                            "is_active": u.is_active,
                            "is_locked": locked
                        })
                    })
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["recovery", "reset"], "POST") => {
                if !is_loopback(&req.remote_ip) {
                    return Err(ApiErr::new(
                        403,
                        "RECOVERY_LOCAL_ONLY",
                        "Account recovery is only available on the server device itself.",
                    ));
                }
                let body = req.body_json();
                let new_pwd = jstr(&body, "new_password");
                if new_pwd.len() < 8 {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Password must be at least 8 characters",
                    ));
                }
                let updated = self
                    .store
                    .reset_credentials_local(
                        &jstr(&body, "username"),
                        jstr_opt(&body, "new_username").as_deref(),
                        &new_pwd,
                        "loopback recovery on server phone",
                    )
                    .map_err(|e| ApiErr::new(409, "USERNAME_EXISTS", e))?
                    .ok_or_else(|| {
                        ApiErr::new(404, "USER_NOT_FOUND", "No account with that username")
                    })?;
                Ok(RouteAction::Json(
                    200,
                    json!({
                        "id": updated.id,
                        "username": updated.username,
                        "display_name": updated.display_name,
                        "email": updated.email,
                        "role": updated.role,
                        "is_active": updated.is_active,
                        "is_locked": false
                    }),
                ))
            }
            (["password"], "POST") => {
                let auth = self.require_auth(req)?;
                let body = req.body_json();
                if !verify_password(
                    &jstr(&body, "current_password"),
                    &auth.user.password_hash,
                    &auth.user.salt,
                ) {
                    return Err(ApiErr::new(
                        401,
                        "INVALID_PASSWORD",
                        "Current password is incorrect",
                    ));
                }
                let new_pwd = jstr(&body, "new_password");
                if new_pwd.len() < 8 {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Password must be at least 8 characters",
                    ));
                }
                self.store
                    .update_user(&auth.user.id, None, None, None, None, Some(&new_pwd), None);
                for s in self.store.list_sessions(&auth.user.id) {
                    if s.id != auth.session_id && s.revoked_at.is_none() {
                        self.store.revoke_session(&s.id);
                    }
                }
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "auth.password_change",
                    Some("user"),
                    Some(&auth.user.id),
                    "success",
                    None,
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(204, json!({})))
            }
            (["sessions"], "GET") => {
                let auth = self.require_auth(req)?;
                let arr: Vec<Value> = self
                    .store
                    .list_sessions(&auth.user.id)
                    .into_iter()
                    .map(|s| {
                        json!({
                            "id": s.id,
                            "user_id": s.user_id,
                            "device_id": s.device_id,
                            "ip_address": s.ip_address,
                            "user_agent": s.user_agent,
                            "created_at": s.created_at,
                            "expires_at": epoch_ms_to_iso(s.refresh_expires_ms),
                            "revoked_at": s.revoked_at
                        })
                    })
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["sessions", sid], "DELETE") => {
                let auth = self.require_auth(req)?;
                let mine = self
                    .store
                    .list_sessions(&auth.user.id)
                    .into_iter()
                    .find(|s| s.id == *sid);
                if let Some(target) = mine {
                    self.store.revoke_session(&target.id);
                } else if is_admin(&auth.user) {
                    let found = self
                        .store
                        .list_users()
                        .into_iter()
                        .flat_map(|u| self.store.list_sessions(&u.id))
                        .find(|s| s.id == *sid)
                        .ok_or_else(|| {
                            ApiErr::new(404, "SESSION_NOT_FOUND", "Session not found")
                        })?;
                    self.store.revoke_session(&found.id);
                } else {
                    return Err(ApiErr::new(404, "SESSION_NOT_FOUND", "Session not found"));
                }
                Ok(RouteAction::Json(204, json!({})))
            }
            (["qr-pairing"], "POST") => {
                let auth = self.require_auth(req)?;
                let body = req.body_json();
                let target_id = jstr_opt(&body, "target_user_id")
                    .unwrap_or_else(|| auth.user.id.clone());
                if target_id != auth.user.id && !is_admin(&auth.user) {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Only owner/admin can create pairing tokens for other users",
                    ));
                }
                let target = self
                    .store
                    .user_by_id(&target_id)
                    .filter(|u| u.is_active)
                    .ok_or_else(|| {
                        ApiErr::new(404, "NOT_FOUND", "Target user not found or inactive")
                    })?;
                let (code, expires_ms) = self
                    .store
                    .create_qr_code(&target.id, &auth.user.id)
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "auth.qr_create",
                    Some("user"),
                    Some(&target.id),
                    "success",
                    Some("Created QR pairing token (LAN)"),
                    Some(&req.remote_ip),
                );
                let srv_url = jstr(&body, "server_url").trim_end_matches('/').to_string();
                Ok(RouteAction::Json(
                    200,
                    json!({
                        "pairing_code": code,
                        "server_url": srv_url,
                        "expires_at": epoch_ms_to_iso(expires_ms),
                        "target_username": target.username
                    }),
                ))
            }
            (["qr-exchange"], "POST") => {
                let body = req.body_json();
                let user_id = self
                    .store
                    .redeem_qr_code(&jstr(&body, "pairing_code"))
                    .ok_or_else(|| {
                        ApiErr::new(
                            401,
                            "INVALID_PAIRING_CODE",
                            "Invalid, used, or expired pairing code",
                        )
                    })?;
                let user = self
                    .store
                    .user_by_id(&user_id)
                    .filter(|u| u.is_active)
                    .ok_or_else(|| {
                        ApiErr::new(
                            403,
                            "ACCOUNT_DISABLED",
                            "Target user account is disabled",
                        )
                    })?;
                let resp = self.issue_for_user(
                    req,
                    &user,
                    &jstr_or(&body, "device_name", "POCK Device"),
                    &jstr_or(&body, "device_type", "android_client"),
                    &jstr_or(&body, "device_identifier", "pn-qr"),
                )?;
                self.store.log_audit(
                    Some(&user.id),
                    None,
                    "auth.qr_exchange",
                    Some("user"),
                    Some(&user.id),
                    "success",
                    Some("Device paired via QR (LAN)"),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(200, resp))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Auth endpoint not found")),
        }
    }

    fn handle_users(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        self.require_admin(&auth)?;
        let usages = self.store.usage_for_all_users();
        match (rest, req.method.as_str()) {
            ([], "GET") => {
                let arr: Vec<Value> = self
                    .store
                    .list_users()
                    .into_iter()
                    .map(|u| user_dto_json(&u, usages.get(&u.id)))
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            ([], "POST") => {
                let body = req.body_json();
                let username = jstr(&body, "username").trim().to_string();
                if username.len() < 3 {
                    return Err(ApiErr::new(422, "VALIDATION_ERROR", "Username too short"));
                }
                if self.store.user_by_username(&username).is_some() {
                    return Err(ApiErr::new(409, "CONFLICT", "Username already exists"));
                }
                let password = jstr(&body, "password");
                if password.len() < 8 {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Password must be at least 8 characters",
                    ));
                }
                let raw_role = jstr_or(&body, "role", "user");
                let role = match raw_role.as_str() {
                    "owner" | "admin" | "user" => raw_role,
                    _ => "user".to_string(),
                };
                if role == "owner" && auth.user.role != "owner" {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Only owner can create owners",
                    ));
                }
                let quota = jlong_opt(&body, "quota_bytes")
                    .unwrap_or(10i64 * 1024 * 1024 * 1024);
                let user = self
                    .store
                    .insert_user(
                        &username,
                        &jstr_or(&body, "display_name", &username),
                        jstr_opt(&body, "email").as_deref(),
                        &password,
                        &role,
                        quota,
                    )
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "user.create",
                    Some("user"),
                    Some(&user.id),
                    "success",
                    Some(&username),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(201, user_dto_json(&user, None)))
            }
            ([uid], "PATCH") => {
                let body = req.body_json();
                let target = self
                    .store
                    .user_by_id(uid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "User not found"))?;
                let new_role = jstr_opt(&body, "role");
                if target.role == "owner"
                    && new_role.as_deref().map(|r| r != "owner").unwrap_or(false)
                {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Owner role cannot be changed",
                    ));
                }
                let new_uname = jstr_opt(&body, "username")
                    .map(|s| s.trim().to_ascii_lowercase())
                    .filter(|s| !s.is_empty());
                if let Some(ref nu) = new_uname {
                    if nu != &target.username {
                        if let Some(existing) = self.store.user_by_username(nu) {
                            if existing.id != target.id {
                                return Err(ApiErr::new(
                                    409,
                                    "CONFLICT",
                                    "Username already exists",
                                ));
                            }
                        }
                    }
                }
                let new_pwd = jstr_opt(&body, "password").filter(|s| !s.is_empty());
                let updated = self
                    .store
                    .update_user(
                        &target.id,
                        jstr_opt(&body, "display_name").as_deref(),
                        new_role.as_deref(),
                        jbool_opt(&body, "is_active"),
                        jlong_opt(&body, "quota_bytes"),
                        new_pwd.as_deref(),
                        new_uname.as_deref(),
                    )
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "User not found"))?;
                if new_pwd.is_some() {
                    self.store.set_setting(&format!("__fail_{}", target.id), "0");
                }
                Ok(RouteAction::Json(
                    200,
                    user_dto_json(&updated, usages.get(&updated.id)),
                ))
            }
            ([uid], "DELETE") => {
                let target = self
                    .store
                    .user_by_id(uid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "User not found"))?;
                if target.id == auth.user.id {
                    return Err(ApiErr::new(403, "FORBIDDEN", "Cannot delete yourself"));
                }
                if target.role == "owner" {
                    return Err(ApiErr::new(403, "FORBIDDEN", "Owner cannot be deleted"));
                }
                self.store.delete_user(&target.id);
                Ok(RouteAction::Json(204, json!({})))
            }
            (["permissions"], "POST") => Ok(RouteAction::Json(204, json!({}))),
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Users endpoint not found")),
        }
    }

    fn handle_devices(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        match (rest, req.method.as_str()) {
            ([], "GET") => {
                let all = req.q("all") == Some("true");
                let list = if all && is_admin(&auth.user) {
                    self.store.list_devices(true, None)
                } else {
                    self.store.list_devices(false, Some(&auth.user.id))
                };
                let arr: Vec<Value> = list.iter().map(device_dto_json).collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            ([did, "revoke"], "POST") => {
                self.require_admin(&auth)?;
                self.store.set_device_authorized(did, false);
                let d = self
                    .store
                    .device_by_id(did)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Device not found"))?;
                Ok(RouteAction::Json(200, device_dto_json(&d)))
            }
            ([did, "authorize"], "POST") => {
                self.require_admin(&auth)?;
                self.store.set_device_authorized(did, true);
                let d = self
                    .store
                    .device_by_id(did)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Device not found"))?;
                Ok(RouteAction::Json(200, device_dto_json(&d)))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Devices endpoint not found")),
        }
    }

    fn folder_readable(&self, user: &UserRow, folder: &FolderRow) -> bool {
        if is_admin(user) || folder.owner_id == user.id {
            return true;
        }
        if self
            .store
            .share_permission_for(&user.id, "folder", &folder.id)
            .is_some()
        {
            return true;
        }
        let mut cur = folder.parent_id.clone();
        let mut guard = 0;
        while let Some(pid) = cur {
            if guard >= 32 {
                break;
            }
            guard += 1;
            if self
                .store
                .share_permission_for(&user.id, "folder", &pid)
                .is_some()
            {
                return true;
            }
            cur = self.store.folder_by_id(&pid).and_then(|f| f.parent_id);
        }
        false
    }

    fn shared_permission(&self, user: &UserRow, file: &FileRow) -> Option<String> {
        if let Some(p) = self.store.share_permission_for(&user.id, "file", &file.id) {
            return Some(p);
        }
        let mut cur = file.folder_id.clone();
        let mut guard = 0;
        while let Some(fid) = cur {
            if guard >= 32 {
                break;
            }
            guard += 1;
            if let Some(p) = self.store.share_permission_for(&user.id, "folder", &fid) {
                return Some(p);
            }
            cur = self.store.folder_by_id(&fid).and_then(|f| f.parent_id);
        }
        None
    }

    fn can_read_file(&self, user: &UserRow, file: &FileRow) -> bool {
        is_admin(user) || file.owner_id == user.id || self.shared_permission(user, file).is_some()
    }

    fn can_write_file(&self, user: &UserRow, file: &FileRow) -> bool {
        is_admin(user)
            || file.owner_id == user.id
            || self.shared_permission(user, file).as_deref() == Some("write")
    }

    fn handle_folders(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        match (rest, req.method.as_str()) {
            ([], "GET") => {
                let folder_id = req
                    .q("folder_id")
                    .map(|s| s.trim())
                    .filter(|s| !s.is_empty() && *s != "null");
                let sort_by = req.q_or("sort_by", "name");
                let desc = req.q_or("sort_order", "asc") == "desc";
                let current = if let Some(fid) = folder_id {
                    let f = self
                        .store
                        .folder_by_id(fid)
                        .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Folder not found"))?;
                    if !self.folder_readable(&auth.user, &f) {
                        return Err(ApiErr::new(403, "FORBIDDEN", "No access to this folder"));
                    }
                    Some(f)
                } else {
                    None
                };
                let owner_scope = if is_admin(&auth.user) {
                    None
                } else {
                    Some(auth.user.id.as_str())
                };
                let mut folders = self.store.list_folders(owner_scope, folder_id, false);
                let mut files = self.store.list_files_in_folder(owner_scope, folder_id);

                folders.sort_by(|a, b| {
                    let ord = if sort_by == "updated_at" {
                        a.updated_at.cmp(&b.updated_at)
                    } else {
                        a.name.to_ascii_lowercase().cmp(&b.name.to_ascii_lowercase())
                    };
                    if desc { ord.reverse() } else { ord }
                });
                files.sort_by(|a, b| {
                    let ord = match sort_by {
                        "updated_at" => a.updated_at.cmp(&b.updated_at),
                        "size" => a.size_bytes.cmp(&b.size_bytes),
                        _ => a.name.to_ascii_lowercase().cmp(&b.name.to_ascii_lowercase()),
                    };
                    if desc { ord.reverse() } else { ord }
                });

                let mut breadcrumbs = vec![json!({"id": Value::Null, "name": "Home"})];
                let mut chain = Vec::new();
                let mut cur = current.clone();
                let mut guard = 0;
                while let Some(f) = cur {
                    if guard >= 64 {
                        break;
                    }
                    guard += 1;
                    let pid = f.parent_id.clone();
                    chain.push(f);
                    cur = pid.and_then(|id| self.store.folder_by_id(&id));
                }
                for f in chain.into_iter().rev() {
                    breadcrumbs.push(json!({"id": f.id, "name": f.name}));
                }

                Ok(RouteAction::Json(
                    200,
                    json!({
                        "folder": current.as_ref().map(folder_dto_json).unwrap_or(Value::Null),
                        "breadcrumbs": breadcrumbs,
                        "folders": folders.iter().map(folder_dto_json).collect::<Vec<_>>(),
                        "files": files.iter().map(file_dto_json).collect::<Vec<_>>()
                    }),
                ))
            }
            ([], "POST") => {
                let body = req.body_json();
                let name = NasStore::sanitize_filename(&jstr(&body, "name")).trim().to_string();
                if name.is_empty() {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Folder name is required",
                    ));
                }
                let parent_id = jstr_opt(&body, "parent_id").filter(|s| !s.is_empty());
                if let Some(ref pid) = parent_id {
                    let parent = self
                        .store
                        .folder_by_id(pid)
                        .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Parent folder not found"))?;
                    if !self.folder_readable(&auth.user, &parent) {
                        return Err(ApiErr::new(403, "FORBIDDEN", "No access to parent folder"));
                    }
                    if parent.owner_id != auth.user.id && !is_admin(&auth.user) {
                        return Err(ApiErr::new(
                            403,
                            "FORBIDDEN",
                            "Cannot create folders in shared folder",
                        ));
                    }
                }
                if self
                    .store
                    .folder_name_exists(&auth.user.id, parent_id.as_deref(), &name)
                {
                    return Err(ApiErr::new(409, "CONFLICT", "Folder already exists"));
                }
                let folder = self
                    .store
                    .insert_folder(
                        &auth.user.id,
                        parent_id.as_deref(),
                        &name,
                        &jstr_or(&body, "storage_root", "internal"),
                    )
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "folder.create",
                    Some("folder"),
                    Some(&folder.id),
                    "success",
                    Some(&name),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(201, folder_dto_json(&folder)))
            }
            ([fid], "PATCH") => {
                let body = req.body_json();
                let folder = self
                    .store
                    .folder_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Folder not found"))?;
                if !is_admin(&auth.user) && folder.owner_id != auth.user.id {
                    return Err(ApiErr::new(403, "FORBIDDEN", "No write access"));
                }
                let parent_provided = body.get("parent_id").is_some();
                let new_name = jstr_opt(&body, "name").map(|s| NasStore::sanitize_filename(&s));
                let new_pid = jstr_opt(&body, "parent_id").filter(|s| !s.is_empty());
                let updated = self
                    .store
                    .update_folder(
                        &folder.id,
                        new_name.as_deref(),
                        new_pid.as_deref(),
                        parent_provided,
                    )
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Folder not found"))?;
                Ok(RouteAction::Json(200, folder_dto_json(&updated)))
            }
            ([fid], "DELETE") => {
                let folder = self
                    .store
                    .folder_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Folder not found"))?;
                if !is_admin(&auth.user) && folder.owner_id != auth.user.id {
                    return Err(ApiErr::new(403, "FORBIDDEN", "No write access"));
                }
                self.store.trash_folder(&folder.id);
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "folder.delete",
                    Some("folder"),
                    Some(&folder.id),
                    "success",
                    Some(&folder.name),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(204, json!({})))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Folders endpoint not found")),
        }
    }

    fn check_quota(&self, user: &UserRow, incoming: i64) -> Result<(), ApiErr> {
        if user.quota_bytes > 0 {
            let used = self.store.used_bytes(&user.id);
            if used + incoming > user.quota_bytes {
                return Err(ApiErr::new(
                    413,
                    "QUOTA_EXCEEDED",
                    "User storage quota exceeded",
                ));
            }
        }
        Ok(())
    }

    fn store_uploaded_file(
        &self,
        auth: &AuthCtx,
        tmp_file: &Path,
        raw_name: &str,
        folder_id: Option<&str>,
        mime_hint: Option<&str>,
    ) -> Result<FileRow, ApiErr> {
        let len = fs::metadata(tmp_file).map(|m| m.len() as i64).unwrap_or(0);
        self.check_quota(&auth.user, len)?;
        if let Some(fid) = folder_id {
            let folder = self
                .store
                .folder_by_id(fid)
                .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Folder not found"))?;
            if !self.folder_readable(&auth.user, &folder) {
                return Err(ApiErr::new(403, "FORBIDDEN", "No access to folder"));
            }
        }
        let unique_name = self
            .store
            .unique_file_name(&auth.user.id, folder_id, raw_name);
        let mime = mime_for(&unique_name, mime_hint);
        let cat = category_for(Some(&mime), &unique_name);
        let cat_dir = self.store.category_dir(cat);
        let physical_name = NasStore::unique_physical_name(&cat_dir, &unique_name);
        let dest = cat_dir.join(&physical_name);
        if fs::rename(tmp_file, &dest).is_err() {
            fs::copy(tmp_file, &dest)
                .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", format!("Store file failed: {e}")))?;
        }
        let sha = sha256_file(&dest).unwrap_or_default();
        let rel = self.store.rel_path_of(&dest);
        self.store
            .insert_file(&auth.user.id, folder_id, &unique_name, &rel, len, &mime, &sha)
            .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))
    }

    fn move_physical_file(
        &self,
        file: &FileRow,
        target_dir: &Path,
        desired_name: &str,
    ) -> Option<FileRow> {
        let src = self.store.resolve_file(&file.rel_path);
        if !src.exists() {
            return None;
        }
        let _ = fs::create_dir_all(target_dir);
        let stored_name = NasStore::unique_physical_name(target_dir, desired_name);
        let dest = target_dir.join(stored_name);
        if fs::canonicalize(&src).ok() == fs::canonicalize(&dest).ok() {
            return Some(file.clone());
        }
        let ok = if fs::rename(&src, &dest).is_ok() {
            true
        } else if fs::copy(&src, &dest).is_ok() {
            let _ = fs::remove_file(&src);
            true
        } else {
            false
        };
        if !ok {
            return None;
        }
        let rel = self.store.rel_path_of(&dest);
        self.store.update_rel_path(&file.id, &rel);
        self.store.file_by_id(&file.id)
    }

    fn handle_files(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        match (rest, req.method.as_str()) {
            (["upload"], "POST") => {
                let body_file = req
                    .body_file
                    .as_ref()
                    .ok_or_else(|| ApiErr::new(400, "VALIDATION_ERROR", "Missing upload body"))?;
                let len = fs::metadata(body_file).map(|m| m.len()).unwrap_or(0);
                if len > 512 * 1024 * 1024 {
                    return Err(ApiErr::new(
                        413,
                        "PAYLOAD_TOO_LARGE",
                        "Multipart upload too large; use chunked upload for large files",
                    ));
                }
                let ctype = req.header("content-type").unwrap_or("");
                let boundary = ctype
                    .split_once("boundary=")
                    .map(|(_, b)| b.trim().trim_matches('"').to_string())
                    .filter(|b| !b.is_empty())
                    .ok_or_else(|| {
                        ApiErr::new(400, "VALIDATION_ERROR", "Missing multipart boundary")
                    })?;
                let bytes = fs::read(body_file)
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", format!("Read error: {e}")))?;
                let parts = parse_multipart(&bytes, &boundary);
                let file_part = parts
                    .iter()
                    .find(|p| p.filename.is_some())
                    .ok_or_else(|| {
                        ApiErr::new(422, "VALIDATION_ERROR", "No file part in upload")
                    })?;
                let fname = file_part.filename.clone().unwrap();
                let folder_id = parts
                    .iter()
                    .find(|p| p.name == "folder_id")
                    .map(|p| String::from_utf8_lossy(&p.data).trim().to_string())
                    .filter(|s| !s.is_empty() && s != "null");

                let tmp = self
                    .store
                    .paths()
                    .tmp_dir()
                    .join(format!("pn-upload-{}.part", new_id()));
                let track_id = self.runtime.start_transfer(
                    &fname,
                    TransferDirection::Upload,
                    file_part.data.len() as i64,
                    &auth.user.username,
                    &req.remote_ip,
                    None,
                );
                let res = (|| -> Result<FileRow, ApiErr> {
                    fs::write(&tmp, &file_part.data)
                        .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", format!("{e}")))?;
                    self.runtime.update_transfer(
                        &track_id,
                        file_part.data.len() as i64,
                        Some(file_part.data.len() as i64),
                    );
                    self.store_uploaded_file(
                        &auth,
                        &tmp,
                        &fname,
                        folder_id.as_deref(),
                        file_part.content_type.as_deref(),
                    )
                })();
                let _ = fs::remove_file(&tmp);
                match res {
                    Ok(row) => {
                        self.runtime.finish_transfer(
                            &track_id,
                            LiveTransferStatus::Completed,
                            Some(row.size_bytes),
                            None,
                        );
                        self.store.log_audit(
                            Some(&auth.user.id),
                            Some(&auth.device_id),
                            "file.upload",
                            Some("file"),
                            Some(&row.id),
                            "success",
                            Some(&format!("Uploaded '{}'", row.name)),
                            Some(&req.remote_ip),
                        );
                        Ok(RouteAction::Json(201, file_dto_json(&row)))
                    }
                    Err(e) => {
                        self.runtime.finish_transfer(
                            &track_id,
                            LiveTransferStatus::Failed,
                            None,
                            Some(e.message.clone()),
                        );
                        Err(e)
                    }
                }
            }
            (["search"], "GET") => {
                let q = req
                    .q("q")
                    .filter(|s| !s.is_empty())
                    .ok_or_else(|| ApiErr::new(422, "VALIDATION_ERROR", "Query required"))?;
                let scope = if is_admin(&auth.user) {
                    None
                } else {
                    Some(auth.user.id.as_str())
                };
                let (folders, files) = self.store.search_files(scope, q);
                let vis_folders: Vec<Value> = folders
                    .into_iter()
                    .filter(|f| is_admin(&auth.user) || self.folder_readable(&auth.user, f))
                    .map(|f| folder_dto_json(&f))
                    .collect();
                let vis_files: Vec<Value> = files
                    .into_iter()
                    .filter(|f| self.can_read_file(&auth.user, f))
                    .map(|f| file_dto_json(&f))
                    .collect();
                Ok(RouteAction::Json(
                    200,
                    json!({"query": q, "folders": vis_folders, "files": vis_files}),
                ))
            }
            (["recent"], "GET") => {
                let mode = req.q_or("mode", "all");
                let mut files = if is_admin(&auth.user) {
                    self.store.all_files(500)
                } else {
                    self.store
                        .files_by_owner(&auth.user.id, Some(false), None)
                };
                files.retain(|f| !f.is_trashed && self.can_read_file(&auth.user, f));
                match mode {
                    "opened" => files.sort_by(|a, b| {
                        b.last_accessed_at
                            .as_deref()
                            .unwrap_or("")
                            .cmp(a.last_accessed_at.as_deref().unwrap_or(""))
                    }),
                    "uploaded" => files.sort_by(|a, b| b.created_at.cmp(&a.created_at)),
                    "modified" => files.sort_by(|a, b| b.updated_at.cmp(&a.updated_at)),
                    _ => files.sort_by(|a, b| {
                        let ka = a.last_accessed_at.as_deref().unwrap_or(&a.updated_at);
                        let kb = b.last_accessed_at.as_deref().unwrap_or(&b.updated_at);
                        kb.cmp(ka)
                    }),
                }
                let arr: Vec<Value> = files.into_iter().take(40).map(|f| file_dto_json(&f)).collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["starred"], "GET") => {
                let arr: Vec<Value> = self
                    .store
                    .files_by_owner(&auth.user.id, Some(false), Some(true))
                    .into_iter()
                    .map(|f| file_dto_json(&f))
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["trash"], "GET") => {
                let arr: Vec<Value> = self
                    .store
                    .files_by_owner(&auth.user.id, Some(true), None)
                    .into_iter()
                    .map(|f| file_dto_json(&f))
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            ([fid], "GET") => {
                let file = self
                    .store
                    .file_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                if !self.can_read_file(&auth.user, &file) {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "No read access to this file",
                    ));
                }
                Ok(RouteAction::Json(200, file_dto_json(&file)))
            }
            ([fid, "download"], "GET") => {
                let file = self
                    .store
                    .file_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                if file.is_trashed && file.owner_id != auth.user.id && !is_admin(&auth.user) {
                    return Err(ApiErr::new(404, "NOT_FOUND", "File not found"));
                }
                if !self.can_read_file(&auth.user, &file) {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "No read access to this file",
                    ));
                }
                let disk = self.store.resolve_file(&file.rel_path);
                if !disk.exists() {
                    return Err(ApiErr::new(
                        404,
                        "FILE_NOT_FOUND",
                        "Stored file is missing on disk",
                    ));
                }
                self.store.touch_file_accessed(&file.id);
                Ok(RouteAction::StreamFile {
                    path: disk,
                    mime: file.mime_type,
                    display_name: file.name,
                    inline: req.q("inline") == Some("true"),
                    etag: Some(file.sha256),
                    username: auth.user.username,
                })
            }
            ([fid], "PATCH") => {
                let body = req.body_json();
                let file = self
                    .store
                    .file_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                if !self.can_write_file(&auth.user, &file) {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "No write access to this file",
                    ));
                }
                let folder_provided = body.get("folder_id").is_some();
                let new_folder_id = if folder_provided {
                    jstr_opt(&body, "folder_id").filter(|s| !s.is_empty())
                } else {
                    None
                };
                if folder_provided {
                    if let Some(ref nf) = new_folder_id {
                        let dest = self.store.folder_by_id(nf).ok_or_else(|| {
                            ApiErr::new(404, "NOT_FOUND", "Target folder not found")
                        })?;
                        if !self.folder_readable(&auth.user, &dest) {
                            return Err(ApiErr::new(
                                403,
                                "FORBIDDEN",
                                "No access to target folder",
                            ));
                        }
                    }
                }
                let new_name = jstr_opt(&body, "name").map(|s| NasStore::sanitize_filename(&s));
                let mut updated = self
                    .store
                    .update_file(
                        &file.id,
                        new_name.as_deref(),
                        new_folder_id.as_deref(),
                        folder_provided,
                        jbool_opt(&body, "is_starred"),
                    )
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                if let Some(ref nn) = new_name {
                    if !nn.is_empty() && nn != &file.name {
                        let dir = if updated.is_trashed {
                            self.store.paths().trash_dir()
                        } else {
                            let cat = category_for(Some(&updated.mime_type), &updated.name);
                            self.store.category_dir(cat)
                        };
                        let cur = self.store.file_by_id(&file.id).unwrap_or_else(|| updated.clone());
                        if let Some(moved) = self.move_physical_file(&cur, &dir, &updated.name) {
                            updated = moved;
                        }
                    }
                }
                Ok(RouteAction::Json(200, file_dto_json(&updated)))
            }
            ([fid, "copy"], "POST") => {
                let body = req.body_json();
                let file = self
                    .store
                    .file_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                if !self.can_read_file(&auth.user, &file) {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "No read access to this file",
                    ));
                }
                let target_folder_id = jstr_opt(&body, "target_folder_id").filter(|s| !s.is_empty());
                if let Some(ref tfid) = target_folder_id {
                    let dest = self.store.folder_by_id(tfid).ok_or_else(|| {
                        ApiErr::new(404, "NOT_FOUND", "Target folder not found")
                    })?;
                    if !self.folder_readable(&auth.user, &dest) {
                        return Err(ApiErr::new(
                            403,
                            "FORBIDDEN",
                            "No access to target folder",
                        ));
                    }
                    if dest.owner_id != auth.user.id && !is_admin(&auth.user) {
                        return Err(ApiErr::new(
                            403,
                            "FORBIDDEN",
                            "Cannot copy into shared folder",
                        ));
                    }
                }
                let src = self.store.resolve_file(&file.rel_path);
                if !src.exists() {
                    return Err(ApiErr::new(
                        404,
                        "FILE_NOT_FOUND",
                        "Stored file is missing on disk",
                    ));
                }
                let requested = jstr_opt(&body, "new_name").unwrap_or_else(|| file.name.clone());
                let name =
                    self.store
                        .unique_file_name(&auth.user.id, target_folder_id.as_deref(), &requested);
                let tmp = self
                    .store
                    .paths()
                    .tmp_dir()
                    .join(format!("pn-copy-{}.part", new_id()));
                let copy_res = fs::copy(&src, &tmp);
                if let Err(e) = copy_res {
                    return Err(ApiErr::new(500, "INTERNAL_ERROR", format!("{e}")));
                }
                let row = self.store_uploaded_file(
                    &auth,
                    &tmp,
                    &name,
                    target_folder_id.as_deref(),
                    Some(&file.mime_type),
                );
                let _ = fs::remove_file(&tmp);
                Ok(RouteAction::Json(201, file_dto_json(&row?)))
            }
            ([fid], "DELETE") => {
                let file = self
                    .store
                    .file_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                if !self.can_write_file(&auth.user, &file) {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "No write access to this file",
                    ));
                }
                if req.q("permanent") == Some("true") {
                    let _ = fs::remove_file(self.store.resolve_file(&file.rel_path));
                    self.store.delete_file_row(&file.id);
                    self.store.log_audit(
                        Some(&auth.user.id),
                        Some(&auth.device_id),
                        "file.delete_permanent",
                        Some("file"),
                        Some(&file.id),
                        "success",
                        Some(&file.name),
                        Some(&req.remote_ip),
                    );
                } else {
                    self.move_physical_file(&file, &self.store.paths().trash_dir(), &file.name);
                    self.store.set_file_trashed(&file.id, true);
                    self.store.log_audit(
                        Some(&auth.user.id),
                        Some(&auth.device_id),
                        "file.trash",
                        Some("file"),
                        Some(&file.id),
                        "success",
                        Some(&file.name),
                        Some(&req.remote_ip),
                    );
                }
                Ok(RouteAction::Json(204, json!({})))
            }
            ([fid, "restore"], "POST") => {
                let file = self
                    .store
                    .file_by_id(fid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                if !is_admin(&auth.user) && file.owner_id != auth.user.id {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "No write access to this file",
                    ));
                }
                let cat = category_for(Some(&file.mime_type), &file.name);
                let dir = self.store.category_dir(cat);
                self.move_physical_file(&file, &dir, &file.name);
                self.store.set_file_trashed(&file.id, false);
                let updated = self
                    .store
                    .file_by_id(&file.id)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                Ok(RouteAction::Json(200, file_dto_json(&updated)))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Files endpoint not found")),
        }
    }

    fn handle_transfers(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        match (rest, req.method.as_str()) {
            ([], "GET") => {
                let arr: Vec<Value> = self
                    .store
                    .list_transfers(&auth.user.id)
                    .into_iter()
                    .map(|t| transfer_dto_json(&t))
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["upload", "init"], "POST") => {
                let body = req.body_json();
                let filename = NasStore::sanitize_filename(&jstr_or(&body, "filename", "upload.bin"));
                let total = jlong_opt(&body, "total_bytes").unwrap_or(0);
                let folder_id = jstr_opt(&body, "folder_id").filter(|s| !s.is_empty());
                if let Some(ref fid) = folder_id {
                    let folder = self
                        .store
                        .folder_by_id(fid)
                        .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Folder not found"))?;
                    if !self.folder_readable(&auth.user, &folder) {
                        return Err(ApiErr::new(403, "FORBIDDEN", "No access to folder"));
                    }
                }
                self.check_quota(&auth.user, total)?;
                let tmp_dir = self.store.paths().tmp_dir();
                let _ = fs::create_dir_all(&tmp_dir);
                let tmp = tmp_dir.join(format!("transfer-{}.part", new_id()));
                let _ = File::create(&tmp);
                let chunk_size = jlong_opt(&body, "chunk_size").unwrap_or(512 * 1024);
                let row = self
                    .store
                    .insert_transfer(
                        &auth.user.id,
                        folder_id.as_deref(),
                        &filename,
                        total,
                        chunk_size,
                        Some(&tmp.to_string_lossy()),
                        jstr_opt(&body, "mime_type").as_deref(),
                        jstr_opt(&body, "sha256_expected").as_deref(),
                    )
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                self.runtime.start_transfer(
                    &filename,
                    TransferDirection::Upload,
                    total,
                    &auth.user.username,
                    &req.remote_ip,
                    Some(row.id.clone()),
                );
                Ok(RouteAction::Json(201, transfer_dto_json(&row)))
            }
            ([tid, "chunk"], "PUT") => {
                let transfer = self
                    .store
                    .transfer_by_id(tid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Transfer not found"))?;
                if transfer.user_id != auth.user.id && !is_admin(&auth.user) {
                    return Err(ApiErr::new(403, "FORBIDDEN", "No access to transfer"));
                }
                let offset = req.q("offset").and_then(|v| v.parse::<u64>().ok()).unwrap_or(0);
                let tmp_path = transfer.tmp_path.clone().ok_or_else(|| {
                    ApiErr::new(500, "INTERNAL_ERROR", "Transfer temp file missing")
                })?;
                let body_file = req.body_file.as_ref().ok_or_else(|| {
                    ApiErr::new(400, "VALIDATION_ERROR", "Missing chunk body")
                })?;
                if let Some(p) = Path::new(&tmp_path).parent() {
                    let _ = fs::create_dir_all(p);
                }
                let mut f = OpenOptions::new()
                    .create(true)
                    .write(true)
                    .open(&tmp_path)
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", format!("{e}")))?;
                f.seek(SeekFrom::Start(offset))
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", format!("{e}")))?;
                let mut src = File::open(body_file)
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", format!("{e}")))?;
                std::io::copy(&mut src, &mut f)
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", format!("{e}")))?;
                let _ = f.flush();
                let current_len = fs::metadata(&tmp_path).map(|m| m.len() as i64).unwrap_or(0);
                self.runtime
                    .update_transfer(&transfer.id, current_len, Some(transfer.total_bytes));
                let updated = self.store.transfer_by_id(&transfer.id).unwrap_or(transfer);
                Ok(RouteAction::Json(
                    200,
                    json!({
                        "transfer_id": updated.id,
                        "offset": offset,
                        "transferred_bytes": current_len,
                        "total_bytes": updated.total_bytes,
                        "status": updated.status
                    }),
                ))
            }
            ([tid, "pause"], "POST") => {
                let transfer = self
                    .store
                    .transfer_by_id(tid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Transfer not found"))?;
                self.store
                    .update_transfer(&transfer.id, Some("paused"), None, None);
                let updated = self.store.transfer_by_id(tid).unwrap_or(transfer);
                Ok(RouteAction::Json(200, transfer_dto_json(&updated)))
            }
            ([tid, "cancel"], "POST") => {
                let transfer = self
                    .store
                    .transfer_by_id(tid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Transfer not found"))?;
                if let Some(ref p) = transfer.tmp_path {
                    let _ = fs::remove_file(p);
                }
                self.store.update_transfer(
                    &transfer.id,
                    Some("cancelled"),
                    None,
                    Some("Cancelled by user"),
                );
                self.runtime.finish_transfer(
                    &transfer.id,
                    LiveTransferStatus::Cancelled,
                    None,
                    Some("Cancelled by user".to_string()),
                );
                let updated = self.store.transfer_by_id(tid).unwrap_or(transfer);
                Ok(RouteAction::Json(200, transfer_dto_json(&updated)))
            }
            ([tid, "complete"], "POST") => {
                let transfer = self
                    .store
                    .transfer_by_id(tid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Transfer not found"))?;
                if transfer.user_id != auth.user.id && !is_admin(&auth.user) {
                    return Err(ApiErr::new(403, "FORBIDDEN", "No access to transfer"));
                }
                let tmp = PathBuf::from(transfer.tmp_path.as_deref().unwrap_or(""));
                if !tmp.exists() {
                    return Err(ApiErr::new(404, "NOT_FOUND", "Upload data missing"));
                }
                let len = fs::metadata(&tmp).map(|m| m.len() as i64).unwrap_or(0);
                if transfer.total_bytes > 0 && len < transfer.total_bytes {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        format!("Upload incomplete: {len} of {} bytes", transfer.total_bytes),
                    ));
                }
                if let Some(ref expected) = transfer.sha256_expected {
                    if !expected.trim().is_empty() {
                        let actual = sha256_file(&tmp).unwrap_or_default();
                        if !expected.eq_ignore_ascii_case(&actual) {
                            self.store.update_transfer(
                                &transfer.id,
                                Some("failed"),
                                None,
                                Some("SHA-256 mismatch"),
                            );
                            self.runtime.finish_transfer(
                                &transfer.id,
                                LiveTransferStatus::Failed,
                                None,
                                Some("SHA-256 mismatch".to_string()),
                            );
                            return Err(ApiErr::new(
                                422,
                                "VALIDATION_ERROR",
                                "File integrity check failed (SHA-256 mismatch)",
                            ));
                        }
                    }
                }
                let row = self.store_uploaded_file(
                    &auth,
                    &tmp,
                    &transfer.filename,
                    transfer.folder_id.as_deref(),
                    transfer.mime_type.as_deref(),
                )?;
                self.store
                    .update_transfer(&transfer.id, Some("completed"), Some(&row.id), None);
                self.runtime.finish_transfer(
                    &transfer.id,
                    LiveTransferStatus::Completed,
                    Some(row.size_bytes),
                    None,
                );
                let _ = fs::remove_file(&tmp);
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "file.upload",
                    Some("file"),
                    Some(&row.id),
                    "success",
                    Some(&format!("Uploaded '{}'", row.name)),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(200, file_dto_json(&row)))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Transfers endpoint not found")),
        }
    }

    fn handle_shares(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        match (rest, req.method.as_str()) {
            (["with-me"], "GET") => {
                let arr: Vec<Value> = self
                    .store
                    .list_shares_by_shared_with(&auth.user.id)
                    .into_iter()
                    .map(|s| self.share_dto_json(&s))
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["by-me"], "GET") => {
                let arr: Vec<Value> = self
                    .store
                    .list_shares_by_owner(&auth.user.id)
                    .into_iter()
                    .map(|s| self.share_dto_json(&s))
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            ([], "POST") => {
                let body = req.body_json();
                let item_type = jstr(&body, "item_type");
                let item_id = jstr(&body, "item_id");
                let with_id = jstr(&body, "shared_with_user_id").trim().to_string();
                let permission = jstr_or(&body, "permission", "read");
                let target_user = self
                    .store
                    .user_by_id(&with_id)
                    .or_else(|| self.store.user_by_username(&with_id))
                    .ok_or_else(|| {
                        ApiErr::new(404, "NOT_FOUND", format!("Target user '{with_id}' not found"))
                    })?;
                let item_name = if item_type == "file" {
                    let file = self
                        .store
                        .file_by_id(&item_id)
                        .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "File not found"))?;
                    if !is_admin(&auth.user) && file.owner_id != auth.user.id {
                        return Err(ApiErr::new(403, "FORBIDDEN", "Only owner can share"));
                    }
                    file.name
                } else if item_type == "folder" {
                    let folder = self
                        .store
                        .folder_by_id(&item_id)
                        .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Folder not found"))?;
                    if !is_admin(&auth.user) && folder.owner_id != auth.user.id {
                        return Err(ApiErr::new(403, "FORBIDDEN", "Only owner can share"));
                    }
                    folder.name
                } else {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "item_type must be file or folder",
                    ));
                };
                let share = self
                    .store
                    .insert_share(
                        &item_type,
                        &item_id,
                        &item_name,
                        &auth.user.id,
                        &target_user.id,
                        &permission,
                    )
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "share.create",
                    Some(&item_type),
                    Some(&item_id),
                    "success",
                    Some(&format!("Shared with {} ({permission})", target_user.username)),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(201, self.share_dto_json(&share)))
            }
            ([sid], "DELETE") => {
                let share = self
                    .store
                    .share_by_id(sid)
                    .ok_or_else(|| ApiErr::new(404, "NOT_FOUND", "Share not found"))?;
                if !is_admin(&auth.user) && share.owner_id != auth.user.id {
                    return Err(ApiErr::new(403, "FORBIDDEN", "Only owner can revoke"));
                }
                self.store.delete_share(&share.id);
                Ok(RouteAction::Json(204, json!({})))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Shares endpoint not found")),
        }
    }

    fn handle_notifications(&self, req: &HttpRequest) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        let limit = req
            .q("limit")
            .and_then(|v| v.parse::<usize>().ok())
            .unwrap_or(30)
            .clamp(1, 100);
        let my_shares = self.store.list_shares_by_shared_with(&auth.user.id);
        let shared_item_ids: HashSet<String> =
            my_shares.iter().map(|s| s.item_id.clone()).collect();
        let shared_folder_ids: HashSet<String> = my_shares
            .iter()
            .filter(|s| s.item_type == "folder")
            .map(|s| s.item_id.clone())
            .collect();

        let mut arr = Vec::new();
        for entry in self.store.list_audit(200) {
            let Some(title) = notif_title(&entry.action) else {
                continue;
            };
            let visible = entry.user_id.as_deref() == Some(auth.user.id.as_str())
                || is_admin(&auth.user)
                || ((entry.action == "share.create" || entry.action == "share.revoke")
                    && entry
                        .target_id
                        .as_ref()
                        .map(|id| shared_item_ids.contains(id))
                        .unwrap_or(false))
                || (entry.target_type.as_deref() == Some("file")
                    && entry
                        .target_id
                        .as_ref()
                        .map(|tid| {
                            shared_item_ids.contains(tid)
                                || self
                                    .store
                                    .file_by_id(tid)
                                    .map(|f| {
                                        f.owner_id == auth.user.id
                                            || f.folder_id
                                                .as_ref()
                                                .map(|fid| shared_folder_ids.contains(fid))
                                                .unwrap_or(false)
                                    })
                                    .unwrap_or(false)
                        })
                        .unwrap_or(false))
                || (entry.target_type.as_deref() == Some("folder")
                    && entry
                        .target_id
                        .as_ref()
                        .map(|id| shared_item_ids.contains(id))
                        .unwrap_or(false));
            if !visible {
                continue;
            }
            let msg = entry
                .detail
                .as_deref()
                .filter(|d| !d.trim().is_empty())
                .unwrap_or(title);
            arr.push(json!({
                "id": entry.id,
                "action": entry.action,
                "title": title,
                "message": msg,
                "target_type": entry.target_type,
                "target_id": entry.target_id,
                "actor_id": entry.user_id,
                "created_at": entry.created_at
            }));
            if arr.len() >= limit {
                break;
            }
        }
        Ok(RouteAction::Json(200, Value::Array(arr)))
    }

    fn resolve_root_path(&self, raw: Option<&str>) -> Result<PathBuf, ApiErr> {
        let default_root = if self.root_browse_anchor == Path::new("/storage") {
            "/storage/emulated/0"
        } else {
            self.root_browse_anchor.to_str().unwrap_or("/storage/emulated/0")
        };
        let requested = raw
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or(default_root);
        let canonical = fs::canonicalize(requested)
            .map_err(|_| ApiErr::new(400, "INVALID_PATH", "Invalid path"))?;
        let anchor = fs::canonicalize(&self.root_browse_anchor)
            .unwrap_or_else(|_| self.root_browse_anchor.clone());
        if canonical != anchor && !canonical.starts_with(&anchor) {
            return Err(ApiErr::new(
                403,
                "FORBIDDEN",
                "Path is outside phone storage",
            ));
        }
        Ok(canonical)
    }

    fn handle_root_browse(
        &self,
        req: &HttpRequest,
        auth: &AuthCtx,
        rest: &[&str],
    ) -> Result<RouteAction, ApiErr> {
        match (rest, req.method.as_str()) {
            (["browse"], "GET") => {
                let dir = self.resolve_root_path(req.q("path"))?;
                if !dir.exists() {
                    return Err(ApiErr::new(
                        404,
                        "NOT_FOUND",
                        format!("Folder not found: {}", dir.display()),
                    ));
                }
                if !dir.is_dir() {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Path is not a folder",
                    ));
                }
                let rd = fs::read_dir(&dir).map_err(|_| {
                    ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Cannot read this folder. Grant 'All files access' to Pock Agent in Server settings, then restart the server.",
                    )
                })?;
                let mut entries: Vec<(bool, String, PathBuf, fs::Metadata)> = Vec::new();
                for ent in rd.flatten() {
                    let p = ent.path();
                    if let Ok(meta) = ent.metadata() {
                        let name = ent.file_name().to_string_lossy().to_string();
                        entries.push((meta.is_dir(), name, p, meta));
                    }
                }
                entries.sort_by(|a, b| {
                    b.0.cmp(&a.0)
                        .then_with(|| a.1.to_ascii_lowercase().cmp(&b.1.to_ascii_lowercase()))
                });
                let json_entries: Vec<Value> = entries
                    .into_iter()
                    .take(1000)
                    .map(|(is_dir, name, p, meta)| {
                        let mtime = meta
                            .modified()
                            .ok()
                            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                            .map(|d| epoch_ms_to_iso(d.as_millis() as i64));
                        json!({
                            "name": name,
                            "path": p.to_string_lossy(),
                            "is_dir": is_dir,
                            "size_bytes": if is_dir { 0 } else { meta.len() as i64 },
                            "modified_at": mtime,
                            "mime_type": if is_dir { Value::Null } else { json!(mime_for(&name, None)) }
                        })
                    })
                    .collect();
                let parent_path = dir
                    .parent()
                    .map(|p| p.to_string_lossy().to_string());
                Ok(RouteAction::Json(
                    200,
                    json!({
                        "path": dir.to_string_lossy(),
                        "parent_path": parent_path,
                        "entries": json_entries
                    }),
                ))
            }
            (["download"], "GET") => {
                let target = self.resolve_root_path(req.q("path"))?;
                if !target.is_file() {
                    return Err(ApiErr::new(404, "NOT_FOUND", "File not found"));
                }
                let fname = target
                    .file_name()
                    .map(|n| n.to_string_lossy().to_string())
                    .unwrap_or_else(|| "file".to_string());
                Ok(RouteAction::StreamFile {
                    mime: mime_for(&fname, None),
                    display_name: fname,
                    path: target,
                    inline: req.q("inline") == Some("true"),
                    etag: None,
                    username: auth.user.username.clone(),
                })
            }
            (["mkdir"], "POST") => {
                let body = req.body_json();
                let parent = self.resolve_root_path(jstr_opt(&body, "parent_path").as_deref())?;
                if !parent.is_dir() {
                    return Err(ApiErr::new(404, "NOT_FOUND", "Parent folder not found"));
                }
                let name = NasStore::sanitize_filename(&jstr(&body, "name"));
                if name.is_empty() {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Folder name is required",
                    ));
                }
                let dest = parent.join(&name);
                if dest.exists() {
                    return Err(ApiErr::new(409, "CONFLICT", "Folder already exists"));
                }
                fs::create_dir_all(&dest).map_err(|_| {
                    ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Cannot create folder here (permission denied)",
                    )
                })?;
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "root.mkdir",
                    Some("folder"),
                    Some(&dest.to_string_lossy()),
                    "success",
                    Some(&dest.to_string_lossy()),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(201, root_entry_json(&dest)))
            }
            (["rename"], "POST") => {
                let body = req.body_json();
                let target = self.resolve_root_path(jstr_opt(&body, "path").as_deref())?;
                if !target.exists() {
                    return Err(ApiErr::new(404, "NOT_FOUND", "Not found"));
                }
                let new_name = NasStore::sanitize_filename(&jstr(&body, "new_name"));
                if new_name.is_empty() {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "New name is required",
                    ));
                }
                let parent = target
                    .parent()
                    .ok_or_else(|| ApiErr::new(400, "INVALID_PATH", "No parent directory"))?;
                let dest = parent.join(&new_name);
                if dest.exists() {
                    return Err(ApiErr::new(
                        409,
                        "CONFLICT",
                        "A file or folder with that name already exists",
                    ));
                }
                fs::rename(&target, &dest).map_err(|_| {
                    ApiErr::new(403, "FORBIDDEN", "Cannot rename here (permission denied)")
                })?;
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "root.rename",
                    Some("file"),
                    Some(&dest.to_string_lossy()),
                    "success",
                    Some(&format!("{} -> {}", target.display(), dest.display())),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(200, root_entry_json(&dest)))
            }
            (["delete"], "POST") => {
                let body = req.body_json();
                let target = self.resolve_root_path(jstr_opt(&body, "path").as_deref())?;
                if !target.exists() {
                    return Err(ApiErr::new(404, "NOT_FOUND", "Not found"));
                }
                if target == Path::new("/storage") || target == Path::new("/storage/emulated/0") {
                    return Err(ApiErr::new(
                        400,
                        "VALIDATION_ERROR",
                        "Refusing to delete the storage root",
                    ));
                }
                if target.is_dir() && jbool_opt(&body, "recursive") != Some(true) {
                    return Err(ApiErr::new(
                        409,
                        "CONFLICT",
                        "Folder is not empty — confirm recursive delete",
                    ));
                }
                let res = if target.is_dir() {
                    fs::remove_dir_all(&target)
                } else {
                    fs::remove_file(&target)
                };
                if res.is_err() {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Cannot delete here (permission denied)",
                    ));
                }
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "root.delete",
                    Some("file"),
                    Some(&target.to_string_lossy()),
                    "success",
                    Some(&target.to_string_lossy()),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(204, json!({})))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Root endpoint not found")),
        }
    }

    fn handle_admin(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        let auth = self.require_auth(req)?;
        self.require_admin(&auth)?;
        if rest.first().copied() == Some("root") {
            return self.handle_root_browse(req, &auth, &rest[1..]);
        }
        match (rest, req.method.as_str()) {
            (["monitor"], "GET") => {
                let (ram_total, ram_used, ram_pct) = self.read_ram_stats();
                let started = self.runtime.started_at_ms.load(Ordering::SeqCst);
                let uptime = if started > 0 {
                    ((now_ms() - started).max(0) as f64) / 1000.0
                } else {
                    0.0
                };
                let users = self.store.list_users();
                let active_users = users.iter().filter(|u| u.is_active).count();
                let auth_devices = self
                    .store
                    .list_devices(true, None)
                    .into_iter()
                    .filter(|d| d.is_authorized)
                    .count();
                let active_transfers = self
                    .store
                    .list_transfers(&auth.user.id)
                    .into_iter()
                    .filter(|t| t.status == "in_progress")
                    .count();
                let activity: Vec<Value> = self
                    .store
                    .list_audit(8)
                    .iter()
                    .map(audit_dto_json)
                    .collect();

                Ok(RouteAction::Json(
                    200,
                    json!({
                        "server_status": if self.runtime.running.load(Ordering::SeqCst) { "healthy" } else { "offline" },
                        "metrics": {
                            "uptime_seconds": uptime,
                            "cpu_load_percent": Value::Null,
                            "ram_total_bytes": ram_total,
                            "ram_used_bytes": ram_used,
                            "ram_used_percent": ram_pct,
                            "platform": "android-rust",
                            "python_version": "embedded-rust"
                        },
                        "volumes": self.volumes_json(),
                        "active_users_count": active_users,
                        "total_users_count": users.len(),
                        "authorized_devices_count": auth_devices,
                        "active_transfers_count": active_transfers,
                        "recent_warnings": [],
                        "recent_activity": activity
                    }),
                ))
            }
            (["storage"], "GET") => {
                self.store.reconcile_file_sizes(30_000);
                let usages = self.store.usage_for_all_users();
                let empty = Usage {
                    active_bytes: 0,
                    trash_bytes: 0,
                    active_count: 0,
                    trash_count: 0,
                };
                let users_arr: Vec<Value> = self
                    .store
                    .list_users()
                    .into_iter()
                    .map(|u| {
                        let us = usages.get(&u.id).unwrap_or(&empty);
                        json!({
                            "user_id": u.id,
                            "username": u.username,
                            "display_name": u.display_name,
                            "role": u.role,
                            "quota_bytes": u.quota_bytes,
                            "used_bytes": us.active_bytes,
                            "file_count": us.active_count,
                            "trash_bytes": us.trash_bytes,
                            "trash_file_count": us.trash_count
                        })
                    })
                    .collect();
                let active_bytes: i64 = usages.values().map(|u| u.active_bytes).sum();
                let trash_bytes: i64 = usages.values().map(|u| u.trash_bytes).sum();
                Ok(RouteAction::Json(
                    200,
                    json!({
                        "volumes": self.volumes_json(),
                        "users": users_arr,
                        "active_bytes": active_bytes,
                        "total_tracked_bytes": active_bytes + trash_bytes,
                        "trash_bytes": trash_bytes
                    }),
                ))
            }
            (["audit-logs"], "GET") => {
                let limit = req.q("limit").and_then(|v| v.parse::<i64>().ok()).unwrap_or(100);
                let arr: Vec<Value> = self
                    .store
                    .list_audit(limit)
                    .iter()
                    .map(audit_dto_json)
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["logs"], "GET") => {
                let lines_count = req
                    .q("lines")
                    .and_then(|v| v.parse::<usize>().ok())
                    .unwrap_or(150);
                let mut lines = self.runtime.logs_snapshot();
                lines.truncate(lines_count);
                Ok(RouteAction::Json(200, json!({"lines": lines})))
            }
            (["settings"], "GET") => {
                let mut list = self.store.list_settings();
                if !list.iter().any(|(k, _, _)| k == "sd_card_path") {
                    list.push(("sd_card_path".to_string(), String::new(), now_iso()));
                }
                let arr: Vec<Value> = list
                    .into_iter()
                    .map(|(k, v, u)| json!({"key": k, "value": v, "updated_at": u}))
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["settings", key], "PUT") => {
                let body = req.body_json();
                let val = jstr(&body, "value");
                self.store.set_setting(key, &val);
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "admin.setting_update",
                    Some("setting"),
                    Some(key),
                    "success",
                    Some(&val),
                    Some(&req.remote_ip),
                );
                let updated_at = self
                    .store
                    .list_settings()
                    .into_iter()
                    .find(|(k, _, _)| k == key)
                    .map(|(_, _, u)| u)
                    .unwrap_or_else(now_iso);
                Ok(RouteAction::Json(
                    200,
                    json!({"key": key, "value": val, "updated_at": updated_at}),
                ))
            }
            (["backups"], "POST") => {
                let include_files = req.q("include_files") == Some("true");
                let (name, dto) = self
                    .create_backup(include_files)
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                self.store.log_audit(
                    Some(&auth.user.id),
                    Some(&auth.device_id),
                    "admin.backup_create",
                    Some("backup"),
                    Some(&name),
                    "success",
                    Some(&name),
                    Some(&req.remote_ip),
                );
                Ok(RouteAction::Json(201, dto))
            }
            (["backups"], "GET") => {
                let mut files: Vec<PathBuf> = fs::read_dir(self.store.paths().backups_dir())
                    .ok()
                    .into_iter()
                    .flatten()
                    .flatten()
                    .map(|e| e.path())
                    .filter(|p| p.extension().and_then(|s| s.to_str()) == Some("zip"))
                    .collect();
                files.sort_by(|a, b| {
                    let ma = fs::metadata(a).and_then(|m| m.modified()).ok();
                    let mb = fs::metadata(b).and_then(|m| m.modified()).ok();
                    mb.cmp(&ma)
                });
                let arr: Vec<Value> = files.iter().map(|p| backup_dto_json(p)).collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["recovery", "reset"], "POST") => {
                let body = req.body_json();
                let target = self
                    .store
                    .user_by_username(&jstr(&body, "username"))
                    .ok_or_else(|| {
                        ApiErr::new(404, "USER_NOT_FOUND", "No account with that username")
                    })?;
                if target.role == "owner" && auth.user.role != "owner" {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Only the owner can reset the owner account's credentials",
                    ));
                }
                let new_pwd = jstr(&body, "new_password");
                if new_pwd.len() < 8 {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Password must be at least 8 characters",
                    ));
                }
                let updated = self
                    .store
                    .reset_credentials_local(
                        &target.username,
                        jstr_opt(&body, "new_username").as_deref(),
                        &new_pwd,
                        &format!("signed-in admin recovery by '{}'", auth.user.username),
                    )
                    .map_err(|e| ApiErr::new(409, "USERNAME_EXISTS", e))?
                    .ok_or_else(|| {
                        ApiErr::new(404, "USER_NOT_FOUND", "No account with that username")
                    })?;
                Ok(RouteAction::Json(
                    200,
                    json!({
                        "id": updated.id,
                        "username": updated.username,
                        "display_name": updated.display_name,
                        "email": updated.email,
                        "role": updated.role,
                        "is_active": updated.is_active,
                        "is_locked": false
                    }),
                ))
            }
            (["factory-reset"], "POST") => {
                if auth.user.role != "owner" {
                    return Err(ApiErr::new(
                        403,
                        "FORBIDDEN",
                        "Only the owner can factory-reset the server",
                    ));
                }
                let body = req.body_json();
                if jstr(&body, "confirmation").trim() != "RESET" {
                    return Err(ApiErr::new(
                        400,
                        "CONFIRMATION_REQUIRED",
                        "Type RESET to confirm wiping all data",
                    ));
                }
                if !verify_password(
                    &jstr(&body, "current_password"),
                    &auth.user.password_hash,
                    &auth.user.salt,
                ) {
                    return Err(ApiErr::new(
                        401,
                        "INVALID_PASSWORD",
                        "Current password is incorrect",
                    ));
                }
                let new_uname = jstr(&body, "new_username").trim().to_string();
                if new_uname.len() < 3 {
                    return Err(ApiErr::new(422, "VALIDATION_ERROR", "Username too short"));
                }
                let new_pwd = jstr(&body, "new_password");
                if new_pwd.len() < 8 {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Password must be at least 8 characters",
                    ));
                }
                let new_owner = self
                    .store
                    .factory_reset_local(
                        &new_uname,
                        &jstr_or(&body, "new_display_name", "Owner"),
                        &new_pwd,
                    )
                    .map_err(|e| ApiErr::new(500, "INTERNAL_ERROR", e))?;
                self.store.log_audit(
                    Some(&new_owner.id),
                    None,
                    "admin.factory_reset",
                    Some("user"),
                    Some(&new_owner.id),
                    "success",
                    Some(&format!(
                        "Factory reset via signed-in owner: fresh owner '{}'",
                        new_owner.username
                    )),
                    Some(&req.remote_ip),
                );
                let resp = self.issue_for_user(
                    req,
                    &new_owner,
                    &jstr_or(&body, "device_name", "Pock Agent"),
                    &jstr_or(&body, "device_type", "agent"),
                    &jstr_or(&body, "device_identifier", "pn-agent"),
                )?;
                Ok(RouteAction::Json(200, resp))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Admin endpoint not found")),
        }
    }

    fn movies_dir(&self) -> PathBuf {
        let dir = self.store.paths().storage_root.join("Movies");
        let _ = fs::create_dir_all(&dir);
        dir
    }

    fn handle_movies(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        if !is_lan_or_loopback(&req.remote_ip) {
            return Err(ApiErr::new(403, "FORBIDDEN", "Movies is LAN-only"));
        }
        let dir = self.movies_dir();
        match (rest, req.method.as_str()) {
            ([], "GET") => {
                let mut movies: Vec<(PathBuf, String, String, i64, i64)> = fs::read_dir(&dir)
                    .ok()
                    .into_iter()
                    .flatten()
                    .flatten()
                    .filter_map(|e| {
                        let p = e.path();
                        if !p.is_file() {
                            return None;
                        }
                        let name = e.file_name().to_string_lossy().to_string();
                        let ext = file_ext_lower(&name);
                        if !is_movie_ext(&ext) {
                            return None;
                        }
                        let meta = e.metadata().ok()?;
                        let mtime = meta
                            .modified()
                            .ok()
                            .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                            .map(|d| d.as_millis() as i64)
                            .unwrap_or(0);
                        Some((p, name, ext, meta.len() as i64, mtime))
                    })
                    .collect();
                movies.sort_by(|a, b| b.4.cmp(&a.4));
                let arr: Vec<Value> = movies
                    .into_iter()
                    .map(|(_, name, ext, size, mtime)| {
                        json!({
                            "name": name,
                            "title": jellyfin::clean_movie_title(&name),
                            "ext": ext,
                            "size": size,
                            "mtime": mtime
                        })
                    })
                    .collect();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            (["stream"], "GET") => {
                let name = req
                    .q("name")
                    .map(|s| s.trim())
                    .filter(|s| !s.is_empty())
                    .ok_or_else(|| {
                        ApiErr::new(400, "VALIDATION_ERROR", "Missing movie name")
                    })?;
                let target = dir.join(name);
                let dir_c = fs::canonicalize(&dir).unwrap_or_else(|_| dir.clone());
                let tgt_c = fs::canonicalize(&target)
                    .map_err(|_| ApiErr::new(404, "NOT_FOUND", "Movie not found"))?;
                if !tgt_c.starts_with(&dir_c) || !tgt_c.is_file() {
                    return Err(ApiErr::new(404, "NOT_FOUND", "Movie not found"));
                }
                let meta = fs::metadata(&tgt_c).ok();
                let len = meta.as_ref().map(|m| m.len()).unwrap_or(0);
                let mtime = meta
                    .as_ref()
                    .and_then(|m| m.modified().ok())
                    .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                    .map(|d| d.as_millis())
                    .unwrap_or(0);
                Ok(RouteAction::StreamFile {
                    mime: mime_for(name, Some("video/mp4")),
                    display_name: name.to_string(),
                    path: tgt_c,
                    inline: true,
                    etag: Some(format!("{len}-{mtime}")),
                    username: "movies".to_string(),
                })
            }
            (["thumb"], "GET") => {
                let name = req
                    .q("name")
                    .map(|s| s.trim())
                    .filter(|s| !s.is_empty())
                    .ok_or_else(|| {
                        ApiErr::new(400, "VALIDATION_ERROR", "Missing movie name")
                    })?;
                let target = dir.join(name);
                let dir_c = fs::canonicalize(&dir).unwrap_or_else(|_| dir.clone());
                let tgt_c = fs::canonicalize(&target)
                    .map_err(|_| ApiErr::new(404, "NOT_FOUND", "Movie not found"))?;
                if !tgt_c.starts_with(&dir_c) || !tgt_c.is_file() {
                    return Err(ApiErr::new(404, "NOT_FOUND", "Movie not found"));
                }
                let cache_dir = self.store.paths().internal_dir().join("movie_thumbs");
                let _ = fs::create_dir_all(&cache_dir);
                let meta = fs::metadata(&tgt_c).ok();
                let len = meta.as_ref().map(|m| m.len()).unwrap_or(0);
                let mtime = meta
                    .as_ref()
                    .and_then(|m| m.modified().ok())
                    .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                    .map(|d| d.as_millis())
                    .unwrap_or(0);
                let key = md5_hex(format!("{name}-{len}-{mtime}").as_bytes());
                let out_file = cache_dir.join(format!("{key}.jpg"));
                if !out_file.is_file() || fs::metadata(&out_file).map(|m| m.len()).unwrap_or(0) == 0
                {
                    let _guard = self.thumb_lock.lock().unwrap();
                    if !out_file.is_file() {
                        if let Some(ref ext_fn) = *self.thumb_extractor.lock().unwrap() {
                            let _ = ext_fn(&tgt_c, &out_file);
                        }
                    }
                }
                let bytes = fs::read(&out_file).map_err(|_| {
                    ApiErr::new(404, "THUMB_UNAVAILABLE", "No thumbnail available")
                })?;
                if bytes.is_empty() {
                    return Err(ApiErr::new(
                        404,
                        "THUMB_UNAVAILABLE",
                        "No thumbnail available",
                    ));
                }
                Ok(RouteAction::Raw(
                    200,
                    "OK",
                    "image/jpeg".to_string(),
                    bytes,
                ))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Movies endpoint not found")),
        }
    }

    fn msg_file(&self) -> PathBuf {
        self.store.paths().files_dir.join("quick_msg.json")
    }

    fn read_quick_msgs(&self) -> Vec<Value> {
        let p = self.msg_file();
        let Ok(txt) = fs::read_to_string(p) else {
            return vec![];
        };
        serde_json::from_str::<Vec<Value>>(&txt).unwrap_or_default()
    }

    fn write_quick_msgs(&self, arr: &[Value]) {
        let p = self.msg_file();
        let tmp = self.store.paths().files_dir.join("quick_msg.tmp");
        if fs::write(&tmp, serde_json::to_string(arr).unwrap_or_else(|_| "[]".to_string())).is_ok() {
            let _ = fs::rename(&tmp, &p);
        }
    }

    fn handle_quick_msg(&self, req: &HttpRequest, rest: &[&str]) -> Result<RouteAction, ApiErr> {
        if !is_lan_or_loopback(&req.remote_ip) {
            return Err(ApiErr::new(403, "FORBIDDEN", "Quick Msg is LAN-only"));
        }
        match (rest, req.method.as_str()) {
            ([], "GET") => {
                let _g = self.msg_lock.lock().unwrap();
                let arr = self.read_quick_msgs();
                Ok(RouteAction::Json(200, Value::Array(arr)))
            }
            ([], "POST") => {
                let body = req.body_json();
                let text = jstr(&body, "t").trim().to_string();
                if text.is_empty() {
                    return Err(ApiErr::new(422, "VALIDATION_ERROR", "Message is empty"));
                }
                if text.chars().count() > 1024 {
                    return Err(ApiErr::new(
                        422,
                        "VALIDATION_ERROR",
                        "Max 1024 characters",
                    ));
                }
                let entry = json!({
                    "i": new_id().replace('-', "").chars().take(6).collect::<String>(),
                    "t": text,
                    "ts": now_ms() / 1000
                });
                {
                    let _g = self.msg_lock.lock().unwrap();
                    let prev = self.read_quick_msgs();
                    let mut next = Vec::with_capacity(100);
                    next.push(entry.clone());
                    for item in prev.into_iter().take(99) {
                        next.push(item);
                    }
                    self.write_quick_msgs(&next);
                }
                Ok(RouteAction::Json(201, entry))
            }
            ([target_id], "DELETE") => {
                let _g = self.msg_lock.lock().unwrap();
                let next: Vec<Value> = self
                    .read_quick_msgs()
                    .into_iter()
                    .filter(|v| v.get("i").and_then(|x| x.as_str()) != Some(*target_id))
                    .collect();
                self.write_quick_msgs(&next);
                Ok(RouteAction::Json(200, json!({"ok": true})))
            }
            ([], "DELETE") => {
                let _g = self.msg_lock.lock().unwrap();
                self.write_quick_msgs(&[]);
                Ok(RouteAction::Json(200, json!({"ok": true})))
            }
            _ => Err(ApiErr::new(404, "NOT_FOUND", "Message endpoint not found")),
        }
    }

    fn create_backup(&self, include_files: bool) -> Result<(String, Value), String> {
        let stamp = now_iso().replace([':', '.'], "-");
        let name = format!("pocketnode-backup-{stamp}.zip");
        let backups_dir = self.store.paths().backups_dir();
        let _ = fs::create_dir_all(&backups_dir);
        let dest = backups_dir.join(&name);

        let users: Vec<Value> = self
            .store
            .list_users()
            .into_iter()
            .map(|u| {
                let mut obj = user_dto_json(&u, None);
                if let Some(m) = obj.as_object_mut() {
                    m.remove("used_bytes");
                }
                obj
            })
            .collect();
        let all_files = self.store.all_files(10_000);
        let files_json: Vec<Value> = all_files.iter().map(file_dto_json).collect();
        let manifest = json!({
            "created_at": now_iso(),
            "include_files": include_files,
            "users": users,
            "files": files_json
        });

        let out = File::create(&dest).map_err(|e| format!("Backup create failed: {e}"))?;
        let mut zip = ZipBuilder::new(BufWriter::new(out));
        zip.add_bytes("manifest.json", manifest.to_string().as_bytes())
            .map_err(|e| format!("{e}"))?;
        if include_files {
            for f in &all_files {
                let src = self.store.resolve_file(&f.rel_path);
                if let Ok(mut fh) = File::open(&src) {
                    let fname = src
                        .file_name()
                        .map(|n| n.to_string_lossy().to_string())
                        .unwrap_or_else(|| f.name.clone());
                    let _ = zip.add_file(&format!("data/{}/{fname}", f.owner_id), &mut fh);
                }
            }
        }
        let db_path = self.store.paths().db_path;
        if let Ok(mut dbf) = File::open(&db_path) {
            let _ = zip.add_file("pocketnode_nas.db", &mut dbf);
        }
        zip.finish().map_err(|e| format!("{e}"))?;

        Ok((name, backup_dto_json(&dest)))
    }

    fn read_ram_stats(&self) -> (i64, i64, f64) {
        if let Ok(meminfo) = fs::read_to_string("/proc/meminfo") {
            let mut total_kb = 0i64;
            let mut avail_kb = 0i64;
            for line in meminfo.lines() {
                if let Some(rest) = line.strip_prefix("MemTotal:") {
                    total_kb = rest
                        .split_whitespace()
                        .next()
                        .and_then(|v| v.parse().ok())
                        .unwrap_or(0);
                } else if let Some(rest) = line.strip_prefix("MemAvailable:") {
                    avail_kb = rest
                        .split_whitespace()
                        .next()
                        .and_then(|v| v.parse().ok())
                        .unwrap_or(0);
                }
            }
            if total_kb > 0 {
                let total = total_kb * 1024;
                let avail = avail_kb * 1024;
                let used = (total - avail).max(0);
                let pct = ((used * 10000 / total) as f64) / 100.0;
                return (total, used, pct);
            }
        }
        let g = self.ram_override.lock().unwrap();
        let total = g.0;
        let avail = g.1;
        let used = (total - avail).max(0);
        let pct = if total > 0 {
            ((used * 10000 / total) as f64) / 100.0
        } else {
            0.0
        };
        (total, used, pct)
    }

    pub fn volumes_json(&self) -> Vec<Value> {
        let mut arr = Vec::new();
        let pocketnode_bytes: i64 = self
            .store
            .usage_for_all_users()
            .values()
            .map(|u| u.total_bytes())
            .sum();
        let root_str = self.store.paths().storage_root.to_string_lossy().to_string();
        for (label, total, free) in self.store.storage_volumes() {
            arr.push(volume_dto_json(
                &label,
                total,
                free,
                total > 0,
                Some(&root_str),
                pocketnode_bytes,
            ));
        }
        let sd_path = self.store.get_setting("sd_card_path", "");
        if !sd_path.trim().is_empty() {
            let sd = Path::new(&sd_path);
            let mounted = sd.exists();
            let (total, free) = if mounted { stat_fs(sd) } else { (0, 0) };
            arr.push(volume_dto_json(
                "SD Card",
                total,
                free,
                mounted && total > 0,
                Some(&sd_path),
                0,
            ));
        }
        arr
    }

    fn share_dto_json(&self, s: &crate::store::ShareRow) -> Value {
        let owner_u = self
            .store
            .user_by_id(&s.owner_id)
            .map(|u| u.username)
            .unwrap_or_default();
        let with_u = s
            .shared_with_user_id
            .as_deref()
            .and_then(|id| self.store.user_by_id(id))
            .map(|u| u.username)
            .unwrap_or_default();
        json!({
            "id": s.id,
            "item_type": s.item_type,
            "item_id": s.item_id,
            "item_name": s.item_name,
            "owner_id": s.owner_id,
            "owner_username": owner_u,
            "shared_with_user_id": s.shared_with_user_id,
            "shared_with_username": with_u,
            "permission": s.permission,
            "expires_at": s.expires_at,
            "created_at": s.created_at
        })
    }

    fn stream_download(
        &self,
        writer: &mut BufWriter<TcpStream>,
        req: &HttpRequest,
        path: &Path,
        mime: &str,
        display_name: &str,
        inline: bool,
        etag: Option<&str>,
        username: &str,
    ) -> bool {
        if let Some(et) = etag {
            if let Some(inm) = req.header("if-none-match") {
                if inm.trim().trim_matches('"') == et {
                    let head = format!(
                        "HTTP/1.1 304 Not Modified\r\nETag: \"{et}\"\r\nAccess-Control-Allow-Origin: *\r\nContent-Length: 0\r\nConnection: keep-alive\r\n\r\n"
                    );
                    let _ = writer.write_all(head.as_bytes());
                    let _ = writer.flush();
                    return true;
                }
            }
        }
        let Ok(mut file) = File::open(path) else {
            return false;
        };
        let total = file.metadata().map(|m| m.len()).unwrap_or(0);
        let disp_type = if inline { "inline" } else { "attachment" };
        let safe_disp = display_name.replace('"', "_");
        let etag_hdr = etag
            .map(|e| format!("ETag: \"{e}\"\r\n"))
            .unwrap_or_default();

        let (status, reason, start, length, content_range_hdr) =
            if let Some(range_hdr) = req.header("range").filter(|r| r.starts_with("bytes=")) {
                let spec = &range_hdr[6..];
                let (s_str, e_str) = spec.split_once('-').unwrap_or((spec, ""));
                let start = if s_str.trim().is_empty() {
                    let suffix = e_str.trim().parse::<u64>().unwrap_or(0);
                    total.saturating_sub(suffix)
                } else {
                    s_str.trim().parse::<u64>().unwrap_or(0)
                };
                let end = if s_str.trim().is_empty() || e_str.trim().is_empty() {
                    total.saturating_sub(1)
                } else {
                    e_str
                        .trim()
                        .parse::<u64>()
                        .unwrap_or(total.saturating_sub(1))
                        .min(total.saturating_sub(1))
                };
                if total == 0 || start >= total || end < start {
                    let h = format!(
                        "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */{total}\r\nAccess-Control-Allow-Origin: *\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    );
                    let _ = writer.write_all(h.as_bytes());
                    let _ = writer.flush();
                    return false;
                }
                let len = end - start + 1;
                (
                    206u16,
                    "Partial Content",
                    start,
                    len,
                    format!("Content-Range: bytes {start}-{end}/{total}\r\n"),
                )
            } else {
                (200u16, "OK", 0, total, String::new())
            };

        let head = format!(
            "HTTP/1.1 {status} {reason}\r\n\
             Content-Type: {mime}\r\n\
             Content-Length: {length}\r\n\
             Accept-Ranges: bytes\r\n\
             {content_range_hdr}\
             {etag_hdr}\
             Content-Disposition: {disp_type}; filename=\"{safe_disp}\"\r\n\
             Access-Control-Allow-Origin: *\r\n\
             Connection: keep-alive\r\n\
             Keep-Alive: timeout=30, max=100\r\n\r\n"
        );
        if writer.write_all(head.as_bytes()).is_err() {
            return false;
        }
        if req.method == "HEAD" || length == 0 {
            let _ = writer.flush();
            return true;
        }

        let track_id = self.runtime.start_transfer(
            display_name,
            TransferDirection::Download,
            length as i64,
            username,
            &req.remote_ip,
            None,
        );
        if file.seek(SeekFrom::Start(start)).is_err() {
            self.runtime.finish_transfer(
                &track_id,
                LiveTransferStatus::Failed,
                None,
                Some("Seek failed".to_string()),
            );
            return false;
        }
        let mut buf = [0u8; 131_072];
        let mut sent = 0u64;
        while sent < length {
            let to_read = ((length - sent) as usize).min(buf.len());
            match file.read(&mut buf[..to_read]) {
                Ok(0) => break,
                Ok(n) => {
                    if writer.write_all(&buf[..n]).is_err() {
                        self.runtime.finish_transfer(
                            &track_id,
                            LiveTransferStatus::Cancelled,
                            Some(sent as i64),
                            Some("Client closed connection".to_string()),
                        );
                        return false;
                    }
                    sent += n as u64;
                    self.runtime
                        .update_transfer(&track_id, sent as i64, Some(length as i64));
                }
                Err(_) => {
                    self.runtime.finish_transfer(
                        &track_id,
                        LiveTransferStatus::Failed,
                        Some(sent as i64),
                        Some("Read error".to_string()),
                    );
                    return false;
                }
            }
        }
        let _ = writer.flush();
        self.runtime.finish_transfer(
            &track_id,
            LiveTransferStatus::Completed,
            Some(sent as i64),
            None,
        );
        true
    }
}

struct MultipartPart {
    name: String,
    filename: Option<String>,
    content_type: Option<String>,
    data: Vec<u8>,
}

fn find_subslice(haystack: &[u8], needle: &[u8], from: usize) -> Option<usize> {
    if needle.is_empty() {
        return Some(from);
    }
    haystack[from..]
        .windows(needle.len())
        .position(|w| w == needle)
        .map(|off| from + off)
}

fn parse_multipart(body: &[u8], boundary: &str) -> Vec<MultipartPart> {
    let delim = format!("--{boundary}").into_bytes();
    let mut parts = Vec::new();
    let Some(mut idx) = find_subslice(body, &delim, 0) else {
        return parts;
    };
    loop {
        let mut pos = idx + delim.len();
        if pos + 1 < body.len() && body[pos] == b'-' && body[pos + 1] == b'-' {
            break;
        }
        if pos + 1 < body.len() && body[pos] == b'\r' && body[pos + 1] == b'\n' {
            pos += 2;
        } else if pos < body.len() && body[pos] == b'\n' {
            pos += 1;
        }
        let Some(hdr_end) = find_subslice(body, b"\r\n\r\n", pos) else {
            break;
        };
        let hdr_text = String::from_utf8_lossy(&body[pos..hdr_end]);
        let content_start = hdr_end + 4;
        let Some(next_idx) = find_subslice(body, &delim, content_start) else {
            break;
        };
        let mut content_end = next_idx;
        if content_end >= 2 && body[content_end - 2] == b'\r' && body[content_end - 1] == b'\n' {
            content_end -= 2;
        }
        let mut name = String::new();
        let mut filename = None;
        let mut ctype = None;
        for line in hdr_text.lines() {
            let lower = line.to_ascii_lowercase();
            if lower.starts_with("content-disposition:") {
                if let Some(n) = extract_quoted_attr(line, "name=") {
                    name = n;
                }
                filename = extract_quoted_attr(line, "filename=");
            } else if lower.starts_with("content-type:") {
                ctype = line.split_once(':').map(|(_, v)| v.trim().to_string());
            }
        }
        parts.push(MultipartPart {
            name,
            filename,
            content_type: ctype,
            data: body[content_start..content_end].to_vec(),
        });
        idx = next_idx;
    }
    parts
}

fn extract_quoted_attr(line: &str, key: &str) -> Option<String> {
    let idx = line.find(key)?;
    let rest = &line[idx + key.len()..];
    let rest = rest.strip_prefix('"')?;
    let end = rest.find('"')?;
    Some(rest[..end].to_string())
}

fn spool_body(reader: &mut BufReader<TcpStream>, out: &Path, length: u64) -> std::io::Result<()> {
    let mut f = File::create(out)?;
    let mut rem = length;
    let mut buf = [0u8; 65_536];
    while rem > 0 {
        let to_read = (rem as usize).min(buf.len());
        let n = reader.read(&mut buf[..to_read])?;
        if n == 0 {
            break;
        }
        f.write_all(&buf[..n])?;
        rem -= n as u64;
    }
    f.flush()
}

fn write_json(
    writer: &mut BufWriter<TcpStream>,
    status: u16,
    val: &Value,
    keep_alive: bool,
) -> std::io::Result<()> {
    let bytes = val.to_string().into_bytes();
    write_raw(
        writer,
        status,
        reason_phrase(status),
        "application/json; charset=utf-8",
        &bytes,
        keep_alive,
    )
}

fn write_empty(writer: &mut BufWriter<TcpStream>, status: u16) -> std::io::Result<()> {
    let head = format!(
        "HTTP/1.1 {status} {}\r\n\
         Access-Control-Allow-Origin: *\r\n\
         Access-Control-Allow-Methods: GET, POST, PUT, PATCH, DELETE, OPTIONS\r\n\
         Access-Control-Allow-Headers: Authorization, Content-Type, Range, X-Emby-Authorization, X-Emby-Token, X-MediaBrowser-Token, X-Emby-Client, X-Emby-Device-Name, X-Emby-Device-Id, X-Emby-Client-Version\r\n\
         Access-Control-Max-Age: 86400\r\n\
         Content-Length: 0\r\n\
         Connection: close\r\n\r\n",
        reason_phrase(status)
    );
    writer.write_all(head.as_bytes())?;
    writer.flush()
}

fn write_raw(
    writer: &mut BufWriter<TcpStream>,
    status: u16,
    reason: &str,
    content_type: &str,
    body: &[u8],
    keep_alive: bool,
) -> std::io::Result<()> {
    let conn_hdr = if keep_alive {
        "Connection: keep-alive\r\nKeep-Alive: timeout=30, max=100\r\n"
    } else {
        "Connection: close\r\n"
    };
    let head = format!(
        "HTTP/1.1 {status} {reason}\r\n\
         Content-Type: {content_type}\r\n\
         Content-Length: {}\r\n\
         Access-Control-Allow-Origin: *\r\n\
         {conn_hdr}\r\n",
        body.len()
    );
    writer.write_all(head.as_bytes())?;
    writer.write_all(body)?;
    writer.flush()
}

fn reason_phrase(status: u16) -> &'static str {
    match status {
        200 => "OK",
        201 => "Created",
        204 => "No Content",
        304 => "Not Modified",
        400 => "Bad Request",
        401 => "Unauthorized",
        403 => "Forbidden",
        404 => "Not Found",
        409 => "Conflict",
        413 => "Payload Too Large",
        416 => "Range Not Satisfiable",
        422 => "Unprocessable Entity",
        _ => "Error",
    }
}

fn parse_query(qs: &str) -> HashMap<String, String> {
    let mut map = HashMap::new();
    if qs.trim().is_empty() {
        return map;
    }
    for pair in qs.split('&') {
        if pair.is_empty() {
            continue;
        }
        let (k, v) = pair.split_once('=').unwrap_or((pair, ""));
        map.insert(percent_decode(k), percent_decode(v));
    }
    map
}

fn percent_decode(raw: &str) -> String {
    let bytes = raw.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(hex_str) = std::str::from_utf8(&bytes[i + 1..i + 3]) {
                if let Ok(val) = u8::from_str_radix(hex_str, 16) {
                    out.push(val);
                    i += 3;
                    continue;
                }
            }
        } else if bytes[i] == b'+' {
            out.push(b' ');
            i += 1;
            continue;
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

fn is_admin(user: &UserRow) -> bool {
    user.role == "owner" || user.role == "admin"
}

fn is_loopback(ip: &str) -> bool {
    ip == "127.0.0.1" || ip == "::1" || ip == "0:0:0:0:0:0:0:1" || ip.starts_with("127.")
}

fn is_lan_or_loopback(ip: &str) -> bool {
    if is_loopback(ip) {
        return true;
    }
    let parts: Vec<&str> = ip.split('.').collect();
    if parts.len() != 4 {
        return false;
    }
    let Ok(a) = parts[0].parse::<u8>() else {
        return false;
    };
    let Ok(b) = parts[1].parse::<u8>() else {
        return false;
    };
    a == 10 || (a == 192 && b == 168) || (a == 172 && (16..=31).contains(&b)) || (a == 100 && (64..=127).contains(&b))
}

fn jstr(v: &Value, key: &str) -> String {
    v.get(key)
        .and_then(|x| x.as_str())
        .unwrap_or("")
        .to_string()
}

fn jstr_or(v: &Value, key: &str, default: &str) -> String {
    v.get(key)
        .and_then(|x| x.as_str())
        .filter(|s| !s.is_empty())
        .unwrap_or(default)
        .to_string()
}

fn jstr_opt(v: &Value, key: &str) -> Option<String> {
    v.get(key).and_then(|x| x.as_str()).map(|s| s.to_string())
}

fn jlong_opt(v: &Value, key: &str) -> Option<i64> {
    v.get(key).and_then(|x| x.as_i64())
}

fn jbool_opt(v: &Value, key: &str) -> Option<bool> {
    v.get(key).and_then(|x| x.as_bool())
}

fn user_summary_json(u: &UserRow, usage: Option<&Usage>) -> Value {
    json!({
        "id": u.id,
        "username": u.username,
        "display_name": u.display_name,
        "email": u.email,
        "role": u.role,
        "is_active": u.is_active,
        "quota_bytes": u.quota_bytes,
        "used_bytes": usage.map(|x| x.active_bytes).unwrap_or(0),
        "trash_bytes": usage.map(|x| x.trash_bytes).unwrap_or(0)
    })
}

fn user_dto_json(u: &UserRow, usage: Option<&Usage>) -> Value {
    json!({
        "id": u.id,
        "username": u.username,
        "display_name": u.display_name,
        "email": u.email,
        "role": u.role,
        "is_active": u.is_active,
        "quota_bytes": u.quota_bytes,
        "used_bytes": usage.map(|x| x.active_bytes).unwrap_or(0),
        "trash_bytes": usage.map(|x| x.trash_bytes).unwrap_or(0),
        "created_at": u.created_at,
        "updated_at": u.updated_at,
        "last_login_at": u.last_login_at
    })
}

fn device_dto_json(d: &crate::store::DeviceRow) -> Value {
    json!({
        "id": d.id,
        "user_id": d.user_id,
        "name": d.name,
        "device_type": d.device_type,
        "device_identifier": d.device_identifier,
        "tailscale_ip": d.tailscale_ip,
        "is_authorized": d.is_authorized,
        "last_seen_at": d.last_seen_at,
        "created_at": d.created_at,
        "revoked_at": d.revoked_at
    })
}

fn folder_dto_json(f: &FolderRow) -> Value {
    json!({
        "id": f.id,
        "owner_id": f.owner_id,
        "parent_id": f.parent_id,
        "name": f.name,
        "storage_root": f.storage_root,
        "is_shared_root": f.is_shared_root,
        "is_trashed": f.is_trashed,
        "created_at": f.created_at,
        "updated_at": f.updated_at
    })
}

fn file_dto_json(f: &FileRow) -> Value {
    json!({
        "id": f.id,
        "owner_id": f.owner_id,
        "folder_id": f.folder_id,
        "name": f.name,
        "storage_root": f.storage_root,
        "size_bytes": f.size_bytes,
        "mime_type": f.mime_type,
        "sha256": f.sha256,
        "is_starred": f.is_starred,
        "is_trashed": f.is_trashed,
        "created_at": f.created_at,
        "updated_at": f.updated_at,
        "last_accessed_at": f.last_accessed_at
    })
}

fn audit_dto_json(a: &crate::store::AuditRow) -> Value {
    json!({
        "id": a.id,
        "user_id": a.user_id,
        "device_id": a.device_id,
        "action": a.action,
        "target_type": a.target_type,
        "target_id": a.target_id,
        "status": a.status,
        "detail": a.detail,
        "ip_address": a.ip_address,
        "created_at": a.created_at
    })
}

fn transfer_dto_json(t: &crate::store::TransferRow) -> Value {
    let transferred = t
        .tmp_path
        .as_deref()
        .and_then(|p| fs::metadata(p).ok())
        .map(|m| m.len() as i64)
        .unwrap_or(0);
    json!({
        "id": t.id,
        "folder_id": t.folder_id,
        "file_id": t.file_id,
        "direction": t.direction,
        "filename": t.filename,
        "total_bytes": t.total_bytes,
        "transferred_bytes": transferred,
        "chunk_size": t.chunk_size,
        "status": t.status,
        "error_message": t.error_message,
        "updated_at": t.updated_at
    })
}

fn volume_dto_json(
    label: &str,
    total: i64,
    free: i64,
    mounted: bool,
    path: Option<&str>,
    pocketnode_bytes: i64,
) -> Value {
    let used = (total - free).max(0);
    let pct = if total > 0 {
        ((used * 10000 / total) as f64) / 100.0
    } else {
        0.0
    };
    json!({
        "id": if label.to_ascii_lowercase().contains("sd") { "sd_card" } else { "internal" },
        "label": label,
        "path": path,
        "configured": mounted,
        "mounted": mounted,
        "writable": mounted,
        "total_bytes": total,
        "used_bytes": used,
        "free_bytes": free,
        "used_percent": pct,
        "pocketnode_bytes": pocketnode_bytes,
        "low_storage": total > 0 && (free as f64) < (total as f64) * 0.05,
        "error": if mounted { Value::Null } else { json!("Not mounted") }
    })
}

fn backup_dto_json(file: &Path) -> Value {
    let name = file
        .file_name()
        .map(|n| n.to_string_lossy().to_string())
        .unwrap_or_default();
    let meta = fs::metadata(file).ok();
    let size = meta.as_ref().map(|m| m.len() as i64).unwrap_or(0);
    let mtime = meta
        .as_ref()
        .and_then(|m| m.modified().ok())
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| epoch_ms_to_iso(d.as_millis() as i64))
        .unwrap_or_else(now_iso);
    let sha = sha256_file(file).unwrap_or_default();
    json!({
        "filename": name,
        "path": file.to_string_lossy(),
        "size_bytes": size,
        "sha256": sha,
        "created_at": mtime
    })
}

fn root_entry_json(p: &Path) -> Value {
    let name = p
        .file_name()
        .map(|n| n.to_string_lossy().to_string())
        .unwrap_or_else(|| p.to_string_lossy().to_string());
    let meta = fs::metadata(p).ok();
    let is_dir = meta.as_ref().map(|m| m.is_dir()).unwrap_or(false);
    let size = if is_dir {
        0
    } else {
        meta.as_ref().map(|m| m.len() as i64).unwrap_or(0)
    };
    let mtime = meta
        .as_ref()
        .and_then(|m| m.modified().ok())
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| epoch_ms_to_iso(d.as_millis() as i64));
    json!({
        "name": name,
        "path": p.to_string_lossy(),
        "is_dir": is_dir,
        "size_bytes": size,
        "modified_at": mtime,
        "mime_type": if is_dir { Value::Null } else { json!(mime_for(&name, None)) }
    })
}

fn notif_title(action: &str) -> Option<&'static str> {
    Some(match action {
        "file.upload" | "file.upload_chunked" => "File uploaded",
        "file.copy" => "File copied",
        "file.update" => "File updated",
        "file.trash" => "Moved to trash",
        "file.restore" => "File restored",
        "file.delete_permanent" => "Deleted permanently",
        "folder.create" => "Folder created",
        "folder.update" => "Folder updated",
        "folder.trash" => "Folder moved to trash",
        "share.create" => "New share",
        "share.revoke" => "Share revoked",
        _ => return None,
    })
}

static GLOBAL_ENGINE: OnceLock<Arc<ServerEngine>> = OnceLock::new();

pub fn global_engine() -> Option<&'static Arc<ServerEngine>> {
    GLOBAL_ENGINE.get()
}

pub fn set_global_engine(eng: Arc<ServerEngine>) -> &'static Arc<ServerEngine> {
    GLOBAL_ENGINE.get_or_init(|| eng)
}
