use chrono::Local;
use serde::Serialize;
use std::collections::{HashMap, VecDeque};
use std::sync::atomic::{AtomicBool, AtomicI32, AtomicI64, AtomicU64, Ordering};
use std::sync::Mutex;

use crate::crypto::{new_id, now_ms};

const MAX_LOG_ENTRIES: usize = 200;
const MAX_RECENT_TRANSFERS: usize = 25;

#[derive(Debug, Clone, Serialize)]
pub struct ServerRuntimeSnapshot {
    pub running: bool,
    pub port: i32,
    pub error: Option<String>,
    pub started_at_ms: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum TransferDirection {
    Upload,
    Download,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum LiveTransferStatus {
    Active,
    Completed,
    Failed,
    Cancelled,
}

#[derive(Debug, Clone, Serialize)]
pub struct LiveTransferEntry {
    pub id: String,
    pub file_name: String,
    pub direction: TransferDirection,
    pub username: String,
    pub client_ip: String,
    pub bytes_transferred: i64,
    pub total_bytes: i64,
    pub speed_bytes_per_sec: i64,
    pub status: LiveTransferStatus,
    pub started_at_ms: i64,
    pub updated_at_ms: i64,
    pub error_message: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct LiveTransferSnapshot {
    pub active: Vec<LiveTransferEntry>,
    pub recent: Vec<LiveTransferEntry>,
    pub active_uploads: usize,
    pub active_downloads: usize,
    pub upload_speed_bps: i64,
    pub download_speed_bps: i64,
    pub total_uploaded_bytes: i64,
    pub total_downloaded_bytes: i64,
    pub completed_uploads: i64,
    pub completed_downloads: i64,
}

pub struct RuntimeState {
    pub running: AtomicBool,
    pub port: AtomicI32,
    pub started_at_ms: AtomicI64,
    pub last_error: Mutex<Option<String>>,
    logs: Mutex<VecDeque<String>>,
    active_transfers: Mutex<HashMap<String, LiveTransferEntry>>,
    recent_transfers: Mutex<VecDeque<LiveTransferEntry>>,
    total_uploaded: AtomicU64,
    total_downloaded: AtomicU64,
    completed_uploads: AtomicU64,
    completed_downloads: AtomicU64,
}

impl RuntimeState {
    pub fn new() -> Self {
        Self {
            running: AtomicBool::new(false),
            port: AtomicI32::new(8443),
            started_at_ms: AtomicI64::new(0),
            last_error: Mutex::new(None),
            logs: Mutex::new(VecDeque::with_capacity(MAX_LOG_ENTRIES)),
            active_transfers: Mutex::new(HashMap::new()),
            recent_transfers: Mutex::new(VecDeque::with_capacity(MAX_RECENT_TRANSFERS)),
            total_uploaded: AtomicU64::new(0),
            total_downloaded: AtomicU64::new(0),
            completed_uploads: AtomicU64::new(0),
            completed_downloads: AtomicU64::new(0),
        }
    }

    pub fn log(&self, level: &str, message: &str) {
        let ts = Local::now().format("%H:%M:%S");
        let line = format!("{ts} | {level} | {message}");
        if let Ok(mut guard) = self.logs.lock() {
            if guard.len() >= MAX_LOG_ENTRIES {
                guard.pop_front();
            }
            guard.push_back(line);
        }
    }

    pub fn logs_snapshot(&self) -> Vec<String> {
        self.logs
            .lock()
            .map(|g| g.iter().rev().cloned().collect())
            .unwrap_or_default()
    }

    pub fn server_snapshot(&self) -> ServerRuntimeSnapshot {
        ServerRuntimeSnapshot {
            running: self.running.load(Ordering::SeqCst),
            port: self.port.load(Ordering::SeqCst),
            error: self.last_error.lock().ok().and_then(|g| g.clone()),
            started_at_ms: self.started_at_ms.load(Ordering::SeqCst),
        }
    }

    pub fn set_running(&self, running: bool, port: i32, err: Option<String>) {
        self.running.store(running, Ordering::SeqCst);
        self.port.store(port, Ordering::SeqCst);
        if running {
            self.started_at_ms.store(now_ms(), Ordering::SeqCst);
        }
        if let Ok(mut g) = self.last_error.lock() {
            *g = err;
        }
    }

    pub fn start_transfer(
        &self,
        file_name: &str,
        direction: TransferDirection,
        total_bytes: i64,
        username: &str,
        client_ip: &str,
        id: Option<String>,
    ) -> String {
        let id = id.unwrap_or_else(new_id);
        let now = now_ms();
        let entry = LiveTransferEntry {
            id: id.clone(),
            file_name: file_name.to_string(),
            direction,
            username: if username.trim().is_empty() {
                "user".to_string()
            } else {
                username.to_string()
            },
            client_ip: client_ip.to_string(),
            bytes_transferred: 0,
            total_bytes: total_bytes.max(0),
            speed_bytes_per_sec: 0,
            status: LiveTransferStatus::Active,
            started_at_ms: now,
            updated_at_ms: now,
            error_message: None,
        };
        if let Ok(mut map) = self.active_transfers.lock() {
            map.insert(id.clone(), entry);
        }
        id
    }

    pub fn update_transfer(&self, id: &str, bytes_transferred: i64, total_bytes: Option<i64>) {
        if let Ok(mut map) = self.active_transfers.lock() {
            if let Some(existing) = map.get_mut(id) {
                let now = now_ms();
                let elapsed_ms = (now - existing.started_at_ms).max(1);
                let clamped = bytes_transferred.max(0);
                let delta = (clamped - existing.bytes_transferred).max(0) as u64;
                if delta > 0 {
                    match existing.direction {
                        TransferDirection::Upload => {
                            self.total_uploaded.fetch_add(delta, Ordering::Relaxed);
                        }
                        TransferDirection::Download => {
                            self.total_downloaded.fetch_add(delta, Ordering::Relaxed);
                        }
                    }
                }
                existing.bytes_transferred = clamped;
                if let Some(tb) = total_bytes {
                    existing.total_bytes = tb.max(0);
                }
                existing.speed_bytes_per_sec =
                    ((clamped as f64 / elapsed_ms as f64) * 1000.0) as i64;
                existing.updated_at_ms = now;
            }
        }
    }

    pub fn finish_transfer(
        &self,
        id: &str,
        status: LiveTransferStatus,
        final_bytes: Option<i64>,
        error_message: Option<String>,
    ) {
        let removed = self
            .active_transfers
            .lock()
            .ok()
            .and_then(|mut map| map.remove(id));
        let Some(mut existing) = removed else {
            return;
        };
        let now = now_ms();
        let bytes = final_bytes.unwrap_or_else(|| {
            if status == LiveTransferStatus::Completed && existing.total_bytes > 0 {
                existing.total_bytes
            } else {
                existing.bytes_transferred
            }
        });
        let delta = (bytes - existing.bytes_transferred).max(0) as u64;
        if delta > 0 {
            match existing.direction {
                TransferDirection::Upload => {
                    self.total_uploaded.fetch_add(delta, Ordering::Relaxed);
                }
                TransferDirection::Download => {
                    self.total_downloaded.fetch_add(delta, Ordering::Relaxed);
                }
            }
        }
        if status == LiveTransferStatus::Completed {
            match existing.direction {
                TransferDirection::Upload => {
                    self.completed_uploads.fetch_add(1, Ordering::Relaxed);
                }
                TransferDirection::Download => {
                    self.completed_downloads.fetch_add(1, Ordering::Relaxed);
                }
            }
        }
        let elapsed_ms = (now - existing.started_at_ms).max(1);
        existing.bytes_transferred = bytes;
        existing.total_bytes = existing.total_bytes.max(bytes);
        existing.speed_bytes_per_sec = ((bytes as f64 / elapsed_ms as f64) * 1000.0) as i64;
        existing.status = status;
        existing.updated_at_ms = now;
        existing.error_message = error_message;

        if let Ok(mut recent) = self.recent_transfers.lock() {
            if recent.len() >= MAX_RECENT_TRANSFERS {
                recent.pop_back();
            }
            recent.push_front(existing);
        }
    }

    pub fn clear_recent_transfers(&self) {
        if let Ok(mut recent) = self.recent_transfers.lock() {
            recent.clear();
        }
    }

    pub fn live_transfers_snapshot(&self) -> LiveTransferSnapshot {
        let mut active: Vec<LiveTransferEntry> = self
            .active_transfers
            .lock()
            .map(|m| m.values().cloned().collect())
            .unwrap_or_default();
        active.sort_by(|a, b| b.updated_at_ms.cmp(&a.updated_at_ms));
        let recent: Vec<LiveTransferEntry> = self
            .recent_transfers
            .lock()
            .map(|r| r.iter().cloned().collect())
            .unwrap_or_default();

        let active_uploads = active
            .iter()
            .filter(|e| e.direction == TransferDirection::Upload)
            .count();
        let active_downloads = active
            .iter()
            .filter(|e| e.direction == TransferDirection::Download)
            .count();
        let upload_speed_bps: i64 = active
            .iter()
            .filter(|e| e.direction == TransferDirection::Upload)
            .map(|e| e.speed_bytes_per_sec)
            .sum();
        let download_speed_bps: i64 = active
            .iter()
            .filter(|e| e.direction == TransferDirection::Download)
            .map(|e| e.speed_bytes_per_sec)
            .sum();

        LiveTransferSnapshot {
            active,
            recent,
            active_uploads,
            active_downloads,
            upload_speed_bps,
            download_speed_bps,
            total_uploaded_bytes: self.total_uploaded.load(Ordering::Relaxed) as i64,
            total_downloaded_bytes: self.total_downloaded.load(Ordering::Relaxed) as i64,
            completed_uploads: self.completed_uploads.load(Ordering::Relaxed) as i64,
            completed_downloads: self.completed_downloads.load(Ordering::Relaxed) as i64,
        }
    }
}
