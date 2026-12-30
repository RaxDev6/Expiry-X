"""Expiry Intelligence & Smart Discount Recommendation Engine.

Classifies seller inventory batches by remaining shelf life using configurable
category policies, prioritizes batches requiring action, prevents unsafe or
expired items from ever being recommended for sale, and suggests data-driven
discount ranges while leaving full pricing control to sellers.
"""
from collections import defaultdict
from datetime import date, timedelta
from decimal import Decimal, ROUND_HALF_UP

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.core.exceptions import NotFoundException
from app.models.catalog import ProductCategory, ShelfLifePolicy
from app.models.enums import (
    BatchEventType,
    DealStatus,
    ExpiryRiskLevel,
    OrderStatus,
    StockStatus,
)
from app.models.seller import Deal, Inventory, InventoryActivityLog, InventoryBatch, Order
from app.models.user import User
from app.schemas.intelligence import (
    BatchIntelligenceItem,
    CategoryWastePoint,
    DiscountRecommendation,
    OfferPerformanceItem,
    SellerIntelligenceDashboardResponse,
    ShelfLifePolicyResponse,
    ShelfLifePolicyUpdateRequest,
    StockMovementItem,
    WasteStatisticsResponse,
)
from app.utils.expiry import calculate_discounted_price, days_until_expiry
from app.utils.time import local_today, utc_now

_TWO_DP = Decimal("0.01")


class _ResolvedPolicy:
    def __init__(
        self,
        policy_name: str = "Default Policy",
        base_shelf_life_days: int = 90,
        monitor_days: int = 30,
        warning_days: int = 14,
        urgent_days: int = 7,
        critical_days: int = 3,
        safety_buffer_days: int = 0,
        allow_near_expiry_sale: bool = True,
        min_discount_pct: Decimal = Decimal("10.00"),
        max_discount_pct: Decimal = Decimal("70.00"),
    ) -> None:
        self.policy_name = policy_name
        self.base_shelf_life_days = base_shelf_life_days
        self.monitor_days = monitor_days
        self.warning_days = warning_days
        self.urgent_days = urgent_days
        self.critical_days = critical_days
        self.safety_buffer_days = safety_buffer_days
        self.allow_near_expiry_sale = allow_near_expiry_sale
        self.min_discount_pct = min_discount_pct
        self.max_discount_pct = max_discount_pct


def load_policy_map(db: Session) -> dict[str, _ResolvedPolicy]:
    policies = db.scalars(select(ShelfLifePolicy)).all()
    result: dict[str, _ResolvedPolicy] = {}
    for p in policies:
        if p.category_id:
            result[p.category_id] = _ResolvedPolicy(
                policy_name=p.policy_name,
                base_shelf_life_days=p.base_shelf_life_days,
                monitor_days=p.monitor_days,
                warning_days=p.warning_days,
                urgent_days=p.urgent_days,
                critical_days=p.critical_days,
                safety_buffer_days=p.safety_buffer_days,
                allow_near_expiry_sale=p.allow_near_expiry_sale,
                min_discount_pct=Decimal(p.min_discount_pct),
                max_discount_pct=Decimal(p.max_discount_pct),
            )
    return result


def get_policy_for_category(
    policy_map: dict[str, _ResolvedPolicy],
    category_id: str | None,
) -> _ResolvedPolicy:
    if category_id and category_id in policy_map:
        return policy_map[category_id]
    return _ResolvedPolicy()


def classify_risk_level(days_left: int, policy: _ResolvedPolicy) -> ExpiryRiskLevel:
    if days_left < 0:
        return ExpiryRiskLevel.EXPIRED
    if days_left <= policy.critical_days:
        return ExpiryRiskLevel.CRITICAL
    if days_left <= policy.urgent_days:
        return ExpiryRiskLevel.URGENT
    if days_left <= policy.warning_days:
        return ExpiryRiskLevel.WARNING
    if days_left <= policy.monitor_days:
        return ExpiryRiskLevel.MONITOR
    return ExpiryRiskLevel.SAFE


