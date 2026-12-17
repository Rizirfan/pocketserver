from __future__ import annotations

from fastapi import HTTPException, status


class PocketNodeError(HTTPException):
    """Base structured HTTP exception for PocketNode."""

    def __init__(self, status_code: int, code: str, detail: str) -> None:
        super().__init__(status_code=status_code, detail={"code": code, "message": detail})


class AuthError(PocketNodeError):
    def __init__(self, detail: str = "Authentication failed", code: str = "AUTH_FAILED") -> None:
        super().__init__(status.HTTP_401_UNAUTHORIZED, code, detail)


class ForbiddenError(PocketNodeError):
    def __init__(self, detail: str = "Permission denied", code: str = "FORBIDDEN") -> None:
        super().__init__(status.HTTP_403_FORBIDDEN, code, detail)


class NotFoundError(PocketNodeError):
    def __init__(self, detail: str = "Resource not found", code: str = "NOT_FOUND") -> None:
        super().__init__(status.HTTP_404_NOT_FOUND, code, detail)


class ConflictError(PocketNodeError):
    def __init__(self, detail: str = "Resource conflict", code: str = "CONFLICT") -> None:
        super().__init__(status.HTTP_409_CONFLICT, code, detail)


class QuotaExceededError(PocketNodeError):
    def __init__(self, detail: str = "Storage quota exceeded", code: str = "QUOTA_EXCEEDED") -> None:
        super().__init__(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, code, detail)


class ValidationError(PocketNodeError):
    def __init__(self, detail: str = "Invalid request", code: str = "VALIDATION_ERROR") -> None:
        super().__init__(status.HTTP_400_BAD_REQUEST, code, detail)


class StorageOfflineError(PocketNodeError):
    def __init__(self, detail: str = "Storage volume is offline or unavailable", code: str = "STORAGE_OFFLINE") -> None:
        super().__init__(status.HTTP_503_SERVICE_UNAVAILABLE, code, detail)
