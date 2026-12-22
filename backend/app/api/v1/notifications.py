from __future__ import annotations

from fastapi import APIRouter, Depends, Query
from sqlalchemy.orm import Session

from app.database.session import get_db
from app.schemas.notifications import NotificationOut
from app.security.dependencies import AuthContext, get_current_auth
from app.services.notification_service import list_notifications

router = APIRouter(prefix="/notifications", tags=["notifications"])


@router.get("", response_model=list[NotificationOut])
def get_notifications(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
    limit: int = Query(default=30, ge=1, le=100),
) -> list[NotificationOut]:
    return [NotificationOut(**item) for item in list_notifications(db, auth.user, limit=limit)]