def check_batch_sale_safety(
    batch: InventoryBatch,
    today: date,
    policy: _ResolvedPolicy,
) -> tuple[bool, str | None]:
    """Never allow selling expired, removed, empty, or policy-unsafe batches."""
    if batch.stock_status == StockStatus.REMOVED:
        return False, "Batch has been removed from inventory."
    if batch.quantity <= 0:
        return False, "Batch has zero remaining stock."
    days_left = days_until_expiry(batch.expiry_date, today)
    if days_left < 0 or batch.stock_status == StockStatus.EXPIRED:
        return False, "Product has expired and cannot be sold or discounted."
    if not policy.allow_near_expiry_sale and days_left <= policy.urgent_days:
        return False, f"Category policy ({policy.policy_name}) prohibits near-expiry sale."
    if policy.safety_buffer_days > 0 and days_left < policy.safety_buffer_days:
        return (
            False,
            f"Within {policy.safety_buffer_days}-day safety buffer for {policy.policy_name}.",
        )
    return True, None


def _compute_priority_score(
    risk: ExpiryRiskLevel,
    days_left: int,
    quantity: Decimal,
    value_at_risk: Decimal,
    has_active_deal: bool,
) -> int:
    base = {
        ExpiryRiskLevel.EXPIRED: 100,
        ExpiryRiskLevel.CRITICAL: 85,
        ExpiryRiskLevel.URGENT: 68,
        ExpiryRiskLevel.WARNING: 48,
        ExpiryRiskLevel.MONITOR: 26,
        ExpiryRiskLevel.SAFE: 8,
    }[risk]
    if risk == ExpiryRiskLevel.EXPIRED:
        return 100

    qty_bonus = min(10, int(quantity / Decimal("5")))
    val_bonus = min(10, int(value_at_risk / Decimal("50")))
    urgency_bonus = 5 if days_left <= 1 else (3 if days_left <= 2 else 0)
    deal_discount = 12 if has_active_deal else 0
    return max(0, min(99, base + qty_bonus + val_bonus + urgency_bonus - deal_discount))


def _recommended_action(risk: ExpiryRiskLevel, safe: bool, has_deal: bool) -> str:
    if risk == ExpiryRiskLevel.EXPIRED:
        return "Remove from shelves and record as expired wastage"
    if not safe:
        return "Hold from sale per category safety policy"
    if risk == ExpiryRiskLevel.CRITICAL:
        return "Review active deal discount" if has_deal else "Launch urgent clearance deal today"
    if risk == ExpiryRiskLevel.URGENT:
        return "Monitor active deal performance" if has_deal else "Create smart discount offer"
    if risk == ExpiryRiskLevel.WARNING:
        return "Keep offer visible" if has_deal else "Schedule mild promotion to accelerate turnover"
    if risk == ExpiryRiskLevel.MONITOR:
        return "Monitor sell-through velocity"
    return "No action required"


def _seller_offer_performance_adjustment(deals: list[Deal]) -> tuple[Decimal, str | None]:
    """Adjust suggested discount modestly based on historical seller deal conversion."""
    completed_or_sold = [d for d in deals if d.views_count >= 10]
    if not completed_or_sold:
        return Decimal("0"), None

    rates: list[float] = []
    for d in completed_or_sold:
        sold_est = max(Decimal("0"), (d.batch.sold_quantity if d.batch else Decimal("0")))
        rate = float(sold_est) / max(1, d.views_count)
        rates.append(rate)
    avg_rate = sum(rates) / len(rates)
    if avg_rate < 0.05:
        return Decimal("5"), "Historical offers converted slowly; nudged discount up slightly."
    if avg_rate > 0.25:
        return Decimal("-4"), "Strong past offer conversion allows preserving higher margin."
    return Decimal("0"), None


