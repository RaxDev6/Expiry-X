from fastapi import APIRouter, Depends, File, Query, UploadFile

from app.core.permissions import get_current_user
from app.models.user import User
from app.utils.uploads import save_validated_upload

router = APIRouter(prefix="/uploads", tags=["Uploads"])


@router.post("")
async def upload_file(
    file: UploadFile = File(...),
    category: str = Query(default="products", pattern="^(products|avatars|documents|stores)$"),
    _user: User = Depends(get_current_user),
) -> dict:
    url = await save_validated_upload(
        file,
        subdir=category,
        allow_documents=(category == "documents"),
    )
    return {"url": url}
