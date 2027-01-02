use serde_json::{json, Value};
use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

use crate::categories::{file_ext_lower, is_movie_ext, mime_for};
use crate::crypto::{md5_hex, new_id, now_iso};

const JELLYFIN_VERSION: &str = "10.11.5";
const SERVER_NAME: &str = "POCK";
const USER_NAME: &str = "POCK";

const TOP_LEVEL_PREFIXES: [&str; 20] = [
    "system",
    "users",
    "userviews",
    "library",
    "items",
    "videos",
    "shows",
    "sessions",
    "branding",
    "quickconnect",
    "displaypreferences",
    "genres",
    "studios",
    "persons",
    "audio",
    "playback",
    "socket",
    "emby",
    "jellyfin",
    "web",
];

pub fn matches(raw_segments: &[String]) -> bool {
    let Some(first) = raw_segments.first() else {
        return false;
    };
    let lower = first.to_ascii_lowercase();
    // Only match "web" if not handled by static assets; actually matches Kotlin's exact list:
    // Kotlin's list did NOT include "web", so exclude "web" here to match 1:1.
    lower != "web" && TOP_LEVEL_PREFIXES.iter().any(|p| *p == lower)
}

#[derive(Clone)]
pub struct MovieEntry {
    pub id: String,
    pub path: PathBuf,
    pub file_name: String,
    pub title: String,
    pub ext: String,
    pub year: Option<i32>,
    pub mime: String,
    pub size: i64,
    pub mtime_ms: i64,
    pub etag: String,
}

pub enum JellyfinResult {
    Json(u16, Value),
    Raw(u16, &'static str, &'static str, String),
    Empty(u16),
    StreamFile {
        path: PathBuf,
        mime: String,
        display_name: String,
        etag: String,
    },
}

pub fn clean_movie_title(filename: &str) -> String {
    let base = match filename.rfind('.') {
        Some(pos) if pos > 0 => &filename[..pos],
        _ => filename,
    };
    let cleaned: String = base
        .chars()
        .map(|c| if c == '.' || c == '_' || c == '-' { ' ' } else { c })
        .collect();
    let collapsed = cleaned.split_whitespace().collect::<Vec<_>>().join(" ");
    if collapsed.is_empty() {
        filename.to_string()
    } else {
        collapsed
    }
}

fn stable_id(seed: &str) -> String {
    md5_hex(seed.as_bytes())
}

fn extract_year(text: &str) -> Option<i32> {
    let bytes = text.as_bytes();
    if bytes.len() < 4 {
        return None;
    }
    for i in 0..=bytes.len() - 4 {
        if bytes[i..i + 4].iter().all(|b| b.is_ascii_digit()) {
            let prev_ok = i == 0 || !bytes[i - 1].is_ascii_alphanumeric();
            let next_ok = i + 4 == bytes.len() || !bytes[i + 4].is_ascii_alphanumeric();
            if prev_ok && next_ok {
                if let Ok(y) = std::str::from_utf8(&bytes[i..i + 4]).unwrap_or("").parse::<i32>() {
                    if (1900..=2099).contains(&y) {
                        return Some(y);
                    }
                }
            }
        }
    }
    None
}

fn walk_movies(dir: &Path, root_canon: &Path, depth: usize, out: &mut Vec<MovieEntry>) {
    if depth > 4 {
        return;
    }
    let Ok(rd) = fs::read_dir(dir) else {
        return;
    };
    for entry in rd.flatten() {
        let p = entry.path();
        if p.is_dir() {
            walk_movies(&p, root_canon, depth + 1, out);
        } else if p.is_file() {
            let fname = entry.file_name().to_string_lossy().to_string();
            let ext = file_ext_lower(&fname);
            if !is_movie_ext(&ext) {
                continue;
            }
            let Ok(canon) = fs::canonicalize(&p) else {
                continue;
            };
            let Ok(rel) = canon.strip_prefix(root_canon) else {
                continue;
            };
            let rel_str = rel.to_string_lossy().to_string();
            let meta = fs::metadata(&p).ok();
            let size = meta.as_ref().map(|m| m.len() as i64).unwrap_or(0);
            let mtime_ms = meta
                .as_ref()
                .and_then(|m| m.modified().ok())
                .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
                .map(|d| d.as_millis() as i64)
                .unwrap_or(0);
            let parent_name = p
                .parent()
                .and_then(|pp| pp.file_name())
                .map(|n| n.to_string_lossy().to_string())
                .unwrap_or_default();
            let year = extract_year(&fname).or_else(|| extract_year(&parent_name));
            let fallback_mime = if ext == "mkv" {
                "video/x-matroska"
            } else {
                "video/mp4"
            };
            let mime = mime_for(&fname, Some(fallback_mime));
            let etag = format!("{size}-{mtime_ms}");
            out.push(MovieEntry {
                id: stable_id(&format!("pn-jf-movie-{rel_str}")),
                path: p,
                title: clean_movie_title(&fname),
                file_name: fname,
                ext,
                year,
                mime,
                size,
                mtime_ms,
                etag,
            });
        }
    }
}

