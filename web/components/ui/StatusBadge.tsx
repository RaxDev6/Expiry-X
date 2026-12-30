import type { ConsumerProduct } from "@/lib/types";

const STATUS_MAP: Record<
  ConsumerProduct["expiry_status"],
  { label: string; dot: string; text: string }
> = {
  fresh: {
    label: "Fresh",
    dot: "bg-emerald-500",
    text: "text-emerald-700 dark:text-emerald-400",
  },
  expiring_soon: {
    label: "Expiring soon",
    dot: "bg-amber-500",
    text: "text-amber-700 dark:text-amber-400",
  },
  expiring_today: {
    label: "Today",
    dot: "bg-red-500",
    text: "text-red-600 dark:text-red-400",
  },
  expired: {
    label: "Expired",
    dot: "bg-red-600",
    text: "text-red-700 dark:text-red-400",
  },
};

export function StatusBadge({
  status,
  days,
}: {
  status: ConsumerProduct["expiry_status"];
  days?: number;
}) {
  const cfg = STATUS_MAP[status] || STATUS_MAP.fresh;
  const label =
    typeof days === "number"
      ? days < 0
        ? `${Math.abs(days)}d ago`
        : days === 0
          ? "Today"
          : `${days}d left`
      : cfg.label;

  return (
    <span className={`inline-flex items-center gap-1.5 text-xs font-medium ${cfg.text}`}>
      <span className={`h-1.5 w-1.5 rounded-full ${cfg.dot}`} aria-hidden="true" />
      {label}
    </span>
  );
}
