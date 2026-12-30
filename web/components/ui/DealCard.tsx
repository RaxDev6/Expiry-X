"use client";

import { Heart, Store } from "lucide-react";
import type { DealItem } from "@/lib/types";
import { ProductImage } from "./ProductImage";

export function DealCard({
  deal,
  isFavorite = false,
  onToggleFavorite,
}: {
  deal: DealItem;
  isFavorite?: boolean;
  onToggleFavorite?: (dealId: string) => void;
}) {
  return (
    <div className="flex flex-col overflow-hidden rounded-xl border border-neutral-200 bg-white shadow-subtle transition-all duration-150 hover:border-neutral-300 hover:shadow-card dark:border-neutral-800 dark:bg-surface-dark-muted dark:hover:border-neutral-700">
      <div className="p-3 pb-0">
        <ProductImage
          name={deal.title}
          category={deal.category_name}
          imageUrl={deal.image_url}
          aspect="card"
        />
      </div>

      <div className="flex flex-1 flex-col justify-between gap-4 p-4">
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h3 className="truncate text-sm font-semibold text-neutral-950 dark:text-white">
              {deal.title}
            </h3>
            <p className="mt-0.5 inline-flex items-center gap-1 truncate type-caption">
              <Store className="h-3 w-3 shrink-0" aria-hidden="true" />
              {deal.seller_name}
            </p>
          </div>
          {onToggleFavorite && (
            <button
              type="button"
              onClick={() => onToggleFavorite(deal.id)}
              aria-label={isFavorite ? "Remove from favorites" : "Save to favorites"}
              className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg border border-neutral-200 text-neutral-500 transition-colors hover:border-neutral-300 hover:text-red-500 dark:border-neutral-700 dark:text-neutral-400 dark:hover:text-red-400"
            >
              <Heart
                className={`h-4 w-4 ${isFavorite ? "fill-red-500 text-red-500" : ""}`}
              />
            </button>
          )}
        </div>

        <div className="flex items-end justify-between border-t border-neutral-100 pt-3 dark:border-neutral-800">
          <div className="flex items-baseline gap-2">
            <span className="text-lg font-semibold tracking-tight text-neutral-950 dark:text-white">
              ${Number(deal.discounted_price).toFixed(2)}
            </span>
            <span className="text-xs text-neutral-400 line-through">
              ${Number(deal.original_price).toFixed(2)}
            </span>
          </div>
          <span className="text-xs font-medium text-brand dark:text-brand-dark">
            {deal.discount_percentage}% off · {deal.days_until_expiry}d left
          </span>
        </div>
      </div>
    </div>
  );
}
