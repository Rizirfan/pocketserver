from __future__ import annotations

from datetime import datetime, timezone

from fastapi import APIRouter, Depends, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.config import Settings, get_settings
from app.core.exceptions import ConflictError, ForbiddenError, NotFoundError, ValidationError
from app.database.session import get_db
from app.models.entities import Permission, SessionRecord, User
from app.schemas.users import (
    PermissionGrantRequest,
    PermissionOut,
    UserCreate,
    UserOut,
    UserUpdate,
)
from app.security.dependencies import AuthContext, get_current_auth, require_roles
from app.security.passwords import hash_password
from app.services.audit_service import log_event
from app.services.usage_service import usage_for_user

router = APIRouter(prefix="/users", tags=["users"])


def _user_out(db: Session, user: User) -> UserOut:
    usage = usage_for_user(db, user.id)
    if user.used_bytes != usage.active_bytes:
        user.used_bytes = usage.active_bytes
        db.flush()
    return UserOut(
        id=user.id,
        username=user.username,
        email=user.email,
        display_name=user.display_name,
        role=user.role,
        is_active=user.is_active,
        quota_bytes=user.quota_bytes,
        used_bytes=usage.active_bytes,
        trash_bytes=usage.trash_bytes,
        created_at=user.created_at,
        updated_at=user.updated_at,
        last_login_at=user.last_login_at,
    )


