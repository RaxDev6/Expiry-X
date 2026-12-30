import { AlertCircle, Inbox, Loader2 } from "lucide-react";

export function LoadingState({ label = "Loading..." }: { label?: string }) {
  return (
    <div className="flex flex-col items-center justify-center gap-2 rounded-xl border border-neutral-200 bg-white px-6 py-16 text-center dark:border-neutral-800 dark:bg-surface-dark-muted">
      <Loader2 className="h-5 w-5 animate-spin text-neutral-400" aria-hidden="true" />
      <p className="type-body">{label}</p>
    </div>
  );
}

export function EmptyState({
  title,
  description,
  action,
}: {
  title: string;
  description: string;
  action?: React.ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center rounded-xl border border-dashed border-neutral-300 bg-surface-muted/60 px-6 py-14 text-center dark:border-neutral-800 dark:bg-surface-dark-muted/50">
      <Inbox className="h-6 w-6 text-neutral-400" aria-hidden="true" />
      <h3 className="mt-3 text-sm font-semibold text-neutral-900 dark:text-white">{title}</h3>
      <p className="mt-1 max-w-sm type-body">{description}</p>
      {action && <div className="mt-5">{action}</div>}
    </div>
  );
}

export function ErrorState({
  message,
  onRetry,
}: {
  message: string;
  onRetry?: () => void;
}) {
  return (
    <div
      role="alert"
      className="flex flex-col items-center justify-center rounded-xl border border-red-200 bg-red-50/40 px-6 py-10 text-center dark:border-red-900/50 dark:bg-red-950/20"
    >
      <AlertCircle className="h-5 w-5 text-red-600 dark:text-red-400" aria-hidden="true" />
      <p className="mt-2 text-sm text-red-700 dark:text-red-300">{message}</p>
      {onRetry && (
        <button
          onClick={onRetry}
          className="mt-4 text-xs font-medium text-red-700 underline underline-offset-4 dark:text-red-300"
        >
          Try again
        </button>
      )}
    </div>
  );
}