pub fn list_movies(movies_dir: &Path) -> Vec<MovieEntry> {
    if !movies_dir.is_dir() {
        return vec![];
    }
    let root_canon = fs::canonicalize(movies_dir).unwrap_or_else(|_| movies_dir.to_path_buf());
    let mut out = Vec::new();
    walk_movies(movies_dir, &root_canon, 0, &mut out);
    out.sort_by(|a, b| b.mtime_ms.cmp(&a.mtime_ms));
    out
}

fn q<'a>(query: &'a HashMap<String, String>, key_lower: &str) -> Option<&'a str> {
    query
        .iter()
        .find(|(k, _)| k.eq_ignore_ascii_case(key_lower))
        .map(|(_, v)| v.as_str())
}

pub fn handle(
    method: &str,
    raw_segments: &[String],
    query: &HashMap<String, String>,
    remote_ip: &str,
    is_lan_allowed: bool,
    server_id: &str,
    lan_ip: Option<&str>,
    port: i32,
    movies_dir: &Path,
) -> Option<JellyfinResult> {
    if !matches(raw_segments) {
        return None;
    }

    let drop_prefix = raw_segments
        .first()
        .map(|s| s.eq_ignore_ascii_case("emby") || s.eq_ignore_ascii_case("jellyfin"))
        .unwrap_or(false);
    let orig_norm: Vec<String> = if drop_prefix {
        raw_segments[1..].to_vec()
    } else {
        raw_segments.to_vec()
    };
    let norm: Vec<String> = orig_norm.iter().map(|s| s.to_ascii_lowercase()).collect();
    if norm.is_empty() {
        return None;
    }

    if !is_lan_allowed {
        return Some(JellyfinResult::Json(
            403,
            json!({"message": "Jellyfin compatibility endpoint is LAN-only"}),
        ));
    }

    let jf_server_id = stable_id(&format!("pn-jf-server-{server_id}"));
    let user_id = stable_id("pn-jf-user");
    let movies_lib_id = stable_id("pn-jf-library-movies");
    let access_token = stable_id(&format!("pn-jf-token-{server_id}"));
    let m = method.to_ascii_uppercase();

    let n: Vec<&str> = norm.iter().map(|s| s.as_str()).collect();
    let res = match (n.as_slice(), m.as_str()) {
        (["system", "ping"], "GET" | "POST") => JellyfinResult::Raw(
            200,
            "OK",
            "text/plain; charset=utf-8",
            "Jellyfin Server".to_string(),
        ),
        (["system", "info", "public"], "GET") => {
            JellyfinResult::Json(200, public_system_info(&jf_server_id, lan_ip, port))
        }
        (["system", "info"], "GET") => {
            JellyfinResult::Json(200, full_system_info(&jf_server_id, lan_ip, port))
        }
        (["system", "endpoint"], "GET") => {
            JellyfinResult::Json(200, json!({"IsLocal": true, "IsInNetwork": true}))
        }
        (["branding", "configuration"], "GET") => JellyfinResult::Json(
            200,
            json!({
                "LoginDisclaimer": "Pock Reel (LAN)",
                "CustomCss": "",
                "SplashscreenEnabled": false
            }),
        ),
        (["branding", "css"], "GET") => {
            JellyfinResult::Raw(200, "OK", "text/css; charset=utf-8", String::new())
        }
        (["quickconnect", "enabled"], "GET") => {
            JellyfinResult::Raw(200, "OK", "application/json", "false".to_string())
        }
        (["users", "public"], "GET") => JellyfinResult::Json(
            200,
            json!([user_dto(&jf_server_id, &user_id, &movies_lib_id)]),
        ),
        (["users", "authenticatebyname"], "POST") => JellyfinResult::Json(
            200,
            json!({
                "User": user_dto(&jf_server_id, &user_id, &movies_lib_id),
                "SessionInfo": session_info_dto(&user_id, remote_ip),
                "AccessToken": access_token,
                "ServerId": jf_server_id
            }),
        ),
        (["users", "me"], "GET") | (["users", _], "GET") => JellyfinResult::Json(
            200,
            user_dto(&jf_server_id, &user_id, &movies_lib_id),
        ),
        (s, "POST" | "DELETE") if s.first() == Some(&"sessions") => JellyfinResult::Empty(204),
        (["sessions"], "GET") => {
            JellyfinResult::Json(200, json!([session_info_dto(&user_id, remote_ip)]))
        }
        (s, "GET") if s.first() == Some(&"displaypreferences") => {
            let pref_id = orig_norm.get(1).map(|s| s.as_str()).unwrap_or("usersettings");
            JellyfinResult::Json(
                200,
                json!({
                    "Id": pref_id,
                    "CustomPrefs": {},
                    "SortBy": "SortName",
                    "SortOrder": "Ascending",
                    "ViewType": "Thumb",
                    "RememberIndexing": false,
                    "RememberSorting": false,
                    "ScrollDirection": "Horizontal",
                    "ShowBackdrop": true,
                    "ShowSidebar": false,
                    "PrimaryImageHeight": 250,
                    "PrimaryImageWidth": 250
                }),
            )
        }
        (s, "POST") if s.first() == Some(&"displaypreferences") => JellyfinResult::Empty(204),
        (["userviews"], "GET")
        | (["users", _, "views"], "GET")
        | (["library", "mediafolders"], "GET") => JellyfinResult::Json(
            200,
            query_result(
                vec![movies_library_dto(&jf_server_id, &movies_lib_id, movies_dir)],
                1,
                0,
            ),
        ),
        (["library", "virtualfolders"], "GET") => JellyfinResult::Json(
            200,
            json!([{
                "Name": "Movies",
                "Locations": [movies_dir.to_string_lossy()],
                "CollectionType": "movies",
                "ItemId": movies_lib_id,
                "LibraryOptions": {}
            }]),
        ),
        (["users", _, "items", "latest"], "GET") | (["items", "latest"], "GET") => {
            let limit = q(query, "limit")
                .and_then(|v| v.parse::<usize>().ok())
                .unwrap_or(16)
                .clamp(1, 200);
            let items: Vec<Value> = list_movies(movies_dir)
                .into_iter()
                .take(limit)
                .map(|mv| movie_item_dto(&mv, &jf_server_id, &movies_lib_id))
                .collect();
            JellyfinResult::Json(200, Value::Array(items))
        }
        (["users", _, "items", "resume"], "GET")
        | (["items", "resume"], "GET")
        | (["shows", "nextup"], "GET") => JellyfinResult::Json(200, query_result(vec![], 0, 0)),
        (["users", _, "items"], "GET") | (["items"], "GET") => {
            handle_items_query(query, movies_dir, &jf_server_id, &movies_lib_id)
        }
        (["items", "filters"], "GET") => JellyfinResult::Json(
            200,
            json!({"Genres": [], "Tags": [], "OfficialRatings": [], "Years": []}),
        ),
        (["items", "filters2"], "GET") => JellyfinResult::Json(
            200,
            json!({"Genres": [], "Tags": [], "OfficialRatings": []}),
        ),
        (s, "GET") if matches!(s.first(), Some(&"genres" | &"studios" | &"persons")) => {
            JellyfinResult::Json(200, query_result(vec![], 0, 0))
        }
        (["items", item_id, "playbackinfo"], "GET" | "POST") => {
            let id_lower = item_id.to_ascii_lowercase();
            let movies = list_movies(movies_dir);
            if let Some(mv) = movies.into_iter().find(|mv| mv.id == id_lower) {
                JellyfinResult::Json(
                    200,
                    json!({
                        "MediaSources": [media_source_dto(&mv)],
                        "PlaySessionId": new_id().replace('-', "")
                    }),
                )
            } else {
                JellyfinResult::Json(404, json!({"message": "Movie not found"}))
            }
        }
        (s, _) if s.len() >= 3 && s[0] == "items" && s[2] == "images" => {
            JellyfinResult::Empty(404)
        }
        (s, "GET")
            if s.len() >= 3
                && s[0] == "items"
                && matches!(s[2], "localtrailers" | "specialfeatures" | "intros") =>
        {
            JellyfinResult::Json(200, json!([]))
        }
        (s, "GET") if s.len() >= 3 && s[0] == "items" && s[2] == "similar" => {
            JellyfinResult::Json(200, query_result(vec![], 0, 0))
        }
        (s, "GET") if s.len() >= 3 && s[0] == "items" && s[2] == "thememedia" => {
            JellyfinResult::Json(
                200,
                json!({
                    "ThemeVideosResult": query_result(vec![], 0, 0),
                    "ThemeSongsResult": query_result(vec![], 0, 0),
                    "SoundtrackSongsResult": query_result(vec![], 0, 0)
                }),
            )
        }
        (["items", item_id, "download"], "GET") => {
            let id_lower = item_id.to_ascii_lowercase();
            if let Some(mv) = list_movies(movies_dir).into_iter().find(|mv| mv.id == id_lower) {
                JellyfinResult::StreamFile {
                    path: mv.path,
                    mime: mv.mime,
                    display_name: mv.file_name,
                    etag: mv.etag,
                }
            } else {
                JellyfinResult::Json(404, json!({"message": "Movie not found"}))
            }
        }
        (["users", _, "items", item_id], "GET") | (["items", item_id], "GET") => {
            let id_lower = item_id.to_ascii_lowercase();
            if id_lower == movies_lib_id {
                JellyfinResult::Json(
                    200,
                    movies_library_dto(&jf_server_id, &movies_lib_id, movies_dir),
                )
            } else if let Some(mv) = list_movies(movies_dir).into_iter().find(|mv| mv.id == id_lower)
            {
                JellyfinResult::Json(200, movie_item_dto(&mv, &jf_server_id, &movies_lib_id))
            } else {
                JellyfinResult::Json(404, json!({"message": "Item not found"}))
            }
        }
        (s, "GET" | "HEAD")
            if s.len() >= 3
                && s[0] == "videos"
                && (s[2] == "stream" || s[2].starts_with("stream.")) =>
        {
            let id_lower = s[1].to_ascii_lowercase();
            if let Some(mv) = list_movies(movies_dir).into_iter().find(|mv| mv.id == id_lower) {
                if m == "HEAD" {
                    JellyfinResult::Raw(200, "OK", Box::leak(mv.mime.into_boxed_str()), String::new())
                } else {
                    JellyfinResult::StreamFile {
                        path: mv.path,
                        mime: mv.mime,
                        display_name: mv.file_name,
                        etag: mv.etag,
                    }
                }
            } else {
                JellyfinResult::Json(404, json!({"message": "Video not found"}))
            }
        }
        (s, _)
            if s.first() == Some(&"users")
                && (s.contains(&"playeditems") || s.contains(&"favoriteitems")) =>
        {
            JellyfinResult::Json(200, user_data_dto())
        }
        (s, _) if matches!(s.first(), Some(&"audio" | &"socket")) => JellyfinResult::Empty(404),
        _ => JellyfinResult::Json(404, json!({"message": "Not found"})),
    };
    Some(res)
}