def build_batch_intelligence(
    batch: InventoryBatch,
    today: date,
    policy: _ResolvedPolicy,
    active_deal_by_batch: dict[str, Deal],
) -> BatchIntelligenceItem:
    days_left = days_until_expiry(batch.expiry_date, today)
    effective_sellable = max(0, days_left - policy.safety_buffer_days)
    risk = classify_risk_level(days_left, policy)
    safe, reason = check_batch_sale_safety(batch, today, policy)
    active_deal = active_deal_by_batch.get(batch.id)
    val_at_risk = (batch.quantity * batch.purchase_price).quantize(_TWO_DP)
    retail_val = (batch.quantity * batch.selling_price).quantize(_TWO_DP)
    score = _compute_priority_score(
        risk, days_left, batch.quantity, val_at_risk, active_deal is not None
    )
    inv = batch.inventory
    return BatchIntelligenceItem(
        batch_id=batch.id,
        inventory_id=batch.inventory_id,
        product_name=inv.name if inv else "Inventory Item",
        brand=inv.brand if inv else None,
        category_id=inv.category_id if inv else None,
        category_name=inv.category.name if (inv and inv.category) else None,
        batch_number=batch.batch_number,
        expiry_date=batch.expiry_date,
        days_until_expiry=days_left,
        effective_sellable_days=effective_sellable,
        quantity=batch.quantity,
        initial_quantity=batch.initial_quantity,
        sold_quantity=batch.sold_quantity,
        purchase_price=batch.purchase_price,
        selling_price=batch.selling_price,
        minimum_selling_price=batch.minimum_selling_price,
        stock_status=batch.stock_status,
        risk_level=risk,
        priority_score=score,
        value_at_risk=val_at_risk,
        retail_value_at_risk=retail_val,
        is_safe_to_sell=safe,
        safety_blocked_reason=reason,
        has_active_deal=active_deal is not None,
        active_deal_id=active_deal.id if active_deal else None,
        recommended_action=_recommended_action(risk, safe, active_deal is not None),
        policy_name=policy.policy_name,
    )


