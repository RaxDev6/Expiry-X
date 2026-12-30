from fastapi import APIRouter

from app.api.v1 import (
    admin,
    analytics,
    auth,
    batches,
    consumers,
    deals,
    intelligence,
    inventory,
    marketplace,
    notifications,
    orders,
    privacy,
    products,
    profiles,
    recognition,
    sellers,
    uploads,
    ws,
)

api_router = APIRouter()
api_router.include_router(auth.router)
api_router.include_router(profiles.router)
api_router.include_router(consumers.router)
api_router.include_router(sellers.router)
api_router.include_router(products.router)
api_router.include_router(inventory.router)
api_router.include_router(batches.router)
api_router.include_router(deals.router)
api_router.include_router(marketplace.router)
api_router.include_router(intelligence.router)
api_router.include_router(orders.router)
api_router.include_router(notifications.router)
api_router.include_router(analytics.router)
api_router.include_router(privacy.router)
api_router.include_router(admin.router)
api_router.include_router(uploads.router)
api_router.include_router(recognition.router)
api_router.include_router(ws.router)