fn handle_items_query(
    query: &HashMap<String, String>,
    movies_dir: &Path,
    jf_server_id: &str,
    movies_lib_id: &str,
) -> JellyfinResult {
    let ids_param: Option<Vec<String>> = q(query, "ids").map(|s| {
        s.split(',')
            .map(|p| p.trim().to_ascii_lowercase())
            .filter(|p| !p.is_empty())
            .collect()
    });
    let include_types: Option<Vec<String>> = q(query, "includeitemtypes").map(|s| {
        s.split(',')
            .map(|p| p.trim().to_ascii_lowercase())
            .filter(|p| !p.is_empty())
            .collect()
    });
    if let Some(ref types) = include_types {
        if !types.is_empty()
            && !types.iter().any(|t| t == "movie" || t == "video")
        {
            return JellyfinResult::Json(200, query_result(vec![], 0, 0));
        }
    }

    let search = q(query, "searchterm")
        .unwrap_or("")
        .trim()
        .to_ascii_lowercase();
    let sort_by = q(query, "sortby").unwrap_or("").to_ascii_lowercase();
    let sort_desc = q(query, "sortorder")
        .map(|s| s.eq_ignore_ascii_case("descending"))
        .unwrap_or(false);
    let start_index = q(query, "startindex")
        .and_then(|v| v.parse::<usize>().ok())
        .unwrap_or(0);
    let limit = q(query, "limit")
        .and_then(|v| v.parse::<usize>().ok())
        .unwrap_or(200)
        .clamp(1, 500);

    let mut movies = list_movies(movies_dir);
    if let Some(ref ids) = ids_param {
        if !ids.is_empty() {
            movies.retain(|mv| ids.contains(&mv.id));
        }
    }
    if !search.is_empty() {
        movies.retain(|mv| {
            mv.title.to_ascii_lowercase().contains(&search)
                || mv.file_name.to_ascii_lowercase().contains(&search)
        });
    }
    if sort_by.contains("datecreated") {
        movies.sort_by(|a, b| a.mtime_ms.cmp(&b.mtime_ms));
    } else if sort_by.contains("premiere") || sort_by.contains("year") {
        movies.sort_by(|a, b| a.year.unwrap_or(0).cmp(&b.year.unwrap_or(0)));
    } else {
        movies.sort_by(|a, b| {
            a.title
                .to_ascii_lowercase()
                .cmp(&b.title.to_ascii_lowercase())
        });
    }
    if sort_desc {
        movies.reverse();
    }

    let total = movies.len();
    let page: Vec<Value> = movies
        .into_iter()
        .skip(start_index)
        .take(limit)
        .map(|mv| movie_item_dto(&mv, jf_server_id, movies_lib_id))
        .collect();
    JellyfinResult::Json(200, query_result(page, total, start_index))
}