def build_discount_recommendation(
    batch: InventoryBatch,
    today: date,
    policy: _ResolvedPolicy,
    active_deal_by_batch: dict[str, Deal],
    perf_adjustment: Decimal,
    perf_note: str | None,
) -> DiscountRecommendation:
    days_left = days_until_expiry(batch.expiry_date, today)
    risk = classify_risk_level(days_left, policy)
    safe, safety_reason = check_batch_sale_safety(batch, today, policy)
    active_deal = active_deal_by_batch.get(batch.id)
    original_price = Decimal(batch.selling_price).quantize(_TWO_DP)
    purchase_price = Decimal(batch.purchase_price).quantize(_TWO_DP)
    # Seller-defined minimum price takes precedence; otherwise protect 50% of cost if sensible
    if batch.minimum_selling_price is not None:
        floor_price = Decimal(batch.minimum_selling_price).quantize(_TWO_DP)
    else:
        floor_price = max(Decimal("0.01"), (purchase_price * Decimal("0.50")).quantize(_TWO_DP))

    val_at_risk = (batch.quantity * purchase_price).quantize(_TWO_DP)
    priority = _compute_priority_score(
        risk, days_left, batch.quantity, val_at_risk, active_deal is not None
    )
    inv = batch.inventory
    rationale: list[str] = []

    if not safe:
        return DiscountRecommendation(
            batch_id=batch.id,
            inventory_id=batch.inventory_id,
            product_name=inv.name if inv else "Inventory Item",
            category_name=inv.category.name if (inv and inv.category) else None,
            batch_number=batch.batch_number,
            expiry_date=batch.expiry_date,
            days_until_expiry=days_left,
            risk_level=risk,
            priority_score=priority,
            quantity=batch.quantity,
            original_price=original_price,
            purchase_price=purchase_price,
            minimum_price_floor=floor_price,
            recommended_discount_min=Decimal("0.00"),
            recommended_discount_max=Decimal("0.00"),
            suggested_discount_pct=Decimal("0.00"),
            suggested_price=original_price,
            estimated_recovery_value=Decimal("0.00"),
            estimated_loss_if_unsold=val_at_risk,
            has_active_deal=active_deal is not None,
            can_publish_deal=False,
            safety_blocked_reason=safety_reason,
            rationale=[safety_reason or "Blocked by safety validation."],
        )

    # Calculate urgency factor across policy window (0.0 at monitor -> 1.0 at critical/0 days)
    window = max(1, policy.monitor_days - policy.safety_buffer_days)
    effective_left = max(0, days_left - policy.safety_buffer_days)
    urgency_ratio = max(0.0, min(1.0, 1.0 - (effective_left / window)))
    span = policy.max_discount_pct - policy.min_discount_pct
    base_pct = policy.min_discount_pct + (span * Decimal(str(round(urgency_ratio, 3))))
    rationale.append(
        f"{days_left} day(s) remaining under '{policy.policy_name}' policy ({risk.value} urgency)."
    )

    # Stock pressure adjustment
    qty_ratio = (
        float(batch.quantity / batch.initial_quantity)
        if batch.initial_quantity and batch.initial_quantity > 0
        else 1.0
    )
    stock_adj = Decimal("0")
    if batch.quantity >= Decimal("20") and qty_ratio >= 0.6:
        stock_adj = Decimal("8")
        rationale.append(
            f"High remaining stock ({batch.quantity} units, {int(qty_ratio * 100)}% unsold) increases markdown urgency."
        )
    elif batch.quantity >= Decimal("10") and qty_ratio >= 0.5:
        stock_adj = Decimal("4")
        rationale.append(f"Moderate stock pressure ({batch.quantity} units remaining).")

    suggested = base_pct + stock_adj + perf_adjustment
    if perf_note:
        rationale.append(perf_note)

    # Clamp to category policy bounds
    suggested = max(policy.min_discount_pct, min(policy.max_discount_pct, suggested))

    # Enforce seller-defined minimum selling price floor
    if original_price > Decimal("0") and floor_price < original_price:
        max_pct_by_floor = (
            ((original_price - floor_price) / original_price) * Decimal("100")
        ).quantize(_TWO_DP, rounding=ROUND_HALF_UP)
        if suggested > max_pct_by_floor:
            suggested = max(Decimal("0.00"), max_pct_by_floor)
            rationale.append(
                f"Capped discount to protect minimum price floor (${floor_price})."
            )
    elif floor_price >= original_price:
        suggested = Decimal("0.00")
        rationale.append(
            f"Minimum price (${floor_price}) is at or above selling price (${original_price}); adjust floor to discount."
        )

    suggested = suggested.quantize(Decimal("0.1"), rounding=ROUND_HALF_UP).quantize(_TWO_DP)
    range_low = max(
        policy.min_discount_pct if suggested >= policy.min_discount_pct else Decimal("0.00"),
        (suggested - Decimal("5.00")).quantize(_TWO_DP),
    )
    range_high = min(
        policy.max_discount_pct,
        (suggested + Decimal("7.00")).quantize(_TWO_DP),
    )
    if original_price > Decimal("0") and floor_price < original_price:
        max_pct_by_floor = (
            ((original_price - floor_price) / original_price) * Decimal("100")
        ).quantize(_TWO_DP)
        range_high = min(range_high, max_pct_by_floor)
    range_low = min(range_low, suggested)
    range_high = max(range_high, suggested)

    if suggested > Decimal("0"):
        suggested_price = calculate_discounted_price(original_price, suggested)
        if suggested_price < floor_price:
            suggested_price = floor_price
    else:
        suggested_price = original_price

    recovery = (suggested_price * batch.quantity).quantize(_TWO_DP)
    return DiscountRecommendation(
        batch_id=batch.id,
        inventory_id=batch.inventory_id,
        product_name=inv.name if inv else "Inventory Item",
        category_name=inv.category.name if (inv and inv.category) else None,
        batch_number=batch.batch_number,
        expiry_date=batch.expiry_date,
        days_until_expiry=days_left,
        risk_level=risk,
        priority_score=priority,
        quantity=batch.quantity,
        original_price=original_price,
        purchase_price=purchase_price,
        minimum_price_floor=floor_price,
        recommended_discount_min=range_low,
        recommended_discount_max=range_high,
        suggested_discount_pct=suggested,
        suggested_price=suggested_price,
        estimated_recovery_value=recovery,
        estimated_loss_if_unsold=val_at_risk,
        has_active_deal=active_deal is not None,
        can_publish_deal=True,
        safety_blocked_reason=None,
        rationale=rationale,
    )


