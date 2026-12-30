"use client";

import { Package } from "lucide-react";
import { useState } from "react";
import { resolveProductImage } from "@/lib/productImages";

type AspectRatio = "square" | "card" | "hero";

const ASPECT_CLASS: Record<AspectRatio, string> = {
  square: "aspect-square",
  card: "aspect-[16/10]",
  hero: "aspect-[4/3]",
};

export function ProductImage({
  name,
  category,
  imageUrl,
  aspect = "card",
  className = "",
  priority = false,
}: {
  name: string;
  category?: string | null;
  imageUrl?: string | null;
  aspect?: AspectRatio;
  className?: string;
  priority?: boolean;
}) {
  const src = resolveProductImage({ imageUrl, name, category });
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState(false);

  return (
    <div
      className={`relative overflow-hidden rounded-lg bg-neutral-100 dark:bg-neutral-800/70 ${ASPECT_CLASS[aspect]} ${className}`}
    >
      {!failed ? (
        <img
          src={src}
          alt={name}
          loading={priority ? "eager" : "lazy"}
          decoding="async"
          onLoad={() => setLoaded(true)}
          onError={() => setFailed(true)}
          className={`h-full w-full object-cover object-center transition-opacity duration-300 ${
            loaded ? "opacity-100" : "opacity-0"
          }`}
        />
      ) : (
        <div className="flex h-full w-full items-center justify-center text-neutral-400">
          <Package className="h-6 w-6" aria-hidden="true" />
        </div>
      )}
    </div>
  );
}
