use rusqlite::{params, Connection, OptionalExtension};
use serde::Serialize;
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use crate::categories::{category_for, ALL_CATEGORIES};
use crate::crypto::{
    epoch_ms_to_iso, generate_token, hash_password, hash_token, new_id, now_iso, now_ms,
};

pub const ACCESS_TTL_MS: i64 = 15 * 60 * 1000;
pub const REFRESH_TTL_MS: i64 = 30 * 24 * 60 * 60 * 1000;
pub const QR_TTL_MS: i64 = 120_000;

#[derive(Debug, Clone, Serialize)]
pub struct Usage {
    pub active_bytes: i64,
    pub trash_bytes: i64,
    pub active_count: i32,
    pub trash_count: i32,
}

impl Usage {
    pub fn total_bytes(&self) -> i64 {
        self.active_bytes + self.trash_bytes
    }
}

#[derive(Debug, Clone)]
pub struct UserRow {
    pub id: String,
    pub username: String,
    pub display_name: String,
    pub email: Option<String>,
    pub password_hash: String,
    pub salt: String,
    pub role: String,
    pub is_active: bool,
    pub quota_bytes: i64,
    pub created_at: String,
    pub updated_at: String,
    pub last_login_at: Option<String>,
}

#[derive(Debug, Clone)]
pub struct DeviceRow {
    pub id: String,
    pub user_id: String,
    pub name: String,
    pub device_type: String,
    pub device_identifier: String,
    pub tailscale_ip: Option<String>,
    pub is_authorized: bool,
    pub last_seen_at: Option<String>,
    pub created_at: String,
    pub revoked_at: Option<String>,
}

#[derive(Debug, Clone)]
pub struct SessionRow {
    pub id: String,
    pub user_id: String,
    pub device_id: String,
    pub ip_address: Option<String>,
    pub user_agent: Option<String>,
    pub created_at: String,
    pub access_expires_ms: i64,
    pub refresh_expires_ms: i64,
    pub revoked_at: Option<String>,
}

#[derive(Debug, Clone)]
pub struct FolderRow {
    pub id: String,
    pub owner_id: String,
    pub parent_id: Option<String>,
    pub name: String,
    pub storage_root: String,
    pub is_shared_root: bool,
    pub is_trashed: bool,
    pub created_at: String,
    pub updated_at: String,
}

#[derive(Debug, Clone)]
pub struct FileRow {
    pub id: String,
    pub owner_id: String,
    pub folder_id: Option<String>,
    pub name: String,
    pub storage_root: String,
    pub rel_path: String,
    pub size_bytes: i64,
    pub mime_type: String,
    pub sha256: String,
    pub is_starred: bool,
    pub is_trashed: bool,
    pub created_at: String,
    pub updated_at: String,
    pub last_accessed_at: Option<String>,
}

#[derive(Debug, Clone)]
pub struct ShareRow {
    pub id: String,
    pub item_type: String,
    pub item_id: String,
    pub item_name: String,
    pub owner_id: String,
    pub shared_with_user_id: Option<String>,
    pub permission: String,
    pub expires_at: Option<String>,
    pub created_at: String,
}

#[derive(Debug, Clone)]
pub struct AuditRow {
    pub id: String,
    pub user_id: Option<String>,
    pub device_id: Option<String>,
    pub action: String,
    pub target_type: Option<String>,
    pub target_id: Option<String>,
    pub status: String,
    pub detail: Option<String>,
    pub ip_address: Option<String>,
    pub created_at: String,
}

#[derive(Debug, Clone)]
pub struct TransferRow {
    pub id: String,
    pub user_id: String,
    pub folder_id: Option<String>,
    pub file_id: Option<String>,
    pub direction: String,
    pub filename: String,
    pub total_bytes: i64,
    pub chunk_size: i64,
    pub status: String,
    pub error_message: Option<String>,
    pub tmp_path: Option<String>,
    pub mime_type: Option<String>,
    pub sha256_expected: Option<String>,
    pub created_at: String,
    pub updated_at: String,
}

pub struct IssuedTokens {
    pub access: String,
    pub refresh: String,
    pub expires_in_seconds: i32,
    pub session_id: String,
}

#[derive(Debug, Clone)]
pub struct StorePaths {
    pub db_path: PathBuf,
    pub files_dir: PathBuf,
    pub storage_root: PathBuf,
    pub app_storage_root: PathBuf,
    pub visible_root: PathBuf,
    pub webapp_dir: PathBuf,
}

impl StorePaths {
    pub fn internal_dir(&self) -> PathBuf {
        self.storage_root.join(".pocketnode")
    }
    pub fn tmp_dir(&self) -> PathBuf {
        self.internal_dir().join("tmp")
    }
    pub fn backups_dir(&self) -> PathBuf {
        self.internal_dir().join("backups")
    }
    pub fn trash_dir(&self) -> PathBuf {
        self.internal_dir().join("trash")
    }
}

struct Inner {
    conn: Connection,
    paths: StorePaths,
    last_reconcile_ms: i64,
}

pub struct NasStore {
    inner: Mutex<Inner>,
}

impl NasStore {
    pub fn open(paths: StorePaths) -> Result<Self, String> {
        if let Some(parent) = paths.db_path.parent() {
            let _ = fs::create_dir_all(parent);
        }
        let conn = Connection::open(&paths.db_path).map_err(|e| format!("DB open failed: {e}"))?;
        let _ = conn.execute_batch("PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000;");
        init_schema(&conn)?;

        let store = Self {
            inner: Mutex::new(Inner {
                conn,
                paths,
                last_reconcile_ms: 0,
            }),
        };
        store.ensure_category_dirs();
        store.migrate_legacy_files();
        let _ = store.reconcile_file_sizes(0);
        Ok(store)
    }

    pub fn update_roots(&self, storage_root: PathBuf, app_storage_root: PathBuf, visible_root: PathBuf) {
        if let Ok(mut g) = self.inner.lock() {
            let changed = g.paths.storage_root != storage_root;
            g.paths.storage_root = storage_root;
            g.paths.app_storage_root = app_storage_root;
            g.paths.visible_root = visible_root;
            drop(g);
            if changed {
                self.ensure_category_dirs();
                self.migrate_legacy_files();
                let _ = self.reconcile_file_sizes(0);
            }
        }
    }

    pub fn paths(&self) -> StorePaths {
        self.inner.lock().unwrap().paths.clone()
    }

    pub fn ensure_category_dirs(&self) {
        let p = self.paths();
        for root in [&p.storage_root, &p.visible_root, &p.app_storage_root] {
            for cat in ALL_CATEGORIES {
                let _ = fs::create_dir_all(root.join(cat));
            }
        }
        let _ = fs::create_dir_all(p.tmp_dir());
        let _ = fs::create_dir_all(p.backups_dir());
        let _ = fs::create_dir_all(p.trash_dir());
    }

    pub fn category_dir(&self, category: &str) -> PathBuf {
        let dir = self.paths().storage_root.join(category);
        let _ = fs::create_dir_all(&dir);
        dir
    }

    pub fn sanitize_filename(raw: &str) -> String {
        let normalized = raw.replace('\\', "/");
        let base = normalized.rsplit('/').next().unwrap_or("").trim();
        let cleaned: String = base
            .chars()
            .map(|c| if c.is_control() || c == '"' { '_' } else { c })
            .collect();
        let trimmed = cleaned.trim();
        if trimmed.is_empty() {
            "upload.bin".to_string()
        } else {
            trimmed.chars().take(180).collect()
        }
    }

