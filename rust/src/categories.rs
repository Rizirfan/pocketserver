pub const IMAGES: &str = "Images";
pub const VIDEOS: &str = "Videos";
pub const AUDIO: &str = "Audio";
pub const DOCUMENTS: &str = "Documents";
pub const OTHERS: &str = "Others";

pub const ALL_CATEGORIES: [&str; 5] = [IMAGES, VIDEOS, AUDIO, DOCUMENTS, OTHERS];

pub const MOVIE_EXTENSIONS: [&str; 8] = ["mp4", "mkv", "webm", "mov", "m4v", "3gp", "avi", "ogv"];

pub fn is_movie_ext(ext: &str) -> bool {
    let lower = ext.to_ascii_lowercase();
    MOVIE_EXTENSIONS.iter().any(|e| *e == lower)
}

pub fn file_ext_lower(filename: &str) -> String {
    filename
        .rsplit_once('.')
        .map(|(_, e)| e.to_ascii_lowercase())
        .unwrap_or_default()
}

pub fn category_for(mime_type: Option<&str>, filename: &str) -> &'static str {
    let mime = mime_type.unwrap_or("").to_ascii_lowercase();
    if mime.starts_with("image/") {
        return IMAGES;
    }
    if mime.starts_with("video/") {
        return VIDEOS;
    }
    if mime.starts_with("audio/") {
        return AUDIO;
    }
    if mime == "application/pdf" || mime.starts_with("text/") {
        return DOCUMENTS;
    }
    if mime.contains("msword")
        || mime.contains("wordprocessing")
        || mime.contains("spreadsheet")
        || mime.contains("presentation")
        || mime.contains("ms-excel")
        || mime.contains("ms-powerpoint")
        || mime.contains("officedocument")
        || mime.contains("opendocument")
    {
        return DOCUMENTS;
    }

    match file_ext_lower(filename).as_str() {
        "jpg" | "jpeg" | "png" | "gif" | "webp" | "bmp" | "svg" | "heic" | "heif" | "avif"
        | "ico" | "tiff" | "tif" => IMAGES,
        "mp4" | "mkv" | "webm" | "mov" | "3gp" | "avi" | "m4v" | "ts" | "wmv" | "flv" => VIDEOS,
        "mp3" | "wav" | "ogg" | "flac" | "m4a" | "aac" | "opus" | "mid" | "midi" | "amr"
        | "ape" | "wma" | "aiff" | "aif" => AUDIO,
        "pdf" | "doc" | "docx" | "xls" | "xlsx" | "ppt" | "pptx" | "txt" | "md" | "csv"
        | "rtf" | "odt" | "ods" | "odp" | "epub" | "mobi" => DOCUMENTS,
        _ => OTHERS,
    }
}

pub fn mime_for(filename: &str, fallback: Option<&str>) -> String {
    if let Some(fb) = fallback {
        if !fb.trim().is_empty() && fb != "application/octet-stream" {
            return fb.to_string();
        }
    }
    match file_ext_lower(filename).as_str() {
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "svg" => "image/svg+xml",
        "bmp" => "image/bmp",
        "heic" | "heif" => "image/heic",
        "mp4" | "m4v" => "video/mp4",
        "webm" => "video/webm",
        "mkv" => "video/x-matroska",
        "mov" => "video/quicktime",
        "avi" => "video/x-msvideo",
        "3gp" => "video/3gpp",
        "ogv" => "video/ogg",
        "mp3" => "audio/mpeg",
        "wav" => "audio/wav",
        "ogg" | "opus" => "audio/ogg",
        "flac" => "audio/flac",
        "m4a" => "audio/mp4",
        "aac" => "audio/aac",
        "pdf" => "application/pdf",
        "txt" | "log" | "md" => "text/plain",
        "csv" => "text/csv",
        "json" => "application/json",
        "html" | "htm" => "text/html",
        "css" => "text/css",
        "js" | "mjs" => "application/javascript",
        "zip" => "application/zip",
        "apk" => "application/vnd.android.package-archive",
        "doc" => "application/msword",
        "docx" => "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" => "application/vnd.ms-excel",
        "xlsx" => "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" => "application/vnd.ms-powerpoint",
        "pptx" => "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        _ => "application/octet-stream",
    }
    .to_string()
}
