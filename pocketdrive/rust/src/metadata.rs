use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CachedDriveFile {
    pub id: String,
    #[serde(default)]
    pub folder_id: Option<String>,
    pub name: String,
    #[serde(default)]
    pub mime_type: String,
    #[serde(default)]
    pub size_bytes: i64,
    #[serde(default)]
    pub is_starred: bool,
    #[serde(default)]
    pub updated_at: String,
    #[serde(default)]
    pub local_path: Option<String>,
    #[serde(default)]
    pub is_pinned_offline: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct CachedDriveFolder {
    pub id: String,
    #[serde(default)]
    pub parent_id: Option<String>,
    pub name: String,
    #[serde(default)]
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MovieProgressRecord {
    pub movie_name: String,
    pub position_ms: i64,
    pub duration_ms: i64,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TransferRecord {
    pub id: String,
    pub filename: String,
    pub direction: String,
    pub total_bytes: i64,
    pub transferred_bytes: i64,
    pub status: String,
    #[serde(default)]
    pub error: Option<String>,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ServerConnectionRecord {
    pub id: String,
    pub server_name: String,
    pub endpoint: String,
    #[serde(default)]
    pub certificate_fingerprint: String,
    #[serde(default)]
    pub username: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ParsedMovieMetadata {
    pub name: String,
    pub clean_title: String,
    pub year: Option<u32>,
    pub language: Option<String>,
    pub badges: Vec<String>,
}

const LANGUAGES: &[&str] = &[
    "tamil", "telugu", "hindi", "malayalam", "kannada",
    "english", "korean", "japanese", "spanish", "french",
];

const NOISE_TOKENS: &[&str] = &[
    "1080p", "720p", "480p", "2160p", "4k", "hdr10", "hdr10+", "hdr",
    "hdrip", "web-dl", "webdl", "webrip", "bluray", "brrip", "dvdrip",
    "hq", "hd", "x264", "x265", "hevc", "h264", "h265", "avc", "10bit",
    "dd5.1", "ddp5.1", "dd51", "ddp51", "ac3", "eac3", "dts", "aac",
    "esub", "sub", "multi", "dual",
];

fn capitalize_first(s: &str) -> String {
    let mut chars = s.chars();
    match chars.next() {
        None => String::new(),
        Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
    }
}

fn is_year_token(tok: &str) -> Option<u32> {
    if tok.len() == 4 && (tok.starts_with("19") || tok.starts_with("20")) {
        tok.parse::<u32>().ok().filter(|&y| (1900..=2099).contains(&y))
    } else {
        None
    }
}

/// Parses messy movie filenames into clean display titles, year, language, and technical badges.
pub fn parse_movie_metadata(name: &str, fallback_title: &str, ext: &str) -> ParsedMovieMetadata {
    let stem = match name.rfind('.') {
        Some(idx) if idx > 0 => &name[..idx],
        _ => name,
    };

    let replaced = stem.replace(['.', '_', '-'], " ");
    let normalized = replaced
        .split_whitespace()
        .collect::<Vec<_>>();

    // Strip leading domain prefixes like `www.example.com`
    let tokens: Vec<&str> = if normalized.len() >= 3
        && normalized[0].eq_ignore_ascii_case("www")
        && matches!(
            normalized.get(2).map(|s| s.to_ascii_lowercase()).as_deref(),
            Some("com" | "org" | "net" | "cc" | "to" | "in" | "de" | "ws" | "mx")
        ) {
        normalized[3..].to_vec()
    } else {
        normalized
    };

    let mut year: Option<u32> = None;
    let mut language: Option<String> = None;
    let mut cut_idx: Option<usize> = None;

    for (i, tok) in tokens.iter().enumerate() {
        let clean_tok = tok.trim_matches(|c: char| !c.is_alphanumeric() && c != '+');
        let lower = clean_tok.to_ascii_lowercase();

        if year.is_none() {
            if let Some(y) = is_year_token(clean_tok) {
                year = Some(y);
                if i > 0 && cut_idx.is_none() {
                    cut_idx = Some(i);
                }
            }
        }
        if language.is_none() && LANGUAGES.contains(&lower.as_str()) {
            language = Some(capitalize_first(&lower));
        }
        if i > 0 && cut_idx.is_none() && NOISE_TOKENS.contains(&lower.as_str()) {
            cut_idx = Some(i);
        }
    }

    let title_tokens = match cut_idx {
        Some(idx) if idx > 0 => &tokens[..idx],
        _ => &tokens[..],
    };
    let clean_title_raw = title_tokens
        .join(" ")
        .trim_matches(|c: char| c == '-' || c == '(' || c == ')' || c == '[' || c == ']' || c == ' ')
        .to_string();

    let clean_title = if !clean_title_raw.is_empty() {
        clean_title_raw
    } else if !fallback_title.trim().is_empty() {
        fallback_title.trim().to_string()
    } else {
        name.to_string()
    };

    let lower_full = name.to_ascii_lowercase();
    let mut badges: Vec<String> = Vec::new();
    if lower_full.contains("2160p") || lower_full.contains("4k") {
        badges.push("4K".to_string());
    } else if lower_full.contains("1080p") {
        badges.push("1080P".to_string());
    } else if lower_full.contains("720p") {
        badges.push("720P".to_string());
    } else if lower_full.contains("480p") {
        badges.push("480P".to_string());
    }

    if !ext.trim().is_empty() {
        badges.push(ext.trim().to_ascii_uppercase());
    }

    if lower_full.contains("ddp5") || lower_full.contains("eac3") {
        badges.push("DD+ 5.1".to_string());
    } else if lower_full.contains("dd5") || lower_full.contains("ac3") {
        badges.push("DD 5.1".to_string());
    } else if lower_full.contains("dts") {
        badges.push("DTS".to_string());
    }
    if lower_full.contains("aac") {
        badges.push("AAC".to_string());
    }
    if lower_full.contains("hevc") || lower_full.contains("x265") || lower_full.contains("h265") {
        badges.push("HEVC".to_string());
    } else if lower_full.contains("x264") || lower_full.contains("h264") {
        badges.push("x264".to_string());
    }
    if lower_full.contains("esub") || lower_full.contains("sub") {
        badges.push("ESub".to_string());
    }

    ParsedMovieMetadata {
        name: name.to_string(),
        clean_title,
        year,
        language,
        badges,
    }
}

#[cfg(test)]
mod tests {
    use super::parse_movie_metadata;

    #[test]
    fn parses_clean_title_year_and_badges() {
        let parsed = parse_movie_metadata(
            "Interstellar.2014.1080p.BluRay.x265.HEVC.AAC.ESub.mkv",
            "",
            "mkv",
        );
        assert_eq!(parsed.clean_title, "Interstellar");
        assert_eq!(parsed.year, Some(2014));
        assert!(parsed.badges.contains(&"1080P".to_string()));
        assert!(parsed.badges.contains(&"MKV".to_string()));
        assert!(parsed.badges.contains(&"HEVC".to_string()));
        assert!(parsed.badges.contains(&"ESub".to_string()));
    }
}
