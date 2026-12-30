"use client";

import Link from "next/link";
import { Calendar, Package } from "lucide-react";
import type { ConsumerProduct } from "@/lib/types";
import { ProductImage } from "./ProductImage";
import { StatusBadge } from "./StatusBadge";

export function ProductCard({ item }: { item: ConsumerProduct }) {
  return (
    <Link
      href={`/consumer/products/${item.id}`}
      className="group flex flex-col overflow-hidden rounded-xl border border-neutral-200 bg-white shadow-subtle transition-all duration-150 hover:border-neutral-300 hover:shadow-card dark:border-neutral-800 dark:bg-surface-dark-muted dark:hover:border-neutral-700"
    >
      <div className="p-3 pb-0">
        <ProductImage
          name={item.name}
          category={item.category?.name}
          imageUrl={item.image_url}
          aspect="card"
        />
      </div>

      <div className="flex flex-1 flex-col justify-between gap-4 p-4">
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h3 className="truncate text-sm font-semibold text-neutral-950 group-hover:text-brand dark:text-white dark:group-hover:text-brand-dark">
              {item.name}
            </h3>
            <p className="mt-0.5 truncate type-caption">
              {item.brand || item.category?.name || item.storage_location || "Tracked item"}
            </p>
          </div>
          <StatusBadge status={item.expiry_status} days={item.days_until_expiry} />
        </div>

        <div className="flex items-center justify-between border-t border-neutral-100 pt-3 type-caption dark:border-neutral-800">
          <span className="inline-flex items-center gap-1.5">
            <Calendar className="h-3.5 w-3.5" aria-hidden="true" />
            {item.expiry_date}
          </span>
          <span className="inline-flex items-center gap-1.5">
            <Package className="h-3.5 w-3.5" aria-hidden="true" />
            {item.quantity} {item.unit}
          </span>
        </div>
      </div>
    </Link>
  );
}
