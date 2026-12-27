pub mod database;
pub mod errors;
pub mod metadata;
pub mod server_client;

use crate::database::Database;
use crate::errors::CoreResult;
use crate::metadata::{
    parse_movie_metadata, CachedDriveFile, CachedDriveFolder, MovieProgressRecord,
    ServerConnectionRecord, TransferRecord,
};
use crate::server_client::{DownloadResult, PocketDriveHttpClient};
use jni::objects::{JClass, JString};
use jni::sys::{jlong, jstring};
use jni::JNIEnv;
use std::path::Path;
use std::sync::{Mutex, OnceLock};

static CORE_DB: OnceLock<Mutex<Option<Database>>> = OnceLock::new();
static TOKIO_RT: OnceLock<tokio::runtime::Runtime> = OnceLock::new();

fn db_slot() -> &'static Mutex<Option<Database>> {
    CORE_DB.get_or_init(|| Mutex::new(None))
}

fn runtime() -> &'static tokio::runtime::Runtime {
    TOKIO_RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .expect("create tokio runtime")
    })
}

pub fn init_database_at(path: &Path) -> CoreResult<()> {
    let db = Database::open(path)?;
    let mut guard = db_slot().lock().expect("db mutex poisoned");
    *guard = Some(db);
    Ok(())
}

pub fn with_db<F, T>(f: F) -> CoreResult<T>
where
    F: FnOnce(&mut Database) -> CoreResult<T>,
{
    let mut guard = db_slot().lock().expect("db mutex poisoned");
    let db = guard.as_mut().ok_or_else(|| {
        errors::CoreError::Validation("Core SQLite database is not initialized".to_string())
    })?;
    f(db)
}