def compute_waste_stats(
    batches: list[InventoryBatch],
    deals: list[Deal],
    orders: list[Order],
    today: date,
) -> WasteStatisticsResponse:
    exp_u = exp_v = dmg_u = dmg_v = rem_u = rem_v = total_initial = Decimal("0")
    cat_map: dict[str, dict[str, Decimal]] = defaultdict(
        lambda: {
            "expired_units": Decimal("0"),
            "damaged_units": Decimal("0"),
            "removed_units": Decimal("0"),
            "total_waste_value": Decimal("0"),
        }
    )

    for b in batches:
        cat_name = b.inventory.category.name if (b.inventory and b.inventory.category) else "Uncategorized"
        cost = Decimal(b.purchase_price)
        total_initial += Decimal(b.initial_quantity)

        if b.expiry_date < today and b.quantity > 0 and b.stock_status != StockStatus.REMOVED:
            exp_u += b.quantity
            ev = b.quantity * cost
            exp_v += ev
            cat_map[cat_name]["expired_units"] += b.quantity
            cat_map[cat_name]["total_waste_value"] += ev
        if b.damaged_quantity > 0:
            dmg_u += b.damaged_quantity
            dv = b.damaged_quantity * cost
            dmg_v += dv
            cat_map[cat_name]["damaged_units"] += b.damaged_quantity
            cat_map[cat_name]["total_waste_value"] += dv
        if b.removed_quantity > 0:
            rem_u += b.removed_quantity
            rv = b.removed_quantity * cost
            rem_v += rv
            cat_map[cat_name]["removed_units"] += b.removed_quantity
            cat_map[cat_name]["total_waste_value"] += rv

    total_w_u = exp_u + dmg_u + rem_u
    total_w_v = exp_v + dmg_v + rem_v
    waste_rate = (
        ((total_w_u / total_initial) * Decimal("100")).quantize(_TWO_DP)
        if total_initial > 0
        else Decimal("0.00")
    )
    recovered = sum(
        (Decimal(o.total_price) for o in orders if o.status != OrderStatus.CANCELLED),
        Decimal("0"),
    ).quantize(_TWO_DP)

    return WasteStatisticsResponse(
        expired_units=exp_u,
        expired_value=exp_v.quantize(_TWO_DP),
        damaged_units=dmg_u,
        damaged_value=dmg_v.quantize(_TWO_DP),
        removed_units=rem_u,
        removed_value=rem_v.quantize(_TWO_DP),
        total_waste_units=total_w_u,
        total_waste_value=total_w_v.quantize(_TWO_DP),
        waste_rate_pct=waste_rate,
        recovered_via_deals_value=recovered,
        by_category=[
            CategoryWastePoint(
                category=cat,
                expired_units=v["expired_units"],
                damaged_units=v["damaged_units"],
                removed_units=v["removed_units"],
                total_waste_value=v["total_waste_value"].quantize(_TWO_DP),
            )
            for cat, v in sorted(
                cat_map.items(), key=lambda kv: kv[1]["total_waste_value"], reverse=True
            )
        ],
    )


def compute_offer_performance(
    deals: list[Deal],
    orders: list[Order],
    today: date,
) -> list[OfferPerformanceItem]:
    orders_by_deal: dict[str, list[Order]] = defaultdict(list)
    for o in orders:
        if o.deal_id and o.status != OrderStatus.CANCELLED:
            orders_by_deal[o.deal_id].append(o)

    items: list[OfferPerformanceItem] = []
    for d in deals:
        deal_orders = orders_by_deal.get(d.id, [])
        units_sold = sum((Decimal(o.quantity) for o in deal_orders), Decimal("0"))
        revenue = sum((Decimal(o.total_price) for o in deal_orders), Decimal("0")).quantize(_TWO_DP)
        initial_qty = Decimal(d.available_quantity) + units_sold
        sell_through = (
            ((units_sold / initial_qty) * Decimal("100")).quantize(_TWO_DP)
            if initial_qty > 0
            else Decimal("0.00")
        )
        conversion = (
            ((Decimal(len(deal_orders)) / Decimal(d.views_count)) * Decimal("100")).quantize(_TWO_DP)
            if d.views_count > 0
            else Decimal("0.00")
        )
        items.append(
            OfferPerformanceItem(
                deal_id=d.id,
                title=d.title,
                batch_number=d.batch.batch_number if d.batch else "",
                category_name=d.category.name if d.category else None,
                status=d.status,
                original_price=Decimal(d.original_price).quantize(_TWO_DP),
                discounted_price=Decimal(d.discounted_price).quantize(_TWO_DP),
                discount_percentage=Decimal(d.discount_percentage).quantize(_TWO_DP),
                recommended_discount_pct=d.recommended_discount_pct,
                initial_quantity=initial_qty,
                available_quantity=Decimal(d.available_quantity),
                units_sold=units_sold,
                sell_through_rate_pct=sell_through,
                views_count=d.views_count,
                saves_count=d.saves_count,
                orders_count=len(deal_orders),
                revenue_generated=revenue,
                conversion_rate_pct=conversion,
                expiry_date=d.expiry_date,
                days_until_expiry=days_until_expiry(d.expiry_date, today),
            )
        )
    return items


