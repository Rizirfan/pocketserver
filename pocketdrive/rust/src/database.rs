use crate::errors::CoreResult;
use crate::metadata::{
    CachedDriveFile, CachedDriveFolder, MovieProgressRecord, ServerConnectionRecord, TransferRecord,
};
use rusqlite::{params, Connection, OptionalExtension};
use std::path::Path;

pub struct Database {
    conn: Connection,
}

impl Database {
    pub fn open(path: &Path) -> CoreResult<Self> {
        if let Some(parent) = path.parent() {
            if !parent.as_os_str().is_empty() {
                std::fs::create_dir_all(parent)?;
            }
        }
        let conn = Connection::open(path)?;
        let db = Self { conn };
        db.configure_and_migrate()?;
        Ok(db)
    }

    pub fn open_in_memory() -> CoreResult<Self> {
        let conn = Connection::open_in_memory()?;
        let db = Self { conn };
        db.configure_and_migrate()?;
        Ok(db)
    }

    fn configure_and_migrate(&self) -> CoreResult<()> {
        self.conn.execute_batch(
            "
            PRAGMA journal_mode = WAL;
            PRAGMA synchronous = NORMAL;
            PRAGMA foreign_keys = ON;
            PRAGMA temp_store = MEMORY;
            PRAGMA cache_size = -6000;

            CREATE TABLE IF NOT EXISTS cached_folders (
                id TEXT PRIMARY KEY,
                parent_id TEXT,
                name TEXT NOT NULL,
                updated_at TEXT NOT NULL DEFAULT ''
            );

            CREATE TABLE IF NOT EXISTS cached_files (
                id TEXT PRIMARY KEY,
                folder_id TEXT,
                name TEXT NOT NULL,
                mime_type TEXT NOT NULL DEFAULT '',
                size_bytes INTEGER NOT NULL DEFAULT 0,
                is_starred INTEGER NOT NULL DEFAULT 0,
                updated_at TEXT NOT NULL DEFAULT '',
                local_path TEXT,
                is_pinned_offline INTEGER NOT NULL DEFAULT 0
            );

            CREATE TABLE IF NOT EXISTS movie_progress (
                movie_name TEXT PRIMARY KEY,
                position_ms INTEGER NOT NULL,
                duration_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS transfers (
                id TEXT PRIMARY KEY,
                filename TEXT NOT NULL,
                direction TEXT NOT NULL,
                total_bytes INTEGER NOT NULL DEFAULT 0,
                transferred_bytes INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL,
                error TEXT,
                updated_at_ms INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS server_connections (
                id TEXT PRIMARY KEY,
                server_name TEXT NOT NULL,
                endpoint TEXT NOT NULL,
                certificate_fingerprint TEXT NOT NULL DEFAULT '',
                username TEXT NOT NULL DEFAULT ''
            );

            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            );

            CREATE INDEX IF NOT EXISTS idx_cached_files_folder ON cached_files(folder_id, name);
            CREATE INDEX IF NOT EXISTS idx_cached_files_offline ON cached_files(is_pinned_offline);
            CREATE INDEX IF NOT EXISTS idx_movie_progress_updated ON movie_progress(updated_at_ms DESC);
            ",
        )?;
        Ok(())
    }

    pub fn save_movie_progress(
        &self,
        movie_name: &str,
        position_ms: i64,
        duration_ms: i64,
        updated_at_ms: i64,
    ) -> CoreResult<()> {
        if movie_name.trim().is_empty() || duration_ms <= 0 {
            return Ok(());
        }
        // Clear progress if barely started (< 5s) or >95% finished
        let finished_threshold = (duration_ms as f64 * 0.95) as i64;
        if position_ms < 5_000 || position_ms > finished_threshold {
            self.conn.execute(
                "DELETE FROM movie_progress WHERE movie_name = ?1",
                params![movie_name],
            )?;
            return Ok(());
        }
        self.conn.execute(
            "INSERT INTO movie_progress (movie_name, position_ms, duration_ms, updated_at_ms)
             VALUES (?1, ?2, ?3, ?4)
             ON CONFLICT(movie_name) DO UPDATE SET
               position_ms = excluded.position_ms,
               duration_ms = excluded.duration_ms,
               updated_at_ms = excluded.updated_at_ms",
            params![movie_name, position_ms, duration_ms, updated_at_ms],
        )?;
        Ok(())
    }

    pub fn list_movie_progress(&self) -> CoreResult<Vec<MovieProgressRecord>> {
        let mut stmt = self.conn.prepare(
            "SELECT movie_name, position_ms, duration_ms, updated_at_ms
             FROM movie_progress
             ORDER BY updated_at_ms DESC",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(MovieProgressRecord {
                movie_name: row.get(0)?,
                position_ms: row.get(1)?,
                duration_ms: row.get(2)?,
                updated_at_ms: row.get(3)?,
            })
        })?;
        Ok(rows.collect::<Result<Vec<_>, _>>()?)
    }

    pub fn upsert_cached_folder_contents(
        &mut self,
        folder_id: Option<&str>,
        folders: &[CachedDriveFolder],
        files: &[CachedDriveFile],
    ) -> CoreResult<()> {
        let tx = self.conn.transaction()?;
        match folder_id {
            Some(fid) => {
                tx.execute(
                    "DELETE FROM cached_folders WHERE parent_id = ?1",
                    params![fid],
                )?;
                tx.execute(
                    "DELETE FROM cached_files WHERE folder_id = ?1 AND is_pinned_offline = 0",
                    params![fid],
                )?;
            }
            None => {
                tx.execute("DELETE FROM cached_folders WHERE parent_id IS NULL", [])?;
                tx.execute(
                    "DELETE FROM cached_files WHERE folder_id IS NULL AND is_pinned_offline = 0",
                    [],
                )?;
            }
        }

        {
            let mut stmt = tx.prepare(
                "INSERT INTO cached_folders (id, parent_id, name, updated_at)
                 VALUES (?1, ?2, ?3, ?4)
                 ON CONFLICT(id) DO UPDATE SET
                   parent_id = excluded.parent_id,
                   name = excluded.name,
                   updated_at = excluded.updated_at",
            )?;
            for f in folders {
                stmt.execute(params![f.id, f.parent_id, f.name, f.updated_at])?;
            }
        }

        {
            let mut stmt = tx.prepare(
                "INSERT INTO cached_files (
                    id, folder_id, name, mime_type, size_bytes, is_starred, updated_at, local_path, is_pinned_offline
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)
                 ON CONFLICT(id) DO UPDATE SET
                    folder_id = excluded.folder_id,
                    name = excluded.name,
                    mime_type = excluded.mime_type,
                    size_bytes = excluded.size_bytes,
                    is_starred = excluded.is_starred,
                    updated_at = excluded.updated_at,
                    local_path = COALESCE(cached_files.local_path, excluded.local_path),
                    is_pinned_offline = MAX(cached_files.is_pinned_offline, excluded.is_pinned_offline)",
            )?;
            for file in files {
                stmt.execute(params![
                    file.id,
                    file.folder_id,
                    file.name,
                    file.mime_type,
                    file.size_bytes,
                    if file.is_starred { 1 } else { 0 },
                    file.updated_at,
                    file.local_path,
                    if file.is_pinned_offline { 1 } else { 0 },
                ])?;
            }
        }
        tx.commit()?;
        Ok(())
    }

    pub fn list_cached_files(&self, folder_id: Option<&str>, offline_only: bool) -> CoreResult<Vec<CachedDriveFile>> {
        let sql = if offline_only {
            "SELECT id, folder_id, name, mime_type, size_bytes, is_starred, updated_at, local_path, is_pinned_offline
             FROM cached_files WHERE is_pinned_offline = 1 ORDER BY name COLLATE NOCASE ASC"
        } else if folder_id.is_some() {
            "SELECT id, folder_id, name, mime_type, size_bytes, is_starred, updated_at, local_path, is_pinned_offline
             FROM cached_files WHERE folder_id = ?1 ORDER BY name COLLATE NOCASE ASC"
        } else {
            "SELECT id, folder_id, name, mime_type, size_bytes, is_starred, updated_at, local_path, is_pinned_offline
             FROM cached_files WHERE folder_id IS NULL ORDER BY name COLLATE NOCASE ASC"
        };

        let mut stmt = self.conn.prepare(sql)?;
        let map_row = |row: &rusqlite::Row| -> rusqlite::Result<CachedDriveFile> {
            Ok(CachedDriveFile {
                id: row.get(0)?,
                folder_id: row.get(1)?,
                name: row.get(2)?,
                mime_type: row.get(3)?,
                size_bytes: row.get(4)?,
                is_starred: row.get::<_, i64>(5)? != 0,
                updated_at: row.get(6)?,
                local_path: row.get(7)?,
                is_pinned_offline: row.get::<_, i64>(8)? != 0,
            })
        };

        let rows = if !offline_only {
            if let Some(fid) = folder_id {
                stmt.query_map(params![fid], map_row)?
                    .collect::<Result<Vec<_>, _>>()?
            } else {
                stmt.query_map([], map_row)?
                    .collect::<Result<Vec<_>, _>>()?
            }
        } else {
            stmt.query_map([], map_row)?
                .collect::<Result<Vec<_>, _>>()?
        };
        Ok(rows)
    }

    pub fn set_file_offline_state(
        &self,
        file_id: &str,
        pinned: bool,
        local_path: Option<&str>,
    ) -> CoreResult<()> {
        self.conn.execute(
            "UPDATE cached_files SET is_pinned_offline = ?2, local_path = ?3 WHERE id = ?1",
            params![file_id, if pinned { 1 } else { 0 }, local_path],
        )?;
        Ok(())
    }

    pub fn get_cached_file(&self, file_id: &str) -> CoreResult<Option<CachedDriveFile>> {
        self.conn
            .query_row(
                "SELECT id, folder_id, name, mime_type, size_bytes, is_starred, updated_at, local_path, is_pinned_offline
                 FROM cached_files WHERE id = ?1",
                params![file_id],
                |row| {
                    Ok(CachedDriveFile {
                        id: row.get(0)?,
                        folder_id: row.get(1)?,
                        name: row.get(2)?,
                        mime_type: row.get(3)?,
                        size_bytes: row.get(4)?,
                        is_starred: row.get::<_, i64>(5)? != 0,
                        updated_at: row.get(6)?,
                        local_path: row.get(7)?,
                        is_pinned_offline: row.get::<_, i64>(8)? != 0,
                    })
                },
            )
            .optional()
            .map_err(Into::into)
    }

    pub fn upsert_transfer(&self, tr: &TransferRecord) -> CoreResult<()> {
        self.conn.execute(
            "INSERT INTO transfers (id, filename, direction, total_bytes, transferred_bytes, status, error, updated_at_ms)
             VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
             ON CONFLICT(id) DO UPDATE SET
               transferred_bytes = excluded.transferred_bytes,
               total_bytes = excluded.total_bytes,
               status = excluded.status,
               error = excluded.error,
               updated_at_ms = excluded.updated_at_ms",
            params![
                tr.id,
                tr.filename,
                tr.direction,
                tr.total_bytes,
                tr.transferred_bytes,
                tr.status,
                tr.error,
                tr.updated_at_ms
            ],
        )?;
        Ok(())
    }

    pub fn list_transfers(&self) -> CoreResult<Vec<TransferRecord>> {
        let mut stmt = self.conn.prepare(
            "SELECT id, filename, direction, total_bytes, transferred_bytes, status, error, updated_at_ms
             FROM transfers ORDER BY updated_at_ms DESC LIMIT 100",
        )?;
        let rows = stmt.query_map([], |row| {
            Ok(TransferRecord {
                id: row.get(0)?,
                filename: row.get(1)?,
                direction: row.get(2)?,
                total_bytes: row.get(3)?,
                transferred_bytes: row.get(4)?,
                status: row.get(5)?,
                error: row.get(6)?,
                updated_at_ms: row.get(7)?,
            })
        })?;
        Ok(rows.collect::<Result<Vec<_>, _>>()?)
    }

    pub fn clear_finished_transfers(&self) -> CoreResult<()> {
        self.conn.execute(
            "DELETE FROM transfers WHERE status IN ('completed', 'cancelled')",
            [],
        )?;
        Ok(())
    }

    pub fn save_server_connection(&self, rec: &ServerConnectionRecord) -> CoreResult<()> {
        self.conn.execute(
            "INSERT INTO server_connections (id, server_name, endpoint, certificate_fingerprint, username)
             VALUES (?1, ?2, ?3, ?4, ?5)
             ON CONFLICT(id) DO UPDATE SET
               server_name = excluded.server_name,
               endpoint = excluded.endpoint,
               certificate_fingerprint = excluded.certificate_fingerprint,
               username = excluded.username",
            params![
                rec.id,
                rec.server_name,
                rec.endpoint,
                rec.certificate_fingerprint,
                rec.username
            ],
        )?;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::Database;
    use crate::metadata::{CachedDriveFile, TransferRecord};

    #[test]
    fn saves_and_clears_movie_progress() {
        let db = Database::open_in_memory().expect("open mem db");
        db.save_movie_progress("Inception.mkv", 120_000, 600_000, 1000)
            .expect("save mid progress");
        let list = db.list_movie_progress().expect("list");
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].position_ms, 120_000);

        // Saving >=95% clears resume point
        db.save_movie_progress("Inception.mkv", 590_000, 600_000, 2000)
            .expect("clear finished");
        assert!(db.list_movie_progress().expect("list2").is_empty());
    }

    #[test]
    fn pins_offline_files_across_folder_refresh() {
        let mut db = Database::open_in_memory().expect("open mem db");
        let file = CachedDriveFile {
            id: "f1".into(),
            folder_id: None,
            name: "notes.md".into(),
            mime_type: "text/markdown".into(),
            size_bytes: 512,
            is_starred: true,
            updated_at: "2026-12-27".into(),
            local_path: Some("/tmp/notes.md".into()),
            is_pinned_offline: true,
        };
        db.upsert_cached_folder_contents(None, &[], &[file]).unwrap();
        // Refresh with empty non-pinned list keeps pinned file
        db.upsert_cached_folder_contents(None, &[], &[]).unwrap();
        let offline = db.list_cached_files(None, true).unwrap();
        assert_eq!(offline.len(), 1);
        assert_eq!(offline[0].name, "notes.md");

        db.upsert_transfer(&TransferRecord {
            id: "t1".into(),
            filename: "notes.md".into(),
            direction: "download".into(),
            total_bytes: 512,
            transferred_bytes: 512,
            status: "completed".into(),
            error: None,
            updated_at_ms: 123,
        })
        .unwrap();
        assert_eq!(db.list_transfers().unwrap().len(), 1);
        db.clear_finished_transfers().unwrap();
        assert_eq!(db.list_transfers().unwrap().len(), 0);
    }
}