    pub fn unique_physical_name(dir: &Path, filename: &str) -> String {
        let safe = Self::sanitize_filename(filename);
        if !dir.join(&safe).exists() {
            return safe;
        }
        let (stem, ext) = match safe.rfind('.') {
            Some(pos) if pos > 0 => (&safe[..pos], &safe[pos..]),
            _ => (safe.as_str(), ""),
        };
        let mut i = 1usize;
        loop {
            let candidate = format!("{stem} ({i}){ext}");
            if !dir.join(&candidate).exists() {
                return candidate;
            }
            i += 1;
        }
    }

    pub fn rel_path_of(&self, file: &Path) -> String {
        let root = self.paths().storage_root;
        file.strip_prefix(&root)
            .unwrap_or(file)
            .to_string_lossy()
            .replace('\\', "/")
    }

    pub fn resolve_file(&self, rel_path: &str) -> PathBuf {
        let p = self.paths();
        let primary = p.storage_root.join(rel_path);
        if primary.exists() {
            return primary;
        }
        let alternate = if p.storage_root == p.app_storage_root {
            &p.visible_root
        } else {
            &p.app_storage_root
        };
        let alt = alternate.join(rel_path);
        if alt.exists() {
            return alt;
        }
        primary
    }

    pub fn update_rel_path(&self, file_id: &str, rel_path: &str) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "UPDATE files SET rel_path=?1, updated_at=?2 WHERE id=?3",
            params![rel_path, now_iso(), file_id],
        );
    }

    fn migrate_legacy_files(&self) {
        let (rows, p) = {
            let g = self.inner.lock().unwrap();
            let mut stmt = match g
                .conn
                .prepare("SELECT id, rel_path, is_trashed, name, mime_type FROM files")
            {
                Ok(s) => s,
                Err(_) => return,
            };
            let list: Vec<(String, String, bool, String, String)> = stmt
                .query_map([], |r| {
                    Ok((
                        r.get(0)?,
                        r.get(1)?,
                        r.get::<_, i64>(2)? != 0,
                        r.get(3)?,
                        r.get(4)?,
                    ))
                })
                .ok()
                .into_iter()
                .flatten()
                .flatten()
                .collect();
            (list, g.paths.clone())
        };

        let storage_canon = fs::canonicalize(&p.storage_root).unwrap_or_else(|_| p.storage_root.clone());
        for (id, rel_path, trashed, name, mime_type) in rows {
            let source = self.resolve_file(&rel_path);
            if !source.exists() {
                continue;
            }
            let src_canon = fs::canonicalize(&source).unwrap_or_else(|_| source.clone());
            let on_active = src_canon.starts_with(&storage_canon);
            let expected_dir = if trashed {
                ".pocketnode/trash"
            } else {
                category_for(Some(&mime_type), &name)
            };
            let current_dir = rel_path.split('/').next().unwrap_or("");
            if on_active && current_dir == expected_dir {
                continue;
            }
            if on_active && trashed && rel_path.starts_with(".pocketnode/trash/") {
                continue;
            }
            let target_dir = if trashed {
                p.trash_dir()
            } else {
                self.category_dir(expected_dir)
            };
            let _ = fs::create_dir_all(&target_dir);
            let stored_name = Self::unique_physical_name(&target_dir, &name);
            let dest = target_dir.join(stored_name);
            let moved = if fs::rename(&source, &dest).is_ok() {
                true
            } else if fs::copy(&source, &dest).is_ok() {
                let _ = fs::remove_file(&source);
                true
            } else {
                false
            };
            if moved {
                let new_rel = self.rel_path_of(&dest);
                self.update_rel_path(&id, &new_rel);
            }
        }
    }

    pub fn used_bytes(&self, user_id: &str) -> i64 {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT COALESCE(SUM(size_bytes),0) FROM files WHERE owner_id=?1 AND is_trashed=0",
                params![user_id],
                |r| r.get(0),
            )
            .unwrap_or(0)
    }

    pub fn usage_for_all_users(&self) -> HashMap<String, Usage> {
        let g = self.inner.lock().unwrap();
        let mut out = HashMap::new();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT owner_id,
                COALESCE(SUM(CASE WHEN is_trashed=0 THEN size_bytes ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=1 THEN size_bytes ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=0 THEN 1 ELSE 0 END),0),
                COALESCE(SUM(CASE WHEN is_trashed=1 THEN 1 ELSE 0 END),0)
             FROM files GROUP BY owner_id",
        ) else {
            return out;
        };
        if let Ok(rows) = stmt.query_map([], |r| {
            Ok((
                r.get::<_, String>(0)?,
                Usage {
                    active_bytes: r.get(1)?,
                    trash_bytes: r.get(2)?,
                    active_count: r.get(3)?,
                    trash_count: r.get(4)?,
                },
            ))
        }) {
            for row in rows.flatten() {
                out.insert(row.0, row.1);
            }
        }
        out
    }

    pub fn reconcile_file_sizes(&self, min_interval_ms: i64) -> i32 {
        let now = now_ms();
        let rows: Vec<(String, String, i64)> = {
            let mut g = self.inner.lock().unwrap();
            if min_interval_ms > 0 && now - g.last_reconcile_ms < min_interval_ms {
                return 0;
            }
            g.last_reconcile_ms = now;
            let Ok(mut stmt) = g.conn.prepare("SELECT id, rel_path, size_bytes FROM files") else {
                return 0;
            };
            stmt.query_map([], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))
                .ok()
                .into_iter()
                .flatten()
                .flatten()
                .collect()
        };

        let mut corrections = 0;
        for (id, rel_path, size) in rows {
            let physical = self.resolve_file(&rel_path);
            if !physical.is_file() {
                let g = self.inner.lock().unwrap();
                let _ = g.conn.execute("DELETE FROM files WHERE id=?1", params![id]);
                corrections += 1;
            } else if let Ok(meta) = fs::metadata(&physical) {
                let len = meta.len() as i64;
                if len != size {
                    let g = self.inner.lock().unwrap();
                    let _ = g.conn.execute(
                        "UPDATE files SET size_bytes=?1 WHERE id=?2",
                        params![len, id],
                    );
                    corrections += 1;
                }
            }
        }
        corrections
    }

    // ---------- users ----------

    pub fn needs_bootstrap(&self) -> bool {
        let g = self.inner.lock().unwrap();
        let count: i64 = g
            .conn
            .query_row("SELECT COUNT(*) FROM users", [], |r| r.get(0))
            .unwrap_or(0);
        count == 0
    }

    pub fn user_by_username(&self, username: &str) -> Option<UserRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, username, display_name, email, password_hash, salt, role, is_active, quota_bytes, created_at, updated_at, last_login_at
                 FROM users WHERE username=?1 COLLATE NOCASE",
                params![username.trim()],
                row_to_user,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn user_by_id(&self, id: &str) -> Option<UserRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, username, display_name, email, password_hash, salt, role, is_active, quota_bytes, created_at, updated_at, last_login_at
                 FROM users WHERE id=?1",
                params![id],
                row_to_user,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn insert_user(
        &self,
        username: &str,
        display_name: &str,
        email: Option<&str>,
        password: &str,
        role: &str,
        quota_bytes: i64,
    ) -> Result<UserRow, String> {
        let (hash, salt) = hash_password(password);
        let now = now_iso();
        let id = new_id();
        let uname = username.trim();
        let dname = if display_name.trim().is_empty() {
            uname
        } else {
            display_name.trim()
        };
        {
            let g = self.inner.lock().unwrap();
            g.conn
                .execute(
                    "INSERT INTO users(id, username, display_name, email, password_hash, salt, role, is_active, quota_bytes, created_at, updated_at, last_login_at)
                     VALUES(?1, ?2, ?3, ?4, ?5, ?6, ?7, 1, ?8, ?9, ?10, ?11)",
                    params![id, uname, dname, email, hash, salt, role, quota_bytes, now, now, now],
                )
                .map_err(|e| format!("Insert user failed: {e}"))?;
            let _ = fs::create_dir_all(g.paths.internal_dir().join("users").join(&id));
        }
        self.user_by_id(&id)
            .ok_or_else(|| "Created user missing".to_string())
    }

    pub fn list_users(&self) -> Vec<UserRow> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT id, username, display_name, email, password_hash, salt, role, is_active, quota_bytes, created_at, updated_at, last_login_at
             FROM users ORDER BY created_at ASC",
        ) else {
            return vec![];
        };
        stmt.query_map([], row_to_user)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn update_user(
        &self,
        id: &str,
        display_name: Option<&str>,
        role: Option<&str>,
        is_active: Option<bool>,
        quota_bytes: Option<i64>,
        password: Option<&str>,
        username: Option<&str>,
    ) -> Option<UserRow> {
        {
            let g = self.inner.lock().unwrap();
            let now = now_iso();
            let _ = g.conn.execute(
                "UPDATE users SET updated_at=?1 WHERE id=?2",
                params![now, id],
            );
            if let Some(u) = username {
                let _ = g.conn.execute("UPDATE users SET username=?1 WHERE id=?2", params![u, id]);
            }
            if let Some(d) = display_name {
                let _ = g.conn.execute("UPDATE users SET display_name=?1 WHERE id=?2", params![d, id]);
            }
            if let Some(r) = role {
                let _ = g.conn.execute("UPDATE users SET role=?1 WHERE id=?2", params![r, id]);
            }
            if let Some(a) = is_active {
                let _ = g.conn.execute(
                    "UPDATE users SET is_active=?1 WHERE id=?2",
                    params![if a { 1 } else { 0 }, id],
                );
            }
            if let Some(q) = quota_bytes {
                let _ = g.conn.execute("UPDATE users SET quota_bytes=?1 WHERE id=?2", params![q, id]);
            }
            if let Some(p) = password {
                let (h, s) = hash_password(p);
                let _ = g.conn.execute(
                    "UPDATE users SET password_hash=?1, salt=?2, failed_attempts=0, locked_until_ms=0 WHERE id=?3",
                    params![h, s, id],
                );
            }
        }
        self.user_by_id(id)
    }

    pub fn delete_user(&self, id: &str) -> bool {
        let g = self.inner.lock().unwrap();
        g.conn
            .execute("DELETE FROM users WHERE id=?1", params![id])
            .map(|n| n > 0)
            .unwrap_or(false)
    }

    pub fn record_failed_login(&self, user_id: &str, attempts: i32, locked_until_ms: i64) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "UPDATE users SET failed_attempts=?1, locked_until_ms=?2, updated_at=?3 WHERE id=?4",
            params![attempts, locked_until_ms, now_iso(), user_id],
        );
    }

    pub fn clear_failed_logins(&self, user_id: &str) {
        let g = self.inner.lock().unwrap();
        let now = now_iso();
        let _ = g.conn.execute(
            "UPDATE users SET failed_attempts=0, locked_until_ms=0, last_login_at=?1, updated_at=?2 WHERE id=?3",
            params![now, now, user_id],
        );
    }

    pub fn locked_until_ms(&self, user_id: &str) -> i64 {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT locked_until_ms FROM users WHERE id=?1",
                params![user_id],
                |r| r.get(0),
            )
            .unwrap_or(0)
    }

    // ---------- devices / sessions ----------

    pub fn upsert_device(
        &self,
        user_id: &str,
        name: &str,
        dev_type: &str,
        identifier: &str,
        ip: Option<&str>,
    ) -> Result<DeviceRow, String> {
        let existing_id: Option<String> = {
            let g = self.inner.lock().unwrap();
            let res: Option<(String, Option<String>, i64)> = g
                .conn
                .query_row(
                    "SELECT id, revoked_at, is_authorized FROM devices WHERE user_id=?1 AND device_identifier=?2",
                    params![user_id, identifier],
                    |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
                )
                .optional()
                .ok()
                .flatten();
            if let Some((id, revoked_at, is_auth)) = res {
                if revoked_at.is_some() || is_auth == 0 {
                    return Err("DEVICE_REVOKED".to_string());
                }
                let ts_ip = ip.filter(|s| s.starts_with("100."));
                if let Some(tip) = ts_ip {
                    let _ = g.conn.execute(
                        "UPDATE devices SET name=?1, device_type=?2, last_seen_at=?3, tailscale_ip=?4 WHERE id=?5",
                        params![name, dev_type, now_iso(), tip, id],
                    );
                } else {
                    let _ = g.conn.execute(
                        "UPDATE devices SET name=?1, device_type=?2, last_seen_at=?3 WHERE id=?4",
                        params![name, dev_type, now_iso(), id],
                    );
                }
                Some(id)
            } else {
                None
            }
        };

        if let Some(id) = existing_id {
            return self
                .device_by_id(&id)
                .ok_or_else(|| "Device missing".to_string());
        }

        let id = new_id();
        let now = now_iso();
        let ts_ip = ip.filter(|s| s.starts_with("100."));
        {
            let g = self.inner.lock().unwrap();
            g.conn
                .execute(
                    "INSERT INTO devices(id, user_id, name, device_type, device_identifier, tailscale_ip, is_authorized, last_seen_at, created_at)
                     VALUES(?1, ?2, ?3, ?4, ?5, ?6, 1, ?7, ?8)",
                    params![id, user_id, name, dev_type, identifier, ts_ip, now, now],
                )
                .map_err(|e| format!("Insert device failed: {e}"))?;
        }
        self.device_by_id(&id)
            .ok_or_else(|| "Device missing".to_string())
    }

    pub fn device_by_id(&self, id: &str) -> Option<DeviceRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, user_id, name, device_type, device_identifier, tailscale_ip, is_authorized, last_seen_at, created_at, revoked_at
                 FROM devices WHERE id=?1",
                params![id],
                row_to_device,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn list_devices(&self, all: bool, user_id: Option<&str>) -> Vec<DeviceRow> {
        let g = self.inner.lock().unwrap();
        if all || user_id.is_none() {
            let Ok(mut stmt) = g.conn.prepare(
                "SELECT id, user_id, name, device_type, device_identifier, tailscale_ip, is_authorized, last_seen_at, created_at, revoked_at
                 FROM devices ORDER BY created_at DESC",
            ) else {
                return vec![];
            };
            stmt.query_map([], row_to_device)
                .ok()
                .into_iter()
                .flatten()
                .flatten()
                .collect()
        } else {
            let Ok(mut stmt) = g.conn.prepare(
                "SELECT id, user_id, name, device_type, device_identifier, tailscale_ip, is_authorized, last_seen_at, created_at, revoked_at
                 FROM devices WHERE user_id=?1 ORDER BY created_at DESC",
            ) else {
                return vec![];
            };
            stmt.query_map(params![user_id.unwrap()], row_to_device)
                .ok()
                .into_iter()
                .flatten()
                .flatten()
                .collect()
        }
    }

    pub fn set_device_authorized(&self, device_id: &str, authorized: bool) {
        let g = self.inner.lock().unwrap();
        let revoked_at: Option<String> = if authorized { None } else { Some(now_iso()) };
        let _ = g.conn.execute(
            "UPDATE devices SET is_authorized=?1, revoked_at=?2 WHERE id=?3",
            params![if authorized { 1 } else { 0 }, revoked_at, device_id],
        );
        if !authorized {
            let _ = g.conn.execute(
                "UPDATE sessions SET revoked_at=?1 WHERE device_id=?2 AND revoked_at IS NULL",
                params![now_iso(), device_id],
            );
        }
    }

    pub fn issue_session(
        &self,
        user_id: &str,
        device_id: &str,
        ip: Option<&str>,
        ua: Option<&str>,
    ) -> Result<IssuedTokens, String> {
        let access = generate_token();
        let refresh = generate_token();
        let now = now_ms();
        let session_id = new_id();
        let ua_trunc = ua.map(|s| s.chars().take(255).collect::<String>());
        let g = self.inner.lock().unwrap();
        g.conn
            .execute(
                "INSERT INTO sessions(id, user_id, device_id, access_hash, refresh_hash, access_expires_ms, refresh_expires_ms, ip_address, user_agent, created_at)
                 VALUES(?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)",
                params![
                    session_id,
                    user_id,
                    device_id,
                    hash_token(&access),
                    hash_token(&refresh),
                    now + ACCESS_TTL_MS,
                    now + REFRESH_TTL_MS,
                    ip,
                    ua_trunc,
                    now_iso()
                ],
            )
            .map_err(|e| format!("Issue session failed: {e}"))?;
        Ok(IssuedTokens {
            access,
            refresh,
            expires_in_seconds: (ACCESS_TTL_MS / 1000) as i32,
            session_id,
        })
    }

    pub fn session_by_access(&self, raw_access: &str) -> Option<SessionRow> {
        let g = self.inner.lock().unwrap();
        let row = g
            .conn
            .query_row(
                "SELECT id, user_id, device_id, ip_address, user_agent, created_at, access_expires_ms, refresh_expires_ms, revoked_at
                 FROM sessions WHERE access_hash=?1",
                params![hash_token(raw_access)],
                row_to_session,
            )
            .optional()
            .ok()
            .flatten()?;
        if row.revoked_at.is_some() || row.access_expires_ms <= now_ms() {
            return None;
        }
        Some(row)
    }

    pub fn session_by_refresh(&self, raw_refresh: &str) -> Option<SessionRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, user_id, device_id, ip_address, user_agent, created_at, access_expires_ms, refresh_expires_ms, revoked_at
                 FROM sessions WHERE refresh_hash=?1",
                params![hash_token(raw_refresh)],
                row_to_session,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn revoke_session(&self, session_id: &str) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "UPDATE sessions SET revoked_at=?1 WHERE id=?2",
            params![now_iso(), session_id],
        );
    }

    pub fn list_sessions(&self, user_id: &str) -> Vec<SessionRow> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT id, user_id, device_id, ip_address, user_agent, created_at, access_expires_ms, refresh_expires_ms, revoked_at
             FROM sessions WHERE user_id=?1 ORDER BY created_at DESC LIMIT 50",
        ) else {
            return vec![];
        };
        stmt.query_map(params![user_id], row_to_session)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    // ---------- folders / files ----------

    pub fn insert_folder(
        &self,
        owner_id: &str,
        parent_id: Option<&str>,
        name: &str,
        storage_root: &str,
    ) -> Result<FolderRow, String> {
        let now = now_iso();
        let id = new_id();
        {
            let g = self.inner.lock().unwrap();
            g.conn
                .execute(
                    "INSERT INTO folders(id, owner_id, parent_id, name, storage_root, created_at, updated_at)
                     VALUES(?1, ?2, ?3, ?4, ?5, ?6, ?7)",
                    params![id, owner_id, parent_id, name, storage_root, now, now],
                )
                .map_err(|e| format!("Insert folder failed: {e}"))?;
        }
        self.folder_by_id(&id)
            .ok_or_else(|| "Folder missing".to_string())
    }

    pub fn folder_by_id(&self, id: &str) -> Option<FolderRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, owner_id, parent_id, name, storage_root, is_shared_root, is_trashed, created_at, updated_at
                 FROM folders WHERE id=?1",
                params![id],
                row_to_folder,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn list_folders(
        &self,
        owner_id: Option<&str>,
        parent_id: Option<&str>,
        include_trashed: bool,
    ) -> Vec<FolderRow> {
        let g = self.inner.lock().unwrap();
        let mut clauses = Vec::new();
        let mut values: Vec<rusqlite::types::Value> = Vec::new();
        if let Some(oid) = owner_id {
            clauses.push("owner_id=?".to_string());
            values.push(oid.to_string().into());
        }
        if !include_trashed {
            clauses.push("is_trashed=0".to_string());
        }
        if let Some(pid) = parent_id {
            clauses.push("parent_id=?".to_string());
            values.push(pid.to_string().into());
        } else {
            clauses.push("parent_id IS NULL".to_string());
        }
        let sql = format!(
            "SELECT id, owner_id, parent_id, name, storage_root, is_shared_root, is_trashed, created_at, updated_at
             FROM folders WHERE {} ORDER BY name COLLATE NOCASE ASC",
            clauses.join(" AND ")
        );
        let Ok(mut stmt) = g.conn.prepare(&sql) else {
            return vec![];
        };
        stmt.query_map(rusqlite::params_from_iter(values.iter()), row_to_folder)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn update_folder(
        &self,
        id: &str,
        name: Option<&str>,
        parent_id: Option<&str>,
        parent_provided: bool,
    ) -> Option<FolderRow> {
        {
            let g = self.inner.lock().unwrap();
            let _ = g.conn.execute(
                "UPDATE folders SET updated_at=?1 WHERE id=?2",
                params![now_iso(), id],
            );
            if let Some(n) = name {
                let _ = g.conn.execute("UPDATE folders SET name=?1 WHERE id=?2", params![n, id]);
            }
            if parent_provided {
                let _ = g.conn.execute(
                    "UPDATE folders SET parent_id=?1 WHERE id=?2",
                    params![parent_id, id],
                );
            }
        }
        self.folder_by_id(id)
    }

    pub fn trash_folder(&self, id: &str) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "UPDATE folders SET is_trashed=1, updated_at=?1 WHERE id=?2",
            params![now_iso(), id],
        );
    }

    pub fn insert_file(
        &self,
        owner_id: &str,
        folder_id: Option<&str>,
        name: &str,
        rel_path: &str,
        size: i64,
        mime: &str,
        sha: &str,
    ) -> Result<FileRow, String> {
        let now = now_iso();
        let id = new_id();
        {
            let g = self.inner.lock().unwrap();
            g.conn
                .execute(
                    "INSERT INTO files(id, owner_id, folder_id, name, rel_path, size_bytes, mime_type, sha256, created_at, updated_at)
                     VALUES(?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)",
                    params![id, owner_id, folder_id, name, rel_path, size, mime, sha, now, now],
                )
                .map_err(|e| format!("Insert file failed: {e}"))?;
        }
        self.file_by_id(&id)
            .ok_or_else(|| "File missing".to_string())
    }

    pub fn file_by_id(&self, id: &str) -> Option<FileRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, owner_id, folder_id, name, storage_root, rel_path, size_bytes, mime_type, sha256, is_starred, is_trashed, created_at, updated_at, last_accessed_at
                 FROM files WHERE id=?1",
                params![id],
                row_to_file,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn list_files_in_folder(&self, owner_id: Option<&str>, folder_id: Option<&str>) -> Vec<FileRow> {
        let g = self.inner.lock().unwrap();
        let mut clauses = vec!["is_trashed=0".to_string()];
        let mut values: Vec<rusqlite::types::Value> = Vec::new();
        if let Some(fid) = folder_id {
            clauses.push("folder_id=?".to_string());
            values.push(fid.to_string().into());
        } else {
            clauses.push("folder_id IS NULL".to_string());
        }
        if let Some(oid) = owner_id {
            clauses.push("owner_id=?".to_string());
            values.push(oid.to_string().into());
        }
        let sql = format!(
            "SELECT id, owner_id, folder_id, name, storage_root, rel_path, size_bytes, mime_type, sha256, is_starred, is_trashed, created_at, updated_at, last_accessed_at
             FROM files WHERE {} ORDER BY name COLLATE NOCASE ASC",
            clauses.join(" AND ")
        );
        let Ok(mut stmt) = g.conn.prepare(&sql) else {
            return vec![];
        };
        stmt.query_map(rusqlite::params_from_iter(values.iter()), row_to_file)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn files_by_owner(&self, owner_id: &str, trashed: Option<bool>, starred: Option<bool>) -> Vec<FileRow> {
        let g = self.inner.lock().unwrap();
        let mut clauses = vec!["owner_id=?".to_string()];
        let mut values: Vec<rusqlite::types::Value> = vec![owner_id.to_string().into()];
        if let Some(t) = trashed {
            clauses.push("is_trashed=?".to_string());
            values.push((if t { 1i64 } else { 0i64 }).into());
        }
        if starred == Some(true) {
            clauses.push("is_starred=1".to_string());
        }
        let sql = format!(
            "SELECT id, owner_id, folder_id, name, storage_root, rel_path, size_bytes, mime_type, sha256, is_starred, is_trashed, created_at, updated_at, last_accessed_at
             FROM files WHERE {} ORDER BY updated_at DESC",
            clauses.join(" AND ")
        );
        let Ok(mut stmt) = g.conn.prepare(&sql) else {
            return vec![];
        };
        stmt.query_map(rusqlite::params_from_iter(values.iter()), row_to_file)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn all_files(&self, limit: i64) -> Vec<FileRow> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT id, owner_id, folder_id, name, storage_root, rel_path, size_bytes, mime_type, sha256, is_starred, is_trashed, created_at, updated_at, last_accessed_at
             FROM files WHERE is_trashed=0 ORDER BY updated_at DESC LIMIT ?1",
        ) else {
            return vec![];
        };
        stmt.query_map(params![limit], row_to_file)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn search_files(&self, owner_id: Option<&str>, query: &str) -> (Vec<FolderRow>, Vec<FileRow>) {
        let g = self.inner.lock().unwrap();
        let like = format!("%{query}%");
        let mut folders = Vec::new();
        let mut files = Vec::new();

        let (f_sql, f_vals): (String, Vec<rusqlite::types::Value>) = if let Some(oid) = owner_id {
            (
                "SELECT id, owner_id, parent_id, name, storage_root, is_shared_root, is_trashed, created_at, updated_at
                 FROM folders WHERE name LIKE ?1 COLLATE NOCASE AND is_trashed=0 AND owner_id=?2 ORDER BY name ASC"
                    .to_string(),
                vec![like.clone().into(), oid.to_string().into()],
            )
        } else {
            (
                "SELECT id, owner_id, parent_id, name, storage_root, is_shared_root, is_trashed, created_at, updated_at
                 FROM folders WHERE name LIKE ?1 COLLATE NOCASE AND is_trashed=0 ORDER BY name ASC"
                    .to_string(),
                vec![like.clone().into()],
            )
        };
        if let Ok(mut stmt) = g.conn.prepare(&f_sql) {
            if let Ok(rows) = stmt.query_map(rusqlite::params_from_iter(f_vals.iter()), row_to_folder) {
                folders.extend(rows.flatten());
            }
        }

        let (fi_sql, fi_vals): (String, Vec<rusqlite::types::Value>) = if let Some(oid) = owner_id {
            (
                "SELECT id, owner_id, folder_id, name, storage_root, rel_path, size_bytes, mime_type, sha256, is_starred, is_trashed, created_at, updated_at, last_accessed_at
                 FROM files WHERE name LIKE ?1 COLLATE NOCASE AND is_trashed=0 AND owner_id=?2 ORDER BY name ASC"
                    .to_string(),
                vec![like.into(), oid.to_string().into()],
            )
        } else {
            (
                "SELECT id, owner_id, folder_id, name, storage_root, rel_path, size_bytes, mime_type, sha256, is_starred, is_trashed, created_at, updated_at, last_accessed_at
                 FROM files WHERE name LIKE ?1 COLLATE NOCASE AND is_trashed=0 ORDER BY name ASC"
                    .to_string(),
                vec![like.into()],
            )
        };
        if let Ok(mut stmt) = g.conn.prepare(&fi_sql) {
            if let Ok(rows) = stmt.query_map(rusqlite::params_from_iter(fi_vals.iter()), row_to_file) {
                files.extend(rows.flatten());
            }
        }
        (folders, files)
    }

    pub fn update_file(
        &self,
        id: &str,
        name: Option<&str>,
        folder_id: Option<&str>,
        folder_provided: bool,
        starred: Option<bool>,
    ) -> Option<FileRow> {
        {
            let g = self.inner.lock().unwrap();
            let _ = g.conn.execute(
                "UPDATE files SET updated_at=?1 WHERE id=?2",
                params![now_iso(), id],
            );
            if let Some(n) = name {
                let _ = g.conn.execute("UPDATE files SET name=?1 WHERE id=?2", params![n, id]);
            }
            if folder_provided {
                let _ = g.conn.execute(
                    "UPDATE files SET folder_id=?1 WHERE id=?2",
                    params![folder_id, id],
                );
            }
            if let Some(s) = starred {
                let _ = g.conn.execute(
                    "UPDATE files SET is_starred=?1 WHERE id=?2",
                    params![if s { 1 } else { 0 }, id],
                );
            }
        }
        self.file_by_id(id)
    }

    pub fn set_file_trashed(&self, id: &str, trashed: bool) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "UPDATE files SET is_trashed=?1, updated_at=?2 WHERE id=?3",
            params![if trashed { 1 } else { 0 }, now_iso(), id],
        );
    }

    pub fn touch_file_accessed(&self, id: &str) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "UPDATE files SET last_accessed_at=?1 WHERE id=?2",
            params![now_iso(), id],
        );
    }

    pub fn delete_file_row(&self, id: &str) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute("DELETE FROM files WHERE id=?1", params![id]);
    }

    pub fn name_exists_in_folder(
        &self,
        owner_id: &str,
        folder_id: Option<&str>,
        name: &str,
    ) -> bool {
        let g = self.inner.lock().unwrap();
        let sql = if folder_id.is_some() {
            "SELECT 1 FROM files WHERE owner_id=?1 AND name=?2 COLLATE NOCASE AND is_trashed=0 AND folder_id=?3 LIMIT 1"
        } else {
            "SELECT 1 FROM files WHERE owner_id=?1 AND name=?2 COLLATE NOCASE AND is_trashed=0 AND folder_id IS NULL LIMIT 1"
        };
        if let Some(fid) = folder_id {
            g.conn
                .query_row(sql, params![owner_id, name, fid], |_| Ok(()))
                .is_ok()
        } else {
            g.conn
                .query_row(sql, params![owner_id, name], |_| Ok(()))
                .is_ok()
        }
    }

    pub fn folder_name_exists(&self, owner_id: &str, parent_id: Option<&str>, name: &str) -> bool {
        let g = self.inner.lock().unwrap();
        if let Some(pid) = parent_id {
            g.conn
                .query_row(
                    "SELECT 1 FROM folders WHERE owner_id=?1 AND name=?2 COLLATE NOCASE AND is_trashed=0 AND parent_id=?3 LIMIT 1",
                    params![owner_id, name, pid],
                    |_| Ok(()),
                )
                .is_ok()
        } else {
            g.conn
                .query_row(
                    "SELECT 1 FROM folders WHERE owner_id=?1 AND name=?2 COLLATE NOCASE AND is_trashed=0 AND parent_id IS NULL LIMIT 1",
                    params![owner_id, name],
                    |_| Ok(()),
                )
                .is_ok()
        }
    }

    pub fn unique_file_name(&self, owner_id: &str, folder_id: Option<&str>, raw_name: &str) -> String {
        let base = Self::sanitize_filename(raw_name);
        if !self.name_exists_in_folder(owner_id, folder_id, &base) {
            return base;
        }
        let (stem, ext) = match base.rfind('.') {
            Some(pos) if pos > 0 => (&base[..pos], &base[pos..]),
            _ => (base.as_str(), ""),
        };
        let mut i = 1usize;
        loop {
            let candidate = format!("{stem} ({i}){ext}");
            if !self.name_exists_in_folder(owner_id, folder_id, &candidate) {
                return candidate;
            }
            i += 1;
        }
    }

    // ---------- shares ----------

    pub fn insert_share(
        &self,
        item_type: &str,
        item_id: &str,
        item_name: &str,
        owner_id: &str,
        with_user_id: &str,
        permission: &str,
    ) -> Result<ShareRow, String> {
        let now = now_iso();
        let id = new_id();
        {
            let g = self.inner.lock().unwrap();
            g.conn
                .execute(
                    "INSERT INTO shares(id, item_type, item_id, item_name, owner_id, shared_with_user_id, permission, created_at)
                     VALUES(?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)",
                    params![id, item_type, item_id, item_name, owner_id, with_user_id, permission, now],
                )
                .map_err(|e| format!("Insert share failed: {e}"))?;
        }
        self.share_by_id(&id)
            .ok_or_else(|| "Share missing".to_string())
    }

    pub fn share_by_id(&self, id: &str) -> Option<ShareRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, item_type, item_id, item_name, owner_id, shared_with_user_id, permission, expires_at, created_at
                 FROM shares WHERE id=?1",
                params![id],
                row_to_share,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn list_shares_by_shared_with(&self, user_id: &str) -> Vec<ShareRow> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT id, item_type, item_id, item_name, owner_id, shared_with_user_id, permission, expires_at, created_at
             FROM shares WHERE shared_with_user_id=?1 ORDER BY created_at DESC",
        ) else {
            return vec![];
        };
        stmt.query_map(params![user_id], row_to_share)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn list_shares_by_owner(&self, owner_id: &str) -> Vec<ShareRow> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT id, item_type, item_id, item_name, owner_id, shared_with_user_id, permission, expires_at, created_at
             FROM shares WHERE owner_id=?1 ORDER BY created_at DESC",
        ) else {
            return vec![];
        };
        stmt.query_map(params![owner_id], row_to_share)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn delete_share(&self, id: &str) -> bool {
        let g = self.inner.lock().unwrap();
        g.conn
            .execute("DELETE FROM shares WHERE id=?1", params![id])
            .map(|n| n > 0)
            .unwrap_or(false)
    }

    pub fn share_permission_for(&self, user_id: &str, item_type: &str, item_id: &str) -> Option<String> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT permission FROM shares WHERE shared_with_user_id=?1 AND item_type=?2 AND item_id=?3",
                params![user_id, item_type, item_id],
                |r| r.get(0),
            )
            .optional()
            .ok()
            .flatten()
    }

    // ---------- audit / settings / qr / transfers ----------

    pub fn log_audit(
        &self,
        user_id: Option<&str>,
        device_id: Option<&str>,
        action: &str,
        target_type: Option<&str>,
        target_id: Option<&str>,
        status: &str,
        detail: Option<&str>,
        ip: Option<&str>,
    ) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "INSERT INTO audit_logs(id, user_id, device_id, action, target_type, target_id, status, detail, ip_address, created_at)
             VALUES(?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)",
            params![
                new_id(),
                user_id,
                device_id,
                action,
                target_type,
                target_id,
                status,
                detail,
                ip,
                now_iso()
            ],
        );
    }

    pub fn list_audit(&self, limit: i64) -> Vec<AuditRow> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT id, user_id, device_id, action, target_type, target_id, status, detail, ip_address, created_at
             FROM audit_logs ORDER BY created_at DESC LIMIT ?1",
        ) else {
            return vec![];
        };
        stmt.query_map(params![limit], row_to_audit)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn get_setting(&self, key: &str, default: &str) -> String {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row("SELECT value FROM settings WHERE key=?1", params![key], |r| {
                r.get::<_, String>(0)
            })
            .unwrap_or_else(|_| default.to_string())
    }

    pub fn set_setting(&self, key: &str, value: &str) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "INSERT OR REPLACE INTO settings(key, value, updated_at) VALUES(?1, ?2, ?3)",
            params![key, value, now_iso()],
        );
    }

    pub fn list_settings(&self) -> Vec<(String, String, String)> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g
            .conn
            .prepare("SELECT key, value, updated_at FROM settings ORDER BY key ASC")
        else {
            return vec![];
        };
        stmt.query_map([], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    pub fn create_qr_code(&self, user_id: &str, created_by: &str) -> Result<(String, i64), String> {
        let raw = generate_token();
        let expires = now_ms() + QR_TTL_MS;
        let g = self.inner.lock().unwrap();
        g.conn
            .execute(
                "INSERT INTO qr_codes(code_hash, user_id, created_by, expires_ms, used) VALUES(?1, ?2, ?3, ?4, 0)",
                params![hash_token(&raw), user_id, created_by, expires],
            )
            .map_err(|e| format!("Create QR code failed: {e}"))?;
        Ok((raw, expires))
    }

    pub fn redeem_qr_code(&self, raw_code: &str) -> Option<String> {
        let h = hash_token(raw_code);
        let g = self.inner.lock().unwrap();
        let (user_id, expires_ms, used): (String, i64, i64) = g
            .conn
            .query_row(
                "SELECT user_id, expires_ms, used FROM qr_codes WHERE code_hash=?1",
                params![h],
                |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
            )
            .optional()
            .ok()
            .flatten()?;
        if used != 0 || expires_ms <= now_ms() {
            return None;
        }
        let _ = g.conn.execute("UPDATE qr_codes SET used=1 WHERE code_hash=?1", params![h]);
        Some(user_id)
    }

    pub fn insert_transfer(
        &self,
        user_id: &str,
        folder_id: Option<&str>,
        filename: &str,
        total_bytes: i64,
        chunk_size: i64,
        tmp_path: Option<&str>,
        mime: Option<&str>,
        sha_expected: Option<&str>,
    ) -> Result<TransferRow, String> {
        let now = now_iso();
        let id = new_id();
        {
            let g = self.inner.lock().unwrap();
            g.conn
                .execute(
                    "INSERT INTO transfers(id, user_id, folder_id, direction, filename, total_bytes, chunk_size, status, tmp_path, mime_type, sha256_expected, created_at, updated_at)
                     VALUES(?1, ?2, ?3, 'upload', ?4, ?5, ?6, 'in_progress', ?7, ?8, ?9, ?10, ?11)",
                    params![id, user_id, folder_id, filename, total_bytes, chunk_size, tmp_path, mime, sha_expected, now, now],
                )
                .map_err(|e| format!("Insert transfer failed: {e}"))?;
        }
        self.transfer_by_id(&id)
            .ok_or_else(|| "Transfer missing".to_string())
    }

    pub fn transfer_by_id(&self, id: &str) -> Option<TransferRow> {
        let g = self.inner.lock().unwrap();
        g.conn
            .query_row(
                "SELECT id, user_id, folder_id, file_id, direction, filename, total_bytes, chunk_size, status, error_message, tmp_path, mime_type, sha256_expected, created_at, updated_at
                 FROM transfers WHERE id=?1",
                params![id],
                row_to_transfer,
            )
            .optional()
            .ok()
            .flatten()
    }

    pub fn update_transfer(
        &self,
        id: &str,
        status: Option<&str>,
        file_id: Option<&str>,
        error: Option<&str>,
    ) {
        let g = self.inner.lock().unwrap();
        let _ = g.conn.execute(
            "UPDATE transfers SET updated_at=?1, error_message=?2 WHERE id=?3",
            params![now_iso(), error, id],
        );
        if let Some(st) = status {
            let _ = g.conn.execute("UPDATE transfers SET status=?1 WHERE id=?2", params![st, id]);
        }
        if let Some(fid) = file_id {
            let _ = g.conn.execute("UPDATE transfers SET file_id=?1 WHERE id=?2", params![fid, id]);
        }
    }

    pub fn list_transfers(&self, user_id: &str) -> Vec<TransferRow> {
        let g = self.inner.lock().unwrap();
        let Ok(mut stmt) = g.conn.prepare(
            "SELECT id, user_id, folder_id, file_id, direction, filename, total_bytes, chunk_size, status, error_message, tmp_path, mime_type, sha256_expected, created_at, updated_at
             FROM transfers WHERE user_id=?1 ORDER BY created_at DESC LIMIT 50",
        ) else {
            return vec![];
        };
        stmt.query_map(params![user_id], row_to_transfer)
            .ok()
            .into_iter()
            .flatten()
            .flatten()
            .collect()
    }

    // ---------- local recovery & factory reset ----------

    pub fn reset_credentials_local(
        &self,
        username: &str,
        new_username: Option<&str>,
        new_password: &str,
        source: &str,
    ) -> Result<Option<UserRow>, String> {
        let Some(user) = self.user_by_username(username.trim()) else {
            return Ok(None);
        };
        let clean_new = new_username.map(|s| s.trim()).filter(|s| !s.is_empty());
        if let Some(nu) = clean_new {
            if !nu.eq_ignore_ascii_case(&user.username) {
                if let Some(clash) = self.user_by_username(nu) {
                    if clash.id != user.id {
                        return Err("New username already exists".to_string());
                    }
                }
            }
        }
        let Some(updated) = self.update_user(
            &user.id,
            None,
            None,
            Some(true),
            None,
            Some(new_password),
            clean_new,
        ) else {
            return Ok(None);
        };
        self.set_setting(&format!("__fail_{}", user.id), "0");
        for sess in self.list_sessions(&user.id) {
            if sess.revoked_at.is_none() {
                self.revoke_session(&sess.id);
            }
        }
        self.log_audit(
            Some(&user.id),
            None,
            "auth.recovery_reset",
            Some("user"),
            Some(&user.id),
            "success",
            Some(&format!(
                "Credentials reset locally ({source}); username now '{}'",
                updated.username
            )),
            None,
        );
        Ok(Some(updated))
    }

    pub fn wipe_physical_pocketnode_data(&self) {
        let p = self.paths();
        for root in [&p.storage_root, &p.app_storage_root, &p.visible_root] {
            for cat in ALL_CATEGORIES {
                wipe_dir_contents(&root.join(cat));
            }
            wipe_dir_contents(&root.join(".pocketnode/trash"));
            wipe_dir_contents(&root.join(".pocketnode/tmp"));
            wipe_dir_contents(&root.join(".pocketnode/backups"));
            wipe_dir_contents(&root.join(".pocketnode/users"));
        }
        self.ensure_category_dirs();
    }

    pub fn factory_reset_local(
        &self,
        new_username: &str,
        display_name: &str,
        new_password: &str,
    ) -> Result<UserRow, String> {
        let uname = new_username.trim();
        let dname = if display_name.trim().is_empty() {
            uname
        } else {
            display_name.trim()
        };
        {
            let mut g = self.inner.lock().unwrap();
            let tx = g
                .conn
                .transaction()
                .map_err(|e| format!("Transaction failed: {e}"))?;
            for table in [
                "sessions",
                "qr_codes",
                "transfers",
                "shares",
                "files",
                "folders",
                "devices",
                "audit_logs",
                "settings",
                "users",
            ] {
                let _ = tx.execute(&format!("DELETE FROM {table}"), []);
            }
            tx.commit().map_err(|e| format!("Commit failed: {e}"))?;
        }
        let owner = self.insert_user(uname, dname, None, new_password, "owner", 0)?;
        self.wipe_physical_pocketnode_data();
        self.log_audit(
            Some(&owner.id),
            None,
            "auth.bootstrap",
            Some("user"),
            Some(&owner.id),
            "success",
            Some("Fresh owner created by factory reset (embedded server)"),
            None,
        );
        self.log_audit(
            Some(&owner.id),
            None,
            "admin.factory_reset",
            Some("user"),
            Some(&owner.id),
            "success",
            Some(&format!(
                "All data wiped; fresh owner '{}' created locally in Agent app",
                owner.username
            )),
            None,
        );
        Ok(owner)
    }

    pub fn storage_volumes(&self) -> Vec<(String, i64, i64)> {
        let root = self.paths().storage_root;
        let (total, free) = stat_fs(&root);
        vec![("Internal Storage".to_string(), total, free)]
    }
}

