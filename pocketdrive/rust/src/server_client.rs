use crate::errors::{CoreError, CoreResult};
use futures_util::StreamExt;
use reqwest::header::{AUTHORIZATION, RANGE};
use rustls::client::danger::{HandshakeSignatureValid, ServerCertVerified, ServerCertVerifier};
use rustls::pki_types::{CertificateDer, ServerName, UnixTime};
use rustls::{ClientConfig, DigitallySignedStruct, Error as TlsError, RootCertStore, SignatureScheme};
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::path::Path;
use std::sync::Arc;
use tokio::io::AsyncWriteExt;
use url::Url;

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadResult {
    pub output_path: String,
    pub bytes_written: u64,
    pub sha256_hex: String,
    pub resumed: bool,
}

#[derive(Debug)]
struct PinnedFingerprintVerifier {
    expected_sha256_hex: Option<String>,
    webpki: Arc<rustls::client::WebPkiServerVerifier>,
}

impl PinnedFingerprintVerifier {
    fn new(expected_fingerprint: Option<&str>) -> CoreResult<Self> {
        let mut root_store = RootCertStore::empty();
        root_store.extend(webpki_roots::TLS_SERVER_ROOTS.iter().cloned());
        let provider = Arc::new(rustls::crypto::ring::default_provider());
        let webpki = rustls::client::WebPkiServerVerifier::builder_with_provider(
            Arc::new(root_store),
            provider,
        )
        .build()
        .map_err(|e| CoreError::Network(e.to_string()))?;

        let normalized = expected_fingerprint
            .map(normalize_fingerprint)
            .filter(|s| !s.is_empty());

        Ok(Self {
            expected_sha256_hex: normalized,
            webpki,
        })
    }
}

impl ServerCertVerifier for PinnedFingerprintVerifier {
    fn verify_server_cert(
        &self,
        end_entity: &CertificateDer<'_>,
        intermediates: &[CertificateDer<'_>],
        server_name: &ServerName<'_>,
        ocsp_response: &[u8],
        now: UnixTime,
    ) -> Result<ServerCertVerified, TlsError> {
        if let Some(expected) = &self.expected_sha256_hex {
            let actual = hex::encode(Sha256::digest(end_entity.as_ref()));
            if &actual == expected {
                return Ok(ServerCertVerified::assertion());
            }
            return Err(TlsError::General(format!(
                "Pinned certificate fingerprint mismatch: expected {expected}, got {actual}"
            )));
        }

        self.webpki
            .verify_server_cert(end_entity, intermediates, server_name, ocsp_response, now)
    }

    fn verify_tls12_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, TlsError> {
        self.webpki.verify_tls12_signature(message, cert, dss)
    }

    fn verify_tls13_signature(
        &self,
        message: &[u8],
        cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct,
    ) -> Result<HandshakeSignatureValid, TlsError> {
        self.webpki.verify_tls13_signature(message, cert, dss)
    }

    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.webpki.supported_verify_schemes()
    }
}

pub fn normalize_fingerprint(raw: &str) -> String {
    raw.trim()
        .trim_start_matches("sha256:")
        .trim_start_matches("SHA256:")
        .replace(':', "")
        .to_ascii_lowercase()
}

pub struct PocketDriveHttpClient {
    http: reqwest::Client,
    token: Option<String>,
}

impl PocketDriveHttpClient {
    pub fn new(token: Option<&str>, pinned_fingerprint: Option<&str>) -> CoreResult<Self> {
        let verifier = PinnedFingerprintVerifier::new(pinned_fingerprint)?;
        let provider = Arc::new(rustls::crypto::ring::default_provider());
        let tls_config = ClientConfig::builder_with_provider(provider)
            .with_safe_default_protocol_versions()
            .map_err(|e| CoreError::Network(e.to_string()))?
            .dangerous()
            .with_custom_certificate_verifier(Arc::new(verifier))
            .with_no_client_auth();

        let http = reqwest::Client::builder()
            .use_preconfigured_tls(tls_config)
            .connect_timeout(std::time::Duration::from_secs(10))
            .read_timeout(std::time::Duration::from_secs(60))
            .build()?;

        Ok(Self {
            http,
            token: token.map(|t| t.trim().to_string()).filter(|t| !t.is_empty()),
        })
    }

    pub async fn download_file_verified(
        &self,
        download_url: &str,
        output_path: &Path,
        expected_sha256: Option<&str>,
    ) -> CoreResult<DownloadResult> {
        let parsed = Url::parse(download_url)
            .map_err(|e| CoreError::Validation(format!("Invalid download URL: {e}")))?;

        if let Some(parent) = output_path.parent() {
            tokio::fs::create_dir_all(parent).await?;
        }

        let part_path = output_path.with_extension("part");
        let existing_len = tokio::fs::metadata(&part_path)
            .await
            .map(|m| m.len())
            .unwrap_or(0);

        let mut req = self.http.get(parsed);
        if let Some(tok) = &self.token {
            req = req.header(AUTHORIZATION, format!("Bearer {tok}"));
        }
        if existing_len > 0 {
            req = req.header(RANGE, format!("bytes={existing_len}-"));
        }

        let resp = req.send().await?;
        let status = resp.status();
        if !status.is_success() && status != reqwest::StatusCode::PARTIAL_CONTENT {
            return Err(CoreError::Network(format!(
                "Download failed with HTTP {}",
                status.as_u16()
            )));
        }

        let resumed = status == reqwest::StatusCode::PARTIAL_CONTENT && existing_len > 0;
        let mut out_file = if resumed {
            tokio::fs::OpenOptions::new()
                .append(true)
                .open(&part_path)
                .await?
        } else {
            tokio::fs::File::create(&part_path).await?
        };

        let mut stream = resp.bytes_stream();
        while let Some(chunk) = stream.next().await {
            let data = chunk?;
            out_file.write_all(&data).await?;
        }
        out_file.flush().await?;
        drop(out_file);

        let full_bytes = tokio::fs::read(&part_path).await?;
        let actual_sha = hex::encode(Sha256::digest(&full_bytes));
        if let Some(expected) = expected_sha256.map(|s| s.trim().to_ascii_lowercase()) {
            if !expected.is_empty() && actual_sha != expected {
                let _ = tokio::fs::remove_file(&part_path).await;
                return Err(CoreError::Validation(format!(
                    "Downloaded file SHA-256 mismatch: expected {expected}, got {actual_sha}"
                )));
            }
        }

        tokio::fs::rename(&part_path, output_path).await?;

        Ok(DownloadResult {
            output_path: output_path.to_string_lossy().into_owned(),
            bytes_written: full_bytes.len() as u64,
            sha256_hex: actual_sha,
            resumed,
        })
    }
}
