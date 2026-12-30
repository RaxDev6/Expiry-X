export function StatCard({
  label,
  value,
  hint,
  accent = false,
}: {
  label: string;
  value: number | string;
  hint?: string;
  accent?: boolean;
}) {
  return (
    <div className="rounded-xl border border-neutral-200 bg-white p-5 shadow-subtle transition-colors dark:border-neutral-800 dark:bg-surface-dark-muted">
      <p className="type-caption">{label}</p>
      <p
        className={`mt-2 text-3xl font-semibold tracking-tight ${
          accent ? "text-brand dark:text-brand-dark" : "text-neutral-950 dark:text-white"
        }`}
      >
        {value}
      </p>
      {hint && <p className="mt-1 text-xs text-neutral-500 dark:text-neutral-400">{hint}</p>}
    </div>
  );
}
