from pathlib import Path
import uuid

from fastapi import UploadFile

from app.core.config import settings
from app.core.exceptions import AppException

ALLOWED_IMAGE_TYPES = {
    "image/jpeg": ".jpg",
    "image/png": ".png",
    "image/webp": ".webp",
}

ALLOWED_DOCUMENT_TYPES = {
    **ALLOWED_IMAGE_TYPES,
    "application/pdf": ".pdf",
}

_SIGNATURES = {
    ".jpg": (b"\xff\xd8\xff",),
    ".png": (b"\x89PNG\r\n\x1a\n",),
    ".webp": (b"RIFF",),
    ".pdf": (b"%PDF-",),
}


def _matches_signature(data: bytes, extension: str) -> bool:
    signatures = _SIGNATURES.get(extension, ())
    if not any(data.startswith(sig) for sig in signatures):
        return False
    if extension == ".webp":
        return len(data) >= 12 and data[8:12] == b"WEBP"
    return True


async def save_validated_upload(
    file: UploadFile,
    subdir: str,
    allow_documents: bool = False,
) -> str:
    allowed = ALLOWED_DOCUMENT_TYPES if allow_documents else ALLOWED_IMAGE_TYPES
    content_type = (file.content_type or "").lower()
    if content_type not in allowed:
        supported = ", ".join(sorted(allowed.keys()))
        raise AppException(
            message=f"Unsupported file format '{content_type}'. Allowed: {supported}",
            status_code=400,
            code="INVALID_FILE_TYPE",
        )

    max_bytes = settings.max_upload_size_bytes
    chunks: list[bytes] = []
    total_size = 0
    chunk_size = 64 * 1024
    while True:
        chunk = await file.read(chunk_size)
        if not chunk:
            break
        total_size += len(chunk)
        if total_size > max_bytes:
            raise AppException(
                message=f"File exceeds maximum allowed size of {settings.max_upload_size_mb} MB",
                status_code=413,
                code="FILE_TOO_LARGE",
            )
        chunks.append(chunk)
    data = b"".join(chunks)
    if not data:
        raise AppException(message="Uploaded file is empty", status_code=400, code="EMPTY_FILE")

    extension = allowed[content_type]
    if not _matches_signature(data, extension):
        raise AppException(
            message="File content does not match declared file type",
            status_code=400,
            code="INVALID_FILE_CONTENT",
        )

    safe_subdir = "".join(ch for ch in subdir if ch.isalnum() or ch in ("_", "-")) or "misc"
    target_dir: Path = settings.upload_path / safe_subdir
    target_dir.mkdir(parents=True, exist_ok=True)
    filename = f"{uuid.uuid4().hex}{extension}"
    target_path = target_dir / filename
    target_path.write_bytes(data)

    return f"/uploads/{safe_subdir}/{filename}"