fn public_system_info(jf_server_id: &str, lan_ip: Option<&str>, port: i32) -> Value {
    let host = lan_ip.unwrap_or("127.0.0.1");
    json!({
        "LocalAddress": format!("http://{host}:{port}"),
        "ServerName": SERVER_NAME,
        "Version": JELLYFIN_VERSION,
        "ProductName": "Jellyfin Server",
        "OperatingSystem": "Android",
        "Id": jf_server_id,
        "StartupWizardCompleted": true
    })
}

fn full_system_info(jf_server_id: &str, lan_ip: Option<&str>, port: i32) -> Value {
    let host = lan_ip.unwrap_or("127.0.0.1");
    json!({
        "LocalAddress": format!("http://{host}:{port}"),
        "ServerName": SERVER_NAME,
        "Version": JELLYFIN_VERSION,
        "ProductName": "Jellyfin Server",
        "OperatingSystem": "Android",
        "Id": jf_server_id,
        "StartupWizardCompleted": true,
        "OperatingSystemDisplayName": "Android (Pock Agent)",
        "HasPendingRestart": false,
        "IsShuttingDown": false,
        "SupportsLibraryMonitor": false,
        "WebSocketPortNumber": port,
        "CanSelfRestart": false,
        "CanLaunchWebBrowser": false,
        "HasUpdateAvailable": false,
        "TranscodingTempPath": "",
        "CompletedInstallations": []
    })
}