def compute_stock_movement(
    inventories: list[Inventory],
    logs: list[InventoryActivityLog],
    today: date,
) -> list[StockMovementItem]:
    cutoff = utc_now() - timedelta(days=30)
    sold_30d: dict[str, Decimal] = defaultdict(lambda: Decimal("0"))
    added_30d: dict[str, Decimal] = defaultdict(lambda: Decimal("0"))
    wasted_30d: dict[str, Decimal] = defaultdict(lambda: Decimal("0"))

    for log in logs:
        ts = log.created_at
        if ts.tzinfo is None:
            ts = ts.replace(tzinfo=cutoff.tzinfo)
        if ts < cutoff:
            continue
        if log.event_type == BatchEventType.SOLD:
            sold_30d[log.inventory_id] += abs(Decimal(log.quantity_delta))
        elif log.event_type in (BatchEventType.CREATED, BatchEventType.STOCK_ADDED):
            added_30d[log.inventory_id] += abs(Decimal(log.quantity_delta))
        elif log.event_type in (BatchEventType.DAMAGED, BatchEventType.REMOVED_EXPIRED):
            wasted_30d[log.inventory_id] += abs(Decimal(log.quantity_delta))

    items: list[StockMovementItem] = []
    for inv in inventories:
        active_batches = [
            b for b in inv.batches if b.stock_status != StockStatus.REMOVED and b.quantity > 0
        ]
        cur_qty = sum((Decimal(b.quantity) for b in active_batches), Decimal("0"))
        earliest = min((b.expiry_date for b in active_batches), default=None)
        days_to_exp = days_until_expiry(earliest, today) if earliest else None

        s30 = sold_30d.get(inv.id, Decimal("0"))
        avg_daily = (s30 / Decimal("30")).quantize(_TWO_DP)
        days_to_sell_out = float(cur_qty / avg_daily) if avg_daily > 0 else None

        if days_to_exp is not None and days_to_exp >= 0 and cur_qty > 0:
            if days_to_sell_out is None or days_to_sell_out > days_to_exp:
                status = "at_risk"
            elif avg_daily >= Decimal("1"):
                status = "fast_moving"
            elif avg_daily >= Decimal("0.2"):
                status = "steady"
            else:
                status = "slow_moving"
        elif cur_qty == 0:
            status = "dormant"
        elif avg_daily >= Decimal("1"):
            status = "fast_moving"
        elif avg_daily >= Decimal("0.2"):
            status = "steady"
        else:
            status = "slow_moving"

        items.append(
            StockMovementItem(
                inventory_id=inv.id,
                product_name=inv.name,
                category_name=inv.category.name if inv.category else None,
                current_quantity=cur_qty,
                units_sold_30d=s30,
                units_added_30d=added_30d.get(inv.id, Decimal("0")),
                units_wasted_30d=wasted_30d.get(inv.id, Decimal("0")),
                avg_daily_sales=avg_daily,
                estimated_days_to_sell_out=round(days_to_sell_out, 1) if days_to_sell_out is not None else None,
                earliest_expiry_date=earliest,
                days_to_earliest_expiry=days_to_exp,
                movement_status=status,
            )
        )

    order_rank = {"at_risk": 0, "slow_moving": 1, "steady": 2, "fast_moving": 3, "dormant": 4}
    items.sort(key=lambda x: (order_rank.get(x.movement_status, 5), x.days_to_earliest_expiry or 9999))
    return items


