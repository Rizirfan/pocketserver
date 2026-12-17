from __future__ import annotations

import hashlib
import secrets
import uuid
from datetime import datetime, timedelta, timezone
from typing import Any

import jwt

from app.core.config import Settings
from app.core.exceptions import AuthError


def hash_token(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def generate_opaque_token(nbytes: int = 36) -> str:
    return secrets.token_urlsafe(nbytes)


def create_access_token(
    *,
    user_id: str,
    role: str,
    device_id: str,
    session_id: str,
    settings: Settings,
) -> tuple[str, int]:
    now = datetime.now(timezone.utc)
    expires_delta = timedelta(minutes=settings.access_token_minutes)
    exp = now + expires_delta
    payload: dict[str, Any] = {
        "sub": user_id,
        "role": role,
        "did": device_id,
        "sid": session_id,
        "jti": str(uuid.uuid4()),
        "iat": int(now.timestamp()),
        "exp": int(exp.timestamp()),
        "type": "access",
    }
    token = jwt.encode(payload, settings.get_or_create_secret_key(), algorithm="HS256")
    return token, int(expires_delta.total_seconds())


def decode_access_token(token: str, settings: Settings) -> dict[str, Any]:
    try:
        payload = jwt.decode(
            token,
            settings.get_or_create_secret_key(),
            algorithms=["HS256"],
            options={"require": ["sub", "role", "did", "sid", "exp", "type"]},
        )
        if payload.get("type") != "access":
            raise AuthError("Invalid token type", code="INVALID_TOKEN")
        return payload
    except jwt.ExpiredSignatureError as exc:
        raise AuthError("Access token expired", code="TOKEN_EXPIRED") from exc
    except jwt.PyJWTError as exc:
        raise AuthError("Invalid access token", code="INVALID_TOKEN") from exc