fn user_dto(jf_server_id: &str, user_id: &str, movies_lib_id: &str) -> Value {
    json!({
        "Name": USER_NAME,
        "ServerId": jf_server_id,
        "Id": user_id,
        "HasPassword": false,
        "HasConfiguredPassword": false,
        "HasConfiguredEasyPassword": false,
        "EnableAutoLogin": true,
        "Configuration": {
            "PlayDefaultAudioTrack": true,
            "DisplayMissingEpisodes": false,
            "EnableLocalPassword": false,
            "HidePlayedInLatest": false,
            "RememberAudioSelections": true,
            "RememberSubtitleSelections": true,
            "OrderedViews": [movies_lib_id],
            "LatestItemsExcludes": [],
            "MyMediaExcludes": []
        },
        "Policy": {
            "IsAdministrator": true,
            "IsHidden": false,
            "IsDisabled": false,
            "EnableAllFolders": true,
            "EnableMediaPlayback": true,
            "EnableVideoPlaybackTranscoding": false,
            "EnableAudioPlaybackTranscoding": false,
            "EnableContentDownloading": true,
            "EnabledFolders": [],
            "BlockedTags": [],
            "AllowedTags": []
        }
    })
}

fn session_info_dto(user_id: &str, remote_ip: &str) -> Value {
    json!({
        "Id": stable_id(&format!("pn-jf-session-{remote_ip}")),
        "UserId": user_id,
        "UserName": USER_NAME,
        "Client": "POCK",
        "DeviceName": "Jellyfin Client",
        "DeviceId": stable_id(&format!("pn-jf-device-{remote_ip}")),
        "ApplicationVersion": JELLYFIN_VERSION,
        "IsActive": true,
        "SupportsRemoteControl": false,
        "SupportsMediaControl": false,
        "RemoteEndPoint": remote_ip,
        "LastActivityDate": now_iso(),
        "PlayState": {
            "CanSeek": true,
            "IsPaused": false,
            "IsMuted": false
        }
    })
}

