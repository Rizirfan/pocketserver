from __future__ import annotations

from datetime import datetime, timezone

from fastapi import APIRouter, Depends, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.exceptions import ForbiddenError, NotFoundError, ValidationError
from app.database.session import get_db
from app.models.entities import FileRecord, Folder, Share, User
from app.schemas.shares import ShareCreateRequest, ShareOut
from app.security.dependencies import AuthContext, get_current_auth
from app.services.audit_service import log_event

router = APIRouter(prefix="/shares", tags=["shares"])


def _hydrate_shares(db: Session, shares: list[Share]) -> list[ShareOut]:
    user_cache: dict[str, str] = {}
    out: list[ShareOut] = []

    def _uname(uid: str | None) -> str:
        if not uid:
            return ""
        if uid not in user_cache:
            u = db.get(User, uid)
            user_cache[uid] = u.username if u else "unknown"
        return user_cache[uid]

    for s in shares:
        item_name = ""
        if s.item_type == "file":
            f = db.get(FileRecord, s.item_id)
            item_name = f.name if f else "(deleted file)"
        elif s.item_type == "folder":
            d = db.get(Folder, s.item_id)
            item_name = d.name if d else "(deleted folder)"
        out.append(
            ShareOut(
                id=s.id,
                item_type=s.item_type,
                item_id=s.item_id,
                item_name=item_name,
                owner_id=s.owner_id,
                owner_username=_uname(s.owner_id),
                shared_with_user_id=s.shared_with_user_id,
                shared_with_username=_uname(s.shared_with_user_id),
                permission=s.permission,
                expires_at=s.expires_at,
                created_at=s.created_at,
                revoked_at=s.revoked_at,
            )
        )
    return out


@router.get("/with-me", response_model=list[ShareOut])
def shared_with_me(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[ShareOut]:
    rows = db.scalars(
        select(Share)
        .where(
            Share.shared_with_user_id == auth.user.id,
            Share.revoked_at.is_(None),
        )
        .order_by(Share.created_at.desc())
    ).all()
    return _hydrate_shares(db, list(rows))


@router.get("/by-me", response_model=list[ShareOut])
def shared_by_me(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> list[ShareOut]:
    rows = db.scalars(
        select(Share)
        .where(
            Share.owner_id == auth.user.id,
            Share.revoked_at.is_(None),
        )
        .order_by(Share.created_at.desc())
    ).all()
    return _hydrate_shares(db, list(rows))


@router.post("", response_model=ShareOut, status_code=status.HTTP_201_CREATED)
def create_share(
    req: ShareCreateRequest,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> ShareOut:
    recipient = db.get(User, req.shared_with_user_id)
    if recipient is None or not recipient.is_active:
        raise NotFoundError("Recipient user not found or inactive")
    if recipient.id == auth.user.id:
        raise ValidationError("Cannot share an item with yourself")

    if req.item_type == "file":
        item = db.get(FileRecord, req.item_id)
        if item is None or item.is_trashed:
            raise NotFoundError("File not found")
        if item.owner_id != auth.user.id and auth.user.role not in ("owner", "admin"):
            raise ForbiddenError("Only the owner can share this file")
        owner_id = item.owner_id
    else:
        item = db.get(Folder, req.item_id)
        if item is None or item.is_trashed:
            raise NotFoundError("Folder not found")
        if item.owner_id != auth.user.id and auth.user.role not in ("owner", "admin"):
            raise ForbiddenError("Only the owner can share this folder")
        owner_id = item.owner_id

    existing = db.scalar(
        select(Share).where(
            Share.item_type == req.item_type,
            Share.item_id == req.item_id,
            Share.shared_with_user_id == req.shared_with_user_id,
            Share.revoked_at.is_(None),
        )
    )
    if existing:
        existing.permission = req.permission
        existing.expires_at = req.expires_at
        share = existing
    else:
        share = Share(
            item_type=req.item_type,
            item_id=req.item_id,
            owner_id=owner_id,
            shared_with_user_id=req.shared_with_user_id,
            permission=req.permission,
            expires_at=req.expires_at,
        )
        db.add(share)
        db.flush()

    log_event(
        db,
        action="share.create",
        user_id=auth.user.id,
        target_type=req.item_type,
        target_id=req.item_id,
        detail=f"Shared with '{recipient.username}' ({req.permission})",
        ip_address=auth.client_ip,
    )
    db.commit()
    db.refresh(share)
    return _hydrate_shares(db, [share])[0]


@router.delete("/{share_id}", status_code=status.HTTP_204_NO_CONTENT)
def revoke_share(
    share_id: str,
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> None:
    share = db.get(Share, share_id)
    if share is None:
        raise NotFoundError("Share not found")
    if (
        share.owner_id != auth.user.id
        and share.shared_with_user_id != auth.user.id
        and auth.user.role not in ("owner", "admin")
    ):
        raise ForbiddenError("Not authorized to revoke this share")

    share.revoked_at = datetime.now(timezone.utc)
    log_event(
        db,
        action="share.revoke",
        user_id=auth.user.id,
        target_type=share.item_type,
        target_id=share.item_id,
        ip_address=auth.client_ip,
    )
    db.commit()