fn json_ok<T: serde::Serialize>(val: &T) -> String {
    serde_json::to_string(&serde_json::json!({ "ok": true, "data": val }))
        .unwrap_or_else(|e| format!(r#"{{"ok":false,"error":"{e}"}}"#))
}

fn json_err(err: &dyn std::fmt::Display) -> String {
    serde_json::to_string(&serde_json::json!({ "ok": false, "error": err.to_string() }))
        .unwrap_or_else(|_| r#"{"ok":false,"error":"serialization error"}"#.to_string())
}

fn to_jstring(env: &mut JNIEnv, s: String) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn read_jstring(env: &mut JNIEnv, s: JString) -> Result<String, String> {
    env.get_string(&s)
        .map(|j| j.into())
        .map_err(|e| e.to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_initDatabase(
    mut env: JNIEnv,
    _class: JClass,
    db_path: JString,
) -> jstring {
    let res = read_jstring(&mut env, db_path)
        .and_then(|p| init_database_at(Path::new(&p)).map_err(|e| e.to_string()));
    match res {
        Ok(()) => to_jstring(&mut env, json_ok(&true)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_saveMovieProgress(
    mut env: JNIEnv,
    _class: JClass,
    movie_name: JString,
    position_ms: jlong,
    duration_ms: jlong,
    updated_at_ms: jlong,
) -> jstring {
    let out = (|| -> CoreResult<bool> {
        let name = read_jstring(&mut env, movie_name).map_err(errors::CoreError::Validation)?;
        with_db(|db| db.save_movie_progress(&name, position_ms, duration_ms, updated_at_ms))?;
        Ok(true)
    })();
    match out {
        Ok(v) => to_jstring(&mut env, json_ok(&v)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_listMovieProgress(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = with_db(|db| db.list_movie_progress());
    match out {
        Ok(list) => to_jstring(&mut env, json_ok(&list)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_parseMovieMetadataBatch(
    mut env: JNIEnv,
    _class: JClass,
    items_json: JString,
) -> jstring {
    #[derive(serde::Deserialize)]
    struct RawMovieInput {
        name: String,
        #[serde(default)]
        title: String,
        #[serde(default)]
        ext: String,
    }
    let out = (|| -> CoreResult<Vec<crate::metadata::ParsedMovieMetadata>> {
        let raw = read_jstring(&mut env, items_json).map_err(errors::CoreError::Validation)?;
        let inputs: Vec<RawMovieInput> = serde_json::from_str(&raw)?;
        Ok(inputs
            .into_iter()
            .map(|m| parse_movie_metadata(&m.name, &m.title, &m.ext))
            .collect())
    })();
    match out {
        Ok(list) => to_jstring(&mut env, json_ok(&list)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_upsertFolderContents(
    mut env: JNIEnv,
    _class: JClass,
    payload_json: JString,
) -> jstring {
    #[derive(serde::Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct Payload {
        folder_id: Option<String>,
        folders: Vec<CachedDriveFolder>,
        files: Vec<CachedDriveFile>,
    }
    let out = (|| -> CoreResult<bool> {
        let raw = read_jstring(&mut env, payload_json).map_err(errors::CoreError::Validation)?;
        let p: Payload = serde_json::from_str(&raw)?;
        with_db(|db| db.upsert_cached_folder_contents(p.folder_id.as_deref(), &p.folders, &p.files))?;
        Ok(true)
    })();
    match out {
        Ok(v) => to_jstring(&mut env, json_ok(&v)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_listCachedFiles(
    mut env: JNIEnv,
    _class: JClass,
    folder_id: JString,
    offline_only: jlong,
) -> jstring {
    let out = (|| -> CoreResult<Vec<CachedDriveFile>> {
        let fid = read_jstring(&mut env, folder_id).unwrap_or_default();
        let fid_opt = if fid.trim().is_empty() {
            None
        } else {
            Some(fid)
        };
        with_db(|db| db.list_cached_files(fid_opt.as_deref(), offline_only != 0))
    })();
    match out {
        Ok(list) => to_jstring(&mut env, json_ok(&list)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_setFileOfflineState(
    mut env: JNIEnv,
    _class: JClass,
    file_id: JString,
    pinned: jlong,
    local_path: JString,
) -> jstring {
    let out = (|| -> CoreResult<bool> {
        let id = read_jstring(&mut env, file_id).map_err(errors::CoreError::Validation)?;
        let path = read_jstring(&mut env, local_path).unwrap_or_default();
        let path_opt = if path.trim().is_empty() {
            None
        } else {
            Some(path)
        };
        with_db(|db| db.set_file_offline_state(&id, pinned != 0, path_opt.as_deref()))?;
        Ok(true)
    })();
    match out {
        Ok(v) => to_jstring(&mut env, json_ok(&v)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_upsertTransfer(
    mut env: JNIEnv,
    _class: JClass,
    transfer_json: JString,
) -> jstring {
    let out = (|| -> CoreResult<bool> {
        let raw = read_jstring(&mut env, transfer_json).map_err(errors::CoreError::Validation)?;
        let tr: TransferRecord = serde_json::from_str(&raw)?;
        with_db(|db| db.upsert_transfer(&tr))?;
        Ok(true)
    })();
    match out {
        Ok(v) => to_jstring(&mut env, json_ok(&v)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_listTransfers(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = with_db(|db| db.list_transfers());
    match out {
        Ok(list) => to_jstring(&mut env, json_ok(&list)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_clearFinishedTransfers(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = with_db(|db| db.clear_finished_transfers().map(|_| true));
    match out {
        Ok(v) => to_jstring(&mut env, json_ok(&v)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_saveServerConnection(
    mut env: JNIEnv,
    _class: JClass,
    conn_json: JString,
) -> jstring {
    let out = (|| -> CoreResult<bool> {
        let raw = read_jstring(&mut env, conn_json).map_err(errors::CoreError::Validation)?;
        let rec: ServerConnectionRecord = serde_json::from_str(&raw)?;
        with_db(|db| db.save_server_connection(&rec))?;
        Ok(true)
    })();
    match out {
        Ok(v) => to_jstring(&mut env, json_ok(&v)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_pocketdrive_nativebridge_RustBridge_downloadFileVerified(
    mut env: JNIEnv,
    _class: JClass,
    download_url: JString,
    token: JString,
    fingerprint: JString,
    output_path: JString,
    expected_sha256: JString,
) -> jstring {
    let out = (|| -> CoreResult<DownloadResult> {
        let url = read_jstring(&mut env, download_url).map_err(errors::CoreError::Validation)?;
        let tok = read_jstring(&mut env, token).unwrap_or_default();
        let fp = read_jstring(&mut env, fingerprint).unwrap_or_default();
        let out_p = read_jstring(&mut env, output_path).map_err(errors::CoreError::Validation)?;
        let sha = read_jstring(&mut env, expected_sha256).unwrap_or_default();
        let client = PocketDriveHttpClient::new(
            if tok.is_empty() { None } else { Some(&tok) },
            if fp.is_empty() { None } else { Some(&fp) },
        )?;
        let sha_opt = if sha.is_empty() { None } else { Some(sha) };
        runtime().block_on(client.download_file_verified(
            &url,
            Path::new(&out_p),
            sha_opt.as_deref(),
        ))
    })();
    match out {
        Ok(res) => to_jstring(&mut env, json_ok(&res)),
        Err(e) => to_jstring(&mut env, json_err(&e)),
    }
}

// Keep unused MovieProgressRecord warning quiet when compiled as cdylib
#[allow(dead_code)]
fn _keep_types(_: MovieProgressRecord) {}