fn movies_library_dto(jf_server_id: &str, movies_lib_id: &str, movies_dir: &Path) -> Value {
    json!({
        "Name": "Movies",
        "ServerId": jf_server_id,
        "Id": movies_lib_id,
        "Etag": movies_lib_id,
        "Type": "CollectionFolder",
        "CollectionType": "movies",
        "IsFolder": true,
        "Path": movies_dir.to_string_lossy(),
        "UserData": user_data_dto(),
        "ImageTags": {},
        "BackdropImageTags": []
    })
}

fn movie_item_dto(mv: &MovieEntry, jf_server_id: &str, movies_lib_id: &str) -> Value {
    let lower_name = mv.file_name.to_ascii_lowercase();
    let is_hd = lower_name.contains("1080") || lower_name.contains("720");
    let mut obj = json!({
        "Name": mv.title,
        "OriginalTitle": mv.title,
        "SortName": mv.title.to_ascii_lowercase(),
        "ServerId": jf_server_id,
        "Id": mv.id,
        "Etag": stable_id(&mv.etag),
        "ParentId": movies_lib_id,
        "Type": "Movie",
        "MediaType": "Video",
        "IsFolder": false,
        "IsHD": is_hd,
        "Container": mv.ext,
        "Path": mv.path.to_string_lossy(),
        "DateCreated": crate::crypto::epoch_ms_to_iso(mv.mtime_ms),
        "LocationType": "FileSystem",
        "VideoType": "VideoFile",
        "CanDownload": true,
        "CanDelete": false,
        "PlayAccess": "Full",
        "MediaSources": [media_source_dto(mv)],
        "UserData": user_data_dto(),
        "ImageTags": {},
        "BackdropImageTags": [],
        "ProviderIds": {},
        "GenreItems": [],
        "Genres": [],
        "People": [],
        "Studios": [],
        "Tags": [],
        "LocalTrailerCount": 0,
        "SpecialFeatureCount": 0
    });
    if let Some(y) = mv.year {
        if let Some(map) = obj.as_object_mut() {
            map.insert("ProductionYear".into(), json!(y));
            map.insert("PremiereDate".into(), json!(format!("{y}-01-01T00:00:00Z")));
        }
    }
    obj
}

fn media_source_dto(mv: &MovieEntry) -> Value {
    let lower = mv.file_name.to_ascii_lowercase();
    let vcodec = if lower.contains("hevc") || lower.contains("x265") {
        "hevc"
    } else {
        "h264"
    };
    let acodec = if lower.contains("dd5") || lower.contains("ac3") {
        "ac3"
    } else {
        "aac"
    };
    json!({
        "Protocol": "File",
        "Id": mv.id,
        "Path": mv.path.to_string_lossy(),
        "Type": "Default",
        "Container": mv.ext,
        "Size": mv.size,
        "Name": mv.file_name,
        "IsRemote": false,
        "ETag": stable_id(&mv.etag),
        "SupportsTranscoding": false,
        "SupportsDirectStream": true,
        "SupportsDirectPlay": true,
        "IsInfiniteStream": false,
        "RequiresOpening": false,
        "RequiresClosing": false,
        "DirectStreamUrl": format!("/Videos/{}/stream?static=true&mediaSourceId={}", mv.id, mv.id),
        "MediaStreams": [
            {
                "Index": 0,
                "Type": "Video",
                "Codec": vcodec,
                "IsDefault": true,
                "IsForced": false,
                "IsExternal": false
            },
            {
                "Index": 1,
                "Type": "Audio",
                "Codec": acodec,
                "IsDefault": true,
                "IsForced": false,
                "IsExternal": false
            }
        ]
    })
}

fn user_data_dto() -> Value {
    json!({
        "PlaybackPositionTicks": 0,
        "PlayCount": 0,
        "IsFavorite": false,
        "Played": false
    })
}

fn query_result(items: Vec<Value>, total: usize, start_index: usize) -> Value {
    json!({
        "Items": items,
        "TotalRecordCount": total,
        "StartIndex": start_index
    })
}