@router.get("", response_model=list[UserOut])
def list_users(
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> list[UserOut]:
    users = db.scalars(select(User).order_by(User.created_at.asc())).all()
    return [_user_out(db, u) for u in users]


@router.get("/me", response_model=UserOut)
def get_me(
    auth: AuthContext = Depends(get_current_auth),
    db: Session = Depends(get_db),
) -> UserOut:
    summary = _user_out(db, auth.user)
    db.commit()
    return summary


@router.post("", response_model=UserOut, status_code=status.HTTP_201_CREATED)
def create_user(
    req: UserCreate,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
    settings: Settings = Depends(get_settings),
) -> UserOut:
    if req.role == "owner" and auth.user.role != "owner":
        raise ForbiddenError("Only an owner can create another owner account")

    username = req.username.strip()
    if db.scalar(select(User).where(User.username == username)) is not None:
        raise ConflictError("Username already exists", code="USERNAME_EXISTS")
    if req.email and db.scalar(select(User).where(User.email == req.email)) is not None:
        raise ConflictError("Email already exists", code="EMAIL_EXISTS")

    user = User(
        username=username,
        display_name=req.display_name.strip() or username,
        email=req.email,
        password_hash=hash_password(req.password),
        role=req.role,
        quota_bytes=req.quota_bytes,
    )
    db.add(user)
    db.flush()
    settings.ensure_directories()
    (settings.users_data_dir / user.id).mkdir(parents=True, exist_ok=True)
    log_event(
        db,
        action="user.create",
        user_id=auth.user.id,
        target_type="user",
        target_id=user.id,
        detail=f"Created user '{username}' with role '{req.role}'",
        ip_address=auth.client_ip,
    )
    db.commit()
    db.refresh(user)
    return _user_out(db, user)


@router.patch("/{user_id}", response_model=UserOut)
def update_user(
    user_id: str,
    req: UserUpdate,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> UserOut:
    target = db.get(User, user_id)
    if target is None:
        raise NotFoundError("User not found", code="USER_NOT_FOUND")
    if target.role == "owner" and auth.user.role != "owner":
        raise ForbiddenError("Admin cannot modify an owner account")
    if req.role == "owner" and auth.user.role != "owner":
        raise ForbiddenError("Admin cannot promote a user to owner")

    if req.username is not None:
        new_username = req.username.strip()
        if new_username != target.username:
            existing = db.scalar(select(User).where(User.username == new_username, User.id != target.id))
            if existing is not None:
                raise ConflictError("Username already exists", code="USERNAME_TAKEN")
            target.username = new_username
    if req.display_name is not None:
        target.display_name = req.display_name.strip()
    if req.email is not None:
        target.email = req.email
    if req.role is not None:
        if target.id == auth.user.id and req.role != auth.user.role:
            raise ValidationError("Cannot change your own role")
        target.role = req.role
    if req.is_active is not None:
        if target.id == auth.user.id and not req.is_active:
            raise ValidationError("Cannot disable your own account")
        target.is_active = req.is_active
        if not req.is_active:
            now = datetime.now(timezone.utc)
            active_sessions = db.scalars(
                select(SessionRecord).where(
                    SessionRecord.user_id == target.id, SessionRecord.revoked_at.is_(None)
                )
            ).all()
            for s in active_sessions:
                s.revoked_at = now
    if req.quota_bytes is not None:
        target.quota_bytes = req.quota_bytes
    if req.password is not None:
        target.password_hash = hash_password(req.password)
        # Password reset by admin should unlock the account.
        target.failed_login_attempts = 0
        target.locked_until = None

    log_event(
        db,
        action="user.update",
        user_id=auth.user.id,
        target_type="user",
        target_id=target.id,
        detail=f"Updated user '{target.username}'",
        ip_address=auth.client_ip,
    )
    db.commit()
    db.refresh(target)
    return _user_out(db, target)


@router.delete("/{user_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_user(
    user_id: str,
    auth: AuthContext = Depends(require_roles("owner")),
    db: Session = Depends(get_db),
) -> None:
    if user_id == auth.user.id:
        raise ValidationError("Cannot delete your own owner account")
    target = db.get(User, user_id)
    if target is None:
        raise NotFoundError("User not found", code="USER_NOT_FOUND")
    log_event(
        db,
        action="user.delete",
        user_id=auth.user.id,
        target_type="user",
        target_id=target.id,
        detail=f"Deleted user '{target.username}'",
        ip_address=auth.client_ip,
    )
    db.delete(target)
    db.commit()


@router.get("/permissions", response_model=list[PermissionOut])
def list_permissions(
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> list[PermissionOut]:
    rows = db.scalars(select(Permission).order_by(Permission.created_at.desc())).all()
    return [PermissionOut.model_validate(r) for r in rows]


@router.post("/permissions", response_model=PermissionOut, status_code=status.HTTP_201_CREATED)
def grant_permission(
    req: PermissionGrantRequest,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> PermissionOut:
    target_user = db.get(User, req.user_id)
    if target_user is None:
        raise NotFoundError("Target user not found")

    existing = db.scalar(
        select(Permission).where(
            Permission.user_id == req.user_id,
            Permission.target_type == req.target_type,
            Permission.target_id == req.target_id,
        )
    )
    if existing:
        existing.permission_level = req.permission_level
        existing.granted_by = auth.user.id
        perm = existing
    else:
        perm = Permission(
            user_id=req.user_id,
            target_type=req.target_type,
            target_id=req.target_id,
            permission_level=req.permission_level,
            granted_by=auth.user.id,
        )
        db.add(perm)
        db.flush()

    log_event(
        db,
        action="permission.grant",
        user_id=auth.user.id,
        target_type=req.target_type,
        target_id=req.target_id,
        detail=f"Granted '{req.permission_level}' to user {target_user.username}",
        ip_address=auth.client_ip,
    )
    db.commit()
    db.refresh(perm)
    return PermissionOut.model_validate(perm)


@router.delete("/permissions/{perm_id}", status_code=status.HTTP_204_NO_CONTENT)
def revoke_permission(
    perm_id: str,
    auth: AuthContext = Depends(require_roles("owner", "admin")),
    db: Session = Depends(get_db),
) -> None:
    perm = db.get(Permission, perm_id)
    if perm is None:
        raise NotFoundError("Permission record not found")
    log_event(
        db,
        action="permission.revoke",
        user_id=auth.user.id,
        target_type=perm.target_type,
        target_id=perm.target_id,
        ip_address=auth.client_ip,
    )
    db.delete(perm)
    db.commit()
