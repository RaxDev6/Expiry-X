from typing import Generic, TypeVar

from pydantic import BaseModel, ConfigDict

T = TypeVar("T")


class ORMModel(BaseModel):
    model_config = ConfigDict(from_attributes=True)


class MessageResponse(BaseModel):
    message: str


class PaginatedResponse(BaseModel, Generic[T]):
    items: list[T]
    total: int
    page: int
    page_size: int
    total_pages: int


class CategoryResponse(ORMModel):
    id: str
    name: str
    slug: str
    description: str | None = None
    is_active: bool
    display_order: int


class CategoryCreateRequest(BaseModel):
    name: str
    slug: str | None = None
    description: str | None = None
    display_order: int = 0


class CategoryUpdateRequest(BaseModel):
    name: str | None = None
    description: str | None = None
    is_active: bool | None = None
    display_order: int | None = None