def get_seller_intelligence_dashboard(
    db: Session, user: User
) -> SellerIntelligenceDashboardResponse:
    today = local_today(user.timezone)
    policy_map = load_policy_map(db)
    inventories = db.scalars(
        select(Inventory).where(Inventory.seller_user_id == user.id)
    ).all()
    batches = db.scalars(
        select(InventoryBatch).where(
            InventoryBatch.seller_user_id == user.id,
            InventoryBatch.stock_status != StockStatus.REMOVED,
        )
    ).all()
    deals = db.scalars(
        select(Deal)
        .where(Deal.seller_user_id == user.id)
        .order_by(Deal.created_at.desc())
    ).all()
    orders = db.scalars(
        select(Order).where(Order.seller_user_id == user.id)
    ).all()
    logs = db.scalars(
        select(InventoryActivityLog).where(InventoryActivityLog.seller_user_id == user.id)
    ).all()

    active_deal_by_batch = {
        d.batch_id: d
        for d in deals
        if d.status == DealStatus.ACTIVE and d.expiry_date >= today and d.available_quantity > 0
    }
    perf_adj, perf_note = _seller_offer_performance_adjustment(deals)

    counts = {lvl: 0 for lvl in ExpiryRiskLevel}
    near_expiry_report: list[BatchIntelligenceItem] = []
    expired_report: list[BatchIntelligenceItem] = []
    recommendations: list[DiscountRecommendation] = []
    near_expiry_val = Decimal("0")
    expired_val = Decimal("0")
    potential_recovery = Decimal("0")

    for batch in batches:
        if batch.quantity <= 0:
            continue
        cat_id = batch.inventory.category_id if batch.inventory else None
        policy = get_policy_for_category(policy_map, cat_id)
        intel = build_batch_intelligence(batch, today, policy, active_deal_by_batch)
        counts[intel.risk_level] += 1

        if intel.risk_level == ExpiryRiskLevel.EXPIRED:
            expired_report.append(intel)
            expired_val += intel.value_at_risk
        elif intel.risk_level in (
            ExpiryRiskLevel.CRITICAL,
            ExpiryRiskLevel.URGENT,
            ExpiryRiskLevel.WARNING,
            ExpiryRiskLevel.MONITOR,
        ):
            near_expiry_report.append(intel)
            near_expiry_val += intel.value_at_risk
            if intel.risk_level != ExpiryRiskLevel.MONITOR or intel.quantity >= Decimal("10"):
                rec = build_discount_recommendation(
                    batch, today, policy, active_deal_by_batch, perf_adj, perf_note
                )
                if rec.can_publish_deal:
                    recommendations.append(rec)
                    potential_recovery += rec.estimated_recovery_value

    near_expiry_report.sort(key=lambda x: (-x.priority_score, x.days_until_expiry))
    expired_report.sort(key=lambda x: x.days_until_expiry)
    recommendations.sort(key=lambda x: (-x.priority_score, x.days_until_expiry))

    offer_perf = compute_offer_performance(deals, orders, today)
    avg_str = (
        (
            sum((o.sell_through_rate_pct for o in offer_perf), Decimal("0"))
            / Decimal(len(offer_perf))
        ).quantize(_TWO_DP)
        if offer_perf
        else Decimal("0.00")
    )
    waste_stats = compute_waste_stats(batches, deals, orders, today)
    movement = compute_stock_movement(inventories, logs, today)

    return SellerIntelligenceDashboardResponse(
        generated_at=utc_now(),
        total_batches_analyzed=sum(counts.values()),
        safe_count=counts[ExpiryRiskLevel.SAFE],
        monitor_count=counts[ExpiryRiskLevel.MONITOR],
        warning_count=counts[ExpiryRiskLevel.WARNING],
        urgent_count=counts[ExpiryRiskLevel.URGENT],
        critical_count=counts[ExpiryRiskLevel.CRITICAL],
        expired_count=counts[ExpiryRiskLevel.EXPIRED],
        near_expiry_value_at_risk=near_expiry_val.quantize(_TWO_DP),
        expired_value=expired_val.quantize(_TWO_DP),
        potential_recovery_value=potential_recovery.quantize(_TWO_DP),
        active_deals_count=len(active_deal_by_batch),
        avg_sell_through_rate_pct=avg_str,
        near_expiry_report=near_expiry_report,
        expired_report=expired_report,
        recommendations=recommendations,
        offer_performance=offer_perf,
        waste_stats=waste_stats,
        stock_movement=movement,
    )