pub fn stat_fs(path: &Path) -> (i64, i64) {
    #[cfg(unix)]
    {
        use std::ffi::CString;
        use std::os::unix::ffi::OsStrExt;
        if let Ok(c_path) = CString::new(path.as_os_str().as_bytes()) {
            let mut st: libc::statvfs = unsafe { std::mem::zeroed() };
            let rc = unsafe { libc::statvfs(c_path.as_ptr(), &mut st) };
            if rc == 0 {
                let frsize = if st.f_frsize > 0 { st.f_frsize } else { st.f_bsize } as u64;
                let total = (st.f_blocks as u64).saturating_mul(frsize) as i64;
                let free = (st.f_bavail as u64).saturating_mul(frsize) as i64;
                return (total, free);
            }
        }
        (0, 0)
    }
    #[cfg(not(unix))]
    {
        let _ = path;
        (0, 0)
    }
}

fn wipe_dir_contents(dir: &Path) {
    let Ok(rd) = fs::read_dir(dir) else {
        return;
    };
    for entry in rd.flatten() {
        let p = entry.path();
        if p.is_dir() {
            let _ = fs::remove_dir_all(&p);
        } else {
            let _ = fs::remove_file(&p);
        }
    }
}

fn init_schema(conn: &Connection) -> Result<(), String> {
    conn.execute_batch(
        "CREATE TABLE IF NOT EXISTS users(
            id TEXT PRIMARY KEY, username TEXT UNIQUE NOT NULL, display_name TEXT NOT NULL,
            email TEXT, password_hash TEXT NOT NULL, salt TEXT NOT NULL, role TEXT NOT NULL,
            is_active INTEGER NOT NULL DEFAULT 1, quota_bytes INTEGER NOT NULL DEFAULT 0,
            failed_attempts INTEGER NOT NULL DEFAULT 0, locked_until_ms INTEGER NOT NULL DEFAULT 0,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL, last_login_at TEXT);
        CREATE TABLE IF NOT EXISTS devices(
            id TEXT PRIMARY KEY, user_id TEXT NOT NULL, name TEXT NOT NULL, device_type TEXT NOT NULL,
            device_identifier TEXT NOT NULL, tailscale_ip TEXT, is_authorized INTEGER NOT NULL DEFAULT 1,
            last_seen_at TEXT, created_at TEXT NOT NULL, revoked_at TEXT,
            UNIQUE(user_id, device_identifier));
        CREATE TABLE IF NOT EXISTS sessions(
            id TEXT PRIMARY KEY, user_id TEXT NOT NULL, device_id TEXT NOT NULL,
            access_hash TEXT NOT NULL, refresh_hash TEXT NOT NULL,
            access_expires_ms INTEGER NOT NULL, refresh_expires_ms INTEGER NOT NULL,
            ip_address TEXT, user_agent TEXT, created_at TEXT NOT NULL, revoked_at TEXT);
        CREATE TABLE IF NOT EXISTS folders(
            id TEXT PRIMARY KEY, owner_id TEXT NOT NULL, parent_id TEXT, name TEXT NOT NULL,
            storage_root TEXT NOT NULL DEFAULT 'internal', is_shared_root INTEGER NOT NULL DEFAULT 0,
            is_trashed INTEGER NOT NULL DEFAULT 0,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS files(
            id TEXT PRIMARY KEY, owner_id TEXT NOT NULL, folder_id TEXT, name TEXT NOT NULL,
            storage_root TEXT NOT NULL DEFAULT 'internal', rel_path TEXT NOT NULL,
            size_bytes INTEGER NOT NULL DEFAULT 0, mime_type TEXT NOT NULL, sha256 TEXT NOT NULL,
            is_starred INTEGER NOT NULL DEFAULT 0, is_trashed INTEGER NOT NULL DEFAULT 0,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL, last_accessed_at TEXT);
        CREATE TABLE IF NOT EXISTS shares(
            id TEXT PRIMARY KEY, item_type TEXT NOT NULL, item_id TEXT NOT NULL, item_name TEXT NOT NULL,
            owner_id TEXT NOT NULL, shared_with_user_id TEXT NOT NULL, permission TEXT NOT NULL,
            expires_at TEXT, created_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS audit_logs(
            id TEXT PRIMARY KEY, user_id TEXT, device_id TEXT, action TEXT NOT NULL,
            target_type TEXT, target_id TEXT, status TEXT NOT NULL DEFAULT 'success',
            detail TEXT, ip_address TEXT, created_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS settings(
            key TEXT PRIMARY KEY, value TEXT NOT NULL, updated_at TEXT NOT NULL);
        CREATE TABLE IF NOT EXISTS qr_codes(
            code_hash TEXT PRIMARY KEY, user_id TEXT NOT NULL, created_by TEXT NOT NULL,
            expires_ms INTEGER NOT NULL, used INTEGER NOT NULL DEFAULT 0);
        CREATE TABLE IF NOT EXISTS transfers(
            id TEXT PRIMARY KEY, user_id TEXT NOT NULL, folder_id TEXT, file_id TEXT,
            direction TEXT NOT NULL, filename TEXT NOT NULL, total_bytes INTEGER NOT NULL,
            chunk_size INTEGER NOT NULL, status TEXT NOT NULL, error_message TEXT,
            tmp_path TEXT, mime_type TEXT, sha256_expected TEXT,
            created_at TEXT NOT NULL, updated_at TEXT NOT NULL);",
    )
    .map_err(|e| format!("Schema init failed: {e}"))
}

fn row_to_user(r: &rusqlite::Row<'_>) -> rusqlite::Result<UserRow> {
    Ok(UserRow {
        id: r.get(0)?,
        username: r.get(1)?,
        display_name: r.get(2)?,
        email: r.get(3)?,
        password_hash: r.get(4)?,
        salt: r.get(5)?,
        role: r.get(6)?,
        is_active: r.get::<_, i64>(7)? != 0,
        quota_bytes: r.get(8)?,
        created_at: r.get(9)?,
        updated_at: r.get(10)?,
        last_login_at: r.get(11)?,
    })
}

fn row_to_device(r: &rusqlite::Row<'_>) -> rusqlite::Result<DeviceRow> {
    Ok(DeviceRow {
        id: r.get(0)?,
        user_id: r.get(1)?,
        name: r.get(2)?,
        device_type: r.get(3)?,
        device_identifier: r.get(4)?,
        tailscale_ip: r.get(5)?,
        is_authorized: r.get::<_, i64>(6)? != 0,
        last_seen_at: r.get(7)?,
        created_at: r.get(8)?,
        revoked_at: r.get(9)?,
    })
}

fn row_to_session(r: &rusqlite::Row<'_>) -> rusqlite::Result<SessionRow> {
    Ok(SessionRow {
        id: r.get(0)?,
        user_id: r.get(1)?,
        device_id: r.get(2)?,
        ip_address: r.get(3)?,
        user_agent: r.get(4)?,
        created_at: r.get(5)?,
        access_expires_ms: r.get(6)?,
        refresh_expires_ms: r.get(7)?,
        revoked_at: r.get(8)?,
    })
}

fn row_to_folder(r: &rusqlite::Row<'_>) -> rusqlite::Result<FolderRow> {
    Ok(FolderRow {
        id: r.get(0)?,
        owner_id: r.get(1)?,
        parent_id: r.get(2)?,
        name: r.get(3)?,
        storage_root: r.get(4)?,
        is_shared_root: r.get::<_, i64>(5)? != 0,
        is_trashed: r.get::<_, i64>(6)? != 0,
        created_at: r.get(7)?,
        updated_at: r.get(8)?,
    })
}

fn row_to_file(r: &rusqlite::Row<'_>) -> rusqlite::Result<FileRow> {
    Ok(FileRow {
        id: r.get(0)?,
        owner_id: r.get(1)?,
        folder_id: r.get(2)?,
        name: r.get(3)?,
        storage_root: r.get(4)?,
        rel_path: r.get(5)?,
        size_bytes: r.get(6)?,
        mime_type: r.get(7)?,
        sha256: r.get(8)?,
        is_starred: r.get::<_, i64>(9)? != 0,
        is_trashed: r.get::<_, i64>(10)? != 0,
        created_at: r.get(11)?,
        updated_at: r.get(12)?,
        last_accessed_at: r.get(13)?,
    })
}

fn row_to_share(r: &rusqlite::Row<'_>) -> rusqlite::Result<ShareRow> {
    Ok(ShareRow {
        id: r.get(0)?,
        item_type: r.get(1)?,
        item_id: r.get(2)?,
        item_name: r.get(3)?,
        owner_id: r.get(4)?,
        shared_with_user_id: r.get(5)?,
        permission: r.get(6)?,
        expires_at: r.get(7)?,
        created_at: r.get(8)?,
    })
}

fn row_to_audit(r: &rusqlite::Row<'_>) -> rusqlite::Result<AuditRow> {
    Ok(AuditRow {
        id: r.get(0)?,
        user_id: r.get(1)?,
        device_id: r.get(2)?,
        action: r.get(3)?,
        target_type: r.get(4)?,
        target_id: r.get(5)?,
        status: r.get(6)?,
        detail: r.get(7)?,
        ip_address: r.get(8)?,
        created_at: r.get(9)?,
    })
}

fn row_to_transfer(r: &rusqlite::Row<'_>) -> rusqlite::Result<TransferRow> {
    Ok(TransferRow {
        id: r.get(0)?,
        user_id: r.get(1)?,
        folder_id: r.get(2)?,
        file_id: r.get(3)?,
        direction: r.get(4)?,
        filename: r.get(5)?,
        total_bytes: r.get(6)?,
        chunk_size: r.get(7)?,
        status: r.get(8)?,
        error_message: r.get(9)?,
        tmp_path: r.get(10)?,
        mime_type: r.get(11)?,
        sha256_expected: r.get(12)?,
        created_at: r.get(13)?,
        updated_at: r.get(14)?,
    })
}

pub fn format_epoch_iso(ms: i64) -> String {
    epoch_ms_to_iso(ms)
}