def get_batch_recommendation(
    db: Session, user: User, batch_id: str
) -> DiscountRecommendation:
    batch = db.scalar(
        select(InventoryBatch).where(
            InventoryBatch.id == batch_id, InventoryBatch.seller_user_id == user.id
        )
    )
    if batch is None:
        raise NotFoundException("Batch not found")
    today = local_today(user.timezone)
    policy_map = load_policy_map(db)
    policy = get_policy_for_category(
        policy_map, batch.inventory.category_id if batch.inventory else None
    )
    deals = db.scalars(select(Deal).where(Deal.seller_user_id == user.id)).all()
    active_by_batch = {
        d.batch_id: d for d in deals if d.status == DealStatus.ACTIVE and d.expiry_date >= today
    }
    perf_adj, perf_note = _seller_offer_performance_adjustment(deals)
    return build_discount_recommendation(
        batch, today, policy, active_by_batch, perf_adj, perf_note
    )


def list_shelf_life_policies(db: Session) -> list[ShelfLifePolicyResponse]:
    rows = db.scalars(select(ShelfLifePolicy)).all()
    return [
        ShelfLifePolicyResponse(
            id=p.id,
            category_id=p.category_id,
            category_name=p.category.name if p.category else None,
            policy_name=p.policy_name,
            base_shelf_life_days=p.base_shelf_life_days,
            monitor_days=p.monitor_days,
            warning_days=p.warning_days,
            urgent_days=p.urgent_days,
            critical_days=p.critical_days,
            safety_buffer_days=p.safety_buffer_days,
            allow_near_expiry_sale=p.allow_near_expiry_sale,
            min_discount_pct=Decimal(p.min_discount_pct),
            max_discount_pct=Decimal(p.max_discount_pct),
        )
        for p in rows
    ]


def upsert_shelf_life_policy(
    db: Session, category_id: str, payload: ShelfLifePolicyUpdateRequest
) -> ShelfLifePolicyResponse:
    cat = db.get(ProductCategory, category_id)
    if cat is None:
        raise NotFoundException("Category not found")
    policy = db.scalar(
        select(ShelfLifePolicy).where(ShelfLifePolicy.category_id == category_id)
    )
    if policy is None:
        policy = ShelfLifePolicy(
            category_id=category_id,
            policy_name=payload.policy_name or f"{cat.name} Policy",
        )
        db.add(policy)
        db.flush()
    for field_name in (
        "policy_name",
        "base_shelf_life_days",
        "monitor_days",
        "warning_days",
        "urgent_days",
        "critical_days",
        "safety_buffer_days",
        "allow_near_expiry_sale",
        "min_discount_pct",
        "max_discount_pct",
    ):
        val = getattr(payload, field_name)
        if val is not None:
            setattr(policy, field_name, val)
    db.commit()
    db.refresh(policy)
    return ShelfLifePolicyResponse(
        id=policy.id,
        category_id=policy.category_id,
        category_name=cat.name,
        policy_name=policy.policy_name,
        base_shelf_life_days=policy.base_shelf_life_days,
        monitor_days=policy.monitor_days,
        warning_days=policy.warning_days,
        urgent_days=policy.urgent_days,
        critical_days=policy.critical_days,
        safety_buffer_days=policy.safety_buffer_days,
        allow_near_expiry_sale=policy.allow_near_expiry_sale,
        min_discount_pct=Decimal(policy.min_discount_pct),
        max_discount_pct=Decimal(policy.max_discount_pct),
    )
